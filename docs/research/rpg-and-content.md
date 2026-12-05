# GensokyoLegacy 1.0.8.3 — RPG and data-driven content extension-point inventory

Research for **NitoriJS** (Forge 1.20.1 / GensokyoLegacy 1.0.8.3 / KubeJS 2001.6.5).
Authoritative source: `_src183` (`mod_version=1.0.8.3+1.20.1`); all signatures below were read out of
`_src183/src/main/java/**`, the generated resources, the in-repo docs (`doc/design/**`, `doc/quest/**`),
the shipped jar `NitoriJS/libs/gensokyolegacy-1.0.8.3-1.20.1.jar`, and the KubeJS jar
`NitoriJS/libs/kubejs-forge-2001.6.5-build.26.jar` (verified with `javap`).

This document deliberately goes **beyond the trade screen** (covered by `trade-system.md`). It inventories
every content/system a KubeJS addon could touch, states whether the surface is datapack JSON / config /
code, rates feasibility with the required mechanism, and proposes a JS-facing API shape.

---

## 0. Executive summary — the five load-bearing facts

1. **Almost all "content" is data already.** Four datapack registries (`dialog`, `dialog_starter`,
   `quest`, `trade`) plus eleven l2library "data map" JSON configs (`gift_data`, `gift_preference`,
   `gift_dialog`, `character_config`, `default_dialog`, `structure_config`, `party_food`, `party_taste`,
   `bed_data`, `donation_box`, `morichika_offer`) plus vanilla-shaped recipe / tag / loot / worldgen /
   advancement JSON. A modpack can add or override most of it **without any addon code**.
2. **KubeJS can write all of that data.** KubeJS 2001.6.5 exposes
   `ServerEvents.highPriorityData(event => event.addJson(rl, json))`
   (`dev.latvian.mods.kubejs.script.data.DataPackEventJS#addJson(ResourceLocation, JsonElement)`).
   That virtual data pack is part of the server pack stack, so datapack registries, l2 data maps, loot
   tables and recipes all see it. Dialog text is translation keys, so pair it with
   `ClientEvents.lang('en_us', e => e.add(key, text))` (`dev.latvian.mods.kubejs.client.LangEventJS`).
3. **The Java-code gaps are narrow and known.** What cannot be done from data/JS today:
   * a *new* option/action/condition/requirement/reward **type** (must be registered in `CodecRegistry`,
     `_src183/src/main/java/dev/xkmc/gensokyolegacy/content/rpg/core/CodecRegistry.java`);
   * a new datapack registry or data map (needs `DataPackRegistryEvent` / `Reg.dataMap`);
   * opening/intercepting conversations and mutating attachments (no Forge events are fired for these);
   * spell cards (`TouhouSpellCards` is a static `Map<String, Supplier<SpellCard>>`, not a registry);
   * new character entity types (registry + GeckoLib rig + assets).
4. **There is no `dialog_tree` registry in 1.0.8.3.** Dialog trees are built by *inline* `Holder<Dialog>`
   nesting inside a starter/quest/trade file (`Dialog.HOLDER` is `LenientRegistryFileCodec`, see §1.2).
   The `dialog` registry only holds dialogs that must be addressed by id from outside a tree — in
   1.0.8.3 that is exactly the three gift-reaction dialogs (`<char>/gift/{like,neutral,dislike}`, 12
   characters × 3), which the `gift_dialog` data map names by id; the gift-return chat lives inline in
   its override starter.
5. **Surprising limits and bugs** (verified in source, all matter to the addon's design):
   * l2library data-map JSON is only loaded from namespaces that are **(a)** `_`-prefixed or **(b)** a
     **loaded mod id** (`PacketHandlerWithConfig.ConfigReloadListener#apply`). A file under
     `data/mypack/gensokyolegacy_config/...` is **silently ignored** unless `mypack` is a mod.
     KubeJS must therefore emit `kubejs:` (or `nitorijs:`/`gensokyolegacy:`) namespaced files.
   * The data-map merge order between *files* is `HashMap` iteration order, not pack priority
     (`SimpleJsonResourceReloadListener` → `HashMap`), so two packs fighting over the same key have an
     undefined winner. Override keys in a single file, or accept the ambiguity.
   * `SimpleDialogSession#click(int)` indexes the **unfiltered** `Dialog.options()` list, while the
     client is sent only the *visible* options (`SimpleDialogToClient.options`). Per-option `conditions`
     that hide an option therefore shift click indices; see §1.8 and §10.
   * Quest progress/reward display is entirely server-computed and pushed (`QuestStatusToClient`,
     `QuestLootToClient`); a client-only script cannot alter what the quest tab shows without the addon
     adding a packet.

---

## 1. Dialog system

### 1.1 Package map

| File | What it is |
|---|---|
| `content/rpg/dialog/Dialog.java` | `record Dialog(String text, List<DialogOption<?>> options, List<String> animations)` |
| `content/rpg/dialog/DialogStarter.java` | `record DialogStarter(EntityType<?> character, List<QuestCondition<?>> conditions, String text, Holder<Dialog> dialog, int weight, boolean override)` |
| `content/rpg/dialog/DialogOption.java` | interface: `text()`, `groupKey()`, `display()`, `resolve(ServerPlayer, YoukaiEntity, @Nullable RandomSource)` |
| `content/rpg/dialog/SimpleDialogOption.java` | `record (conditions, text, actions, next)` |
| `content/rpg/dialog/GroupDialogOption.java` | `record (group, text, actions, next)`; `group` is a **lang key** |
| `content/rpg/dialog/RandomDialogOption.java` | `record (conditions, text, entries)`; rolls a `WeightedEntry` |
| `content/rpg/dialog/ConditionalDialogOption.java` | `record (text, entries)`; first matching `ConditionalEntry` answers |
| `content/rpg/dialog/WeightedEntry.java` | `record (int weight, List<DialogAction<?>> actions, Optional<Holder<Dialog>> next)` |
| `content/rpg/dialog/ConditionalEntry.java` | `record (conditions, actions, next)` |
| `content/rpg/dialog/OptionResult.java` | interface: `List<DialogAction<?>> actions()`, `Optional<Holder<Dialog>> next()` |
| `content/rpg/core/ServerCharacterDialogManager.java` | per-`EntityType` cache of starters/quests/trades, builds the conversation |
| `content/rpg/core/DialogConfig.java` | `record (greeting, visitGreeting, partyGreeting, trade)` — the **topic-list labels** (data map `default_dialog`) |
| `content/rpg/core/CodecElement.java`, `CodecRegistryInstance.java`, `LenientRegistryFileCodec.java`, `GatedEntry.java`, `CharacterEntry.java` | codec plumbing |
| `content/rpg/handle/*.java` | server-side conversation entries (`IDialogHandle` family) |
| `content/rpg/network/*.java` | `FirstDialogToClient`, `SimpleDialogToClient`, `DialogClickToServer`, `DialogCloseToClient`, `DialogCloseToServer` |
| `content/ui/dialog/*.java` | server sessions (`DialogSession`, `FirstDialogSession`, `SimpleDialogSession`) + client screens (`DialogScreen`, `FirstDialogScreen`, `SimpleDialogScreen`) |
| `init/data/rpg/QuestDialogData.java` + `<Char>QDGen.java` | the *datagen* that writes all of the above; not a runtime API |

### 1.2 Registries and IDs

`content/rpg/core/CodecRegistry.java`:

```java
public static final class Keys {
    public static final ResourceKey<Registry<Dialog>>       DIALOG  = ... loc("dialog");
    public static final ResourceKey<Registry<DialogStarter>> STARTER = ... loc("dialog_starter");
    public static final ResourceKey<Registry<Quest>>        QUEST   = ... loc("quest");
    public static final ResourceKey<Registry<TradeOffer>>   TRADE   = ... loc("trade");
}
public static final DatapackReg<Dialog>       DIALOG  = GensokyoLegacy.REG.dataReg("dialog", Dialog.CODEC);
public static final DatapackReg<DialogStarter> STARTER = GensokyoLegacy.REG.dataReg("dialog_starter", DialogStarter.CODEC);
public static final DatapackReg<Quest>        QUEST   = GensokyoLegacy.REG.dataReg("quest", Quest.CODEC);
public static final DatapackReg<TradeOffer>   TRADE   = GensokyoLegacy.REG.dataReg("trade", TradeOffer.CODEC);
```

Codec dispatch for the polymorphic element types (`CodecRegistryInstance`, `"type"` field):

* options — `gensokyolegacy:simple`, `gensokyolegacy:group`, `gensokyolegacy:random`,
  `gensokyolegacy:conditional`
* actions — `gensokyolegacy:start_quest`, `complete_quest`, `give_mob_effect`, `set_timer`,
  `gift_return`, `give_item`
* conditions / requirements / rewards — see §2.3/§2.5

JSON location: `data/<entry_namespace>/gensokyolegacy/dialog/<path>.json` (same pattern for the other
three registries). The mod's own files are `data/gensokyolegacy/gensokyolegacy/{dialog,dialog_starter,quest,trade}/…`
(36 dialogs, 40 starters, 28 quests, 83 trades generated).

**Dialog is usually inline, not registered.** `Dialog.HOLDER = LenientRegistryFileCodec.create(...)`: the
codec inlines a direct `Holder` when the ops cannot see the `dialog` registry, and writes/reads a registry
id otherwise. Generated starters/quests embed their whole tree under `"dialog": { … }`; only the
`gift_dialog` data map addresses dialogs by id.

### 1.3 `DialogStarter` JSON (generated example)

`src/generated/resources/data/gensokyolegacy/gensokyolegacy/dialog_starter/marisa/chat.json`:

```json
{
  "character": "gensokyolegacy:kirisame_marisa",
  "conditions": [ { "type": "gensokyolegacy:home_bound" } ],
  "dialog": {
    "animations": ["dialog_talk_01", "dialog_talk_02", "dialog_talk_03", "dialog_talk_04", "dialog_talk_05"],
    "options": [
      { "type": "gensokyolegacy:simple", "actions": [], "conditions": [],
        "text": "gensokyolegacy/marisa/chat/option/hi/end" }
    ],
    "text": "gensokyolegacy/marisa/chat/dialog/marisa/chat/hi"
  },
  "text": "gensokyolegacy/marisa/chat/starter/start"
}
```

Fields: `character` (entity type id), `conditions` (`QuestCondition` list, ANDed), `text` (starter line,
**optional**, empty for `override`), `dialog` (inline object or registry id), `weight` (default 1),
`override` (default false). Weight conventions (`QuestDialogData`): `CHAT_DEFAULT = 1`,
`CHAT_MISC = 30`, `CHAT_INFO = 100`, `CHAT_SPECIAL = 1000`.

### 1.4 How a conversation is built

`content/rpg/core/ServerCharacterDialogManager.java`:

```java
public static void   clearCache();                                   // called on /reload from GLMetaEventHandlers#reload
public static ServerCharacterDialogManager get(ServerLevel, EntityType<?>);
public List<Holder<TradeOffer>> getTradeOffers(ServerPlayer, YoukaiEntity);
public @Nullable Holder<DialogStarter> pickChat(ServerPlayer, YoukaiEntity);       // weighted roll, skips override
public @Nullable Holder<DialogStarter> pickOverrideChat(ServerPlayer, YoukaiEntity); // first matching override
public List<IDialogHandle> getInitialConversation(ServerPlayer, YoukaiEntity);     // the topic list
```

`getInitialConversation` order of operations:

1. `pickChat` (weighted) → one `DialogHandle`;
2. per quest in registry order: `isCompletable` → `QuestHandle(COMPLETE, completionDialog)`, else
   `hasStarted` → `QuestHandle(FOLLOW_UP, followUpDialog)`, else if **not a guest** and `canStart` and
   `match` → `QuestHandle(START, initialDialog)`;
3. `groupHandles`: handles whose `groupKey()` is non-empty are collapsed into a `GroupHandle` **only when
   2+ share the key** (a single member keeps its plain button; label = `Component.translatable(groupKey)`);
4. if `getTradeOffers` is non-empty → `TradeHandle(EntityType)`.

Entry point: `content/ui/dialog/FirstDialogSession.java`

```java
public static void open(ServerPlayer sp, YoukaiEntity ch);        // override chat first, else topic list
public static void openGroup(ServerPlayer sp, YoukaiEntity ch, GroupHandle group);
public void click(int index);                                     // resolves the chosen IDialogHandle
```

Override chats (`override: true`) bypass the topic list entirely — used by the gift-return handover.

### 1.5 Handles — the server-side object a script would inject

`content/rpg/handle/IDialogHandle.java`: `Component display()`, `default String groupKey()`,
`default Component groupLabel()`, `void open(ServerPlayer, YoukaiEntity)`,
`Optional<Holder<Quest>> getQuest()`.

| Handle | Constructor | Opens |
|---|---|---|
| `DialogHandle` | `(Holder<DialogStarter>)` | `SimpleDialogSession.open(sp, ch, this, starter.dialog())` |
| `QuestHandle` | `(Holder<Quest>, DialogOption<?> dialog, Kind kind)` with `Kind = START/FOLLOW_UP/COMPLETE` | resolves the option, runs its actions with an `ActionContext(sp, ch, quest)`, then `SimpleDialogSession.open` |
| `GroupHandle` | `(Component display, List<IDialogHandle> members, Component text)` | `FirstDialogSession.openGroup(...)` |
| `TradeHandle` | `(EntityType<?>)` | `TradeProvider.open(sp, ch)` (after the trade intro animation delay via `TalkModule#delayTrade`) |
| `DirectDialogHandle` | `(Holder<Dialog>)` | a dialog with no starter/quest behind it — what gift reactions use |

`ClientHandle(Component display, @Nullable ResourceLocation quest)` is the client mirror; only lang keys
and the quest id cross the wire.

### 1.6 Client side

* `content/ui/dialog/DialogScreen` — base; `FirstDialogSession` ↔ `FirstDialogScreen` (topic list),
  `SimpleDialogSession` ↔ `SimpleDialogScreen` (one line + buttons).
* Server sessions own all resolution: `SimpleDialogSession#sync` sends `dialog.value().text()` +
  `visibleOptions()` (lang keys) + quest id; `SimpleDialogSession#click` resolves, runs
  `DialogAction`s, then either re-`sync`s with `next()` or `end()`s.
* `DialogSession#resolve(Player, int session, int character)` drops stale clicks by session id.
* `TalkModule` (`content/entity/behavior/module/TalkModule.java`) is the single conversation record:
  `beginTalking(ServerPlayer)`, `stopTalking()`, `setSession(DialogSession)`, `session(Player,int)`,
  `delayTrade(ServerPlayer,int)`, `closeDialog()`, `isTalking()`. Every path (talk, feed, gift) goes
  through `beginTalking`.
* Packets in `content/rpg/network/`: `FirstDialogToClient`, `SimpleDialogToClient`, `DialogClickToServer`,
  `DialogCloseToClient`, `DialogCloseToServer`.

### 1.7 Dialog animations

* `Dialog.animations` is a list of **trigger names**, chosen randomly per dialog: `GeoYoukaiAnim#broadcastDialogAnim(List<String>, RandomSource)`.
* Valid names are `YoukaiAnim` triggers (`content/entity/youkai/impl/YoukaiAnim.java`): `use_mainhand`,
  `eat`, `hurt`, `idle_outdoor`, `skill_01..05`, `shop_start`, `shop_end`, `dialog_greet`,
  `dialog_talk_01..05`, `dialog_think`, `dialog_think_02`, `dialog_agree`, `dialog_decline`,
  `dialog_confused`, `dialog_like`, `dialog_dislike`, `dialog_talk_special_01/02`.
* Empty list → a random `YoukaiAnim.TALKS` clip the rig actually has; unknown trigger names are
  **silently ignored** (`byTrigger`/`byName` then `getAnim(...).isPresent()`).
* Per-character mapping lives in each `*Entity`'s `GeoYoukaiAnim#getAnim(YoukaiAnim)`; a datapack can
  only choose triggers, not add clips (clips are `assets/gensokyolegacy/animations/<char>.animation.json`).
* `tools/export_dialogs.py` resolves trigger → slot → clip per character (useful when choosing triggers).

### 1.8 What a script can target

| Target | Surface | Notes |
|---|---|---|
| greeting line / visit / party line / trade label | data map `default_dialog` (`DialogConfig`) | fully data-driven |
| chat topics (greetings, lore, item-driven) | `dialog_starter` JSON | must know `character` + conditions |
| whole conversation tree | inline `dialog` in starter/quest/trade JSON | trees are data |
| new *named* dialog for the `gift_dialog` map | `dialog` registry JSON | only where an id is needed |
| per-option actions/conditions/next | `simple`/`group`/`random`/`conditional` JSON | new option *types* need Java |
| animations | `animations` string list | clip set fixed per rig |
| quest hand-off | `start_quest`/`complete_quest` actions, or `QuestHandle` | see §2 |
| open a conversation from code | `FirstDialogSession.open(sp, ch)`, `SimpleDialogSession.open(sp, ch, handle, holder)` | public statics; reachable from KubeJS via `Java.loadClass` |
| inject a topic into the list | **no hook** — `getInitialConversation` is a plain method | addon must mixin/inject; top opportunity |

**Wrong-index risk (verified):** `SimpleDialogSession#click(int index)` does
`dialog.value().options().get(index)` while `sync()` sends only `visibleOptions()`. Any per-option
`conditions` on an option *before* another option makes the click land on the wrong entry (or be
refused by the re-check). Data authors should gate at the starter / `ConditionalEntry` / `QuestHandle`
level rather than on individual `SimpleDialogOption.conditions` until this is fixed.

### 1.9 Feasibility + suggested JS API

| Item | Kind | Feasibility | Hook / mechanism |
|---|---|---|---|
| greeting / visit / party / trade labels | data map | **datapack JSON only** | `default_dialog` |
| chat starters & weights | datapack JSON | **datapack JSON only** | `dialog_starter` |
| dialog trees | datapack JSON | **datapack JSON only** | inline `dialog` |
| gift reaction / return dialogs | datapack JSON | **datapack JSON only** | `dialog` registry + `gift_dialog` |
| option actions/conditions | datapack JSON | **datapack JSON only** (existing types) | `CodecRegistryInstance` dispatch |
| new action/condition/option type | Java codec | **KubeJS event hook needed** (addon registers codec) | `CodecRegistry.ACTION.reg(...)` etc. |
| open topic list from script | Java static | **datapack JSON only** is not enough; JS can call it | `FirstDialogSession.open` via `Java.loadClass` |
| add a topic to an existing conversation | Java method | **mixin needed** | inject at `getInitialConversation` tail / `FirstDialogSession.open` |
| intercept an option click (cancel / replace next / run script) | Java method | **mixin needed** (or addon wrapper in `SimpleDialogSession#click`) | top opportunity |
| change clips per character | assets + Java rig | **not feasible** from data/scripts (rig is code + assets) | asset pack can replace animation JSON but no new trigger slots |

Suggested JS surface (event-group style consistent with `docs/DESIGN.md`):

```js
// server script
GL.dialog.topicList(event => {
  // event == { player, character, handles: List<IDialogHandle>,
  //            add(handle), removeByGroupKey(key) }
  if (event.character.type == 'gensokyolegacy:kirisame_marisa')
    event.add(GL.dialog.handle('gensokyolegacy:marisa/chat', { group: null }));
});

GL.dialog.click(event => {
  // { player, character, dialogText, optionIndex, optionText, option, session,
  //   cancel(), setNext(dialogObject), run(fn) }  — fired from SimpleDialogSession#click
});

// runtime dialog builder (Holder.direct, no datapack needed)
const d = GL.dialog.create({
  text: 'mypack:marisa/hello',                       // a lang key, or GL.text('…') for a literal Component
  animations: ['dialog_talk_01', 'dialog_agree'],
  options: [
    GL.dialog.option('mypack:bye', { actions: [GL.action.completeQuest()] }),
    GL.dialog.option('mypack:more', { next: GL.dialog.create({ ... }) })
  ]
});
GL.dialog.open(event.player, event.character, d);    // wraps SimpleDialogSession + DirectDialogHandle
```

---

## 2. Quest system

### 2.1 `Quest` and its codec

`content/rpg/quest/Quest.java`:

```java
public record Quest(
    EntityType<?> character,
    List<QuestCondition<?>> conditions,
    String title,                       // lang key
    String description,                 // lang key
    Optional<QuestRecurrence> recurrence,
    Map<String, QuestRequirement<?, ?>> requirements,   // insertion-ordered (TreeMap in datagen)
    List<QuestReward<?>> rewards,
    DialogOption<?> initialDialog,
    DialogOption<?> followUpDialog,
    DialogOption<?> completionDialog
) implements GatedEntry, CharacterEntry
```

Codec fields: `character`, `conditions`, `title`, `description`, `recurrence` (`{ "cooldown": ticks }`,
optional; present = repeatable, empty = one-time), `requirements` (object keyed by requirement key, e.g.
`a-mushrooms`), `rewards` (list), `initialDialog`, `followUpDialog`, `completionDialog` (each a
`DialogOption`; in practice a `simple` option whose `next` is the dialog tree).

JSON path: `data/<ns>/gensokyolegacy/quest/<path>.json`. Example: generated
`quest/marisa/first_mushroom.json` (submit 8+8 mushrooms → exp 50, reputation 10, loot table).

### 2.2 Runtime state

`content/rpg/quest/QuestData.java` (l2serial `@SerialClass`, persisted in the player capability):

```java
public int completed;  public boolean started;  public long lastCompletion;
public final TreeMap<String,Integer> progress;
public final TreeMap<String, QuestRequirementData> requirementData;
public boolean isCompletable(Player, Quest);
public boolean hasStarted(Quest);
public boolean canStart(Player, Quest);                 // recurrence cooldown, else completed == 0
public void start(ServerPlayer, Quest, @Nullable YoukaiEntity);
public void complete(ServerPlayer, Quest, YoukaiEntity);
```

`content/rpg/quest/QuestAttachment.java` (`GLMeta.QUEST`, a `PlayerCapabilityTemplate`):

```java
public final LinkedHashMap<ResourceLocation, QuestData> data;     // public map: direct script access
public QuestData getData(ResourceLocation);
public boolean hasStarted(ResourceLocation);
public void start(ServerPlayer, Holder<Quest>, @Nullable YoukaiEntity);
public void complete(ServerPlayer, Holder<Quest>, YoukaiEntity);
public void replace(ResourceLocation, QuestData);
public <T extends Record & QuestTrigger<T>> void dispatch(ServerPlayer, T trigger);
```

Note the messages: `start` sends a system message with `quest.title()` and a
`QuestStatusToClient(id, data, Reason.START)`; `complete` sends `Reason.COMPLETE`; `dispatch` sends
`Reason.UPDATE` when progress moved.

### 2.3 Conditions (gates) — all registered types

| JSON `type` | Record fields | Class / file |
|---|---|---|
| `has_advancement` | `advancement`: id, `invert`: bool | `condition/HasAdvancementCondition` |
| `has_quest_completed` | `quest`: id | `condition/HasQuestCompletedCondition` |
| `has_item` | `ingredients`: `IngredientEntry[]` | `condition/HasItemCondition` |
| `timer` | `key`: string, `invert`: bool | `condition/TimerCondition` |
| `self_reputation` | `reputation`: int, `invert`: bool | `condition/SelfReputationCondition` |
| `other_reputation` | `character`: entity type, `reputation`: int | `condition/OtherReputationCondition` |
| `any` | `conditions`: nested conditions (OR) | `condition/AnyCondition` |
| `home_bound` | `invert`: bool | `condition/HomeBoundCondition` |
| `party` | `invert`: bool | `condition/PartyCondition` |
| `gift_return` | *(none)* | `condition/GiftReturnCondition` |
| `visit_structure` | `structure`: id | `condition/VisitStructureCondition` |
| `missing_tower_near` | `quest`: id, `radius`: int, `invert`: bool | `condition/MissingTowerNearCondition` |
| `daily_chance` | `salt`: string, `chance`: 0..1 | `condition/DailyChanceCondition` |

`QuestCondition<T>`: `boolean test(ServerPlayer, YoukaiEntity)`. Lists are ANDed by `GatedEntry#match`;
`any` is the only OR.

### 2.4 Requirements (objectives) — all registered types

`content/rpg/requirement/QuestRequirement.java`:

```java
default int getMaxProgress();                                        // 0 = no progress bar
default void start(QuestData, ServerPlayer, @Nullable YoukaiEntity, String key);
default boolean canComplete(Player, QuestData, String key);
default void doComplete(ServerPlayer, QuestData, String key);
Class<T extends QuestTrigger<T>> getTrigger();
default int match(T trigger);
default int rawMatch(QuestTrigger<?> trigger);                       // dispatcher entry
List<Component> getDesc(Player, QuestData, String key);
```

| JSON `type` | Record fields | Trigger | File |
|---|---|---|---|
| `submit_item` | `ingredients` | `EmptyTrigger` | `requirement/SubmitItemRequirement` (consumes on complete) |
| `has_item` | `ingredients` | `EmptyTrigger` | `requirement/HasItemRequirement` (does not consume) |
| `kill_mob` | `text`, `target` (entity-type tag id), `count` | `KillTrigger` | `requirement/KillMobRequirement` |
| `kill_enemy` | `text`, `count` | `KillTrigger` | `requirement/KillEnemyRequirement` |
| `roll_item` | `table`: loot table id | `EmptyTrigger` | `requirement/RollItemRequirement` (rolls at start, needs items) |
| `raid_victory` | `text`, `count` | `RaidTrigger` | `requirement/RaidVictoryRequirement` (dispatched by `RaidMixin`) |
| `koishi_hat` | *(none)* | `KoishiHatTrigger` | `requirement/KoishiHatRequirement` (dispatched by `KoishiAttackCapability`) |
| `missing_tower` | `quest`, `text` | `EmptyTrigger` | `requirement/MissingTowerRequirement` (see §5.4) |

`IngredientEntry` (`content/rpg/core/IngredientEntry.java`) is `{item|tag, count, optional name override}`;
`RolledIngredientList extends QuestRequirementData` holds the rolled stacks
(`requirement/RolledIngredientList.java`).

Triggers (`content/rpg/trigger/`): `QuestTrigger<T>` + `EmptyTrigger`, `KillTrigger` (holds the killed
`LivingEntity`), `RaidTrigger`, `KoishiHatTrigger`. New trigger types need Java and a dispatch site.

### 2.5 Rewards — all registered types

`content/rpg/quest/QuestReward.java`: `void execute(ServerPlayer, YoukaiEntity)` and
`Component getDesc()` ("what the reward is worth, for surfaces that have no inventory to hand (JEI)").

| JSON `type` | Fields | File |
|---|---|---|
| `exp` | `point` | `reward/ExpReward` |
| `reputation` | `reputation`, `soft_cap`, `cap_increase`, `max_cap` | `reward/ReputationReward` |
| `loot_table` | `table` | `reward/LootTableReward` (rolls at completion into inventory) |

Reward *display* is server-computed and synced: `LootReader.questRewards(server)` reads the quest's
loot tables (no rolls: pools/entries/functions are parsed), `RewardRule` decides
`ALL` / `RANDOM` / `CHOICE` / `MIXED` (doc `doc/design/quest/rewards.md`), `QuestLoot` +
`QuestLootToClient` ship it, `compat/jei/QuestRewardCategory` renders it. `CHOICE` is detected from
sibling completion-dialog options each carrying a `GiveItemAction`.

### 2.6 Completion / follow-up flow

`ServerCharacterDialogManager#getInitialConversation` picks one of three `QuestHandle` kinds per quest,
in that priority: completable (`QuestData#isCompletable`, all requirements maxed + `canComplete`) →
`completionDialog`; started → `followUpDialog`; not started + not guest + `canStart` + quest conditions
→ `initialDialog`. `QuestHandle#open` resolves the option, executes its `DialogAction`s (this is where
`start_quest` / `complete_quest` live) and then opens `next()`.

### 2.7 Per-character quest docs

`doc/quest/` is the authoritative content table; read them for real authored examples:
`quest_design.md` (workflow + machinery catalogue), `reimu.md`, `marisa.md`, `alice.md`,
`morichika.md`, `nazrin.md`, plus `ibuki_suika.md`, `izayoi_sakuya.md`. `doc/design/quest/` holds
`missing_tower.md` and `rewards.md`.

### 2.8 Feasibility + suggested JS API

| Item | Kind | Feasibility | Hook |
|---|---|---|---|
| add/override a quest | datapack JSON | **datapack JSON only** | `data/<ns>/gensokyolegacy/quest/**` |
| quest conditions/rewards/requirements (existing types) | datapack JSON | **datapack JSON only** | codec dispatch |
| new condition/reward/requirement/action type | Java | **KubeJS event hook needed** (addon registers a codec) | `CodecRegistry.CONDITION.reg(...)` |
| start/complete/reset/progress from a script | Java static | **no addon needed** (`Java.loadClass`) but ergonomics need a wrapper | `QuestAttachment#start/#complete`, `QuestData` public fields |
| intercept start/complete/progress | Java method | **mixin needed** | `QuestAttachment#start/#complete`, `QuestData#complete`, `QuestAttachment#dispatch` |
| force-complete all / reset | command | **no addon work** — use `/gensokyo … completeAll|resetAll` | see §9 |
| reward display customisation | client + packet | **not feasible** from scripts (client-side JEI category is Java) | — |

```js
GL.quest.canStart(e => { e.cancel(); });                      // { player, character, quest: Holder<Quest>, cancel() }
GL.quest.start(e => { e.player.tell('quest ' + e.questId + ' started'); });
GL.quest.complete(e => { e.giveExtra('minecraft:diamond', 3); });   // { player, character, questId, cancel() }
GL.quest.progress(e => { e.add(1); });                        // { player, character, questId, key, amount, add(n) }

// programmatic (works today through Java.loadClass, wrapped by the addon for convenience)
e.player.nitori.quests.start('gensokyolegacy:marisa/first_mushroom', e.character);
e.player.nitori.quests.setProgress('gensokyolegacy:marisa/daily_brewing', 'a-brewing', 8);
```

---

## 3. Gift system

### 3.1 Three data maps drive it

| Data map | Key → value | Record |
|---|---|---|
| `gift_data` | item → `GiftItemData(favor:int, cooldown:int, type:GiftType)` | `content/item/gift/GiftItemData.java` |
| `gift_preference` | entity type → `GiftPreference(preference: Map<GiftType,double>, override: Map<Item,double>)` | `content/item/gift/GiftPreference.java` |
| `gift_dialog` | entity type → `GiftDialogData(like, neutral, dislike, threshold, returnTable)` | `content/rpg/core/GiftDialogData.java` |

`GiftType` (`content/item/gift/GiftType.java`): `TOY, FOOD, DRINK, ALCOHOL, BOOK, MAGIC, COLLECTION,
TOOL, FROG`; `neutral()` is 1.0 for all but `FROG` (0.0 — a refusal unless she asks for it).

Lookup order (`GiftItemData#getFactor(ItemStack, YoukaiEntity)`): per-item `override` → per-category
`preference` → `GiftType.neutral()`. Favor = `factor * favor`; **favor ≤ 0 is a refusal** (item not
consumed, no cooldown).

Reaction (`GiftModule#react`): factor > category neutral → `like` dialog + `love` clip; accepted
otherwise → `neutral` dialog + `agree` (or talk clips); refused → `dislike` + `hate`. Dialog comes from
`gift_dialog` (resolved by id via `GiftDialogData#holder(RegistryAccess, ResourceLocation)`), opened with
`SimpleDialogSession.open(sp, ch, new DirectDialogHandle(dialog), dialog)` after `TalkModule#beginTalking`.

Gift return: every accepted favor is added to `CharacterData.giftReturn`; when it reaches
`GiftDialogData.threshold`, the `gift_return` override chat (`DialogStarter override: true`,
`GiftReturnCondition`) opens; `GiftReturnAction` clears the bank and rolls one item from
`GiftDialogData.returnTable` via `content/rpg/gift/GiftReturn.java` (`TABLE_DIR = "gift_return"`; loot
context `THIS_ENTITY = character`, `ORIGIN = player pos`, `ADVANCEMENT_REWARD`).

Data files: `data/gensokyolegacy/gensokyolegacy_config/{gift_data,gift_preference,gift_dialog}/main.json`;
generated by `GLItems`/`GLDecoBlocks`/`GLNaturalBlocks` (gift data), `GLEntities` (`GIFT_*` constants +
`GiftPreference`), `init/data/rpg/GiftQDGen.java` (dialogs + thresholds + return tables), `init/data/loot/GiftLootGen.java`
(party ladders + `gift_return` tables), `init/data/loot/GiftBoxLootGen.java`.

Related: `gift_box` opens via `HoldToOpenItem` (10 ticks) over loot table `gensokyolegacy:gift_box`
(rolls tag `#gensokyolegacy:morichika_gifts`); `morichika_offer` data map prices shelf stock; the tags
`gltag.morichika_offers` / `morichika_gifts` decide what can appear. Full design: `doc/design/structure/gift.md`.

### 3.2 Feasibility + JS API

| Item | Kind | Feasibility | Hook |
|---|---|---|---|
| per-item favor/cooldown/category | data map | **datapack JSON only** | `gift_data` |
| per-character preferences / per-item override | data map | **datapack JSON only** | `gift_preference` |
| three reactions + threshold + return table | data map + `dialog` registry | **datapack JSON only** | `gift_dialog` |
| new gift *category* | Java enum | **KubeJS event hook needed** (or `not feasible` — enum is compile-time) | `GiftType` |
| intercept a gift (cancel / change favor / change reaction) | Java method | **mixin needed** | `GiftModule#interact`, `GiftModule#react` |
| gift-return hook (replace the item) | Java method | **mixin needed** | `GiftReturn#roll` |
| script-side give with a custom favor | Java static | no addon needed | `CharDataHolder#gain` / `CharacterData#giftReturn` |
| gift box contents | tag + loot table | **datapack JSON only** | `morichika_gifts`, loot table |
| shelf stock/prices | data map + tag | **datapack JSON only** | `morichika_offer`, `morichika_offers` |

```js
GL.gift.check(e => {                 // { player, character, item: ItemStack, factor, favor, cancel(), setFavor(n) }
  if (e.item.id == 'minecraft:poisonous_potato') e.setFavor(0);   // refuse without editing the data map
});
GL.gift.give(e => { /* after acceptance */ e.cancel(); });        // { player, character, item, favor, factor, cancel() }
GL.gift.return(e => { e.replace('minecraft:emerald'); });         // { player, character, original: ItemStack, replace(stack) }
```

---

## 4. Data-driven configs

### 4.1 `CodecRegistry.Keys` + `DatapackReg` (l2lib shim)

`compat/l2lib/DatapackReg.java` is a thin record over `ResourceKey<Registry<T>>` + codec; registration
goes through `compat/l2lib/Reg#dataReg(String id, Codec<T>)`, which adds a
`DataPackRegistryEvent.NewRegistry` listener. The 1.20.1 shim exists because `l2core` is 1.21.1-only
(`doc/backport/api.md` §3). JS cannot register a new datapack registry; the addon can
(`new DatapackReg<>(key, codec)` + `event.dataPackRegistry(...)`).

### 4.2 `DataMapReg` / l2library JSON config (the 1.20.1 "data map")

`compat/l2lib/DataMapReg.java` wraps an l2library `ConfigTypeEntry`; `Reg#dataMap(String id,
ResourceKey<Registry<K>> key, Class<C extends DataMapConfig<V>>)` creates one per map.
`compat/l2lib/datamap/DataMapConfigs.java` declares one `DataMapConfig` subclass per map, each with
`@ConfigCollect(CollectType.MAP_OVERWRITE) public LinkedHashMap<ResourceLocation, V> values`.

**Path and namespacing (verified in `l2library-2.5.7-sources.jar`,
`PacketHandlerWithConfig.ConfigReloadListener`):**

* file path = `data/<namespace>/gensokyolegacy_config/<map name>/<file>.json`
  (`ConfigTypeEntry#asPath` = `data/<ns>/<channel.config_path>/<name>/<path>`; `config_path = "<packet
  handler namespace>_config"` = `gensokyolegacy_config`). The generated files are
  `data/gensokyolegacy/gensokyolegacy_config/<map>/main.json`.
* **the namespace must be `_`-prefixed or a loaded mod id**, otherwise the file is skipped. KubeJS
  output must use `kubejs:` (a loaded mod) or the addon's own `nitorijs:`.
* all files of one map type are merged with `MAP_OVERWRITE` (per-key `putAll`), so an override file only
  needs the keys it changes; but *cross-file order* is `HashMap` iteration order, i.e. undefined.
* the same loader handles `data/<ns>/l2library_config/menu_layout/*.json` (hand-authored menu layouts;
  shipped in `src/main/resources`, not generated).

The 11 maps (`init/registrate/GLMeta.java`):

| Map id | Key → value | Where it lands |
|---|---|---|
| `bed_data` | Block → `BedData(EntityType)` | `attachment/home/datamap/BedData` |
| `donation_box` | Block → `DonationBoxData(structure, effects[])` | `block/deco/donation/DonationBoxData` |
| `party_food` | Block → `PartyFood(appeal)` | `attachment/party/core/PartyFood` |
| `party_taste` | EntityType → `PartyTaste(...)` | `attachment/party/core/PartyTaste` |
| `character_config` | EntityType → `CharacterConfig(structure, discardTime, respawnTime, wanderRadius, noPlayerVanishTime)` | `attachment/character/CharacterConfig` |
| `default_dialog` | EntityType → `DialogConfig(greeting, visitGreeting, partyGreeting, trade)` | `rpg/core/DialogConfig` |
| `structure_config` | Structure → `StructureConfig(...)` | `attachment/home/datamap/StructureConfig` |
| `gift_preference` | EntityType → `GiftPreference` | `item/gift/GiftPreference` |
| `gift_dialog` | EntityType → `GiftDialogData` | `rpg/core/GiftDialogData` |
| `gift_data` | Item → `GiftItemData` | `item/gift/GiftItemData` |
| `morichika_offer` | Item → `MorichikaOfferData(minPrice,maxPrice,minStock,maxStock)` | `block/deco/shelf/MorichikaOfferData` |

### 4.3 `GLModConfig` (Forge config, server-synced)

`init/data/GLModConfig.java`, registered via `REGISTRATE.registerSynced(Server::new)` /
`registerUnsynced(Common::new)`, built with `compat/l2lib/ConfigInit`; files land under
`l2configs/gensokyolegacy-server.toml` / `l2configs/gensokyolegacy-common.toml` (`ConfigInit#markL2`).

**`GLModConfig.SERVER`** (all `ForgeConfigSpec.Value`s, exact keys and defaults):

| path | type | default |
|---|---|---|
| `reputation.reputationDecayFloor` | double 0..1 | 0.8 |
| `visit.visitStayMultiplier` | double 0.1..5 | 1.0 |
| `blocks.sealingPotRadius` | int 1..8 | 4 |
| `blocks.treasureBasketRadius` | int 1..15 | 7 |
| `blocks.treasureBasketExpirySpeed` | int 1..100 | 10 |
| `blocks.jizoXpRatio` | double 0..100 | 2.0 |
| `blocks.donationEffectDuration` | int | 3600 |
| `blocks.donationRegenDuration` | int | 200 |
| `party.partyScanDistance` | int 4..64 | 32 |
| `party.partyGuestRadius` | int 4..64 | 24 |
| `cooldown.cooldownMaxRate` | double 1..16 | 4.0 |
| `suwako_hat.frogEatCountForHat` | int 1..10 | 3 |
| `koishi_attack.koishiAttackCoolDown` | int | 6000 |
| `koishi_attack.koishiAttackChance` | double 0..1 | 0.001 |
| `koishi_attack.koishiAttackDamage` | int | 100 |
| `koishi_attack.koishiAttackBlockCount` | int | 3 |
| `danmaku_battle.danmakuMinPHPDamage` | double 0..1 | 0.02 |
| `danmaku_battle.danmakuPlayerPHPDamage` | double 0..1 | 0.1 |
| `danmaku_battle.danmakuHealOnHitTarget` | double 0..1 | 0.2 |
| `minamitsu_anchor.anchorStormDanmaku` | bool | true |
| `morichika.morichikaReplaceChance` | double 0..1 | 0.3 |
| `ghost.curiosDecayInterval` / `foodieDecayInterval` / `livelyDecayInterval` | int | 100 |
| `ghost.curiosSkillCost` / `hauntingSkillCost` | int | 10 |

**`GLModConfig.COMMON`**: `worldgen.regionWeight` (int 0..100, default 2; TerraBlender magical-forest
region weight, takes effect on restart).

### 4.4 Lang

`init/data/GLLang.java` is an enum-driven lang generator: `GLLang.FOO$BAR` → key
`gensokyolegacy.foo.bar`; `LangEntry` with `key()`, `def()`, `argn()`, `format()`. Output:
`src/generated/resources/assets/gensokyolegacy/lang/{en_us,en_ud}.json`. `zh_cn` is hand-authored under
`src/test/resources/gensokyolegacy/lang/zh_cn/<category>.json`, merged with `organize.ResourceOrganizer`.
**Datapack-added content must supply lang through a resource pack, not a data pack** — from KubeJS:
`ClientEvents.lang('en_us', e => e.add('mypack.foo', 'text'))`.

### 4.5 Tags

`init/data/GLTagGen.java` (all under `gensokyolegacy` namespace unless noted). Items: `currency`,
`cookie_food`, `cooked_meat`, `cushions`, `noren`, `striped_noren`, `wavy_noren`, `long_noren`,
`cartons`, `huge_mushroom`, `touhou_hat`, `talisman`, `ufo`, `talisman_papers`,
`morichika_offers`, `wrench_repairable`, `morichika_gifts`, `spiritual_tools`, `spell_card`,
`debug_items`, `website_hidden`, `table`, `chair`, `stool`, `sliding_door`, `plank_wall`,
`tile_variants`. Blocks: `vertical_slab`, `template_trunk`, `table`, `large_table`, `chair`, `stool`,
`party_table`, `party_seat`, `sliding_door`, `plank_wall`, `tile_variants`. Entity types:
`flesh_source`, `youkai_ignore`, `drops_skeleton_skull`, `drops_wither_skull`, `drops_zombie_head`,
`drops_creeper_head`, `drops_piglin_head`, `umbrella_capture_blacklist`, `feedable_fairies`, `zombies`,
`carryon_blacklist`. All are ordinary data-pack tags (`data/<ns>/tags/{items,blocks,entity_types}`).

### 4.6 Recipes / JEI / advancements / Patchouli

* **Recipes**: vanilla JSON under `data/<ns>/recipes/`. Custom serializers from `init/registrate/GLRecipes.java`:
  `gensokyolegacy:alchemy` (type) with `unordered_alchemy`, `witch_merge`, `witch_enhance`,
  `gensokyolegacy:alchemy_stage` with `simple_alchemy_stage`, `potion_alchemy_stage`.
  `ServerEvents.recipes(e => e.custom({ type: 'gensokyolegacy:unordered_alchemy', ... }))` works today.
* **JEI** (`compat/jei/GLJEIPlugin.java`): recipe types `gensokyolegacy:alchemy`, `trade`, `quest`,
  `gift`, `interaction`, `shelf_offer`, `treasure_tower`; categories `AlchemyRecipeCategory`,
  `TradeRecipeCategory`, `QuestRewardCategory`, `PartyGiftCategory`, `EntityInteractionCategory`,
  `ShelfOfferCategory`, `TreasureTowerCategory`. A pack cannot add JEI pages without code; it *can*
  change what appears by changing the registries/tags each category reads.
* **Advancements**: `init/data/GLAdvGen.java`, ids `gensokyolegacy:main/...` and
  `gensokyolegacy:koishi_first`, notably `main/welcome`, `main/enter_hakurei_shrine`,
  `main/enter_marisa_house`, `main/enter_morichika_shop`, `main/enter_alice_house`,
  `main/enter_myouren_temple`, `main/alchemy`, `main/feed_fairy`, `main/koishi_hat`,
  `main/suwako_hat`, `main/obtain_*` (doll glove, talisman, hakkero, glasses, cat bell, centipickaxe,
  dowser, mermaid pearl, sealing pot, gap portal, border umbrella, broom, iron dagger, dagger glove,
  fairy ice crystal, frozen frog, wings, treasure basket, anchor, treasure tower, nue trident),
  `main/gravestone_summon`, `main/bind_ghost`, `main/obtain_yuyuko_fan`, `main/obtain_spiritual_tool`,
  `main/jizo_restore`, `main/gain_spiritual`. Criteria triggers (`init/registrate/GLCriteriaTriggers.java`):
  `suwako_wear`, `koishi_ring`, `koishi_first`, `koishi_hat`, `feed_reimu`, `feed_fairy`,
  `gravestone_summon`, `bind_ghost`, `jizo_restore` (all `gensokyolegacy:*`). **Advancement JSON can use
  these triggers without addon code.**
* **Patchouli**: book `assets/gensokyolegacy/patchouli_books/tools_guide/` (`en_us/` + `zh_cn/` mirrors,
  categories `alchemy`, `character`, `decoration`, `dolls`, `nature`, `special_tools`, `talismans`).
  Book content is an **asset pack** concern; KubeJS cannot write assets except via
  `ClientEvents.highAssets` (files only, no book loader hook).

---

## 5. Character / home / visit / reputation / party

### 5.1 Attachments (`init/registrate/GLMeta.java`, `AttVal` = 1.20.1 capability shim)

| Constant | Type | Target | Purpose |
|---|---|---|---|
| `CHAR` | `CharacterAttachment` | player | per-character `CharacterData` map |
| `QUEST` | `QuestAttachment` | player | per-quest `QuestData` |
| `TRADE` | `TradeAttachment` | player | trade stock/restock |
| `DOLL` | `DollAttachment` | player | doll roster/loadout ledger |
| `GLOVE_TARGET` | `GloveTargetAttachment` | player | shared glove target cache |
| `KOISHI_ATTACK` | `KoishiAttackCapability` | player | koishi attack counters |
| `FROG_GOD` | `FrogGodCapability` | frog entity | suwako hat progress |
| `STRUCTURE` | `StructureAttachment` | `LevelChunk` | custom (built) home structures |
| `LEVEL_EFFECT` | `LevelAreaAttachment` | `Level` | area-effect registry |
| `CHUNK_EFFECT` | `ChunkAreaAttachment` | `LevelChunk` | per-chunk affected ids |
| `CHUNK_MISC` | `ChunkMiscDataAttachment` | `LevelChunk` | per-chunk misc |
| `PARTY` | `PartyAttachment` | `LevelChunk` | party state |

Access: `GLMeta.CHAR.type().getOrCreate(player)` etc. (the `AttVal` wrapper exposes `type()` and
`getOrCreate`). Chunk/level capabilities are attached by `GensokyoLegacy#attach` via
`GLCommonEvents` (`AttachCapabilitiesEvent`).

### 5.2 Reputation (`content/attachment/character/`)

`CharacterData` (`@SerialClass`) fields: `public int reputation`, `public int reputationCap`,
`public final Map<String,Long> timers`, `public int giftReturn`, and `protected final FeedModuleData
foodData`; methods `isAvailable(String,long)`,
`setTimer(String,long)`, `gainReputation(int,int,int,int)`, `loseReputation(int[,int])`,
`static getState(int)` / `getState()`. Constants in `ReputationConstants`: `MIN_REPUTATION=-300`,
`MAX_REPUTATION=300`, `INITIAL_REPUTATION=0`, `INITIAL_CAP=100`, `THRESHOLD_FRIEND=150`,
`THRESHOLD_STRANGER=-50`, `THRESHOLD_JERK=-150`, `DAILY_DECAY_AMOUNT=1`,
`NEGATIVE_HALF_THRESHOLD=-20`, `NEGATIVE_RECOVER_AMOUNT=10`, `DEATH_LOSS=200`,
`HURT_LOSS_FLOOR=-150`, `FEED_SOFT_CAP=150`, `GIFT_SOFT_CAP=150`, etc.

`CharDataHolder` (`record(CharacterData data, Player player, EntityType<?> type, @Nullable YoukaiEntity e)`):
`static get(Player, YoukaiEntity)`, `static getUnbounded(Player, EntityType<?>)`, `onHurt(...)`,
`onKilledByCharacter()`, `onKillCharacter()`, `int feed(ItemStack, int favor)`,
`void gain(int v, int softCap, int capIncrease, int maxCap)`, `void sync()`. Both `feed` and `gain`
sync to the client themselves.

Full design (decay, combat losses, cap model): `doc/design/structure/reputation.md`.
Config: `GLModConfig.SERVER.reputationDecayFloor`.

### 5.3 Home / structure index

* `CharacterConfig` (`character_config` data map) ties an entity type to `structure`, `discardTime`,
  `respawnTime`, `wanderRadius`, `noPlayerVanishTime`; `create(EntityType, ServerLevel, BlockPos, StructureKey)`
  is the spawn path.
* `StructureKey(ResourceLocation structure, ResourceLocation dim, BlockPos pos)`; `StructureKey.CUSTOM =
  gensokyolegacy:custom_structure` for player-built homes; `custom(dim,pos)`, `of(YoukaiEntity)` (from
  `HomeModule#home`), `getStructure()`, `getDim()`, `support(CharacterConfig)`.
* `IHomeHolder` (`attachment/home/core/`): `static of(ServerLevel, SmartYoukaiEntity)`,
  `static find(ServerLevel, BlockPos)`, `static of(ServerLevel, StructureKey)`;
  instance: `key()`, `isValid()`, `supportEntity(EntityType)`, `isInRoom(BlockPos)`,
  `getRandomPosInRoom`, `getRandomPosInBound`, `getBlockAround(HomeBlockKind, BlockPos)`,
  `getInterior()`, `getRoomUnion()`, `getWanderCenter()`, `getWanderBaseRadius()`, `tick()`,
  `toBoundPacket()`, `getUpdatePacket()`. Implementations: `StructureHomeHolder`
  (worldgen structure + `structure_config` data map), `CustomHomeHolder` (player-built, from
  `StructureAttachment`).
* `IndexStorage` (`attachment/index/`, overworld `BaseSavedData`, id `gensokyolegacy_reference_index`):
  `static get(ServerLevel)`, `getOrCreate(StructureKey)`, `remove(StructureKey)`,
  `towers()`, `getTower(UUID)`, `createTower(UUID, ResourceLocation quest, ServerLevel, BlockPos origin)`,
  `putTower`, `removeTower`. Also holds per-structure visit-dismissed state (`visitDismissed`,
  `dismissVisit` on the `StructureRef`).
* Missing tower: `MissingTowerState` record (`quest`, `dim`, `pos`, `origin`, `carried`, `entity`,
  `updated`), `MissingTowerManager` (`MAX_RADIUS`, `complete(ServerPlayer)`, `syncProgress`, event
  driver `event/MissingTowerEventHandlers`), entity `content/entity/misc/MissingTowerEntity`.
  Design: `doc/design/quest/missing_tower.md`.

### 5.4 Visit scheduler

* `content/entity/behavior/visit/VisitTable.java`: `WINDOW = 12000` (first half of the day only);
  `static remaining(ServerLevel, StructureKey host, EntityType<?> guest)` — pure function of host
  position + guest + day; `static dismiss(...)`. Seed: `RandomSource.create(seed(host, guest, day))`.
* `content/entity/behavior/visit/VisitScheduler.java`: `tick(ServerLevel, StructureKey, long structureTick,
  IHomeHolder)` (once per second per structure), `find(...)`, `spawn(...)` (public — spawns a guest and
  calls `VisitModule#arrive`), `force(ServerLevel, StructureKey, IHomeHolder, EntityType<?>, int stay)`
  (the `/gensokyo visit <character> [ticks]` path).
* `content/entity/behavior/module/VisitModule.java`: `host()`, `arrive(StructureKey)`, `force(key, until)`,
  `hold(int)`, `TALK_HOLD`. `HomeModule` is deliberately not set on visitors.
* Config: `GLModConfig.SERVER.visitStayMultiplier`; per-structure schedule + guests:
  `structure_config.visitors` (`{chance, minStay, maxStay}` per guest).
  Design: `doc/design/structure/character_visit.md`.

### 5.5 Party (`content/attachment/party/`, `doc/design/party/**`)

* **Eligibility is the `party_taste` data map** — no row, no party. `PartyTaste(int weight, int
  minReputation, int maxReputation, double repBonus, int minAppeal, int maxAppeal, int fulfillment,
  int hungrySeat, int fullSeat, double leaveChance, double repGain)`, `DEF`, `of(access,type)` (null =
  ineligible), `ofOrDefault`, `reputationFor(int appeal)`.
* `PartyFood(int appeal)` (`party_food` map) revalues a block food; `PartyFoodValue#isFood` decides
  eligibility in code.
* `PartyAttachment` (chunk capability): host, anchor, roster, phase, counters, `active()`.
  `content/attachment/party/core/PartySend.java` performs the send — `static Outcome send(ServerPlayer,
  BlockPos anchor, ItemStack letter)`, `static Outcome plan(...)` for the preview — `PartyPlanner` draws
  guests, `PartyMath` computes appeal/fulfillment, spawns temporary clones, hands out gifts via
  `PartyGift`, pays reputation. Items: `InvitationLetterItem`, `PartyWand` (`PartyWandData`),
  `PartyMessage`. Guest behaviour: `PartyModule` + `content/entity/behavior/task/party/PartyTasks.java`.
* Config: `party.partyScanDistance`, `party.partyGuestRadius`. Commands: `/gensokyo party <player>
  preview|send|end|info`.

### 5.6 Feasibility + JS API

| Item | Kind | Feasibility | Hook |
|---|---|---|---|
| character home/respawn/wander | data map | **datapack JSON only** | `character_config` |
| structure guests + visit schedule | data map | **datapack JSON only** | `structure_config.visitors` |
| visit length multiplier | config | **config** | `visit.visitStayMultiplier` |
| force a visit / end a visit | Java static + command | no addon needed | `VisitScheduler#force`, `VisitTable#dismiss` |
| reputation values and gates | data + code | **datapack JSON only** for gates; runtime gain needs code | `SelfReputationCondition`, `ReputationReward` |
| script-side reputation change | Java static | no addon needed | `CharDataHolder#gain` |
| reputation change event | Java method | **mixin needed** | `CharacterData#gainReputation` / `CharDataHolder#gain` |
| character hurt/kill/feed/gift hooks | Java methods | **mixin needed** (no Forge event) | `CharDataHolder#onHurt`, `FeedModule#interact`, `GiftModule#interact` |
| party roster / send | Java | **mixin needed** for interception; `PartySend` callable for reruns | `PartySend#send`, `PartyPlanner` |
| per-character party taste | data map | **datapack JSON only** | `party_taste` |
| attach custom data to a player/chunk | Java capability | **KubeJS event hook needed** (addon owns the capability) | `AttVal`/`GLMeta` pattern |

```js
GL.reputation.changed(e => {            // { player, character: EntityType, old, new, amount, cancel() }
  if (e.new > 150) e.player.tell('She trusts you now.');
});
GL.visit.force(e => { });               // { character, structure: StructureKey, ticks }
GL.party.send(e => {                    // { player, area, candidates: [EntityType], guests: [EntityType], cancel() }
  e.setGuests(['gensokyolegacy:cirno']); // still filtered by taste/seat/appeal
});
e.player.nitori.reputation.get('gensokyolegacy:kirisame_marisa');   // -> int
e.player.nitori.reputation.add('gensokyolegacy:kirisame_marisa', 10, { softCap: 300 });
```

---

## 6. Worldgen and structures

### 6.1 What exists

* `content/worldgen/structure/`: the registered structure types (`init/registrate/GLWorldGen.java`,
  `Registries.STRUCTURE_TYPE`) are `gensokyolegacy:flat_check` (`FlatCheckStructure`),
  `gensokyolegacy:secondary` (`SecondaryStructure`) and `gensokyolegacy:fallback` (`FallbackStructure`).
  `LocatableStructure` is an **interface** implemented by structures that have a region pick, which is
  what `/gensokyo structure scan` searches for; `GLSinglePiece`, `GLBeardedPiece` (registered piece type
  `gensokyolegacy:bearded`), `PieceTree`, `JigsawCheck`, `LevelBounds`, `RegionMemo`, `SetDataProcessor`
  are the piece/support machinery. `gensokyolegacy:multi_spread` (`MultiSpreadPlacement`,
  `Registries.STRUCTURE_PLACEMENT`) is the chunk-generator placement, with terrain predicates in
  `worldgen/structure/terrain/` (`TerrainFit`, `UniformHeightCheck`, `BastionHeightCheck`).
  A **datapack can define a new structure JSON using these types** (vanilla `worldgen/structure` JSON
  referencing `gensokyolegacy:<type>`), and use the registered placement modifiers in
  `worldgen/placement/`: `gensokyolegacy:jittered_grid`, `grid_exclusion`, `noise_band`,
  `avoid_structures`, `canopy` (`Registries.PLACEMENT_MODIFIER_TYPE`).
* `content/worldgen/feature/`: registered features (`BuiltInRegistries.FEATURE`) are
  `gensokyolegacy:template` (`TemplateFeature`), `template_structure`, `lake`, `double_block`,
  `golden_lotus`, `mud_waterlogged_vegetation_patch`, `stair_pool`, `dripleaf_scatter`, `ravine_cave`,
  and one huge-mushroom feature per `MushroomFeatures.MushroomTreeType`. Structure processors
  (`Registries.STRUCTURE_PROCESSOR`): `gensokyolegacy:set_data`, `template_blend`, `template_structure`,
  `template_replace`. Chunk generators: `gensokyolegacy:gensokyo`, `gensokyolegacy:gap`.
  All are codecs referenced from vanilla `worldgen/configured_feature` / `worldgen/structure` JSON.
* Biomes: `init/data/biome/**` (`GLBiomeGen`, `GLBiomeModifierGen`, `GLOverworldRegion`,
  `GensokyoBiomeFeatures`, `VegetationFeatureGen`, one `*BiomeGen` per biome), dimension
  `content/dimension/GLDimensionGen` (`Gensokyo` + `gap`). Spawns are ordinary biome JSON
  (`spawners`, `spawn_costs`); biome modifiers/region weight via `GLModConfig.COMMON.worldgen.regionWeight`
  (TerraBlender). Designs: `doc/design/biome/**` (notably `gensokyo_dimension.md`,
  `gensokyo_biomes.md`, `magical_forest_vegetation.md`, `overworld_region.md`,
  `genbu_ravine_cave.md`, `fallen_leaves.md`).
* Structure datagen/config: `init/data/structure/GLStructureGen.java` builds the structure JSON;
  `init/data/structure/StructureConfigBuilder.java` builds the `structure_config` data map; helpers
  `init/data/structure/helper/*` (`StructStructure`, `StructBuilding`, `StructJigsawBuilding`,
  `StructFlatBuilding`, `StructFlatJigsawBuilding`, `StructFallbackBuilding`,
  `StructFallbackSingleBuilding`, `StructSimpleBuilding`, `StructBed`, `Role`, `SetContext`).
  `tools/checkconfig.py <structure> <template.nbt>` validates the generated config against an `.nbt`
  (house box, rooms, nodes, bed) — required whenever the `.nbt` or builder changes.

### 6.2 `structure_config` JSON shape (verified from generated file)

```json
{ "values": { "gensokyolegacy:alice_house": {
  "entities": ["gensokyolegacy:alice_margatroid"],
  "visitors": { "gensokyolegacy:kawashiro_nitori": { "chance": 0.3, "minStay": 2400, "maxStay": 6000 } },
  "house": [[1,1,1,29,22,18]],
  "rooms": [],
  "interior": {
    "rooms": [ { "bound": [2,1,7,9,17,15], "name": "tower_hall" },
               { "bound": [12,5,7,26,8,14], "name": "wing_upper",
                 "owner": "gensokyolegacy:alice_margatroid" } ],
    "nodes": [ { "posA": [9,2,11], "posB": [9,2,11], "roomA": 0, "roomB": 1 } ]
  },
  "primaryFix": "gensokyolegacy:structure_fix/alice_house/primary",
  "wouldFix":  "gensokyolegacy:structure_fix/alice_house/would_fix"
}}}
```

Hand-authoring this is the single worst data-authoring task in the mod: the interior room graph,
node standability and bed placement are validated by `tools/checkconfig.py` and by the game. There is
**no runtime builder** — `StructureConfigBuilder` is datagen-only (`init/data/structure`).

### 6.3 Feasibility + JS API

| Item | Kind | Feasibility | Hook |
|---|---|---|---|
| new structure (jigsaw/piece/pool JSON) | worldgen JSON | **datapack JSON only** | vanilla `worldgen/**` using GL types |
| structure placement / terrain fit / processors | worldgen JSON | **datapack JSON only** | GL codecs |
| new configured feature / biome / spawn entry | worldgen JSON | **datapack JSON only** | vanilla JSON |
| home schedule + guests for a structure | data map | **datapack JSON only** | `structure_config` |
| `structure_config` for a *custom* structure | data map | **datapack JSON only** but hard to author by hand | needs a builder/validator API |
| new structure/feature/placement *type* | Java | **KubeJS event hook needed** | registry + codec |
| TerraBlender region weight | config | **config** | `worldgen.regionWeight` |
| runtime generation of `structure_config` | Java static | **KubeJS event hook needed** | expose a builder equivalent to `StructureConfigBuilder` |
| biome map / other debug tooling | external python | — | `tools/terrain.py`, `tools/cave_bands.py` |

```js
// data side: write a structure_config entry from JS (nitorijs namespace is a loaded mod)
ServerEvents.highPriorityData(e => e.addJson('nitorijs:gensokyolegacy_config/structure_config/mypack',
  { values: { 'gensokyolegacy:my_house': { entities: [...], house: [[...]], interior: {...} } } }));

// runtime helper the addon should ship (fills the missing builder):
GL.structure.config('gensokyolegacy:my_house', cfg => {
  cfg.house([1,1,1, 20,10,20]);
  cfg.room('hall', [2,1,2, 8,5,8]);
  cfg.node('hall', 'kitchen', [5,2,5]);
  cfg.visit('gensokyolegacy:cirno', { chance: 0.5, minStay: 2400, maxStay: 6000 });
});
```

---

## 7. Spells / danmaku

### 7.1 Code surface (`content/spell/**`)

* `content/spell/card/` — per-character AI spell cards: `ReimuSpell`, `MarisaSpell`, `CirnoSpell`,
  `SakuyaSpell`, `SuikaSpell`, `SanaeSpell`, `YukariSpell`, `KoishiSpell`, `MystiaSpell`,
  `SunnySpell`, `LunaSpell`, `StarSpell`, `DoremiSpell`, all extending
  `dev.xkmc.danmakuapi.content.spell.spellcard.ActualSpellCard` (danmaku_api 3.0.6.2, a `jarJar` dep).
* `content/spell/item/` — item spells (player-cast, one-shot): `ReimuItemSpell`, `MarisaItemSpell`,
  `SakuyaItemSpell`, `SanaeItemSpell`, `MystiaItemSpell`, `YukariItemSpellButterfly`,
  `YukariItemSpellLaser`, `YuyukoScatterItemSpell`, `DevilScrollDash`, all extending
  `ItemSpell`; cast through `SpellContainer.castSpell(player, Supplier<ItemSpell>, target)`.
* `content/spell/mover/`, `content/spell/part/` — reusable movers/patterns (`AttachedMover`,
  `RotateMover`, `AttachedFreeRotMover`; `ReimuPart`, `MystiaPart`, `YukariPartButterfly`,
  `YoukariPartLaser`, `SakuyaKnifeStorm`, `SakuyaKnifeTrail`).
* Selection: `content/spell/card/TouhouSpellCards.java`

```java
private static final Map<String, Supplier<SpellCard>> MAP = new ConcurrentHashMap<>();
public static void registerSpell(String id, Supplier<SpellCard> card);   // id == entity-type PATH
public static void registerSpells();                                     // called once in GensokyoLegacy ctor
public static void setSpell(GeneralYoukaiEntity e, String id);
public static void set(GeneralYoukaiEntity e);                           // uses entity type path
```

`GeneralYoukaiEntity#initSpellCard()` calls `TouhouSpellCards.set(this)`; `YoukaiEntity#initSpellCard()`
is invoked on spawn, on visit spawn, on party-clone spawn and from `CharacterConfig#create`.
The GeckoLib rigs play `YoukaiAnim.SKILL_01..05` through `GeoYoukaiAnim#getAnim`; the per-character
combat manager id comes from `GeneralYoukaiEntity.SPELL` (default `gensokyolegacy:ex_rumia`) or the
character's own subclass.

danmaku_api types a script would touch (`NitoriJS/libs/danmaku_api-3.0.6.2+1.20.1-sources.jar`):
`SpellCard` (`tick(CardHolder)`, `move(int code, int tickCount, Vec3)`, `reset()`,
`hurt(CardHolder, DamageSource, float)`), `SpellCardWrapper` (`String modelId; SpellCard card;`),
`CardHolder`, `Ticker<C>`, `ActualSpellCard`, `ItemSpell`, `SpellContainer`. `SpellCard` is a concrete
class with no abstract methods — a Rhino `JavaAdapter` can extend it, and item spells are also selected
by item class (not data), so a **new** spell item needs Java + registry.

### 7.2 Feasibility + JS API

| Item | Kind | Feasibility | Hook |
|---|---|---|---|
| override an existing character's boss spell card | static `Map` | **KubeJS event hook needed** (works via Java interop, unsupported/hacky) | re-call `TouhouSpellCards.registerSpell(path, supplier)` before first spawn |
| new spell card for a *new* character | Java entity + rig | **not feasible** (entity registry + GeckoLib assets) | — |
| new player spell item | Java item | **KubeJS event hook needed** (KubeJS can register items; cast logic is Java) | addon item + `SpellContainer` call |
| tweak danmaku combat numbers | config | **config** | `danmaku_battle.*` |
| tag items as spell cards | tag | **datapack JSON only** | `#gensokyolegacy:spell_card` |
| cast an item spell from a script | Java static | no addon needed | `SpellContainer.castSpell(...)` |

```js
GL.spell.override('gensokyolegacy:kirisame_marisa', card => {
  card.onTick(h => { h.shootCircle('gensokyolegacy:star', 12, 0.6, h.center()); });
});
GL.spell.cast(e.player, 'gensokyolegacy:reimu_item');
```

---

## 8. Items / blocks with special interaction

For each: entry point, data-driven or code, and the extension point.

### 8.1 Alchemy pot — `content/block/functional/alchemypot/**`, doc `doc/design/item/alchemy_pot.md`

* Block `gensokyolegacy:alchemy_pot` (no menu, 12 slots, 1000 mB tank, items only after a full bucket).
* **Fully recipe-driven** (vanilla `recipes/` JSON):
  * `gensokyolegacy:unordered_alchemy` — fields `input[]` (Ingredient), `inputFluid` (`FluidIngredient`),
    `resultFluid {fluid, amount}`, `resultItem {id, count}`, `time`, plus inherited
    `inputFluidItem`/`outputFluidItem`; `AlchemyRecipe` (`recipe/AlchemyRecipe.java`) is the base.
  * `gensokyolegacy:witch_merge` (`WitchMergeRecipe`): adds `potionIngredient`, `potionCount`, `extra[]`.
  * `gensokyolegacy:witch_enhance` (`WitchEnhanceRecipe`).
  * Stage (visual intermediate, no output): `gensokyolegacy:simple_alchemy_stage`,
    `gensokyolegacy:potion_alchemy_stage` (`stage/AlchemyStageRecipe`, `PotionStageRecipe`).
* Serializers: `init/registrate/GLRecipes.java` (`ALCHEMY_RT`, `ALCHEMY_STAGE_RT`,
  `ALCHEMY_UNORDERED`, `ALCHEMY_WITCH_MERGE`, `ALCHEMY_WITCH_ENHANCE`, `ALCHEMY_STAGE_SIMPLE`,
  `ALCHEMY_STAGE_POTION`). JEI: `compat/jei/AlchemyRecipeCategory`.
* Extension: **datapack recipe JSON or `ServerEvents.recipes(e => e.custom({...}))`** — no addon code.
  New *serializer* types need Java.

### 8.2 Donation box — `content/block/deco/donation/`, doc `doc/design/structure/donation.md`

* `DonationBoxBlockEntity` bound to a structure; `CREDIT_COST = 8` coins per effect; effects come from
  the `donation_box` data map (`DonationBoxData(structure, effects: [{effect, level, weight}])`).
* Config: `blocks.donationEffectDuration` (3600), `blocks.donationRegenDuration` (200).
* Extension: **datapack JSON only** for effects/structure; durations **config**.

### 8.3 Treasure basket — `content/block/functional/treasure/`, doc `doc/design/item/treasure_basket.md`

* Block entity-free: uses the **area-effect framework** (`attachment/area/`, doc `area_effect.md`);
  `AreaEffectManager.add(ServerLevel, BlockPos, ChunkPosRange, EffectData)`; effect payload
  `TreasureBasketEffectData` (54-slot buffer, `SLOTS = 54`) lives in the level attachment so contents
  survive chunk unload.
* Behavior: catches expiring items in radius; config `blocks.treasureBasketRadius` (7),
  `blocks.treasureBasketExpirySpeed` (10).
* Extension: **config**; new area effects need Java (`EffectData` subclass + `AreaEffectManager`).

### 8.4 Treasure tower — `content/item/treasure/`, doc `doc/design/item/tower.md`

* Item `gensokyolegacy:treasure_tower` (`TreasureTower extends SpiritualItem`, `MAX_POWER=1000`,
  `COST=100`, `COOLDOWN=10`, `REACH=24`) launches `TreasureTowerEntity`; converts stone→ore.
* **Recipe derived at runtime, not authored**: `TreasureTowerManager` reads `#minecraft:ores` blocks,
  smelting recipes (`ore → gem` where result ∈ `Tags.Items.GEMS`), and `OreConfiguration` targets
  (`ore → stone` rules), then syncs `OreRecipe` to the client (`TreasureTowerToClient`); JEI
  `TreasureTowerCategory` and `/gensokyo treasure_tower stats|dump [json]`.
* Extension: **data only through tags/recipes/features** ("datapack JSON only", indirect): tag a modded
  gem into `#c:gems`, or add an `OreConfiguration` feature; no addon code needed. The conversion list
  itself cannot be overridden at runtime without Java.

### 8.5 Devil's scroll — `content/item/devil/`, doc `doc/design/item/devils_scroll.md`

* `DevilScrollItem implements GloveTargeting`; modes `DevilScrollMode.PASSIVE/SUPERHUMAN/DEVIL` stored
  in the item component `GLItems.DEVILS_SCROLL_MODE`; hardcoded attribute modifiers
  (`MAIN_MODIFIERS`/`OFF_MODIFIERS`), dash (`DevilScrollDash`), 4-laser `summonLasers`, move wheel
  (`DevilScrollSelectionListener`). Client `DevilScrollAim`, wheel via `l2itemselector`.
* Extension: **not feasible** without Java for behaviour; the mode component can be set per stack from
  scripts (`ItemStack` component API via KubeJS/Java interop) but numbers are code.

### 8.6 Water pistol — `content/item/tool/WaterPistolItem.java`

* `extends DanmakuItem`, `CAPACITY = 1000`, `SHOT_COST = 10`, `MAX_SHOTS = 100`, `BAR_COLOR`;
  fluid stored in component `GLItems.WATER_PISTOL_TANK` (Forge `IFluidHandlerItem` via
  `initCapabilities`), refills from a water source, fires `GLItems.DROPLET`, 5-tick cooldown.
* Extension: **not feasible** for capacity/cost (code); the tank content can be read/written per stack.

### 8.7 Nitori wrench — `content/item/tool/NitoriWrenchItem.java`, doc `doc/design/item/nitori_wrench.md`

* Repairs dropped item entities 25% durability per point (64 durability, `ITEM_COST=1`) and chipped/
  damaged anvils (`ANVIL_COST=8`). Repairable set: damaged damageable items whose repair material
  contains an ingot, plus the item tag `#gensokyolegacy:wrench_repairable`.
* Extension: **datapack JSON only** for the tag; percentages are code.

### 8.8 Dolls / glove — `content/attachment/doll/**`, `content/attachment/glove/**`, `content/item/doll|glove/**`, `doc/design/doll/**`

* `DollAttachment` (player capability): roster, loadout, ledger, spawn state; `DollData`, `DollState`,
  `DollInventory`, `DollLedger`, `DollSpawn`, `DollRosterToClient`; `DollItemData` (item → doll
  metadata), `DollItem`, `DollGadgetItem`, `DollShieldItem`, `DollLanceItem`, `MiniShieldItem`,
  `SekibankiHeadItem`; controller block `DollControllerBlock`/`BlockEntity`; glove items
  `DollGloveItem` (+ 5 `DollGloveMode`s: `SummonMode`, `VolleyMode`, `SuperMode`, `SuicideMode`, plus
  handlers) and `GloveTargetAttachment`/`GloveTargeting` (shared target cache); `DaggerGloveItem`
  (`DaggerGloveRunes`). Extensive design docs in `doc/design/doll/**`.
* Extension: mostly **code**; `DollItemData` and `GloveTargeting` are Java interfaces implemented per
  item. No data map. A pack can add doll items only with Java. Mode wheels can be extended with Java.

### 8.9 Gap portal / gap dimension — `content/block/functional/portal/**`, `content/attachment/gap/**`, `content/dimension/GLDimensionGen`

* Items/blocks `GapPortalItem` / `GapPortalBlock` + `GapPortalBlockEntity` (paired via
  `GLItems.DC_UUID`, `GLItems.DC_PORTAL_SIDE`, `PortalSide.ENTRY/EXIT`), `GapPortalForcer`,
  `PortalDestination`; mapping persisted in `GapMappingData`/`GapMapping`
  (`entryPos/entryDim/exitPos/exitDim`); dimension id `gensokyolegacy:gap`.
* Extension: item/behaviour **code**; the dimension and its terrain are ordinary worldgen JSON.

### 8.10 Index / storage / misc blocks

* `IndexStorage` (§5.3) is the structure + missing-tower index. `attachment/storage/PendingItemStorage`
  + `PendingItemData` hold pending item hand-offs (used by gifts/dolls).
* Other interaction blocks (all code, no data maps): sealing pot (`SealingPotBlock`,
  `SealingEffectData`, config `blocks.sealingPotRadius`), jizo (`JizoBlock`, config
  `blocks.jizoXpRatio`), gravestone (`GravestoneBlock`/`BlockEntity`), magic table (`MagicTableBlock`),
  censer, candlestick, shelves (`ShelfBlock`/`BlockEntity` + `morichika_offer` + `YoukaiRestockShelfTask`),
  plate (`PlateBlock`/`BlockEntity`), bed (`YoukaiBedBlock`, `bed_data` map), chairs/cushions
  (`ISeatableBlock`), sliding doors/noren, gap portal.
* Morichika shelf in particular is **data-driven**: `#gensokyolegacy:morichika_offers` decides the
  pool, `morichika_offer` the price/stock band, `YoukaiRestockShelfTask` rolls it.

### 8.11 Feasibility + JS API (items/blocks)

| Item | Kind | Feasibility | Hook |
|---|---|---|---|
| alchemy recipes | recipe JSON | **datapack JSON only** | `ServerEvents.recipes` custom |
| alchemy new recipe type | Java | **KubeJS event hook needed** | addon registers serializer |
| donation box effects | data map | **datapack JSON only** | `donation_box` |
| treasure basket radius/speed | config | **config** | `blocks.*` |
| treasure tower conversion set | derived | **datapack JSON only** (via tags/recipes/features) | `#c:gems`, smelting, `OreConfiguration` |
| devil scroll behaviour | code | **not feasible** | — |
| water pistol capacity/cost | code | **not feasible** | — |
| wrench repairable set | tag | **datapack JSON only** | `#gensokyolegacy:wrench_repairable` |
| doll/glove systems | code | **KubeJS event hook needed** for behaviour; new items need Java | `DollItem`, `GloveTargeting` |
| gap portal pairing | code | **not feasible** (item components only) | — |
| shelf stock/prices | data map + tag | **datapack JSON only** | `morichika_offer` |
| beds → character | data map | **datapack JSON only** | `bed_data` |
| sealing pot radius / jizo ratio | config | **config** | `blocks.*` |
| gift box loot | loot table + tag | **datapack JSON only** | `gift_box` table, `morichika_gifts` |

```js
GL.alchemy.recipe({ ... });                    // optional typed sugar over ServerEvents.recipes#custom
GL.shelf.offer('mypack:cool_item', { minPrice: 5, maxPrice: 20, minStock: 1, maxStock: 3 }); // -> morichika_offer json
GL.treasureTower.addGem('mypack:my_gem');      // convenience: tags #c:gems (data only, no runtime override)
```

---

## 9. Commands (`content/command/GLCommands.java`)

Root: **`/gensokyo`**, permission level **2** (op). 1369 lines; the tree is:

```
/gensokyo character <entity> <player>
    info | reset
    reputation set|setCap|add|reset <value>
    quest <questId> info|start|complete|reset|progress <key> set|add <n>
    trade <offerId> info|restock
    completeAll | restockAll
/gensokyo quest <player> <questId> info|start|complete|reset|progress <key> set|add <n>
/gensokyo trade <player> <offerId> info|restock | restockAll
/gensokyo completeAll <player> | resetAll <player>
/gensokyo visit end | info | <character> [ticks]        (ticks 20..24000; VisitScheduler#force)
/gensokyo party <player> preview | send | end | info
/gensokyo structure scan <structure> <radius> [first|all]   (background thread, writes JSON)
/gensokyo missing_tower list | locate <player> | reset <player> | spawn <player>
/gensokyo treasure_tower stats | dump [json]
```

Mod-maker-friendly already: forcing/quering quest and trade state, reputation edits, visit forcing,
party preview/send (same code path as a real send), structure scanning with JSON export, missing-tower
diagnostics, treasure-tower mapping dump. **Do not duplicate these** in NitoriJS; the addon should
instead expose the *programmatic* equivalents (same code path, no command string) and events. Note
`/gensokyo` has **no reload subcommand** — datapack reload is vanilla `/reload`, which does clear
`ServerCharacterDialogManager` (`GLMetaEventHandlers#reload`, `sp == null` branch).

Also relevant for debugging a script mod: `/reload` re-runs the datapack/KubeJS data pipeline;
`/gensokyo structure scan` + `tools/checkconfig.py`; `tools/export_dialogs.py` (reads generated
dialog/quest JSON + lang and prints per-character review text with resolved animations);
`/gensokyo treasure_tower dump json` writes `out/treasure_tower.json`.

---

## 10. Consolidated feasibility matrix + JS API conventions

Legend:
* **datapack JSON only** — a modpack can do it with files/KubeJS data events; no addon code.
* **config** — Forge config values (`l2configs/gensokyolegacy-*.toml`) or the addon's own config.
* **KubeJS event hook needed** — feasible only because the addon (Java) exposes an event/binding;
  no mixin required if the hook point is a public method the addon calls/wraps.
* **mixin needed** — the hook point is a plain private/final path; the addon must inject.
* **not feasible** — cannot be changed from data/scripts without rewriting the mod (state it honestly).

| # | Surface | Kind | Feasibility | Addon hook point (verified) |
|---|---|---|---|---|
| 1 | greeting/visit/party/trade lines | data map | datapack JSON only | `GLMeta.DIALOG_DATA` |
| 2 | chat starters (+weight/conditions/override) | datapack JSON | datapack JSON only | `CodecRegistry.STARTER` |
| 3 | dialog trees | datapack JSON | datapack JSON only | inline `Dialog.HOLDER` |
| 4 | gift reaction/return dialogs | datapack JSON | datapack JSON only | `CodecRegistry.DIALOG` + `gift_dialog` |
| 5 | option/action/condition types (existing) | datapack JSON | datapack JSON only | `CodecRegistryInstance` |
| 6 | **new** option/action/condition/requirement/reward type | Java codec | KubeJS event hook needed | `CodecRegistry.{OPTION,ACTION,CONDITION,REQUIREMENT,REWARD}.reg(...)` |
| 7 | add a topic to a live conversation | Java | mixin needed | `ServerCharacterDialogManager#getInitialConversation`, `FirstDialogSession#open` |
| 8 | intercept option click / replace next | Java | mixin needed | `SimpleDialogSession#click` |
| 9 | open a dialog from a script | Java static | KubeJS event hook needed (thin wrapper) | `FirstDialogSession#open`, `SimpleDialogSession#open`, `DirectDialogHandle` |
| 10 | per-option `conditions` reliability | — | **avoid** (index bug) or mixin fix | `SimpleDialogSession#visibleOptions`/`#click` |
| 11 | dialog animations | datapack JSON | datapack JSON only (trigger list) | `Dialog.animations`, `YoukaiAnim` |
| 12 | add/override a quest | datapack JSON | datapack JSON only | `CodecRegistry.QUEST` |
| 13 | quest start/complete/reset/progress | Java static | KubeJS event hook needed (wrapper) | `QuestAttachment#start/#complete`, `QuestData` fields |
| 14 | quest start/complete/progress events | Java | mixin needed | same as 13 |
| 15 | quest reward display (`CHOICE` etc.) | client/Java | not feasible | `QuestLootToClient`, JEI `QuestRewardCategory` |
| 16 | gift favor/cooldown/category | data map | datapack JSON only | `gift_data` |
| 17 | gift preferences/overrides | data map | datapack JSON only | `gift_preference` |
| 18 | gift threshold/return table | data map | datapack JSON only | `gift_dialog` |
| 19 | gift reaction interception / favor override | Java | mixin needed | `GiftModule#interact`, `#react` |
| 20 | gift return roll override | Java | mixin needed | `GiftReturn#roll` |
| 21 | reputation gain/loss from scripts | Java static | KubeJS event hook needed (wrapper) | `CharDataHolder#gain`, `CharacterData#gainReputation` |
| 22 | reputation change event | Java | mixin needed | `CharacterData` mutators |
| 23 | character feed/hurt/kill hooks | Java | mixin needed | `CharDataHolder#onHurt/#onKilledByCharacter/#onKillCharacter`, `FeedModule#interact` |
| 24 | character home/respawn/wander | data map | datapack JSON only | `character_config` |
| 25 | visits: schedule/guests | data map | datapack JSON only | `structure_config.visitors` |
| 26 | visit length multiplier | config | config | `visit.visitStayMultiplier` |
| 27 | force/end a visit | Java static | KubeJS event hook needed (wrapper) | `VisitScheduler#force`, `VisitTable#dismiss` |
| 28 | party eligibility/behaviour | data map | datapack JSON only | `party_taste` |
| 29 | party food appeal | data map | datapack JSON only | `party_food` |
| 30 | party roster/send interception | Java | mixin needed | `PartySend#send`, `PartyPlanner` |
| 31 | structure config for custom structures | data map | datapack JSON only (hard) | `structure_config` |
| 32 | structure config authoring helper | Java | KubeJS event hook needed | `StructureConfig.Builder` (datagen-only today) |
| 33 | new structure/feature/placement type | Java | KubeJS event hook needed | `GLWorldGen` registries |
| 34 | biome/dimension/spawn JSON | worldgen JSON | datapack JSON only | vanilla worldgen |
| 35 | TerraBlender region weight | config | config | `worldgen.regionWeight` |
| 36 | character boss spell card | static map | KubeJS event hook needed | `TouhouSpellCards#registerSpell` |
| 37 | new spell card/item for a new character | Java entity+rig | not feasible | — |
| 38 | danmaku combat numbers | config | config | `danmaku_battle.*` |
| 39 | alchemy recipes/stages | recipe JSON | datapack JSON only | `ServerEvents.recipes#custom` |
| 40 | donation box effects | data map | datapack JSON only | `donation_box` |
| 41 | treasure tower conversion set | derived | datapack JSON only (indirect) | tags/recipes/`OreConfiguration` |
| 42 | treasure basket / sealing pot / jizo numbers | config | config | `blocks.*` |
| 43 | wrench repairable set | tag | datapack JSON only | `#gensokyolegacy:wrench_repairable` |
| 44 | shelf stock/prices | data map + tag | datapack JSON only | `morichika_offer`, `morichika_offers` |
| 45 | beds → character | data map | datapack JSON only | `bed_data` |
| 46 | devil scroll / water pistol numbers | code | not feasible | — |
| 47 | doll/glove behaviour | code | KubeJS event hook needed / not feasible | `DollItem`, `GloveTargeting` |
| 48 | advancements using GL criteria triggers | advancement JSON | datapack JSON only | `gensokyolegacy:<trigger>` |
| 49 | new criteria trigger | Java | KubeJS event hook needed | `CriteriaTriggers` static map + `GLCriteriaTriggers` |
| 50 | JEI pages | client Java | not feasible | `compat/jei/*` |
| 51 | Patchouli book content | assets | not feasible (resource pack only) | — |
| 52 | lang for datapack content | asset (not a data pack) | no addon work — `ClientEvents.lang` or a resource pack | `ClientEvents.lang` |
| 53 | `/gensokyo` command behaviour | code | not feasible (use programmatic APIs) | — |
| 54 | add a new datapack registry / data map | Java | not feasible from KubeJS | `Reg#dataReg/#dataMap` |
| 55 | new character entity type | Java + assets | not feasible from KubeJS | registry + GeckoLib rig |

The table uses one extra "no addon work" label for rows a pack can do with KubeJS alone without being
data-pack JSON (lang). "not feasible" means not feasible for a script/data-only pack; the addon *could*
implement it in Java, but not generically.

### 10.1 JS API conventions for the addon

Design constraints taken from `docs/DESIGN.md`: one event group per system, events fire at the same
points the mod resolves rules, event objects are plain field bags, cancellation via `cancel()`, and
script-called helpers are thin wrappers over the exact public GL methods listed above (so behaviour is
identical to `/gensokyo` and to datagen).

Cross-cutting event object fields: `event.player` (`ServerPlayer`), `event.character` (`YoukaiEntity`,
nullable when not character-scoped), `event.level`, `event.server`; mutators named after the thing they
change (`setFavor`, `setNext`, `add`, `replace`, `cancel`). Every event is fired only server-side unless
named `client.*`. Suggested groups and exact payloads:

```text
GL.dialog.topicList   { player, character, handles, add(handle), remove(predicate) }
GL.dialog.open        { player, character, dialog, cancel(), replace(dialog) }
GL.dialog.click       { player, character, dialogText, optionIndex, optionText, option, cancel(),
                        setNext(dialog), run(fn) }
GL.quest.canStart     { player, character, quest, questId, cancel() }
GL.quest.start        { player, character, quest, questId, cancel() }
GL.quest.complete     { player, character, quest, questId, cancel(), giveExtra(stack) }
GL.quest.progress     { player, questId, requirementKey, amount, add(n), cancel() }
GL.gift.check         { player, character, item, factor, favor, setFavor(n), cancel() }
GL.gift.give          { player, character, item, factor, favor, cancel() }
GL.gift.return        { player, character, original, replace(stack) }
GL.reputation.changed { player, character: EntityType, old, new, amount, cancel() }
GL.character.feed     { player, character, item, favor, cancel(), setFavor(n) }
GL.character.interact { player, character, hand, item, cancel() }
GL.visit.start|end    { character, structure, phase }
GL.party.send         { player, area, candidates, guests, cancel(), setGuests(list), setWeight(type, n) }
GL.party.guest        { party, character, phase: 'arrive'|'eat'|'gift'|'leave' }
GL.spell.override     { entityTypeId, card }              // startup-side registration, not an event
GL.spell.cast         { caster, cardId, target, cancel() }
GL.structure.config   { structureId, config }             // worldgen/registry hook
```

Data-side helpers (thin, schema-validating wrappers that emit `highPriorityData` JSON):

```text
NitoriJS.data.dialog(id, tree)        -> data/<ns>/gensokyolegacy/dialog/<id>.json
NitoriJS.data.starter(id, starter)    -> dialog_starter
NitoriJS.data.quest(id, quest)        -> quest
NitoriJS.data.trade(id, offer)        -> trade
NitoriJS.data.map(mapName, key, value, { namespace })  -> gensokyolegacy_config/<map>/<file>.json
NitoriJS.data.structureConfig(id, cfg)                 -> gensokyolegacy_config/structure_config
NitoriJS.data.lang(key, text)         -> ClientEvents.lang under the hood
```

Runtime object builders (emit `Holder.Direct`s usable in events without any file):

```text
Dialog.create({ text, animations, options })
Dialog.option(text, { conditions, actions, next })   // SimpleDialogOption
Dialog.group(groupKey, text, { actions, next })      // GroupDialogOption
Quest.create({ character, title, description, recurrence, requirements, rewards, dialogs })
TradeOffer.create({ character, conditions, result, recurrence, ingredients })  // see trade-system.md
```

---

## 11. Top extension opportunities (ranked)

Ranked by (a) how much pack-author value, (b) how little NitoriJS machinery it needs, (c) how safe it is
against the mod's invariants. #1 and #10 are data-only; #2–#9 and #11–#13 need exactly one targeted
hook each; #14–#18 are ergonomics/secondary.

1. **Datapack-JSON content API (`NitoriJS.data.*` + typed builders).** Authors add chats, quests,
   trades, gifts and structure configs from `server_scripts` with no files and no Java. Emits
   `highPriorityData` into `nitorijs:`/`kubejs:` namespaces (respecting the loaded-mod-id rule for data
   maps) and lang via `ClientEvents.lang`. *API:* `NitoriJS.data.quest('mypack:marisa/errand', {...})`.
2. **`GL.dialog` event group** — topic-list injection, open/replace, click interception. This is the one
   thing datapack dialogs cannot do (no code hooks in the conversation loop). *API:*
   `GL.dialog.topicList`, `GL.dialog.click`, `GL.dialog.open` with the payloads in §10.1; needs a
   wrapper/injection at `FirstDialogSession#open` and `SimpleDialogSession#click`.
3. **Script-defined element types** — register `nitorijs:scripted` variants of
   `Condition/Requirement/Reward/Action/Option` whose JSON carries `{"script":"id","args":{…}}`,
   resolved through a script-handler map. This unlocks *arbitrary* gates/rewards inside plain datapack
   JSON (quests, trades, chats) without recompiling. *API:* `GL.condition.scripted('id', (player, ch,
   args) => bool)`, `GL.reward.scripted(...)`, etc.; registered once at `CodecRegistry` init.
4. **`GL.quest` event group + quest helpers** — canStart/start/complete/progress events and
   `player.nitori.quests.start/complete/setProgress/reset`. Highest-leverage gameplay hook after
   dialogs; start/complete can be thin wrappers, events need a mixin at `QuestAttachment`.
5. **`GL.gift` event group + per-item gift API** — `GL.gift.check`/`give`/`return` let a pack add
   custom acceptance rules and reactions without touching the three data maps; combine with
   `gift_preference` JSON for numeric tuning. *API:* see §10.1.
6. **`GL.reputation` API + `GL.reputation.changed`** — read/add/set rep from scripts, react to changes.
   Read/add already work through `CharDataHolder`; the event needs one injection in
   `CharacterData#gainReputation`/`CharDataHolder#gain`.
7. **`GL.structure.config` builder/validator** — replaces hand-writing the hardest JSON in the mod
   (interior room graph). Wrap `StructureConfig.Builder` + expose a JS-side validator (same rules as
   `tools/checkconfig.py`) and/or generate the JSON. *API:* `GL.structure.config(id, cfg)`.
8. **`GL.visit` API/events** — force/end visits, on-visit start/end; makes custom homes and one-off
   guests scriptable. Wrap `VisitScheduler#force`, `VisitTable#dismiss`, `VisitModule`.
9. **`GL.party` interception** — `GL.party.send` can cancel or pin guests; `GL.party.guest` fires per
   phase. Needs injection at `PartySend#send`. Valuable for narrative/event packs.
10. **`GL.alchemy` + `GL.shelf` sugar** — typed recipe/price helpers over the existing JSON (no runtime
    hook). Cheap to ship and immediately visible (JEI already renders both categories).
11. **`GL.spell.override`** — let a pack replace an existing character's boss spell card
    (`TouhouSpellCards#registerSpell` with a JS-built `Supplier<SpellCard>`); new cards for new
    characters stay impossible. Must be registered at startup, before first spawn.
12. **`GL.treasureTower` / missing-tower scripting** — `IndexStorage#createTower` and
    `MissingTowerManager` wrapped for custom treasure hunts; `GL.missingTower.create/reset/locate`.
    Widens the quest toolbox without new machinery.
13. **`GL.character` interaction/feed events** — one mixin at `FeedModule`/`CharDataHolder`; enables
    custom feeding/favour rules and per-character dialogue triggers.
14. **Data-map override helper** — one call that writes `gensokyolegacy_config/<map>/…json` under a
    safe namespace, plus a warning when two files target the same key (undefined order). Small but
    prevents the most likely author support ticket.
15. **`/nitorijs` command** — `/nitorijs scripts|reload|dump <system>|validate` for pack authors;
    explicitly *not* duplicating `/gensokyo` (point users at it in help text).
16. **Advancement criteria convenience** — document + expose `gensokyolegacy:feed_reimu`,
    `feed_fairy`, `koishi_*`, `gravestone_summon`, `bind_ghost`, `jizo_restore` as usable triggers in
    pack advancement JSON; new triggers need Java.
17. **`GL.areaEffect`** — `AreaEffectManager.add/remove` wrappers so packs can create sealing-pot-like
    areas from scripts; the effect payload itself (`EffectData`) is Java-only, so this is mostly a
    query/remove API unless the addon ships generic effect payload types.
18. **JEI/Patchouli bridge** — cannot add pages/books from scripts; document this, and instead point
    authors at changing the registries/tags/loot that the existing categories render.

---

## Appendix A — verification notes and open questions

Verified directly in source:
`CodecRegistry`, `CodecRegistryInstance`, `ServerCharacterDialogManager`, `Dialog*` records and screens,
`FirstDialogSession`/`SimpleDialogSession`, `Quest`/`QuestData`/`QuestAttachment`, all
condition/requirement/reward/action/trigger classes, `GLMeta` + `DataMapConfigs`, `GLModConfig`,
`GLRecipes`, `GLCommands` tree, `GLJEIPlugin`, `GLAdvGen`, `GLTagGen`, `GLLang`, `GiftModule`,
`GiftItemData`/`GiftPreference`/`GiftType`/`GiftDialogData`/`GiftReturn`, `CharacterData`/
`CharDataHolder`/`ReputationConstants`, `StructureConfig`/`IHomeHolder`/`StructureKey`/`IndexStorage`,
`VisitTable`/`VisitScheduler`, `PartyTaste`/`PartyFood`/`PartyAttachment`, `TouhouSpellCards`,
`GeneralYoukaiEntity`, `danmaku_api` `SpellCard`/`SpellCardWrapper` sources, generated JSON under
`src/generated/resources/**`, and the KubeJS 2001.6.5 classes `ServerEvents`/`ClientEvents`/
`DataPackEventJS`/`JavaWrapper`/`ClassFilter` via `javap`.

Verified by reading `l2library-2.5.7-sources.jar`:
`PacketHandlerWithConfig#config_path` (`<namespace>_config`), the reload listener's namespace filter
(`_` prefix or loaded mod id), `ConfigMerger` `MAP_OVERWRITE` per-key merge, and cross-file order being
the reload map's iteration order.

Open questions the Lead should confirm before relying on them (no game run was possible in this task):
1. Does KubeJS `ServerEvents.highPriorityData` output reach **datapack registry** loading on a dedicated
   server (expected yes — the virtual pack is part of the server pack list — but verify once with a
   dialog or a `structure_config` entry).
2. `Java.loadClass` access to `dev.xkmc.gensokyolegacy.*` under KubeJS's default class filter (mod
   classes are normally allowed; KubeJS generates `kubejs/class-filter.txt` per instance).
3. Whether a KubeJS-created `SpellCard` via Rhino `JavaAdapter` survives `SpellCardWrapper` l2serial
   save (the wrapper `card` field is a `@SerialField`; a non-registered JS class may fail to save/load).
   If it does not, the addon must wrap JS callbacks in a real Java `SpellCard` subclass.
4. The per-option-condition index bug (§1.8) — confirm with a dialog that has one hidden option before
   another visible one; if confirmed, either avoid the pattern or ship the one-line fix via mixin.
5. Whether any 1.21.1-only RPG feature was intentionally dropped in the backport (the 1.21.1 tree is
   `_src`, out of scope here; `doc/backport/` lists deliberate omissions).

Not investigated here (other research tasks): the full trade UI internals (see `trade-system.md`),
KubeJS event-bus mechanics/plugin lifecycle (see `kubejs-api.md`), and build/loader setup (see
`build-setup.md`).
