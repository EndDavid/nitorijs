# Gensokyo Legacy 1.0.8.3 — trade / shop system (Forge 1.20.1)

Internal research for NitoriJS. Companion to `docs/DESIGN.md` (which sketches the runtime `GL.trade`
event); this document is the evidence base: every class, signature, line number and data file the
design relies on. English, exact identifiers, no invented APIs. Anything unverified is marked
**UNVERIFIED / TODO**.

| Item | Value |
| --- | --- |
| Target mod | Gensokyo Legacy `1.0.8.3` for Minecraft Forge `1.20.1` (`mod_version=1.0.8.3+1.20.1`) |
| Authoritative source | `_src183` at git `6ca3207 1.0.8.3 release` |
| Published jar checked | `NitoriJS/libs/gensokyolegacy-1.0.8.3-1.20.1.jar` |
| Datapack trade files in jar | **83** (`data/gensokyolegacy/gensokyolegacy/trade/<char>/*.json`) — count matches source tree |
| Jar/source agreement | `javap` of `TradeOffer`, `TradeAttachment`, `TradeMenu` from the jar matches the source signatures quoted below |
| JetBrains/`l2library` deps | GL classes extend `l2library`/`l2serial`; NitoriJS will need `l2library-2.5.7-slim.jar` + `l2serial-1.2.8.jar` as `compileOnly` for any hook that touches capabilities/packets (see §8.9) |

File path convention below: paths are relative to `_src183/`. Line numbers are 1-based and were read
from the working tree; they match the `1.0.8.3` jar bytecode member order but **line numbers are not
stable across versions** — always re-verify against a new jar with `javap`/sources.

---

## Contents

1. [Characters and the trade interface](#1-characters-and-the-trade-interface)
2. [Data model](#2-data-model)
3. [Trade JSON schema](#3-trade-json-schema)
4. [UI and flow internals](#4-ui-and-flow-internals)
5. [Hook point inventory](#5-hook-point-inventory)
6. [Trade-adjacent shop-like systems](#6-trade-adjacent-shop-like-systems)
7. [Semantics and edge cases](#7-semantics-and-edge-cases)
8. [Addon hook plan (feeds the mixin design)](#8-addon-hook-plan-feeds-the-mixin-design)
9. [Appendix A — signature index](#9-appendix-a--signature-index)
10. [Appendix B — full shipped offer catalogue](#10-appendix-b--full-shipped-offer-catalogue)

---

# 1. Characters and the trade interface

## 1.1 Who has a shop

A character has a trade GUI **iff** at least one `gensokyolegacy:trade` datapack entry has
`"character": "<entity type id>"` and its conditions pass (`ServerCharacterDialogManager#getTradeOffers`).
The menu itself is not tied to a character class: it only requires a `YoukaiEntity` (§1.4).

| Character | Entity id | Entity class | Offers | Kind split (TRADE / BUYING / PROCESSING) | Home structure (from `character_config`) | Dialog starters / quests |
| --- | --- | --- | ---: | --- | --- | ---: |
| Kawashiro Nitori | `gensokyolegacy:kawashiro_nitori` | `content/entity/characters/nitori/NitoriEntity.java:26` (`extends BossYoukaiEntity implements GeoYoukaiAnim`) | 15 | 3 / 12 / 0 | *(none — visitor only)* | 2 / 0 |
| Morichika Rinnosuke | `gensokyolegacy:morichika_rinnosuke` | `content/entity/characters/merchant/MorichikaEntity.java:32` | 18 | 7 / 9 / 2 | `gensokyolegacy:morichika_shop` | 4 / 0 |
| Kirisame Marisa | `gensokyolegacy:kirisame_marisa` | `content/entity/characters/maiden/MarisaEntity.java:27` | 24 | 13 / 8 / 3 | `gensokyolegacy:marisa_house` | 8 / 14 |
| Hakurei Reimu | `gensokyolegacy:hakurei_reimu` | `content/entity/characters/maiden/ReimuEntity.java:19` | 18 | 8 / 9 / 1 | `gensokyolegacy:hakurei_shrine` | 12 / 10 |
| Alice Margatroid | `gensokyolegacy:alice_margatroid` | `content/entity/characters/magician/AliceEntity.java:35` | 5 | 2 / 1 / 2 | `gensokyolegacy:alice_house` | 5 / 3 |
| Izayoi Sakuya | `gensokyolegacy:izayoi_sakuya` | `content/entity/characters/sakuya/SakuyaEntity.java:26` | 1 | 0 / 0 / 1 | *(none — visitor only)* | 2 / 0 |
| Murasa Minamitsu | `gensokyolegacy:murasa_minamitsu` | `content/entity/characters/minamitsu/MinamitsuEntity.java:28` | 1 | 0 / 0 / 1 | `gensokyolegacy:myouren_temple` | 1 / 0 |
| Nazrin | `gensokyolegacy:nazrin` | `content/entity/characters/nazrin/NazrinEntity.java:29` | 1 | 0 / 0 / 1 | `gensokyolegacy:myouren_temple` | 1 / 1 |

Totals: **83 offers**, 33 `TRADE`, 39 `BUYING`, 11 `PROCESSING`.
Restock-time distribution: 24000 t ×67, 168000 t ×7, 12000 t ×5, 96000 t ×2, 48000 t ×1, 6000 t ×1.
`maxStock`: 16 ×33, 1 ×23, 4 ×16, 8 ×9, 10 ×2.

Representative offer per character (one line each; full catalogue in Appendix B):

| Character | Example offer (registry id) | kind | maxStock / restockTime | Gate |
| --- | --- | --- | --- | --- |
| Alice | `gensokyolegacy:alice/offer_doll` → `gensokyolegacy:doll` for 32× coin | TRADE | 1 / 24000 | `has_quest_completed alice/seven_colors` |
| Marisa | `gensokyolegacy:marisa/process_elixir` → `hexbrew_elixir_bottle` from 4× `mundane_hexbrew_bottle` | PROCESSING | 16 / 24000 | `home_bound` + `self_reputation ≥ 80` |
| Minamitsu | `gensokyolegacy:minamitsu/offer_anchor` → `minamitsu_anchor` from 18 chain + 3 anvil + heart of the sea | PROCESSING | 1 / 168000 | `self_reputation ≥ 80` |
| Morichika | `gensokyolegacy:morichika/swap_coin_to_emerald` → 1 emerald for 1 coin | TRADE | 16 / 24000 | *(none)* |
| Nazrin | `gensokyolegacy:nazrin/process_dowser` → `dowser` for 6 iron ingot | PROCESSING | 1 / 24000 | `self_reputation ≥ 51` |
| Nitori | `gensokyolegacy:nitori/buy_iron` → 1 coin for 4 iron ingot | BUYING | 16 / 24000 | `daily_chance 0.5` salt `nitori/buy_iron` |
| Reimu | `gensokyolegacy:reimu/gap_portal` → `gap_portal` for 2 purple wool + 2 ender eye + 2 ender pearl + 2 crying obsidian | PROCESSING | 1 / 6000 | `has_quest_completed reimu/ender_materials` |
| Sakuya | `gensokyolegacy:sakuya/offer_iron_dagger` → `iron_dagger` for 4 iron ingot | PROCESSING | 16 / 24000 | *(none)* |

> Naming trap: the file names were authored from the **player's** point of view (`buy_*` = the
> player sells, so `OfferKind.BUYING`; `sell_*`/`offer_*` = the player buys, so `OfferKind.TRADE`),
> while the enum names are from the **character's** point of view. See §2.2.

## 1.2 Characters with dialog / quest / gift but **no** trade

Derived by diffing the datapack directories
(`data/gensokyolegacy/gensokyolegacy/{dialog,dialog_starter,quest,trade}`, plus the
`gensokyolegacy_config` data maps). Files: `dialogs/starter counts` are directory file counts.

| Character | Entity id | Dialog starters | Quests | Trade offers | Gift / party | Trade topic label in `default_dialog` |
| --- | --- | ---: | ---: | ---: | --- | --- |
| Cirno | `gensokyolegacy:cirno` | 2 | 0 | **0** | gift + party | **declared** (`gensokyolegacy/cirno/chat/trade`) but unreachable — never a `TradeHandle` |
| Houjuu Nue | `gensokyolegacy:houjuu_nue` | 1 | 0 | **0** | gift + party | none |
| Ibuki Suika | `gensokyolegacy:ibuki_suika` | 1 | 0 | **0** | gift + party | empty string |
| Saigyouji Yuyuko | `gensokyolegacy:saigyouji_yuyuko` | 1 | 0 | **0** | gift + party | empty string |
| Hijiri Byakuren | `gensokyolegacy:hijiri_byakuren` | 0 | 0 | **0** | no gift/party row | none |
| Plain fairy | `gensokyolegacy:plain_fairy` | 0 | 0 | **0** | gift preference only | none |

Notes:

- Cirno's trade label is dead data: `TradeHandle` is only appended when the offer list is non-empty
  (`ServerCharacterDialogManager.java:116-117`), so the topic never appears.
- Byakuren has only `character_config` (`myouren_temple`) and no conversation content at all.
- Every trade character except Sakuya/Nitori has a home structure; those two exist as visitors only,
  yet Sakuya's one offer has **no** `home_bound`/`visiting` gate, so it is offered wherever she is.
- Nitori's trade is likewise reachable as a visitor; several of Marisa's offers use `home_bound()`
  (`marisa/offer_hakkero`, `marisa/process_*`) so they only appear at `marisa_house`.

## 1.3 What makes a character tradable (requirements checklist)

1. The entity must be a `YoukaiEntity` (`content/entity/youkai/YoukaiEntity.java:57`,
   `abstract class YoukaiEntity extends DamageClampEntity`), with `TalkModule` among its modules
   (`content/entity/behavior/module/TalkModule.java:20`).
   `TradeProvider.open(ServerPlayer, YoukaiEntity)` and `TradeMenu` both take `YoukaiEntity`;
   `TalkModule.ITalkMenu#getCharacter()` is the bridge used to keep the conversation alive.
2. The manager must return ≥1 offer for that player/entity
   (`ServerCharacterDialogManager#getTradeOffers`).
3. Player must not be `ReputationState.ENEMY` and must pass `YoukaiEntity#mayInteract`
   (`TalkModule.java:45-46`).
4. The entity type must be registered as a Forge entity type; the offer `character` field uses
   `BuiltInRegistries.ENTITY_TYPE.byNameCodec()` (`TradeOffer.java:30`).

## 1.4 End-to-end: how the NPC opens the trade menu

Call chain (all verified):

1. **Right-click** → `YoukaiEntity#mobInteract` iterates the entity's modules
   (`YoukaiEntity.java:256-264`); `TalkModule#interact(Player, InteractionHand)` returns
   `InteractionResult.SUCCESS` after `beginTalking` (`TalkModule.java:44-54`).
2. `TalkModule#beginTalking(ServerPlayer)` stores `talkTarget` and calls
   `self.setTalkTo(player, -1)` (`TalkModule.java:105-112`).
3. `SmartYoukaiEntity#setTalkTo` (`content/entity/youkai/SmartYoukaiEntity.java:244-256`) sets the
   `MEM_TALK` brain memory, calls `FirstDialogSession.open(player, this)` and plays
   `YoukaiAnim.GREET`.
4. `FirstDialogSession.open` (`content/ui/dialog/FirstDialogSession.java:30-39`):
   - `manager.pickOverrideChat(...)` first (a gift handover may hijack the conversation), else
   - `manager.getInitialConversation(sp, ch)` builds the topic list.
5. `ServerCharacterDialogManager#getInitialConversation`
   (`content/rpg/core/ServerCharacterDialogManager.java:97-119`) builds
   `List<IDialogHandle>`: chats → quest handles → group collapse → **if
   `!getTradeOffers(sp, ch).isEmpty()` it appends `new TradeHandle(ch.getType())`** (lines 116-117).
6. The handles are mirrored to the client as `ClientHandle(Component display, @Nullable ResourceLocation quest)`
   (`FirstDialogToClient` packet, `content/rpg/network/FirstDialogToClient.java:15`); the client only
   renders labels. A click sends `DialogClickToServer(session, character, index)`
   (`content/rpg/network/DialogClickToServer.java:10-18`) → `FirstDialogSession#click`
   (`FirstDialogSession.java:82-88`) → `handles.get(index).open(player, character)`.
7. `TradeHandle#open(ServerPlayer, YoukaiEntity)`
   (`content/rpg/handle/TradeHandle.java:30-43`) — verbatim:

```java
@Override
public void open(ServerPlayer sp, YoukaiEntity character) {
    character.setFlag(YoukaiFlags.TRADING, true);
    YoukaiAnim.SHOP_START.play(character);
    int delay = character instanceof GeoYoukaiAnim anim ? anim.tradeIntroTicks() : 0;
    var talk = character.getModule(TalkModule.class).orElse(null);
    if (delay > 0 && talk != null && talk.delayTrade(sp, delay)) {
        // close the dialog now so the intro reads; the countdown keeps the conversation alive
        talk.closeDialog();
        return;
    }
    // the trade screen is a real container menu, so it keeps the conversation alive on its
    // own; the dialog session standing down is handled by the client's close packet
    TradeProvider.open(sp, character);
}
```

8. If the rig asks for an intro delay (`GeoYoukaiAnim#tradeIntroTicks`, Nitori returns `45` at
   `NitoriEntity.java:101-103`), `TalkModule#delayTrade` queues it
   (`TalkModule.java:87-91`); `TalkModule#tickServer` opens it after the countdown
   (`TalkModule.java:63-66` → `TradeProvider.open(talkTarget, self)`).
9. `TradeProvider.open(ServerPlayer, YoukaiEntity)` (`content/ui/trade/TradeProvider.java:18-20`) →
   `new TradeProvider(sp, ch).open()` → `NetworkHooks.openScreen(sp, this, this::write)` with
   `write(buf) → buf.writeVarInt(ch.getId())` (`TradeProvider.java:27-33`).
10. `TradeProvider#createMenu` returns `new TradeMenu(GLMisc.TRADE.get(), wid, sp, ch)`
    (`TradeProvider.java:36-38`). Menu type is registered as `gensokyolegacy:trade` in
    `init/registrate/GLMisc.java:35`.
11. `TradeMenu`'s constructor calls `refreshOffers()` on the server
    (`TradeMenu.java:88-89`), which pulls the offer list from
    `ServerCharacterDialogManager#getTradeOffers` (`TradeMenu.java:116-119`) and fills 15
    `TradeSlot`s with `TradeOffer.toIcon(...)`. Slot contents sync to the client as normal container
    slots, so no custom packet is needed for the board.
12. Conversation liveness: `TalkModule#hasTalkUi` accepts a container menu that is an
    `ITalkMenu` for this character (`TalkModule.java:77-81`), so the dialog session can stand down
    while the trade screen is up. If the player moves >5 blocks, dies or the menu closes,
    `TalkModule#tickServer` stops the conversation (`TalkModule.java:67-70`).
13. Closing: `TradeMenu#removed(Player)` clears `YoukaiFlags.TRADING` and plays
    `YoukaiAnim.SHOP_END` (`TradeMenu.java:143-148`); `TalkModule` also clears `TRADING` on the first
    server tick with no talk target, so a save/reload cannot keep the shop pose
    (`TalkModule.java:57-61`).

---

# 2. Data model

```
gensokyolegacy:trade   (Forge datapack registry)
   └── <namespace>/<path>.json  ⇒  TradeOffer(record)
                                     ├─ character : EntityType<?>        (required)
                                     ├─ conditions : List<QuestCondition<?>> (required, may be [])
                                     ├─ result : ItemStack                (required)
                                     ├─ recurrence : TradeRecurrence      (required)
                                     └─ ingredients : List<IngredientEntry> (required)

per-player stock (capability):
   TradeAttachment { LinkedHashMap<ResourceLocation, TradeData> data }
        TradeData { int trades; long timestamp; }
```

## 2.1 `TradeOffer`

`src/main/java/dev/xkmc/gensokyolegacy/content/rpg/trade/TradeOffer.java`

```java
21: public record TradeOffer(
22:         EntityType<?> character,
23:         List<QuestCondition<?>> conditions,
24:         ItemStack result,
25:         TradeRecurrence recurrence,
26:         List<IngredientEntry> ingredients
27: ) implements GatedEntry, CharacterEntry, IngredientList {
28:
29:     public static final Codec<TradeOffer> CODEC = RecordCodecBuilder.create(i -> i.group(
30:             BuiltInRegistries.ENTITY_TYPE.byNameCodec().fieldOf("character").forGetter(TradeOffer::character),
31:             CodecRegistry.CONDITION.codec().listOf().fieldOf("conditions").forGetter(TradeOffer::conditions),
32:             ItemStack.CODEC.fieldOf("result").forGetter(TradeOffer::result),
33:             TradeRecurrence.CODEC.fieldOf("recurrence").forGetter(TradeOffer::recurrence),
34:             IngredientEntry.CODEC.listOf().fieldOf("ingredients").forGetter(TradeOffer::ingredients)
35:     ).apply(i, TradeOffer::new));
36:
37:     public static final Codec<Holder<TradeOffer>> HOLDER = RegistryFileCodec.create(CodecRegistry.Keys.TRADE, CODEC);
...
41:     public OfferKind kind() { ... }
51:     public boolean canTrade(Player pl) { ... }
56:     public void doTrade(ServerPlayer sp) { ... }
63:     private int coinCost() { ... }
76:     public static ItemStack toIcon(Holder<TradeOffer> offer) { ... }
```

Verified from the jar with `javap`:

| Member | Descriptor |
| --- | --- |
| `TradeOffer(EntityType, List, ItemStack, TradeRecurrence, List)` | `(Lnet/minecraft/world/entity/EntityType;Ljava/util/List;Lnet/minecraft/world/item/ItemStack;Ldev/xkmc/gensokyolegacy/content/rpg/trade/TradeRecurrence;Ljava/util/List;)V` |
| `public OfferKind kind()` | `()Ldev/xkmc/gensokyolegacy/content/rpg/trade/OfferKind;` |
| `public boolean canTrade(Player)` | `(Lnet/minecraft/world/entity/player/Player;)Z` |
| `public void doTrade(ServerPlayer)` | `(Lnet/minecraft/server/level/ServerPlayer;)V` |
| `private int coinCost()` | `()I` |
| `public static ItemStack toIcon(Holder<TradeOffer>)` | `(Lnet/minecraft/core/Holder;)Lnet/minecraft/world/item/ItemStack;` |

Method semantics (verbatim logic, `TradeOffer.java:41-86`):

```java
41: public OfferKind kind() {
42:     if (result.is(GLTagGen.CURRENCY)) return OfferKind.BUYING;
43:     for (var entry : ingredients) {
44:         for (var stack : entry.ingredient().getItems()) {
45:             if (stack.is(GLTagGen.CURRENCY)) return OfferKind.TRADE;
46:         }
47:     }
48:     return OfferKind.PROCESSING;
49: }
50:
51: public boolean canTrade(Player pl) {
52:     if (coinCost() == 0) return InventoryMapper.testCached(pl, this);
53:     return new InventoryMapper(CoinPurse.asCoins(pl), ingredients).test();
54: }
55:
56: public void doTrade(ServerPlayer sp) {
57:     CoinPurse.split(sp, coinCost());
58:     var ans = new InventoryMapper(sp.getInventory().items, ingredients);
59:     if (ans.test()) ans.consume();
60: }
61:
62: /** Coins this offer charges. Other currency ingredients still pay item for item. */
63: private int coinCost() {
64:     int ans = 0;
65:     for (var entry : ingredients) {
66:         for (var stack : entry.ingredient().getItems()) {
67:             if (stack.is(GLItems.COIN.get())) {
68:                 ans += entry.count();
69:                 break;
70:             }
71:         }
72:     }
73:     return ans;
74: }
```

Key points:

- `coinCost()` counts **only `gensokyolegacy:coin`** ingredient entries. `minecraft:gold_ingot` is in
  `GLTagGen.CURRENCY` (so it decides `kind()`, `TradeScreen.price()` and the money display) but is
  **not** a coin cost — it is paid item-for-item by `InventoryMapper`.
- `canTrade` is side-agnostic and is called on the client too (`TradeScreen.renderLabels:166`,
  `TradeMenu.clickMenuButton:180`).
- `doTrade` pays in this order: split coin stacks (`CoinPurse.split`), then consume **all**
  ingredients (including the coin entries) through `InventoryMapper`. Change from split stacks stays
  in the inventory as loose coins.
- `toIcon` (§4.4) builds the board icon stack.

`toIcon` verbatim (`TradeOffer.java:76-86`):

```java
public static ItemStack toIcon(Holder<TradeOffer> offer) {
    var id = offer.unwrapKey().orElseThrow().location();
    var val = offer.value();
    ItemStack stack = val.result().copy();
    if (val.kind() == OfferKind.BUYING && !val.ingredients().isEmpty()) {
        var entry = val.ingredients().get(0);
        var items = entry.ingredient().getItems();
        if (items.length > 0) stack = items[0].copyWithCount(entry.count());
    }
    return GLItems.DC_OFFER.set(stack, id);
}
```

## 2.2 `OfferKind`

`content/rpg/trade/OfferKind.java:9-13`

```java
public enum OfferKind {
    TRADE,       // player pays currency (an ingredient is currency)
    BUYING,      // the character pays currency (the result is currency)
    PROCESSING   // neither side is currency: ingredients are worked into the result
}
```

| Kind | Derived when | Board icon | Price tag | Action line (`GLLang.Trade.*`) | Filter button |
| --- | --- | --- | --- | --- | --- |
| `TRADE` | `result` is **not** currency and ≥1 ingredient is currency | `result` | `¥<currency ingredient count>` | `BUY` → "Buy {result} from {character}" | `FILTER_TRADE` = "Buy" |
| `BUYING` | `result` is currency (checked first, wins ties) | first ingredient, count = ingredient count | `¥<result count>` | `SELL` → "Sell {ingredient} to {character}" | `FILTER_BUYING` = "Sell" |
| `PROCESSING` | neither | `result` | none (empty stack) | `CRAFT` → "Request {character} to craft {result}" | `FILTER_PROCESSING` = "Processing" |

`GLTagGen.CURRENCY` = `#gensokyolegacy:currency` = `gensokyolegacy:coin` + `minecraft:gold_ingot`
(`init/data/GLTagGen.java:26`, generation at `:199`).

Shipped edge cases of this rule (see Appendix B):

- `gensokyolegacy:alice/offer_mini_shield` (4 iron + 1 gold ingot → mini_shield) and
  `gensokyolegacy:marisa/offer_hakkero` (…+4 gold ingot → mini_hakkero) classify as **TRADE** solely
  because gold ingots are currency, but charge **0 coins**: the price tag prints `¥1` / `¥4` (the
  gold-ingot counts) and the payment consumes the gold ingots item-for-item — it does not spend
  coins. `TradeScreen.price()` reads the raw ingredient count for the `¥N` tag.
- `gensokyolegacy:morichika/swap_emerald_to_coin_stack` (8 emerald → 1 `coin_stack`) is
  **PROCESSING**, because `coin_stack` is *not* in the `CURRENCY` tag (only `coin` is). It is
  therefore filed under "Processing" and gets no price tag, even though it is economically a coin
  purchase.
- `gensokyolegacy:morichika/swap_coin_to_emerald` (1 coin → 1 emerald) is **TRADE** with `¥1`.
- Five `marisa/offer_witch_*` offers all produce the same item id
  (`gensokyolegacy:witch_hexbrew_bottle`) with different potion `tag`; the board distinguishes them by
  NBT, so any addon that re-prices "by item" must key on the offer id, not the result item id.

## 2.3 `TradeRecurrence`

`content/rpg/trade/TradeRecurrence.java`

```java
6: public record TradeRecurrence(int maxStock, int restockTime) {
8:     public static final Codec<TradeRecurrence> CODEC = RecordCodecBuilder.create(i -> i.group(
9:             Codec.INT.fieldOf("maxStock").forGetter(TradeRecurrence::maxStock),
10:            Codec.INT.fieldOf("restockTime").forGetter(TradeRecurrence::restockTime)
11:    ).apply(i, TradeRecurrence::new));
```

- `maxStock` = trades allowed per refresh cycle (also the tooltip denominator `/max`).
- `restockTime` = cooldown **in game ticks** (20 = 1 s, 24000 = one MC day) measured from the **last
  trade** — see §7.1. Both fields are required in JSON.

## 2.4 `TradeData` + `TradeAttachment` + `TradeStatusToClient`

`content/rpg/trade/TradeData.java`

```java
7:  @SerialClass
8:  public class TradeData {
9:
10:     @SerialField public int trades;
13:     @SerialField public long timestamp;
14: }
```

`content/rpg/trade/TradeAttachment.java` (a Forge capability, registered through
`l2library`'s `PlayerCapabilityTemplate`):

```java
20: public class TradeAttachment extends PlayerCapabilityTemplate<TradeAttachment> {
22:     public static final Capability<TradeAttachment> CAPABILITY = CapabilityManager.get(new CapabilityToken<>() {});
25:     public final LinkedHashMap<ResourceLocation, TradeData> data = new LinkedHashMap<>();
27:     public TradeData getData(ResourceLocation id) { return data.computeIfAbsent(id, k -> new TradeData()); }
31:     public void replace(ResourceLocation id, TradeData val) { data.put(id, val); }
35:     public int getRemainingTrades(Player pl, Holder<TradeOffer> offer) {
36:         var id = offer.unwrapKey().orElseThrow().location();
37:         var d = getData(id);
38:         int max = getMaxTrades(offer);
39:         long time = pl.level().getGameTime();
40:         if (d.timestamp <= 0) return max;
41:         if (time < d.timestamp - 20) return max;
42:         if (time - d.timestamp >= offer.value().recurrence().restockTime()) return max;
43:         return Math.min(d.trades, max);
44:     }
46:     public int getMaxTrades(Holder<TradeOffer> offer) { return offer.value().recurrence().maxStock(); }
50:     public void onTrade(Player pl, Holder<TradeOffer> offer) {
51:         var id = offer.unwrapKey().orElseThrow().location();
52:         var d = getData(id);
53:         d.trades = Math.max(0, getRemainingTrades(pl, offer) - 1);
54:         d.timestamp = pl.level().getGameTime();
55:     }
57:     public void onTradeAndSync(ServerPlayer sp, Holder<TradeOffer> offer) {
58:         onTrade(sp, offer);
59:         var id = offer.unwrapKey().orElseThrow().location();
60:         GensokyoLegacy.HANDLER.toClientPlayer(new TradeStatusToClient(id, getData(id)), sp);
61:     }
```

- Capability registration: `init/registrate/GLMeta.java:71-72`
  `public static final AttVal.PlayerVal<TradeAttachment> TRADE = ATT.player("trade_data", TradeAttachment.class, TradeAttachment::new, PlayerCapabilityNetworkHandler::new);`
  (`AttReg.player` → `PlayerCapabilityHolder`; attached to every `Player` by
  `GensokyoLegacy.attach(AttachCapabilitiesEvent)` at `init/GensokyoLegacy.java:115`).
- Stock is **per player**, keyed by offer `ResourceLocation`, stored in the player capability
  (NBT via `l2serial` `@SerialClass`/`@SerialField`). It survives restart, is not per character
  entity, and is not shared between players.
- Sync packet: `content/rpg/network/TradeStatusToClient.java:9-16`
  `record TradeStatusToClient(ResourceLocation id, TradeData data)`;
  `handle(Player)` → `GLMeta.TRADE.type().getOrCreate(player).replace(id, data)`.
  Registered as PLAY_TO_CLIENT in `init/GLPackets.java:68`.
- `TradeData.trades` stores **remaining trades after the last trade**, not "used". See §7.1 for the
  exact arithmetic.

## 2.5 The `trade` datapack registry

`content/rpg/core/CodecRegistry.java`

```java
22: public static class Keys {
27:     public static final ResourceKey<Registry<TradeOffer>> TRADE = ResourceKey.createRegistryKey(GensokyoLegacy.loc("trade"));
33: public static final CodecRegistryInstance<QuestCondition<?>> CONDITION = CodecRegistryInstance.of("condition");
40: public static final DatapackReg<TradeOffer> TRADE = GensokyoLegacy.REG.dataReg("trade", TradeOffer.CODEC);
```

`compat/l2lib/DatapackReg.java`

```java
17: public record DatapackReg<T>(ResourceKey<Registry<T>> key, Codec<T> codec) {
19:     public void onRegister(DataPackRegistryEvent.NewRegistry event) {
20:         event.dataPackRegistry(key, codec, codec);      // same codec for disk and network sync
21:     }
24:     public Holder<T> get(RegistryAccess access, ResourceLocation id) {
25:         var reg = access.registry(key);
26:         if (reg.isEmpty()) return null;
27:         return reg.get().getHolder(ResourceKey.create(key, id)).orElse(null);
28:     }
30:     public Stream<Holder<T>> getAll(RegistryAccess access) { ... }
```

- Registration is wired in `compat/l2lib/Reg.java:57-61`:
  `dataReg(id, codec)` → `new DatapackReg<>(...)` + `bus.addListener(ans::onRegister)`.
  So `gensokyolegacy:trade` is a **Forge datapack registry**, not a `DeferredRegister`.
- Files live at `data/<pack namespace>/gensokyolegacy/trade/<char>/<offer>.json` — the
  `gensokyolegacy/trade` directory comes from the registry key (`gensokyolegacy:trade`), while the
  **pack namespace is free**. GL ships them under `data/gensokyolegacy/…`; any addon pack can add
  `data/<its own ns>/gensokyolegacy/trade/...` and it merges into the same registry. Datapack
  registries are layered: a pack can override an existing key by shipping the same
  `data/<ns>/gensokyolegacy/trade/<char>/<offer>.json` path in a higher-priority pack (the last pack
  wins), which is how a pack can re-price a shipped offer without removing it.
- Because both the disk and the network codec are `TradeOffer.CODEC`, the server syncs the whole
  registry to every client at login/datapack sync. **The client can therefore resolve any shipped
  offer by id** — the premise of `TradeScreen` (§4.2).
- `CodecRegistry.TRADE.get(RegistryAccess, ResourceLocation)` returns `@Nullable Holder<TradeOffer>`;
  `getAll` returns a `Stream<Holder<TradeOffer>>`. Client call sites must null-check (they do).
- Registry entries are **frozen** after datapack load; there is no supported runtime insertion API.
  See §7.6.

## 2.6 `RegistryFileCodec` / `wrapAsHolder` consequences for addons

- `TradeOffer.HOLDER` (`TradeOffer.java:37`) is `RegistryFileCodec.create(Keys.TRADE, CODEC)`.
  In 1.20.1 the 2-arg `create` passes `allowInline = true` (verified with `javap -c`: the 2-arg
  overload `invokestatic create(ResourceKey, Codec, Z)` with `iconst_1`). Consequences:
  - decoding a holder field **with** `RegistryOps` that can see `gensokyolegacy:trade` resolves by id
    (`ResourceLocation`) or, with `allowInline`, an inline object;
  - decoding **without** a readable registry (e.g. `RegistryOps` built from builtin registries only)
    fails with "Can't find registry …" — that is exactly why GL has
    `content/rpg/core/LenientRegistryFileCodec.java:17-45` (its doc comment: *"1.20.1 syncs datapack
    registries in the login packet under builtin-only registry ops"*) and uses it for
    `Dialog.HOLDER` (`content/rpg/dialog/Dialog.java:28`), **not** for `TradeOffer.HOLDER`.
  - **`TradeOffer.HOLDER` is declared but unused anywhere in 1.0.8.3** (grep: only the declaration).
    Do not assume it is exercised; if NitoriJS ever embeds a `Holder<TradeOffer>` in another codec,
    prefer the integer/`ResourceLocation` id form (as every packet in GL does).
- `Holder#unwrapKey()` is `Optional<ResourceKey<T>>`. `Holder.direct(value)` returns a DIRECT holder
  whose `unwrapKey()` is `Optional.empty()`, so GL's `orElseThrow()` sites throw
  `java.util.NoSuchElementException` for direct holders. Every trade-path unwrap site assumes a
  **registry-backed** holder (§5.2). This is why a synthetic-offer design must supply its own
  `Holder` implementation with a non-empty `unwrapKey()` — see §8.4.
- `wrapAsHolder` (`BuiltInRegistries.ITEM/BLOCK/ENTITY_TYPE.wrapAsHolder(x)`) is only used by GL for
  **data-map** lookups (`DialogConfig.of`, `DonationBoxData.of`, `CharacterConfig.of`, `BedData.of`,
  `GiftDialogData.of`) and one item-data write (`FoldedPaperTalisman`). Trade does **not** use
  `wrapAsHolder` at all:
  - `GLMeta.MORICHIKA_OFFER.get(RegistryAccess, Holder<Item>)` → `DataMapReg.get(holder)` →
    `holder.unwrapKey().map(...)` (`compat/l2lib/DataMapReg.java:41-43`); a `Holder.direct(item)`
    silently returns `null` (then callers fall back to `MorichikaOfferData.DEFAULT`).
  - `BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(key)` is safe because that registry is keyed and
    frozen — it produces a `Holder.Reference` with a key.
- Practical consequence for NitoriJS: do not try to *insert* offers into `CodecRegistry.TRADE` at
  runtime (frozen), do not hand `Holder.direct` to GL trade methods that call `unwrapKey()`, and
  reference offers across packets by `ResourceLocation`.

---

# 3. Trade JSON schema

## 3.1 Top-level fields

Every field is **required** (the codec uses `fieldOf`, not `optionalFieldOf`); absent fields fail the
entry and the datapack registry logs/skips it.

| Field | JSON type | Codec | Notes |
| --- | --- | --- | --- |
| `character` | string (entity type id) | `BuiltInRegistries.ENTITY_TYPE.byNameCodec().fieldOf("character")` | must be a registered entity type; the offer only shows for that exact `ch.getType()` |
| `conditions` | array of condition objects | `CodecRegistry.CONDITION.codec().listOf().fieldOf("conditions")` | `[]` allowed; ANDed (`GatedEntry#match`) |
| `result` | object | `ItemStack.CODEC.fieldOf("result")` | `{"id": "...", "Count": N, "tag": {...}}`; in 1.20.1 both `id` and `Count` are **required** (`javap -c` on `ItemStack`: `id` `fieldOf`, `Count` `fieldOf`, only `tag` is `optionalFieldOf`) |
| `recurrence` | object | `TradeRecurrence.CODEC.fieldOf("recurrence")` | `{"maxStock": int, "restockTime": int}` both required |
| `ingredients` | array of ingredient entries | `IngredientEntry.CODEC.listOf().fieldOf("ingredients")` | `[]` allowed by the codec; an empty list makes `canTrade` trivially true |

Datagen note: the shipped JSON is generated with alphabetically ordered keys
(`character`, `conditions`, `ingredients`, `recurrence`, `result`) by
`init/data/rpg/QuestDialogData.java:87-95`; decoding is order-independent.

## 3.2 One complete example (TRADE)

`data/gensokyolegacy/gensokyolegacy/trade/alice/offer_doll.json` (verbatim):

```json
{
  "character": "gensokyolegacy:alice_margatroid",
  "conditions": [
    {
      "type": "gensokyolegacy:has_quest_completed",
      "quest": "gensokyolegacy:alice/seven_colors"
    }
  ],
  "ingredients": [
    {
      "count": 32,
      "item": "gensokyolegacy:coin"
    }
  ],
  "recurrence": {
    "maxStock": 1,
    "restockTime": 24000
  },
  "result": {
    "Count": 1,
    "id": "gensokyolegacy:doll"
  }
}
```

## 3.3 The three `OfferKind` cases in data

**BUYING** — the character pays currency; `nitori/buy_iron.json` (a daily-rolled purchase, 16 iron
ingots per coin, 16 sales a day):

```json
{
  "character": "gensokyolegacy:kawashiro_nitori",
  "conditions": [
    { "type": "gensokyolegacy:daily_chance", "chance": 0.5, "salt": "nitori/buy_iron" }
  ],
  "ingredients": [ { "count": 4, "item": "minecraft:iron_ingot" } ],
  "recurrence": { "maxStock": 16, "restockTime": 24000 },
  "result": { "Count": 1, "id": "gensokyolegacy:coin" }
}
```

**PROCESSING** — both gates and non-currency ingredients; `marisa/process_elixir.json`:

```json
{
  "character": "gensokyolegacy:kirisame_marisa",
  "conditions": [
    { "type": "gensokyolegacy:home_bound" },
    { "type": "gensokyolegacy:self_reputation", "reputation": 80 }
  ],
  "ingredients": [ { "count": 4, "item": "gensokyolegacy:mundane_hexbrew_bottle" } ],
  "recurrence": { "maxStock": 16, "restockTime": 24000 },
  "result": { "Count": 1, "id": "gensokyolegacy:hexbrew_elixir_bottle" }
}
```

Multi-ingredient PROCESSING with NBT result — `nazrin/process_dowser.json`:

```json
{
  "character": "gensokyolegacy:nazrin",
  "conditions": [ { "type": "gensokyolegacy:self_reputation", "reputation": 51 } ],
  "ingredients": [ { "count": 6, "item": "minecraft:iron_ingot" } ],
  "recurrence": { "maxStock": 1, "restockTime": 24000 },
  "result": {
    "Count": 1,
    "id": "gensokyolegacy:dowser",
    "tag": { "Damage": 0 }
  }
}
```

**BUYING with a tag ingredient** — `reimu/sell_wool.json` (the only tag-ingredient offers shipped are
`reimu/sell_wool` and `morichika/sell_wool`; both use `#minecraft:wool` despite their `sell_` name,
because the file names are from the player's perspective):

```json
{
  "character": "gensokyolegacy:hakurei_reimu",
  "conditions": [
    { "type": "gensokyolegacy:has_quest_completed", "quest": "gensokyolegacy:reimu/local_food" },
    { "type": "gensokyolegacy:daily_chance", "chance": 0.7, "salt": "reimu/sell_wool" }
  ],
  "ingredients": [ { "count": 6, "tag": "minecraft:wool" } ],
  "recurrence": { "maxStock": 4, "restockTime": 96000 },
  "result": { "Count": 1, "id": "gensokyolegacy:coin" }
}
```

> The result is coin, therefore this is `BUYING` (the character buys wool from the player), not
> `TRADE`. The file-name prefix and the kind are independent — always derive the kind with
> `TradeOffer#kind()` (Appendix B is generated with exactly that rule).

## 3.4 `IngredientEntry` (ingredient + count + optional text)

`content/rpg/core/IngredientEntry.java`

```java
17: public record IngredientEntry(Ingredient ingredient, int count, Optional<String> text) {
23:     public static final Codec<IngredientEntry> CODEC = Codec.PASSTHROUGH.xmap(
24:             dyn -> {
25:                 JsonObject obj = dyn.convert(JsonOps.INSTANCE).getValue().getAsJsonObject();
26:                 JsonElement ing = obj.has("items") ? obj.get("items") : obj;
27:                 int count = GsonHelper.getAsInt(obj, "count", 1);
28:                 Optional<String> text = obj.has("text") ? Optional.of(GsonHelper.getAsString(obj, "text")) : Optional.empty();
29:                 return new IngredientEntry(Ingredient.fromJson(ing), count, text);
30:             },
31:             entry -> { ... entry.ingredient().toJson() ... obj.addProperty("count", ...) ... text ... });
49:     public Component getDesc(@Nullable Player player) { ... }
```

Accepted entry shapes (1.20.1 `Ingredient.fromJson` form merged with GL's `count`/`text`):

| JSON | Meaning |
| --- | --- |
| `{"item": "minecraft:iron_ingot", "count": 4}` | single item, count defaults to 1 |
| `{"tag": "minecraft:wool", "count": 6}` | item tag; `Ingredient.of(TagKey)` |
| `{"items": [{"item": "a"}, {"item": "b"}], "count": 2}` | 1.20.1 `Ingredient.fromJson(JsonArray)` form; GL unwraps the `items` array and passes the array to `Ingredient.fromJson`; count/text must sit **next to** `items` in the same object |
| `{"item": "...", "count": 2, "text": "任意绿宝石"}` | `text` overrides the display name in tooltips/JEI (`IngredientEntry.getDesc` at `:49-66`, `GLJeiUtil.addEntry` at `compat/jei/GLJeiUtil.java:82-83`) |

- **`count` and `text` are GL extensions**: they are siblings of the vanilla ingredient keys. When
  an object has `items`, only that array is handed to `Ingredient.fromJson`; otherwise the whole
  object (extra keys ignored by vanilla) is.
- Warning: `IngredientEntry#getDesc` does `ingredient.getItems()[0]` when no `text` is present, so an
  **empty tag** (a tag with no resolved items at runtime) would throw
  `ArrayIndexOutOfBoundsException` in the trade tooltip. Don't gate offers on tags that can be empty.
- `text` is **never used in the 83 shipped offers** (grep for `"text"` in the trade tree: none).
  It is an authoring affordance supported by the codec.
- Arbitrary (non-GL) items already work in data because `Ingredient.fromJson` resolves against
  `BuiltInRegistries.ITEM`/tags and `result` is `ItemStack.CODEC` (same registry): shipped offers
  already reference `minecraft:*`, `patchouli:guide_book`, and NBT-bearing results. So a datapack
  can add offers trading any registered item — no code change, no registry addition.
- `count` is not range-validated (0/negative would produce an offer that costs nothing and, with a
  damaged matcher state, `InventoryMapper` may still behave oddly — keep it ≥1).

## 3.5 Conditions

`QuestCondition<T extends Record & QuestCondition<T>>` (`content/rpg/quest/QuestCondition.java:7-10`):

```java
public interface QuestCondition<T extends Record & QuestCondition<T>> extends CodecElement<T> {
    boolean test(ServerPlayer pl, YoukaiEntity ch);
}
```

Dispatch codec: `CodecRegistry.CONDITION = CodecRegistryInstance.of("condition")`
(`content/rpg/core/CodecRegistry.java:33`), a **local** name→codec map
(`content/rpg/core/CodecRegistryInstance.java:18-67`), not a Forge registry. JSON form is a
`partialDispatch` on the `type` key:

```json
{ "type": "gensokyolegacy:has_quest_completed", "quest": "gensokyolegacy:alice/seven_colors" }
```

Full list of registered condition types (all 13, `CodecRegistry.java:54-66`):

| `type` | Record class | JSON fields (all `fieldOf` unless noted) | Semantics |
| --- | --- | --- | --- |
| `gensokyolegacy:has_advancement` | `HasAdvancementCondition` | `advancement` (ResourceLocation), `invert` (optional bool, default false) | player has / lacks advancement |
| `gensokyolegacy:has_quest_completed` | `HasQuestCompletedCondition` | `quest` (ResourceLocation) | `QuestAttachment.getData(quest).completed > 0` |
| `gensokyolegacy:has_item` | `HasItemCondition` | `ingredients` (list of `IngredientEntry`) | player carries all entries (uses `IngredientList`) |
| `gensokyolegacy:timer` | `TimerCondition` | `key` (string), `invert` (opt) | `SetTimerAction` timer expired/active |
| `gensokyolegacy:self_reputation` | `SelfReputationCondition` | `reputation` (int), `invert` (opt) | `CharacterAttachment` rep of this character ≥ N; `invert` flips |
| `gensokyolegacy:other_reputation` | `OtherReputationCondition` | `character` (entity type), `reputation` (int) | rep with a *different* character |
| `gensokyolegacy:any` | `AnyCondition` | `conditions` (list of conditions) | OR of nested conditions (only OR combinator) |
| `gensokyolegacy:home_bound` | `HomeBoundCondition` | `invert` (opt) | character at home / (inverted) visiting |
| `gensokyolegacy:party` | `PartyCondition` | `invert` (opt) | character is a party guest |
| `gensokyolegacy:gift_return` | `GiftReturnCondition` | *(none)* | a gift is owed |
| `gensokyolegacy:visit_structure` | `VisitStructureCondition` | `structure` (ResourceLocation) | character is visiting that structure's home |
| `gensokyolegacy:missing_tower_near` | `MissingTowerNearCondition` | `quest`, `radius` (int), `invert` (opt) | player's missing-tower record is/ isn't within radius |
| `gensokyolegacy:daily_chance` | `DailyChanceCondition` | `salt` (string), `chance` (double 0..1) | stable per-game-day roll (§7.2) |

Shipped usage counts across the 83 offers: `has_quest_completed` ×35, `daily_chance` ×30,
`self_reputation` ×11, `has_advancement` ×4, `home_bound` ×3; 13 offers have no conditions, 57 have
exactly one, 13 have two.

`GatedEntry` (`content/rpg/core/GatedEntry.java:9-20`) defines the AND:

```java
public interface GatedEntry {
    List<QuestCondition<?>> conditions();
    default boolean match(ServerPlayer sp, YoukaiEntity e) {
        for (var c : conditions()) if (!c.test(sp, e)) return false;
        return true;
    }
}
```

`TradeOffer` also implements `CharacterEntry` (`character()`, `content/rpg/core/CharacterEntry.java:5-8`)
and `IngredientList` (`List<IngredientEntry> ingredients()`, `content/rpg/core/IngredientList.java:5-8`).
These three interfaces are what `ServerCharacterDialogManager.getAllMatching` uses
(`<T extends CharacterEntry>` + `e.value().character() == ch`).

Conditions are evaluated **fresh on every `getTradeOffers` call**, i.e. when the conversation topic
list is built and again on every `TradeMenu#refreshOffers` (open, page, filter). They are *not*
re-evaluated when a click is executed: `clickMenuButton` trusts the offer it re-resolves by id. See
§7.3.

Addon consequence: a **new condition type cannot be added by a datapack**. `CodecRegistry.CONDITION.reg(name, codec)`
is `public` (`CodecRegistryInstance.java:48-53`), so a *Java* addon can register one during mod
construction/common setup, but KubeJS scripts cannot (no Java codec). KubeJS-level dynamic gating must
therefore live in the offer-supply hook (`getTradeOffers`) rather than in `conditions`.

## 3.6 Datagen (where the shipped JSON comes from)

`init/data/rpg/QuestDialogData.java` is the generator base (`trade(...)` at `:353-362`,
`item(ItemLike,int)` at `:457`, `itemTag(TagKey<Item>,int)` at `:461`, `dailyChance(id,chance)` at
`:315-317`). `build(...)` at `:87-95` registers the trade files under
`CodecRegistry.TRADE.key()`. Per-character generators:
`AliceQDGen` (5 trades), `MarisaQDGen` (24), `MinamitsuQDGen` (1), `MorichikaQDGen` (18),
`NazrinQDGen` (1), `NitoriQDGen` (15), `ReimuQDGen` (18), `SakuyaQDGen` (1);
`CirnoQDGen` / `SuikaQDGen` / `YuyukoQDGen` / `GiftQDGen` contain zero trades.
`SakuyaQDGen.java:42-50` is the smallest complete example:

```java
private void trades() {
    prefix("sakuya");
    trade("offer_iron_dagger", new TradeOffer(GLEntities.IZAYOI_SAKUYA.get(),
            List.of(),
            new ItemStack(GLItems.IRON_DAGGER.get()),
            new TradeRecurrence(16, 24000), List.of(item(Items.IRON_INGOT, 4))));
}
```

This is the authoritative shape the KubeJS `event.addOffer` must be able to express (§8).

---

# 4. UI and flow internals

## 4.1 `TradeMenu` (server-authoritative board)

`content/ui/trade/TradeMenu.java` — `public class TradeMenu extends AbstractContainerMenu implements TalkModule.ITalkMenu` (`:34`).

| Member | Line | Notes |
| --- | --- | --- |
| `FILTER_ALL = 0`, `PAGE_PREV = -1`, `PAGE_NEXT = -2`, `FILTER_BASE = -3` | `:36-39` | button id encoding |
| `public static int filterButtonId(OfferKind kind)` | `:41-43` | returns `FILTER_BASE - kind.ordinal()` (−3, −4, −5) |
| `private final SimpleContainer cont = new SimpleContainer(15)` | `:45` | the 15 icon stacks |
| `public final Player player; public final @Nullable YoukaiEntity character` | `:47-48` | |
| `public static TradeMenu fromNetwork(MenuType<?>, int wid, Inventory, @Nullable FriendlyByteBuf)` | `:50-60` | reads `writeVarInt` entity id, resolves `YoukaiEntity` |
| `public static TradeMenu create(MenuType<?>, int wid, ServerPlayer, YoukaiEntity)` | `:62-64` | |
| `private final TradeSlot[] slots = new TradeSlot[15]` | `:66` | |
| `DataSlot page, maxPage, filter, available` | `:68-73` | `filter`: 0 = all, else `kind.ordinal()+1`; `available`: one bit per kind ordinal |
| ctor `TradeMenu(@Nullable MenuType<?>, int wid, Player, @Nullable YoukaiEntity)` | `:75-90` | adds 4 data slots, binds player inv at `(47,157)` (`bindPlayerInventory`, `:121-130`), slot `i` at `56 + i%5*32`, `39 + i/5*39`; calls `refreshOffers()` on server |
| `private void refreshOffers()` | `:92-114` | recompute `available`, drop a filter that no longer matches, clamp page, refill 15 icons via `TradeOffer.toIcon` |
| `private List<Holder<TradeOffer>> getOffers()` | `:116-119` | returns `List.of()` unless the menu has a character and the player is a `ServerPlayer`; otherwise `ServerCharacterDialogManager.get(sp.serverLevel(), character.getType()).getTradeOffers(sp, character)` |
| `quickMoveStack` | `:133-135` | returns `ItemStack.EMPTY` (shift-click disabled) |
| `stillValid` | `:138-140` | only `character != null && character.isAlive()` — **no distance check** |
| `removed(Player)` | `:143-148` | server side: `character.setFlag(YoukaiFlags.TRADING,false); YoukaiAnim.SHOP_END.play(character);` |
| `clickMenuButton(Player, int id)` | `:151-191` | see below |
| `bit`, `getPage`, `getMaxPage`, `getFilter`, `isAvailable`, `getTradeSlots`, `getCharacter` | `:193-222` | public read API used by `TradeScreen` |

`clickMenuButton` decision tree (verbatim structure, `TradeMenu.java:151-191`):

```java
public boolean clickMenuButton(Player pl, int id) {
    if (id == PAGE_PREV || id == PAGE_NEXT) {                 // -1 / -2
        int target = page.get() + (id == PAGE_PREV ? -1 : 1);
        if (target < 0 || target >= maxPage.get()) return false;
        if (pl instanceof ServerPlayer) { page.set(target); refreshOffers(); }
        return true;
    }
    int index = FILTER_BASE - id;                             // -3 - kind.ordinal()
    if (index >= 0 && index < OfferKind.values().length) {
        OfferKind kind = OfferKind.values()[index];
        if (!isAvailable(kind)) return false;
        if (pl instanceof ServerPlayer) {
            filter.set(getFilter() == kind ? FILTER_ALL : kind.ordinal() + 1);
            page.set(0);
            refreshOffers();
        }
        return true;
    }
    if (id < 0 || id >= 15) return false;                     // slot click: id == TradeSlot#getContainerSlot()
    ItemStack stack = slots[id].getItem();
    if (stack.isEmpty()) return false;
    var offerId = GLItems.DC_OFFER.get(stack);
    if (offerId == null) return false;
    var offer = CodecRegistry.TRADE.get(pl.level().registryAccess(), offerId);   // :177
    if (offer == null) return false;
    if (GLMeta.TRADE.type().getOrCreate(pl).getRemainingTrades(pl, offer) <= 0) return false;  // stock gate
    if (!offer.value().canTrade(pl)) return false;
    if (pl.level().isClientSide()) {
        GLMeta.TRADE.type().getOrCreate(pl).onTrade(pl, offer);  // optimistic local decrement, no sync
        return true;
    }
    if (pl instanceof ServerPlayer sp && character != null) {
        offer.value().doTrade(sp);
        sp.getInventory().placeItemBackInInventory(offer.value().result().copy());
        GLMeta.TRADE.type().getOrCreate(sp).onTradeAndSync(sp, offer);
    }
    return true;
}
```

Important: this method runs on **both sides**. The client branch (`isClientSide`) does a local
`onTrade` (stock decrement) and returns; the server branch does the real trade and syncs. There is no
server-side re-validation of the offer's conditions at click time, and `doTrade` does not verify the
inventory match either (`InventoryMapper.test()` result is discarded) — the pre-check at `:180` is the
only gate.

Slot numbering: `bindPlayerInventory` is called **before** the 15 trade slots are added
(`:84-87`), so `menu.slots` = 36 player-inventory slots, 9 hotbar slots, then trade slots 45-59.
`TradeScreen#slotClicked` passes `TradeSlot#getContainerSlot()` (0-14) into `clickMenuButton`.
`getTradeSlots()` is the direct handle used by `TradeScreen#renderLabels`.

## 4.2 `TradeScreen` (client rendering)

`content/ui/trade/TradeScreen.java` — `public class TradeScreen extends AbstractContainerScreen<TradeMenu>` (`:37`),
`imageWidth = 252`, `imageHeight = 240` (`:90-95`).

| Member | Line | Notes |
| --- | --- | --- |
| `TEXTURE = gensokyolegacy:textures/gui/container/trade.png` | `:39` | 252×240 blitted 256×240 |
| price tag sprites `trade/price_trade`, `trade/price_buying`, `trade/price_processing` | `:41-43` | 27×12 drawn at `slot.x-6, slot.y+17` |
| filter sprites `trade/tab_<kind>_normal`, `..._hover`, `..._disabled` | `:45-59` | three-state buttons |
| page sprites `trade/prev_*`, `trade/next_*` | `:66-71` | |
| layout constants: `BUTTON_X=217`, `FILTER_Y=61`, `BUTTON_STEP=14`, `NEXT_Y=103`, `PREV_Y=117`, `MONEY_X=24`, `MONEY_Y=76`, `MONEY_W=13`, `MONEY_H=7` | `:73-83` | |
| `init()` | `:98-112` | builds filter buttons (`click(TradeMenu.filterButtonId(kind))`) and page buttons (`PAGE_NEXT`/`PAGE_PREV`) |
| `playChestSound()` / `onClose()` | `:114-126` | chest open/close sounds |
| `renderBg` | `:135-142` | toggles button `active` from `menu.isAvailable(...)`, page bounds |
| `renderLabels` | `:145-174` | money, page text, price tags, BUYING count colour |
| `drawMoney` | `:176-189` | scales `CoinPurse.money(menu.player)` into the 13×7 plate |
| `tag(OfferKind)` | `:191-197` | price tag sprite per kind |
| `price(TradeOffer)` | `:199-217` | TRADE: first `CURRENCY` ingredient ×entry count; BUYING: `result`; PROCESSING: `ItemStack.EMPTY` |
| `slotClicked` | `:220-226` | `if (slot instanceof TradeSlot ts) { click(ts.getContainerSlot()); return; }` |
| `click(int btn)` | `:228-235` | calls `menu.clickMenuButton(player, btn)` and sends `handleInventoryButtonClick(menu.containerId, btn)` |
| `public static Component actionText(TradeOffer)` | `:237-244` | main line of the tooltip; uses `GLLang.Trade.BUY/SELL/CRAFT` |
| `showIngredients(TradeOffer)` | `:248-250` | list ingredients only for PROCESSING or >1 ingredient |
| `renderTooltip` | `:264-286` | see below |

`renderLabels` (the price-tag loop) and `renderTooltip` are the only two client-side places that
resolve offers from the icon NBT:

```java
// TradeScreen.java:153-173 (inside renderLabels)
for (var ts : menu.getTradeSlots()) {
    if (!ts.hasItem()) continue;
    var offerId = GLItems.DC_OFFER.get(ts.getItem());
    if (offerId == null) continue;
    var offer = CodecRegistry.TRADE.get(menu.player.level().registryAccess(), offerId);   // :157
    if (offer == null) continue;
    var kind = offer.value().kind();
    int x = ts.x - 6;
    int y = ts.y + 17;
    GuiSprites.blit(g, tag(kind), x, y, 27, 12);
    if (kind == OfferKind.BUYING && ts.getItem().getCount() != 1) { ...count coloured drawString... }
    var price = price(offer.value());
    if (price.isEmpty()) continue;
    var text = Component.literal("¥" + price.getCount());
    int color = kind == OfferKind.TRADE && price.getCount() > money ? 0xFF5555 : 0xFFFFFF;
    g.drawString(font, text, x + (27 - font.width(text)) / 2, y + 2, color, true);
}
```

```java
// TradeScreen.java:264-286 (renderTooltip)
if (menu.getCarried().isEmpty() && hoveredSlot instanceof TradeSlot ts && ts.hasItem()) {
    var stack = ts.getItem();
    var offerId = GLItems.DC_OFFER.get(stack);
    if (offerId != null) {
        var offer = CodecRegistry.TRADE.get(menu.player.level().registryAccess(), offerId);   // :269
        if (offer != null) {
            var data = GLMeta.TRADE.type().getOrCreate(menu.player);
            var list = new ArrayList<Component>();
            list.add(actionText(offer.value()));
            list.add(GLLang.Trade.STOCK.get(data.getRemainingTrades(menu.player, offer), data.getMaxTrades(offer))); // :274
            if (showIngredients(offer.value())) { list.add(GLLang.Trade.INGREDIENTS.get()); for (var entry : offer.value().ingredients()) list.add(entry.getDesc(menu.player)); }
            g.renderTooltip(font, list, Optional.empty(), x, y);
            return;
        }
    }
}
super.renderTooltip(g, x, y);
```

So **three** `CodecRegistry.TRADE.get(...)` call sites matter at runtime:
`TradeMenu.java:177` (runs on both sides), `TradeScreen.java:157` and `TradeScreen.java:269` (client).
`docs/DESIGN.md` §4.2 says "renderLabels 2 处、renderTooltip 1 处"; the accurate breakdown is
"`TradeMenu.clickMenuButton` 1 + `TradeScreen.renderLabels` 1 + `TradeScreen.renderTooltip` 1".

`actionText` + the money/price helpers were also quoted in §2.2's table; exact strings come from
`init/data/GLLang.java:324-334`:

```java
public enum Trade implements LangEntry {
    STOCK("Stock: %s/%s", 2), INGREDIENTS("Ingredients:", 0),
    BUY("Buy %s from %s", 2), SELL("Sell %s to %s", 2), CRAFT("Request %s to craft %s", 2),
    FILTER_TRADE("Buy"), FILTER_BUYING("Sell"), FILTER_PROCESSING("Processing"), OPTION("Trade");
```

Keys are `gensokyolegacy.trade.<lowercase>` (`GLLang.java:349`).

## 4.3 `TradeSlot`

`content/ui/trade/TradeSlot.java:7-27` — a read-only `Slot`:

```java
public class TradeSlot extends Slot {
    @Override public boolean isHighlightable() { return !getItem().isEmpty(); }
    @Override public boolean allowModification(Player player) { return false; }
    @Override public boolean mayPickup(Player player) { return false; }
}
```

The slot's `Container` is `TradeMenu.cont` (a `SimpleContainer(15)`), so its contents are synced as
normal container slots (vanilla `ContainerSynchronizer`), which is why no custom packet describes the
board.

## 4.4 Icons, `GLItems.DC_OFFER`, `TradeOffer.toIcon`

`init/registrate/GLItems.java:191`:

```java
public static final DCVal<ResourceLocation> DC_OFFER = DC.loc("offer");
```

`DCVal` (`compat/l2lib/DCVal.java:11-67`) is GL's 1.20.1 stand-in for a data component: it stores a
value under an **NBT key on the ItemStack's tag**. `DCReg.loc(...)` writes
`StringTag.valueOf(val.toString())` (`compat/l2lib/DCReg.java:146-160`). So:

- the board icon is a **real ItemStack** = `offer.result()` copied (or the first ingredient for
  `BUYING`, count = ingredient count), with tag `{ offer: "gensokyolegacy:nitori/buy_iron" }`;
- `DC_OFFER.get(stack)` returns `ResourceLocation.tryParse(tag.getAsString())`; `DC_OFFER.has/set/remove`
  are available to addons;
- consequence: an offer whose result carries its own NBT (potion, damage, `patchouli:guide_book`) keeps
  that NBT on the icon in addition to `offer`;
- `toIcon` requires the holder to have a registry key — a synthetic holder must implement `unwrapKey()`
  (§8.4).

## 4.5 Money: `CoinPurse`, `coin`, `coin_stack`, `CURRENCY`

`content/item/currency/CoinPurse.java` (public static utility, used by both the trade menu and the shelf):

| Method | Line | Behaviour |
| --- | --- | --- |
| `public static int coins(Player)` | `:21-28` | loose `coin` count + `coin_stack` count × `COIN_STACK_VALUE` |
| `public static int money(Player)` | `:31-38` | *display* value: every `CURRENCY` stack counts 1 per item, except `coin_stack` counts ×8 — this includes `minecraft:gold_ingot` (1 per ingot) |
| `public static List<ItemStack> asCoins(Player)` | `:41-49` | read-only view: every main-inventory `coin_stack` replaced by a virtual `coin` stack of value ×8 |
| `public static void split(Player, int cost)` | `:52-71` | if loose coins < cost, splits whole `coin_stack`s (only as many as needed) and returns the value as loose coins |
| `public static boolean pay(Player, int cost)` | `:74-87` | `split` + remove `cost` loose coins; used by the shelf, **not** by `TradeOffer.doTrade` |

`init/registrate/GLItems.java:103-105`:

```java
public static final ItemEntry<CoinItem> COIN;            // extends DanmakuItem: throwable coin
public static final ItemEntry<CoinStackItem> COIN_STACK; // plain Item, lore = currency
public static final int COIN_STACK_VALUE = 8;
```

`GLTagGen.CURRENCY` = `#gensokyolegacy:currency` = `{gensokyolegacy:coin, minecraft:gold_ingot}`
(`init/data/GLTagGen.java:26`, `:199`; generated file
`data/gensokyolegacy/tags/items/currency.json`). Note `coin_stack` is **not** in the tag.
If an addon adds another item to `#gensokyolegacy:currency` via a datapack tag file, it affects
`kind()`, `TradeScreen.price()`, `CoinPurse.money()` and `CoinPurse.asCoins` (not `asCoins` — that one
only special-cases `coin_stack`; actually `asCoins` passes through other currency stacks unchanged),
but **not** `coinCost()`/payment, which only understands `GLItems.COIN`.

Payment flow (`TradeOffer.doTrade`, `:56-60`): `CoinPurse.split(sp, coinCost())` → then
`new InventoryMapper(sp.getInventory().items, ingredients).test()/consume()`. `split` over-provisions
to whole coin-stack granularity; leftover change remains as loose coins in the inventory.

---

# 5. Hook point inventory

All trade-relevant signatures, one table. "Side" = S(server)/C(client)/B(both). Signatures are
quoted exactly; line numbers are in `_src183/src/main/java/dev/xkmc/gensokyolegacy/…`.

## 5.1 Offer discovery and gating

| # | Class.method (signature) | File:line | Side | Notes for hooks |
| --- | --- | --- | --- | --- |
| 1 | `ServerCharacterDialogManager.getInitialConversation(ServerPlayer, YoukaiEntity): List<IDialogHandle>` | `content/rpg/core/ServerCharacterDialogManager.java:97` | S | builds the topic list; appends `TradeHandle` iff `!getTradeOffers(sp,ch).isEmpty()` (`:116-117`) |
| 2 | `ServerCharacterDialogManager.getTradeOffers(ServerPlayer, YoukaiEntity): List<Holder<TradeOffer>>` | `:52` | S | **primary offer-supply hook**; iterates cached `offers` and calls `e.value().match(sp, ch)` (`:55`) |
| 3 | `ServerCharacterDialogManager` ctor `(RegistryAccess, EntityType<?>)` | `:44` | S | collects `dialogs/quests/offers` via `getAllMatching` (`:47-49`), sorted by registry key (`:32-35`) |
| 4 | `ServerCharacterDialogManager.getAllMatching(RegistryAccess, DatapackReg<T>, EntityType<?>): List<Holder<T>>` | `:32` | S | `reg.getAll(pvd).filter(character == ch).sorted(unwrapKey)` |
| 5 | `ServerCharacterDialogManager.get(ServerLevel, EntityType<?>): ServerCharacterDialogManager` | `:28` | S | `MAP.computeIfAbsent(type, …)` |
| 6 | `ServerCharacterDialogManager.clearCache()` / `public static final Map<EntityType<?>, ServerCharacterDialogManager> MAP` | `:24`, `:22` | S | cache lifetime §7.10 |
| 7 | `TradeOffer.match(ServerPlayer, YoukaiEntity)` (default from `GatedEntry`) | `content/rpg/core/GatedEntry.java:13` | S | conditions AND |
| 8 | `TradeOffer.canTrade(Player): boolean` | `content/rpg/trade/TradeOffer.java:51` | B | client uses it for colour/click pre-check |
| 9 | `TalkModule.interact(Player, InteractionHand): InteractionResult` | `content/entity/behavior/module/TalkModule.java:44` | S | right-click entry; gate here to deny conversation/trade |
| 10 | `YoukaiEntity.mayInteract(Player)` / `mayInteract(Player, Activity)` | `content/entity/youkai/YoukaiEntity.java:407`, `:420` | B | hostility + already-talking gate |
| 11 | `TalkModule.beginTalking(ServerPlayer)` | `TalkModule.java:105` | S | conversation entry |
| 12 | `TalkModule.delayTrade(ServerPlayer, int): boolean` / `closeDialog()` / `tickServer()` (trade open at `:63-66`) | `TalkModule.java:87`, `:97`, `:57` | S | intro delay |
| 13 | `TalkModule.ITalkMenu.getCharacter()` | `TalkModule.java:162-166` | B | interface `TradeMenu` implements; keeps conversation alive |
| 14 | `TradeHandle.open(ServerPlayer, YoukaiEntity)` | `content/rpg/handle/TradeHandle.java:30` | S | sets `TRADING`, plays `SHOP_START`, opens provider |
| 15 | `TradeProvider.open(ServerPlayer, YoukaiEntity)` / `open()` / `write(FriendlyByteBuf)` / `createMenu(int, Inventory, Player)` | `content/ui/trade/TradeProvider.java:18`, `:27`, `:31`, `:36` | S | `NetworkHooks.openScreen(sp, this, this::write)`; menu constructed here |
| 16 | `GeoYoukaiAnim.tradeIntroTicks(): int` | `content/entity/youkai/impl/GeoYoukaiAnim.java:97` | C (read on S) | Nitori returns 45 (`NitoriEntity.java:101-103`) |

## 5.2 `TradeOffer` / `TradeAttachment` uses of `Holder#unwrapKey().orElseThrow()`

| Site | File:line | Context |
| --- | --- | --- |
| `TradeOffer.toIcon` | `content/rpg/trade/TradeOffer.java:77` | server, building every board icon |
| `TradeAttachment.getRemainingTrades` | `content/rpg/trade/TradeAttachment.java:36` | both sides (`TradeMenu.clickMenuButton:179`, `TradeScreen.renderTooltip:274`) |
| `TradeAttachment.onTrade` | `TradeAttachment.java:51` | client optimistic decrement (`TradeMenu:182`), server settlement (`onTradeAndSync`) |
| `TradeAttachment.onTradeAndSync` | `TradeAttachment.java:59` | server, sends `TradeStatusToClient` |
| `ServerCharacterDialogManager.getAllMatching` | `content/rpg/core/ServerCharacterDialogManager.java:34` | generic over `CharacterEntry`; includes `TradeOffer` (sorting only; registry holders always have keys) |
| `GLCommands.tradeId` | `content/command/GLCommands.java:394-396` | admin command path |
| `QuestDialogData.DialogId` | `init/data/rpg/QuestDialogData.java:190` | datagen only |
| `Quest` equivalents | `content/rpg/quest/QuestAttachment.java:42`, `:52`; `content/command/GLCommands.java:391`; `content/ui/quest/QuestOverlay.java:49`, `:58`; `content/rpg/core/ServerCharacterDialogManager.java:107` | shown for comparison; same contract |

`Optional.orElseThrow()` (no argument) throws `java.util.NoSuchElementException`, **not** NPE — relevant
when debugging synthetic holders.

## 5.3 `CodecRegistry.TRADE` lookups

| Site | File:line | Side | Purpose |
| --- | --- | --- | --- |
| `CodecRegistry.TRADE.get(pl.level().registryAccess(), offerId)` | `content/ui/trade/TradeMenu.java:177` | B | resolve clicked icon → offer |
| `CodecRegistry.TRADE.get(menu.player.level().registryAccess(), offerId)` | `content/ui/trade/TradeScreen.java:157` | C | price tags |
| same | `content/ui/trade/TradeScreen.java:269` | C | tooltip |
| `CodecRegistry.TRADE.getAll(access)` | `compat/jei/GLJEIPlugin.java:81` | C | JEI recipe list |
| `CodecRegistry.TRADE` (as registry) | `content/rpg/core/ServerCharacterDialogManager.java:49` | S | offer cache fill |
| `CodecRegistry.TRADE.key()` | `init/data/rpg/QuestDialogData.java:93`, `:354` | datagen | key for files |
| `sp.level().registryAccess().registryOrThrow(CodecRegistry.Keys.TRADE)` | `content/command/GLCommands.java:969`, `:1076` | S | admin reset/stats |

## 5.4 Packets / network

| Item | File:line | Notes |
| --- | --- | --- |
| `PacketHandlerWithConfig create(int version)` | `init/GLPackets.java:45` | one handler for the whole mod; `GensokyoLegacy.HANDLER = GLPackets.create(5)` at `init/GensokyoLegacy.java:73` |
| `TradeStatusToClient` registration | `init/GLPackets.java:68` → `.toClient(TradeStatusToClient.class)` | PLAY_TO_CLIENT |
| `record TradeStatusToClient(ResourceLocation id, TradeData data)` | `content/rpg/network/TradeStatusToClient.java:9` | `handle` → `TradeAttachment.replace` |
| `TradeProvider.write` | `content/ui/trade/TradeProvider.java:31-33` | `writeVarInt(ch.getId())` on the open-screen buffer |
| `TradeMenu.fromNetwork` | `content/ui/trade/TradeMenu.java:50` | client-side menu factory (reads the varint) |
| dialog packets | `init/GLPackets.java:69-73` (`FirstDialogToClient`, `SimpleDialogToClient`, `DialogCloseToClient`, `DialogClickToServer`, `DialogCloseToServer`) | topic list path |

The `GLPackets.Builder` is private and consumes the list at class-initialization
(`GLPackets.java:108-131`). The handler itself is a `l2library` `PacketHandlerWithConfig`; its base
`BasePacketHandler` **does** expose `public <T extends RecordPacketBase> LoadedPacket<T> createRecord(Class<T>, NetworkDirection)`,
but `LoadedPacket<T>#register()` is **private** and the handler's packet list is a final array built in
the constructor — so an addon cannot append a new packet type to `GensokyoLegacy.HANDLER`. (Packet
registration timing is also managed by l2library: `dev/xkmc/l2library/init/L2Library.java:69` adds
`PacketHandler::setup` to `FMLCommonSetupEvent`, which calls `registerPackets()` on every handler —
`dev/xkmc/l2library/serial/config/PacketHandler.java:13-21`.) Therefore:

- a **new** packet type requires NitoriJS's own `SimpleChannel` (`NitoriJSNetwork`, DESIGN.md §4.4);
- the **existing** `TradeStatusToClient` can still be sent by NitoriJS through
  `GensokyoLegacy.HANDLER.toClientPlayer(new TradeStatusToClient(id, data), sp)` — `toClientPlayer`
  is public on `BasePacketHandler` (`dev/xkmc/l2serial/network/BasePacketHandler.java:96-98`) and
  `TradeStatusToClient` is a plain `RecordPacketBase`. This needs `l2library`/`l2serial` types on the
  compile classpath (§8.9).

## 5.5 Capability registration

| Item | File:line |
| --- | --- |
| `GLMeta.TRADE = ATT.player("trade_data", TradeAttachment.class, TradeAttachment::new, PlayerCapabilityNetworkHandler::new)` | `init/registrate/GLMeta.java:71-72` |
| `public static final Capability<TradeAttachment> CAPABILITY` | `content/rpg/trade/TradeAttachment.java:22` |
| auto-attach loop for every `ICapabilityProvider` / `Player` | `init/GensokyoLegacy.java:115-122` (`AttachCapabilitiesEvent`) |
| accessor used everywhere: `GLMeta.TRADE.type().getOrCreate(Player)` | `compat/l2lib/AttType.java:12-14` |
| `AttReg.player(...)` builds `PlayerCapabilityHolder` | `compat/l2lib/AttReg.java:44-50` |

## 5.6 JEI

| Item | File:line |
| --- | --- |
| `RecipeType<Holder<TradeOffer>> TRADE` | `compat/jei/GLJEIPlugin.java:40-41` |
| `registration.addRecipes(TRADE, CodecRegistry.TRADE.getAll(access).toList())` | `:81` |
| `addRecipeCatalyst(GLItems.COIN.asStack(), TRADE)` | `:104` |
| `class TradeRecipeCategory extends BaseRecipeCategory<Holder<TradeOffer>, TradeRecipeCategory>` | `compat/jei/TradeRecipeCategory.java:26` |
| `setRecipe` (3×3 ingredient grid + result) | `:58-68` |
| `createRecipeExtras` (character name + max stock) | `:71-78` |
| `getTooltip` ("+N more") | `:81-86` |
| `getRegistryName` (`unwrapKey().map(...).orElse(null)`) | `:89-91` |
| shelf category (`SHELF_OFFER`) | `compat/jei/ShelfOfferCategory.java:30`; recipe source `GLTagGen.MORICHIKA_OFFERS` (`GLJEIPlugin.java:93-96`) |

JEI runs on the client and lists **all registry offers** regardless of conditions/stock (they are
per-player/server state, documented in the class javadoc).

## 5.7 Existing Forge events in the trade path

**There are none.** `grep -ri trade src/main/java/dev/xkmc/gensokyolegacy/event/` returns nothing.
The only event that touches trade state is the datapack-sync cache reset:

| Item | File:line |
| --- | --- |
| `@SubscribeEvent public static void reload(OnDatapackSyncEvent)` → `ServerCharacterDialogManager.clearCache()` when `event.getPlayer() == null` | `event/GLMetaEventHandlers.java:38-46` |
| `@EventBusSubscriber(modid = GensokyoLegacy.MODID)` | `event/GLMetaEventHandlers.java:35` |
| `GLClickHandler extends WritableStackClickHandler` | `event/GLClickHandler.java:10` (no trade logic) |

So every trade hook requires a mixin (or an API call from your own code). There is no
`TradeEvent`/`ShopEvent` to subscribe to.

## 5.8 Animation / flags

| Item | File:line |
| --- | --- |
| `YoukaiAnim.SHOP_START("shop_start")`, `SHOP_END("shop_end")` | `content/entity/youkai/impl/YoukaiAnim.java:36-37` |
| `YoukaiAnim.play(YoukaiEntity)` | `:90-93` |
| `YoukaiFlags.TRADING` (bit index 13; append-only enum, synced bitfield) | `content/entity/youkai/impl/YoukaiFlags.java:32` |
| `YoukaiBaseImpl.getFlag(YoukaiFlags)` / `setFlag(YoukaiFlags, boolean)` | `content/entity/youkai/impl/YoukaiBaseImpl.java:33`, `:41` |
| `GeoYoukaiAnim.broadcastAnim(YoukaiAnim)` / `handleAnimEvent(byte)` (event id = `ANIM_EVENT_BASE 71 + ordinal`) | `GeoYoukaiAnim.java:190`, `:228` |
| Nitori's `SHOP`/`SHOP_START`/`SHOP_END` clips and `stateAnimController` | `content/entity/characters/nitori/NitoriEntity.java:31-33`, `:56-72`, `:74-99` |

## 5.9 Admin commands (a ready-made state surface for testing)

`content/command/GLCommands.java` — registered by `register(RegisterCommandsEvent)` (`:212`) under the
root literal **`/gensokyo`** requiring permission level 2 (`:214`):

| Node | Line |
| --- | --- |
| `/gensokyo character <character> trade <player> <offer>` then `info` or `restock` | `:261-268` |
| `/gensokyo trade <player> <offer>` then `info` or `restock` | `:296-303` |
| `/gensokyo trade <player> restockAll` / `/gensokyo character <character> restockAll <player>` | `:304-305`, `:272-274` |
| `getTrade(CommandContext, String): Holder<TradeOffer>` | `:382-390` |
| `tradeId(Holder<TradeOffer>)` | `:394-396` |
| `clearTradesFor(ServerPlayer, EntityType<?>)` | `:968-980` |
| `describeTrade(ServerPlayer, Holder<TradeOffer>)` (prints stock/restock state) | `:1145-1172` |
| `restockOffer(ServerPlayer, Holder<TradeOffer>)` / `restockAllTrades(...)` | `:1310-1317`, `:1319-1327` |
| `resetAll` wipes `TradeAttachment.data` + syncs empty `TradeData` | `:1026-1037` |

## 5.10 Mixin infrastructure facts (needed before writing NitoriJS mixins)

| Item | Value |
| --- | --- |
| GL mixin config | `_src183/src/main/resources/gensokyolegacy.mixins.json` |
| package | `dev.xkmc.gensokyolegacy.mixin` |
| priority | `1000` (top-level), `compatibilityLevel` `JAVA_17`, `minVersion` `0.8`, `injectors.defaultRequire: 1` |
| common mixins | `BrainAccessor`, `ChunkGeneratorMultiSpreadMixin`, `FrogAttackablesSensorMixin`, `EntityMixin`, `ItemAccessor`, `ItemCooldownsAccessor`, `ItemEntityMixin`, `LivingEntityJumpingAccessor`, `LivingEntityMixin`, `NaturalSpawnerSealingMixin`, `PlayerMixin`, `ServerLevelSealingMixin`, `RandomizableContainerBlockEntityMixin`, `RaidMixin`, `ShootTongueMixin` |
| client mixins | `AbstractContainerScreenMixin` (injects `AbstractContainerScreen#renderSlot` TAIL), `DowserItemInHandLayerMixin`, `GuiGraphicsMixin`, `ItemInHandRendererMixin`, `LocalPlayerMixin`, `ClientGlowMixin` |
| NitoriJS side | `src/main/resources/nitorijs.mixins.json` already exists; `build.gradle` applies MixinGradle and generates `nitorijs.refmap.json` |

No GL mixin targets the trade classes, so NitoriJS injections there do not collide with GL's own
mixins; only vanilla targets (e.g. `AbstractContainerScreen#renderSlot`) are shared.

---

# 6. Trade-adjacent shop-like systems

## 6.1 Shelf (`content/block/deco/shelf`) — the only other real "shop"

Two uses in one block entity:

1. **Player vending**: placing a shelf records the owner (`ShelfBlock.setPlacedBy`, `ShelfBlock.java:59-63`);
   the owner right-clicks with an item to stock it / with coins to set the price (`ShelfBlockEntity#set`,
   `ShelfBlockEntity.java:43-88`); anyone else right-clicks to buy (`ShelfBlockEntity#buy`, `:169-180`).
   Prices/stock are plain ints (`cost`, `stock`, `earning`, `:30`); earnings are paid out by the owner
   (`withdraw`, `:99-112`); breaking the shelf flushes stock/earnings (`flushDrops`, `:130-142`,
   with unowned-player delivery via `PendingItemStorage`).
   Title drawn in-world by `ShelfRenderer` (`content/block/deco/shelf/ShelfRenderer.java:34`) as
   `"¥<cost> (<stock>)"` (`getTitle`, `:165-167`). Purchase uses `CoinPurse.coins/pay` (`:171-176`) —
   the same currency helpers as trade.
2. **NPC restock (Morichika AI)**: `YoukaiRestockShelfTask<E extends SmartYoukaiEntity>`
   (`content/entity/behavior/task/home/YoukaiRestockShelfTask.java:34`) is added to Morichika's brain
   board (`content/entity/characters/merchant/MorichikaEntity.java:65`,
   `board.addRandom(new YoukaiRestockShelfTask<>(GLTagGen.MORICHIKA_OFFERS), Activity.WORK)`).
   It walks to a `HomeBlockKind.SHELF` near her bed (`:67-96`), picks a random item from
   `#gensokyolegacy:morichika_offers` (`pickOffer`, `:108-120`), rolls `stock`/`cost` from the
   `MORICHIKA_OFFER` data map (`rollStock`/`rollPrice`, `MorichikaOfferData.java:16-24`) and calls
   `ShelfBlockEntity#restock` (`:151-157`). Defaults for untagged items:
   `MorichikaOfferData.DEFAULT = (minPrice 1, maxPrice 1, minStock 1, maxStock 1)`
   (`MorichikaOfferData.java:14`).
3. Datamap: `GLMeta.MORICHIKA_OFFER` (`init/registrate/GLMeta.java:118-119`) →
   generated `data/gensokyolegacy/gensokyolegacy_config/morichika_offer/main.json` (15 items with
   min/max price & stock). Config path format is `data/<ns>/<modid>_config/<map>/<id>.json`
   (`init/data/GLConfigGen.java:18-26`), loaded/merged by l2library configs.
4. JEI: `ShelfOfferCategory` (`compat/jei/ShelfOfferCategory.java:30-98`), recipe source = the item tag
   (`GLJEIPlugin.java:93-96`).

Data-driven or code? **Both**: the item pool is the tag `#gensokyolegacy:morichika_offers` and the
price/stock ranges are the `MORICHIKA_OFFER` data map (datapack), but the restock behaviour,
placement rules and purchase logic are code. `HomeSearchUtil` also treats shelves as the home's
`SHELF` block kind (`content/attachment/home/core/HomeSearchUtil.java:52-62`,
`HomeBlockKind.SHELF` at `content/attachment/home/core/HomeBlockKind.java:17`).

KubeJS potential: dynamic pricing hook at `MorichikaOfferData.rollPrice/rollStock` or at
`YoukaiRestockShelfTask.pickOffer`; a "shelf buy" hook at `ShelfBlockEntity#buy`. No network sync
needed for read-only price changes that run on both sides, but `getTitle` is rendered client-side from
synced BE data (`BaseBlockEntity` `sync()`), so server-only changes need `notifyTile()`.

## 6.2 Donation box (`content/block/deco/donation`)

Not a trade: coins are **donated** for effects and reputation.

- `DonationBoxBlockEntity` (`:47`) bound to a structure via the `DONATION_DATA` data map
  (`DonationBoxData.of(Block)`, `DonationBoxData.java:61-63`; generated
  `data/gensokyolegacy/gensokyolegacy_config/donation_box/main.json` for `donation_box` +
  `myouren_donation_box`).
- Right-click with coins → `DonationBoxBlock.useItemOn` (`DonationBoxBlock.java:142-159`) →
  `insert(ServerPlayer, int coins)` (`DonationBoxBlockEntity.java:150-172`): adds coins to
  `CharacterAttachment.addDonation(structure, coins)`, and every `CREDIT_COST = 8` coins (`:49`) rolls
  one weighted effect from the data map (`DonationBoxData.pick`, `DonationBoxData.java:47-58`), applies
  it and clears harmful effects (`grant`, `:192-202`). Thrown coins land via `entityInside`
  (`DonationBoxBlock.java:166-178`); `coinsOf(stack)` (`:123-127`) maps `coin`→1, `coin_stack`→8.
- `take(Player, ItemStack)` (`:208-234`) is a *different* path: emerald/gold ingots etc. are consumed
  for **reputation** (nugget=1, emerald=3, ingot=9, block=81), not coins.

Data-driven (structure binding + effect table) + code (credit bookkeeping in
`CharacterAttachment`). KubeJS potential: event on insert/effect roll; read-only donation credit is
exposed in the debug packet (`getDebugPacket`, `:236-247`).

## 6.3 Treasure basket (`content/block/functional/treasure`) — storage, not a shop

`TreasureBasketBlock` (`:41`) owns a level-attachment area effect that catches expiring items and
offers a 54-slot buffer (`TreasureBasketEffectData`, `:29`, `SLOTS = 54`); right-click opens
`TreasureBasketMenu` through `NetworkHooks.openScreen(sp, be, buf -> buf.writeBlockPos(pos))`
(`TreasureBasketBlock.java:89-97`, menu at `:26`, `fromNetwork` reads `BlockPos`). It is a chest-like
container (`TreasureBasketMenu`, `content/block/functional/treasure/TreasureBasketMenu.java:26`), no
prices, no currency. Adjacent only because it is a storage/economy-adjacent GUI. JEI has no category.

## 6.4 Treasure tower (`content/item/treasure`) — an item, not a shop

`TreasureTower extends SpiritualItem` (`content/item/treasure/TreasureTower.java:27`), right-click
fires a beam at a stone (cost `100` spiritual power, cooldown 10 t, reach 24 —
`:29-35`, `use` `:48-67`) and turns the stone into the ore its gem smelts from. Its recipe table is
**derived at runtime** from `#c:ores` + configured ore features
(`TreasureTowerManager.get/build`, `content/item/treasure/TreasureTowerManager.java:45-130`), cached
until `TagsUpdatedEvent`/server stop (`event/GLMetaEventHandlers.java:65-69`). JEI:
`compat/jei/TreasureTowerCategory.java`, recipes synced by `TreasureTowerToClient`
(`init/GLPackets.java:80`, `GLMetaEventHandlers.java:52-57`). Not a trade interface; worst possible
mixin target (fragile derived data). Treat as read-only context.

## 6.5 Nitori wrench / water pistol / devil scroll — goods, not shops

All three are offered *by* Nitori's trade JSON, and none of them opens any trade/shop interface:

- `NitoriWrenchItem extends Item` (`content/item/tool/NitoriWrenchItem.java:44`): repairs dropped
  gear / damaged anvils for durability (`DURABILITY 64`, `REPAIR_PERCENT 25`, `ITEM_COST 1`,
  `ANVIL_COST 8`, `:46-49`), `use` at `:79`; no coins. Sold at
  `gensokyolegacy:nitori/sell_nitori_wrench` (16 coin, stock 1/day).
- `WaterPistolItem extends DanmakuItem` (`content/item/tool/WaterPistolItem.java:42`): 1000 mB tank,
  10 mB per shot (`CAPACITY 1000`, `SHOT_COST 10`, `MAX_SHOTS 100`, `:49-52`); sold at
  `nitori/sell_water_pistol` (32 coin).
- `DevilScrollItem extends Item implements GloveTargeting` (`content/item/devil/DevilScrollItem.java:51`):
  melee/laser modes; not in any trade JSON (it is quest/advancement content).
- Only relation to trade: they are `result`/`ingredient` items in offer JSON and are covered by the
  same "arbitrary item" rule (§3.4).

## 6.6 Cabinets / chests / other containers

`content/block/deco/cabinet/*` is a decorative chest (`CabinetBlockEntity extends
RandomizableContainerBlockEntity`, loot-table container); `HomeSearchUtil.isValidChest` accepts
chest/barrel/cabinet. No prices, no economy. Not shop-like beyond being storage.

---

# 7. Semantics and edge cases

## 7.1 Stock / recurrence arithmetic (exact)

State per `(player, offerId)`: `TradeData{trades, timestamp}`. Initially absent → both 0.

```
getRemainingTrades(pl, offer):
    d = getData(id)                          # creates {trades:0, timestamp:0} if absent
    max = offer.recurrence.maxStock
    now = pl.level().getGameTime()
    if d.timestamp <= 0:                 return max      # never traded
    if now < d.timestamp - 20:           return max      # clock went backwards (>1s)
    if now - d.timestamp >= restockTime: return max      # refilled
    return min(d.trades, max)

onTrade(pl, offer):
    d.trades    = max(0, getRemainingTrades(pl, offer) - 1)
    d.timestamp = now
```

Consequences:

- `trades` holds **remaining after the last trade**, and the restock timer **restarts on every trade**
  (sliding, not a daily reset): buying repeatedly never refills. With `restockTime=24000`, after the
  first purchase the player waits 24000 t from that purchase to see full stock again.
- The `now < timestamp - 20` guard handles game-time regressions (e.g. loading an older save).
- `maxStock = 0` is representable; the offer stays on the board but the stock gate at
  `TradeMenu.java:179` rejects it. `restockTime = 0` means "never refills" in practice
  (`now - timestamp >= 0` is always true → always full) — careful: **0 actually means infinite
  refill**, because the first check `now - ts >= 0` passes immediately. In the design's
  `event.addOffer`, the sketch says `restockTime` default 0 = "永不补货" (never refill) — that is the
  **opposite** of GL's behaviour. Either NitoriJS must map "0 = never" to a sentinel/own stock logic,
  or document `restockTime` as "0 = refill instantly". Flag for the Lead (§8.9, Q3).
- Stock updates are synced to the client only through `TradeStatusToClient` on the server settlement
  path; the client also decrements locally before that packet arrives (`TradeMenu.java:181-184`), so
  an implementation that rejects a trade server-side will leave the client's local counter low until
  the next sync (or forever, if no sync is sent).
- Stock is reset per player by `/… trade <player> restock` / `resetAll` (§5.9).

## 7.2 `DailyChanceCondition`

`content/rpg/condition/DailyChanceCondition.java:16-37`:

```java
public record DailyChanceCondition(String salt, double chance) implements QuestCondition<DailyChanceCondition> {
    public static final Codec<DailyChanceCondition> CODEC = ... Codec.doubleRange(0, 1) ...;
    @Override public boolean test(ServerPlayer pl, YoukaiEntity ch) {
        long day = pl.level().getGameTime() / 24000L;
        RandomSource random = RandomSource.create(day * 0x9E3779B97F4A7C15L + salt.hashCode());
        return random.nextDouble() < chance;
    }
}
```

- Stable for a whole game day; independent per `salt`; `salt` is the offer path (e.g.
  `"salt": "nitori/buy_iron"`), written by datagen as `prefix + "/" + id` (`QuestDialogData.java:315-317`).
- Chance values in shipped data: 0.5 (Nitori) and 0.7 (Morichika/Reimu); documented shop constants
  `DAILY_CHANCE` per generator (`MorichikaQDGen.java:22`, `NitoriQDGen.java:21`,
  `ReimuQDGen.java:52`).
- `salt` collisions between two offers make their rolls identical — keep salts unique.
- The condition hides the offer entirely (it never reaches the board), and is ANDed with other gates
  (`GatedEntry.match`), so a quest-locked daily stays hidden even when the roll passes.

## 7.3 Conditions evaluation cadence

`getTradeOffers` is called:

1. from `getInitialConversation` (`ServerCharacterDialogManager.java:116`) — to decide whether the
   "Trade" topic exists;
2. from `TradeMenu#refreshOffers` (`TradeMenu.java:93` via `getOffers` at `:118`) — on menu open and on
   every page/filter button press (`clickMenuButton:157`, `:168`).

It is **not** called on a trade click; `clickMenuButton` resolves the offer by the id stored in the
icon NBT and re-checks only stock and `canTrade`. Therefore a condition that becomes false while the
board is open can still be executed (the board is not refreshed before settlement). For addons that
gate trades per click, hook `canTrade`/`clickMenuButton`, not `getTradeOffers`.

Also: conditions receive `ServerPlayer` + the `YoukaiEntity` instance, so they can be entity-state
dependent (home bound, party, structure).

## 7.4 Shop animation

- `TRADING` is a **synced** entity flag (`YoukaiFlags.java:32`); `TradeHandle.open` sets it before any
  delay (`TradeHandle.java:31`), `TradeMenu.removed` clears it and plays `SHOP_END`
  (`TradeMenu.java:146-147`).
- Nitori's rig maps `SHOP_START`/`SHOP_END` (`NitoriEntity.java:74-99`) and its state loop renders
  `SHOP` while `TRADING` is set (`:56-72`). No other rig maps the shop clips (grep: only
  `NitoriEntity`), so nothing happens for them.
- `GeoYoukaiAnim#tradeIntroTicks` (`:97`) lets a rig delay the menu; only Nitori overrides it
  (`45` ticks). The delay is implemented in `TalkModule.tradeDelay` (`:37`, `:63-66`) and keeps the
  conversation alive; `TradeHandle` closes the dialog first (`:36-39`).
- Potential double-open: `TradeHandle.open` returns after queueing the delay, and
  `TalkModule.tickServer` opens the provider exactly once when the counter hits 0 (`tradeDelay`
  set to −1). If an addon forces `TradeProvider.open` itself it must not also set `TRADING` twice.
- A save taken mid-trade: `TalkModule.tickServer` clears `TRADING` on the first tick with no talk target
  (`:59-61`) — so a reloaded entity does not stay in the shop loop.

## 7.5 Client-side offer lookups / registry sync

- The board icons arrive through ordinary container-slot sync; the **offer data itself** arrives
  through the datapack registry sync at login (`DatapackReg.onRegister` uses the same codec for
  network). The client resolves icons with `CodecRegistry.TRADE.get(clientLevel.registryAccess(), id)`
  in the 3 sites of §5.3.
- If an addon creates an offer that is not in the client's registry, those sites return `null` →
  the price tag, tooltip and click all silently do nothing (`if (offer == null) continue/return`).
  A synthetic-offer feature must therefore inject at those sites **and** sync the offer definitions
  to the client (§8.5).
- The stock part of the tooltip (`renderTooltip:274`) uses the client-side `TradeAttachment` data,
  which is only populated by `TradeStatusToClient`; an offer that was never traded shows `max/max`
  (missing entry → `trades=0, timestamp=0` → returns `max`).

## 7.6 Registry freeze

- `gensokyolegacy:trade` is a Forge datapack registry, registered in
  `DataPackRegistryEvent.NewRegistry` (`DatapackReg.onRegister`, `compat/l2lib/DatapackReg.java:19-21`).
  Entries are loaded from datapacks and the registry is froze after load;
  `RegistryAccess.registry(...)` then returns a read-only view. There is **no** runtime "add entry"
  API (unlike `DeferredRegister`/`Registry.register`).
- Practical addon routes: ship JSON (datapack or mod resources — a mod's own
  `data/<modid>/gensokyolegacy/trade/...` is loaded automatically), or synthesize offers outside the
  registry (§8.2 route B).
- KubeJS scripts cannot write datapack registry entries: KubeJS server scripts load after datapack
  registries, and there is no KubeJS API for an arbitrary Forge datapack registry. A *script-defined*
  offer must go through route B; a *file-defined* offer can be authored as JSON (config/pack) and
  loaded before world load.
- `ServerCharacterDialogManager` caches cleared on datapack sync, so `/reload` picks up JSON changes.

## 7.7 `unwrapKey()` on non-registry holders

`Holder.direct(value)` (`Holder.direct` static factory) has `unwrapKey() == Optional.empty()`. All
`orElseThrow()` sites in §5.2 then throw `NoSuchElementException`:

- `TradeOffer.toIcon` → the board cannot be built (server crash/exception during `refreshOffers`);
- `TradeAttachment.getRemainingTrades`/`onTrade`/`onTradeAndSync` → click and tooltip fail;
- `GLCommands.tradeId` → admin command fails.

So never hand a `Holder.direct(offer)` to GL trade methods. A custom `Holder` implementation with a
synthetic key is required (§8.4), or the pipeline points must be redirected.

## 7.8 Client optimistic decrement / divergence

`TradeMenu.java:181-184`: on the client, `onTrade(pl, offer)` decrements the local `TradeData`
without any packet. The server independently decrements and sends `TradeStatusToClient` on success.
If the server rejects (stock or `canTrade` mismatch between client/server inventories), the client
keeps the lower local number until another sync. Consequences for addons:

- server-side rejection must also send a corrective `TradeStatusToClient`;
- client-side pre-checks (`canTrade` in `renderLabels` colour and `clickMenuButton`) should be as
  permissive/consistent as possible to avoid visible desync;
- `TradeAttachment#getRemainingTrades` on the client clamps to `min(trades, max)`, so a stale 0 shows
  "0/max" and disables clicking locally (`:179` on the client too).

## 7.9 Menu validity / distance

`TradeMenu#stillValid` only checks the character is alive (`:138-140`). There is no distance check and
no `player.containerMenu` ownership re-check; the conversation, however, is ended by
`TalkModule#tickServer` when the player is >5 blocks away, removed, dead, or in another level
(`TalkModule.java:67-70`). The menu itself may stay open until the client closes it. Addons adding
"must be near the NPC" rules should gate in `clickMenuButton`/`canTrade` on the server.

## 7.10 `ServerCharacterDialogManager` cache lifetime

- `public static final Map<EntityType<?>, ServerCharacterDialogManager> MAP` (`:22`), populated lazily
  by `get` (`:28-30`), each instance capturing a `RegistryAccess` (`:37`).
- Cleared only by `clearCache()` (`:24`), which is called from `GLMetaEventHandlers.reload` when
  `OnDatapackSyncEvent.getPlayer() == null` (`event/GLMetaEventHandlers.java:39-46`) — i.e. on
  `/reload` / server start datapack sync, **not** on `ServerStoppedEvent` (that handler only clears
  `RegionMemo`, `:60-63`).
- Hence a static reference to a manager (or its `RegistryAccess`) can outlive a world in a
  single-JVM scenario (integrated server). An addon must not cache `getTradeOffers` results across
  calls; GL itself does not (it re-filters `offers` every call).
- `offers` is a `private final List<Holder<TradeOffer>>` (`:42`) built once in the constructor; the
  list order is **registry-key alphabetical** (`getAllMatching` sorts by
  `unwrapKey`, `:32-35`). Board position is therefore deterministic and id-derived, not JSON order.
  A hook that appends custom offers appends them at the end; to control ordering, re-sort the returned
  list.

## 7.11 Price display vs payment mismatch (`CURRENCY` vs `coinCost`)

| Offer | `kind()` | price tag (`TradeScreen.price`) | actual payment (`doTrade`) |
| --- | --- | --- | --- |
| coin ingredient → item | TRADE | `¥<coin count>` | `CoinPurse.split` then consume coin items |
| gold-ingot ingredient → item (`alice/offer_mini_shield`, `marisa/offer_hakkero`) | TRADE | `¥<gold count>` (looks like coin price) | gold ingots consumed item-for-item; **no coins spent** |
| item → coin | BUYING | `¥<coin result count>` | ingredients consumed; coin result given |
| coin → emerald | TRADE | `¥<count>` | coins consumed |
| item → item | PROCESSING | no tag | ingredients consumed |
| emerald → coin_stack (`morichika/swap_emerald_to_coin_stack`) | PROCESSING | no tag (coin_stack not in `CURRENCY`) | 8 emeralds consumed, 1 coin_stack given |

`CoinPurse.money()` (the plate number) counts gold ingots 1:1 as money, so a `¥4` tag for a
gold-ingot offer compares against a number that includes the player's gold — a display quirk only.

## 7.12 Result delivery when the inventory is full

`TradeMenu.clickMenuButton:187` uses `placeItemBackInInventory(result.copy())`: if the inventory is
full, vanilla drops the item at the player (or fails into the world). It is not a container slot
transaction, so there is no "no room → cancel". Ingredients are consumed **before** the result is
placed (`doTrade` then `placeItemBackInInventory`), so a full inventory can void nothing but may drop
the result on the ground.

Additional robustness traps in the same area:

- `TradeScreen.actionText` for `BUYING` reads `offer.ingredients().get(0)`
  (`content/ui/trade/TradeScreen.java:241`); a `BUYING` offer with an **empty** `ingredients` list
  throws `IndexOutOfBoundsException` when the tooltip is built on the client. The JSON codec allows
  `"ingredients": []`, so validate in the resolver / authoring docs.
- `TradeOffer.toIcon` for `BUYING` with an empty/unmatched ingredient falls back to the result
  (currency) icon — it does not throw, but the board looks wrong (coin icon instead of what the
  player hands over).
- `IngredientEntry#getDesc` indexes `getItems()[0]` (see §3.4), so an empty resolved tag throws in the
  tooltip; `TradeScreen.ingredientName` guards it with `"?"`, `getDesc` does not.
- `TradeOffer.canTrade` returns true for an offer with an empty `ingredients` list and no coin cost, so
  an empty-ingredient offer is a free item (the stock gate is the only limit).

## 7.13 `InventoryMapper.testCached` cache

`util/InventoryMapper.java:17-28`: a static `LinkedHashMap<Pair<UUID,Object>, Pair<Long,Boolean>>`
keyed by `(player UUID, IngredientList instance)`; only used when `coinCost()==0` (i.e. no coin
ingredient). It caches per game tick and is never evicted, so it grows with
`players × distinct offer instances`. For registry offers the instance is stable; for
synthesized/rebuilt offers each rebuild creates a new instance → unbounded growth if a hook rebuilds
offers every tick. Keep synthesized offers stable per id (cache the rebuilt `TradeOffer` object).

## 7.14 JEI

`TradeRecipeCategory` lists every registry offer (client-side), shows ingredients (max 9, "+N more"
tooltip), result, character name and **max stock** — not remaining stock, and no conditions. Dynamic
offers added by NitoriJS are invisible to JEI unless a recipe provider is registered; the design
documents this as a v1 limitation.

## 7.15 Reload / lifecycle summary

| Trigger | What GL does | What NitoriJS must do |
| --- | --- | --- |
| client login | datapack registry sync (offers); `TradeStatusToClient` only on trades | push non-registry offer definitions (after `OnDatapackSyncEvent` with the player) |
| `/reload` (server) | `OnDatapackSyncEvent` with `player == null`: `ServerCharacterDialogManager.clearCache()`, re-syncs datapack registries to all players | rebuild script data; re-push offer definitions to online players |
| player join | `OnDatapackSyncEvent` with that player | push definitions to that player |
| menu open | `refreshOffers` → `getTradeOffers` | resolver runs; must be idempotent |
| menu close | `TradeMenu.removed` clears TRADING/plays `SHOP_END` | clear per-menu caches |
| server stop | `RegionMemo.clearAll()` only | clear own static caches |

---

# 8. Addon hook plan (feeds the mixin design)

Goal (per `docs/DESIGN.md`): KubeJS scripts can add/remove/modify offers per character, with
server-authoritative settlement and correct client price/tooltip, without writing datapack JSON.

## 8.1 Three routes, in increasing cost

| Route | What it supports | Code cost | Client sync needed | Registry-freeze safe |
| --- | --- | --- | --- | --- |
| **A. Datapack / built-in JSON only** | static offers for any registered entity, arbitrary items/tags/conditions; full GL behaviour | none (JSON authoring; a mod's own `data/` resources are auto-loaded) | none (registry sync handles it) | yes |
| **B. Runtime virtual offers (the DESIGN.md plan)** | arbitrary script-defined offers, dynamic pricing/stock, add/remove per call | ~5 mixin classes + resolver + custom `Holder` + own packet/channel | **yes**: offer definitions to client (codec-encoded), plus stock via `TradeStatusToClient` or own packet | yes (never inserts into registry) |
| **C. Override/modify shipped offers only** | re-price/re-stock/re-condition existing 83 offers; add dynamic gates; post-trade callbacks | 2-4 small mixins, no client sync (the offer already exists client-side) | none (only if the result/ingredient shown differs client-side — then sync the modified offer) | yes |

Recommendation: implement **C first** (cheap, covers most pack tweaks: price scaling, stock caps,
extra quest gates, trade-complete rewards), then **B** for full `event.addOffer`; **A** stays the
documented zero-cost path.

## 8.2 Route B: required injection points (validated against the source)

The DESIGN.md simplification — *"a custom `ManagedOfferHolder` with a synthetic `ResourceKey` means
`toIcon`/`TradeAttachment`/`TradeStatusToClient` need no changes"* — **is correct**, because those
methods only call `unwrapKey().orElseThrow().location()` and then use the id as a map key. The holder
must be a full `Holder<TradeOffer>` implementation (§8.4).

| # | Target | Injection | Why |
| --- | --- | --- | --- |
| B1 | `ServerCharacterDialogManager.getTradeOffers(ServerPlayer, YoukaiEntity)` | `@Inject(method="getTradeOffers", at=@At("RETURN"), cancellable=true)`, `cir.setReturnValue(resolved)` | the only offer-supply entry used by both the topic list and the menu; resolver maps originals → views → event → rebuilt list with `ManagedOfferHolder`s |
| B2 | `TradeMenu.clickMenuButton(Player, int)` | `@Redirect` on `DatapackReg.get(RegistryAccess, ResourceLocation)` (single call at `:177`) to `OfferResolver.resolveOrFallback` | clicked icon id → managed holder (client and server) |
| B3 | `TradeScreen.renderLabels(GuiGraphics,int,int)` | `@Redirect` on `CodecRegistry.TRADE.get(...)` at `:157` | price tag needs the (possibly modified) offer |
| B4 | `TradeScreen.renderTooltip(GuiGraphics,int,int)` | `@Redirect` on `CodecRegistry.TRADE.get(...)` at `:269` | tooltip/stock |
| B5 | `TradeProvider.open()` (instance) | `@Inject(at=@At("RETURN"))` | after `NetworkHooks.openScreen`, push the resolved definitions to this player (`ServerPlayer sp` field is in the record) |
| B6 | `TradeOffer.doTrade(ServerPlayer)` | `@Inject(at=@At("RETURN"))` | post-trade event (`GL.tradeComplete`); cannot cancel (already settled) |
| B7 | `TradeMenu.removed(Player)` (optional) | `@Inject(at=@At("HEAD"))` | clear per-player resolution cache for this menu |
| B8 | `GLJEIPlugin.registerRecipes` (optional, client) | `@Inject(at=@At("RETURN"))` | add JEI pages for virtual offers (needs client definitions; skip in v1) |

Notes:

- `@Redirect` targets must include the exact descriptor, e.g.
  `Ldev/xkmc/gensokyolegacy/compat/l2lib/DatapackReg;get(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/core/Holder;`
  (`DatapackReg` is GL's own class → no SRG remap needed; the descriptor's MC types are handled by the
  refmap).
- To know **which player** the B2 redirect serves: a `@Redirect` handler may be declared **non-static**,
  in which case `this` is the `TradeMenu` instance and its public field
  `public final Player player` (`TradeMenu.java:47`) is directly readable. (Alternatively declare the
  enclosing method's parameters after the call arguments — `(DatapackReg, RegistryAccess, ResourceLocation, Player, int)` —
  which Mixin 0.8 supports for redirect handlers; verify with the build's Mixin version. The
  `@Inject(HEAD)` + `ThreadLocal` capture sketched in DESIGN.md is a fallback, not a requirement.)
- B2 runs on both sides; the server path uses its own resolved map, the client path uses the synced
  map. Both must fall back to the registry lookup when the id is not managed.
- The resolver must be keyed **per player** for definitions that depend on player state (the event
  receives a `ServerPlayer`), otherwise two players see each other's prices. The DESIGN.md data flow
  already says "记录 per-player …供点击时按 id 解析".
- `TradeAttachment` stock works unchanged with synthetic ids *if the holder has a key*; the
  `TradeStatusToClient` packet carries a plain `ResourceLocation`, so it works for synthetic ids too
  (`TradeAttachment.replace(id, data)` is id-keyed).
- The client's `TradeAttachment` starts with no data → tools show `max/max` until a trade sync arrives;
  that is the same as GL behaviour for untraded offers.

## 8.3 Route C: minimal override hooks (no new offers)

| # | Target | Injection | Use |
| --- | --- | --- | --- |
| C1 | `TradeOffer.kind()` | `@Inject(at=@At("RETURN"), cancellable=true)` | reclassify (e.g. coin_stack → BUYING) |
| C2 | `TradeOffer.canTrade(Player)` | `@Inject(at=@At("RETURN"), cancellable=true)` | extra gates (needs a way to know the *current* offer + player; use a `ThreadLocal` set by B2/C4, or key the gate on the offer id) |
| C3 | `TradeOffer.doTrade(ServerPlayer)` | `@Inject(HEAD)` for extra cost / `@Inject(RETURN)` for post effects | dynamic price consumption, rewards |
| C4 | `TradeAttachment.getRemainingTrades(Player, Holder)` | `@Inject(at=@At("RETURN"), cancellable=true)` | custom stock curves/caps |
| C5 | `ServerCharacterDialogManager.getTradeOffers(...)` | same as B1 but only removing/amending | hide offers per player |

C-variants need no client mixins, because the offer already exists in the client registry — but if a
re-price only exists server-side, the tooltip/price tag on the client will show the original price
(and `canTrade` colour may disagree). If that matters, sync the modified offer (§8.5) or also inject
the two `TradeScreen` lookups as in B3/B4 but resolving to a per-id override map.

## 8.4 `ManagedOfferHolder`: exact `Holder<T>` contract (1.20.1, verified with `javap`)

`net.minecraft.core.Holder` in 1.20.1 is a **public interface with no default methods** except the
static `Holder.direct`; a custom implementation must provide all of:

| Method | Descriptor | Recommended implementation |
| --- | --- | --- |
| `T value()` | `()Ljava/lang/Object;` | the `TradeOffer` |
| `boolean isBound()` | `()Z` | `true` |
| `boolean is(ResourceLocation id)` | `(Lnet/minecraft/resources/ResourceLocation;)Z` | `id.equals(key.location())` |
| `boolean is(ResourceKey<T> key)` | `(Lnet/minecraft/resources/ResourceKey;)Z` | `this.key.equals(key)` |
| `boolean is(Predicate<ResourceKey<T>>)` | `(Ljava/util/function/Predicate;)Z` | `predicate.test(key)` |
| `boolean is(TagKey<T>)` | `(Lnet/minecraft/tags/TagKey;)Z` | `false` |
| `Stream<TagKey<T>> tags()` | `()Ljava/util/stream/Stream;` | `Stream.empty()` |
| `Either<ResourceKey<T>, T> unwrap()` | `()Lcom/mojang/datafixers/util/Either;` | `Either.left(key)` |
| `Optional<ResourceKey<T>> unwrapKey()` | `()Ljava/util/Optional;` | `Optional.of(key)` |
| `Holder.Kind kind()` | `()Lnet/minecraft/core/Holder$Kind;` | `Holder.Kind.REFERENCE` (or `DIRECT`; code under test only branches on `unwrapKey`) |
| `boolean canSerializeIn(HolderOwner<T> owner)` | `(Lnet/minecraft/core/HolderOwner;)Z` | `true` (see caveat) |

`Holder.Kind` is a public nested enum (`REFERENCE`, `DIRECT`). Caveats:

- `canSerializeIn` matters for `RegistryFileCodec.encode` (it calls `unwrap().map(...)` /errors when
  false). NitoriJS will not encode these holders (it syncs the *value*), so `true` is acceptable but
  means a naive `TradeOffer.HOLDER` encode would emit the id, which the other side cannot resolve from
  the registry — do not use `TradeOffer.HOLDER` for managed offers.
- `equals`/`hashCode`: `TradeOffer` is a record (value equality), but holders are compared by identity
  in a few maps (`InventoryMapper.CACHE` uses the `IngredientList` instance as key). For stock and
  resolution, key by `ResourceLocation`, not by holder.
- `TradeOffer` is `final record` → cannot subclass; the resolver rebuilds new instances
  (`new TradeOffer(character, conditions, result, recurrence, ingredients)`) and wraps each in a
  managed holder. Cache one holder instance per (player, id) to keep `InventoryMapper.CACHE` bounded
  (§7.13).
- Synthetic ids: e.g. `nitorijs:dynamic/<character path>/<script id>`; the `ResourceKey` must live in
  a registry key equal to `CodecRegistry.Keys.TRADE` (`gensokyolegacy:trade`) for anything that
  type-checks the key; the actual registry does not need to contain it.

## 8.5 Client sync design (what data must cross the wire)

Needed on the client for rendering/clicking a managed offer:

| Field | Needed? | Why |
| --- | --- | --- |
| id (`ResourceLocation`) | yes | map key; also written into the icon NBT by `toIcon` |
| `character` (`EntityType`) | yes | `actionText` prints it; resolution sanity check |
| `result` (`ItemStack`, incl. NBT) | yes | icon + tooltip + count |
| `ingredients` (`List<IngredientEntry>`) | yes | `canTrade` on the client, ingredient tooltip, `price()` for TRADE |
| `recurrence` (`maxStock`, `restockTime`) | yes | tooltip `x/max` |
| `conditions` | no (recommended empty) | evaluated only server-side (`getTradeOffers`); the client never calls `match` |
| stock (`TradeData`) | yes | existing `TradeStatusToClient` carries it per id; can also be included in the definition packet |

Encoding: the natural choice is `TradeOffer.CODEC` with `RegistryOps` on the server's/client's
`RegistryAccess` (NBT or JSON ops). Reasoning (generated from the codec definitions; **not** runtime-tested):

- `character` → `BuiltInRegistries.ENTITY_TYPE.byNameCodec()` (builtin registry → fine both sides);
- `result` → `ItemStack.CODEC` (builtin registry);
- `recurrence` → plain record codec;
- `conditions` → `CodecRegistry.CONDITION.codec()` (local dispatch; all shipped condition codecs
  encode with builtin registries; keep managed offers' lists empty);
- `ingredients` → `IngredientEntry.CODEC` = `Codec.PASSTHROUGH.xmap`, whose decode calls
  `dyn.convert(JsonOps.INSTANCE)` and `Ingredient.fromJson`; the encode side emits
  `{"item"|"tag"|"items", "count", "text"}`. This round-trips through NBT via `DynamicOps.convertTo`.
  **UNVERIFIED at runtime**: no test harness in this workspace can execute it (MC classes are
  `compileOnly` in NitoriJS, no test runtime). Add a runtime round-trip check to the verification
  matrix; fallback is a hand-written DTO packet (item id + count + NBT separately) if `PASSTHROUGH`
  misbehaves under NBT ops.
- Packet transport: GL's `GensokyoLegacy.HANDLER` cannot accept new packet types (§5.4), so NitoriJS
  needs its own `SimpleChannel` (the `NitoriJSNetwork` in DESIGN.md §4.4) — or it can reuse the
  **existing** `TradeStatusToClient` for stock only, if l2library/l2serial are added as compileOnly
  deps. Two-packet design: `OfferDefinitionsSyncPacket` (full map replacement, S→C) and the existing
  stock packet; definitions pushed on `OnDatapackSyncEvent` (per player and on `/reload`) and again
  from `TradeProvider.open()`.
- Timing: `TradeProvider.open()` → `NetworkHooks.openScreen` builds the menu **and** runs
  `refreshOffers` server-side; the client opens the screen only after receiving the open-screen packet.
  Sending the definitions at `open()` RETURN is therefore early enough for the first frame *if* the
  packet is sent before/with the open-screen packet (it is: both go through the same channel in
  order). DESIGN.md's "1 frame of original data" caveat is avoidable by sending definitions on
  player login+reload instead of per-open, so the client always has them; per-open sends are then only
  for player-specific overrides.
- Virtual offers in JEI: optional; requires client definitions and a `GLJEIPlugin` hook (B8).

## 8.6 Lifecycle & id stability

- Offer ids must be stable across calls (the resolver is idempotent per DESIGN.md): stock is keyed by
  id; a changed id is a new product with fresh stock. Use `nitorijs:dynamic/<char>/<script id>`, as in
  DESIGN.md §3.3.
- Resolver output is rebuilt on every `getTradeOffers`, but the rebuilt `TradeOffer`/holder should be
  cached per (player, id) so `InventoryMapper.testCached` and `TradeAttachment.data` keys stay stable.
- Clear per-player resolution caches on `TradeMenu.removed` (B7) and on `OnDatapackSyncEvent`/logout.
- Do not cache `ServerCharacterDialogManager` instances or their `RegistryAccess` (§7.10).
- On `/reload`, GL clears its manager cache; NitoriJS must clear + re-resolve and re-push definitions.

## 8.7 Safety notes (what not to do)

1. **Do not** `@Overwrite` any of these methods; they contain behaviour other mods/packs depend on.
   Use `@Inject`/`@Redirect` with fallbacks.
2. **Do not** implement `Holder` and pass it to `TradeOffer.HOLDER`-based codecs (id would not resolve
   on the peer); sync the offer value instead.
3. **Do not** mutate the registry or reflect into `Registry` internals.
4. **Do not** call `TradeAttachment` methods with `Holder.direct` (§7.7).
5. **Do not** assume `TradeMenu.getOffers` is client-callable: it returns `List.of()` unless the player
   variable is a `ServerPlayer` (`TradeMenu.java:117`); all client data must come from sync.
6. **Do not** rebuild offers every tick without caching: `InventoryMapper.CACHE` is unbounded (§7.13)
   and resolver cost repeats on every page/filter click.
7. **Do not** target vanilla `AbstractContainerScreen#renderSlot` etc. unless necessary — GL already
   mixes into it (`AbstractContainerScreenMixin`), and mixing into `TradeScreen`'s own methods is
   safer (GL does not).
8. **Mixin priority**: GL's config uses priority `1000`. If NitoriJS injects into a method GL also
   injects into (none of the trade methods today), set an explicit priority and test both load orders
   (lower priority values are applied later in Mixin's ordering; keep NitoriJS at a value that makes
   its redirects wrap GL's behaviour rather than be wrapped).
9. **Refmap**: GL's own method/field names are not obfuscated (they are mod members), so mixin
   targets on `TradeMenu`/`TradeScreen`/`ServerCharacterDialogManager`/`TradeOffer`/`TradeAttachment`
   need no SRG mapping; only descriptors' vanilla types go through the refmap. Still enable
   `remapRefMap` in dev runs (already in `build.gradle`).
10. **Compile classpath**: NitoriJS currently has only GL/KubeJS/Rhino/Architectury `compileOnly`
    (§8.9). Any hook body that calls into `TradeAttachment`, `GLMeta.TRADE.type()`, `DCVal`,
    `GensokyoLegacy.HANDLER`, or `PacketHandlerWithConfig` needs `l2library-2.5.7-slim.jar` and
    `l2serial-1.2.8.jar` on the compile classpath (`_src183/libs/` has both, and the modpack provides
    them at runtime).

## 8.8 Short checklist against `docs/DESIGN.md` §4.3

| DESIGN.md entry | Research verdict |
| --- | --- |
| `ServerCharacterDialogManagerMixin#getTradeOffers` @Inject RETURN setReturnValue | ✅ correct and sufficient as the single offer supply point (`:52`; single `return ans`) |
| `TradeMenuMixin#clickMenuButton` @Redirect `DatapackReg#get` | ✅ correct; call site `TradeMenu.java:177`; must be a redirect (return value feeds stock/canTrade) |
| `TradeMenuMixin` HEAD/RETURN ThreadLocal for the current player | ⚠️ probably unnecessary: a non-static `@Redirect` handler in a `@Mixin(TradeMenu.class)` can read `this.player` (public field, `TradeMenu.java:47`), and Mixin 0.8 lets a redirect handler declare the enclosing method's args appended. Keep the ThreadLocal only as a fallback if the build's Mixin version rejects both. |
| `TradeProviderMixin#open` @Inject RETURN | ✅ `TradeProvider.java:27-29` (instance `open()`), not the static `open(sp,ch)`; menu + `refreshOffers` already ran at that point |
| `TradeScreenMixin` client lookups | ⚠️ there are **two** `CodecRegistry.TRADE.get` sites in `TradeScreen`; the third runtime lookup is in `TradeMenu.clickMenuButton` (covered by the TradeMenu redirect). DESIGN.md's wording "renderLabels 2 处、renderTooltip 1 处" should read "renderLabels 1 + renderTooltip 1 + clickMenuButton 1" |
| `TradeOfferMixin#doTrade` @Inject RETURN | ✅ `TradeOffer.java:56`; post-only, cannot cancel |
| `QuestAttachmentMixin`, `ConversationMixin`, `GiftModuleMixin`, `YoukaiRestockShelfTaskMixin` | out of scope of this document (see `docs/research/rpg-and-content.md`); for the shelf hook the roll call sites are `MorichikaOfferData.rollPrice/rollStock` (`:16`, `:21`) called from `YoukaiRestockShelfTask.pickOffer` (`:115-119`) |
| "ManagedOfferHolder → 砍掉 4 个 mixin" | ✅ validated, with the caveat that `Holder` has **11 abstract methods** in 1.20.1 (§8.4), not just `unwrapKey`/`kind`/`equals` |
| "库存更新沿用 `TradeStatusToClient`（合成 id 天然兼容）" | ✅ `TradeData`/`TradeAttachment.data` are plain `ResourceLocation`-keyed; the packet takes an id |
| "未改动的原报价不下发" | ✅ original holders resolve from the registry on the client; only managed/modified ids need injection |
| "打开菜单到同步包到达之间有 1 帧左右" | ⚠️ avoidable by pushing definitions on login/reload instead of per-open (§8.5) |

## 8.9 Open questions for the Lead

1. **Scope of "new offer"**: is KubeJS `event.addOffer` v1 a must (route B), or is "modify shipped
   offers" (route C) + documented datapack JSON (route A) acceptable for v1? Route B is the only
   route that satisfies the DESIGN.md promise "作者零 datapack".
2. **New characters**: should scripts be able to open a trade menu on a character with zero shipped
   offers? Route B covers it (inject `getTradeOffers`), but the entity must still be a
   `YoukaiEntity` with `TalkModule`; for a non-GL entity the design would need a custom
   `MenuProvider` (out of scope).
3. **`restockTime = 0` semantics**: GL refills instantly at 0 (§7.1); DESIGN.md §3.3 documents 0 as
   "never refill". Decide: map 0 → own "no restock" logic in the resolver (and never write 0 into
   `TradeRecurrence`), or change the documented default. Recommend the former: emit
   `restockTime = Integer.MAX_VALUE` (or own stock layer) for "never".
4. **Sync channel vs GL handler**: reuse GL's `TradeStatusToClient`/`HANDLER` (needs l2library +
   l2serial `compileOnly`; keeps one channel, stock display free) or add a NitoriJS `SimpleChannel`
   for everything (cleaner but duplicate stock sync)? Recommend adding l2library/l2serial to
   `libs/` and reusing `TradeStatusToClient` for stock, own channel for definitions.
5. **`OfferSyncPacket` codec**: `TradeOffer.CODEC` + `RegistryOps` round-trip must be runtime-tested
   (§8.5). If it fails, fall back to a DTO.
6. **Server-side rejection feedback**: on any NitoriJS layer that can reject a trade after the client
   optimistically decremented, send a corrective `TradeStatusToClient` (§7.8).
7. **JEI**: do managed offers need JEI pages in v1? (B8; client definitions required.)
8. **Common/`client` mixin split**: `TradeScreen` mixins must be in the `client` section of
   `nitorijs.mixins.json`; `TradeMenu`/`TradeOffer`/`TradeProvider`/`ServerCharacterDialogManager`
   are common. Verify `mods.toml` `[[mixins]] config` matches (`nitorijs.mixins.json` already exists).
9. **Tests**: no runtime test harness is configured (MC deps are `compileOnly` only). The verification
   plan in DESIGN.md §6 is manual — add a "codec round-trip" unit test only if the build-setup work
   adds a test runtime.

---

# 9. Appendix A — signature index

`_src183/src/main/java/dev/xkmc/gensokyolegacy/…` (line = declaration line).

| Signature | File:line |
| --- | --- |
| `record TradeOffer(EntityType<?>, List<QuestCondition<?>>, ItemStack, TradeRecurrence, List<IngredientEntry>)` | `content/rpg/trade/TradeOffer.java:21` |
| `TradeOffer.CODEC`, `TradeOffer.HOLDER` | `TradeOffer.java:29`, `:37` |
| `OfferKind TradeOffer.kind()` | `TradeOffer.java:41` |
| `boolean TradeOffer.canTrade(Player)` | `TradeOffer.java:51` |
| `void TradeOffer.doTrade(ServerPlayer)` | `TradeOffer.java:56` |
| `int TradeOffer.coinCost()` (private) | `TradeOffer.java:63` |
| `ItemStack TradeOffer.toIcon(Holder<TradeOffer>)` | `TradeOffer.java:76` |
| `enum OfferKind { TRADE, BUYING, PROCESSING }` | `content/rpg/trade/OfferKind.java:9` |
| `record TradeRecurrence(int maxStock, int restockTime)` + `CODEC` | `TradeRecurrence.java:6`, `:8` |
| `class TradeData { int trades; long timestamp; }` | `TradeData.java:7` |
| `class TradeAttachment` + `CAPABILITY` | `TradeAttachment.java:20`, `:22` |
| `TradeData TradeAttachment.getData(ResourceLocation)` | `TradeAttachment.java:27` |
| `void TradeAttachment.replace(ResourceLocation, TradeData)` | `TradeAttachment.java:31` |
| `int TradeAttachment.getRemainingTrades(Player, Holder<TradeOffer>)` | `TradeAttachment.java:35` |
| `int TradeAttachment.getMaxTrades(Holder<TradeOffer>)` | `TradeAttachment.java:46` |
| `void TradeAttachment.onTrade(Player, Holder<TradeOffer>)` | `TradeAttachment.java:50` |
| `void TradeAttachment.onTradeAndSync(ServerPlayer, Holder<TradeOffer>)` | `TradeAttachment.java:57` |
| `record TradeStatusToClient(ResourceLocation, TradeData)` | `content/rpg/network/TradeStatusToClient.java:9` |
| `class CodecRegistry` / `Keys.TRADE` / `TRADE` / `CONDITION` | `content/rpg/core/CodecRegistry.java:20`, `:27`, `:40`, `:33` |
| condition registrations (13) | `CodecRegistry.java:54-66` |
| `class CodecRegistryInstance<T>` / `codec()` / `reg(String, Codec)` | `content/rpg/core/CodecRegistryInstance.java:18`, `:32`, `:48` |
| `record DatapackReg<T>(ResourceKey<Registry<T>>, Codec<T>)` / `onRegister` / `get` / `getAll` | `compat/l2lib/DatapackReg.java:17`, `:19`, `:24`, `:30` |
| `final class LenientRegistryFileCodec<E>` | `content/rpg/core/LenientRegistryFileCodec.java:17` |
| `interface GatedEntry` / `conditions()` / `match` | `content/rpg/core/GatedEntry.java:9`, `:11`, `:13` |
| `interface CharacterEntry` / `character()` | `content/rpg/core/CharacterEntry.java:5`, `:7` |
| `interface IngredientList` / `ingredients()` | `content/rpg/core/IngredientList.java:5`, `:7` |
| `record IngredientEntry(Ingredient, int, Optional<String>)` / `CODEC` / `getDesc` | `content/rpg/core/IngredientEntry.java:17`, `:23`, `:49` |
| `interface QuestCondition<T>` / `test` | `content/rpg/quest/QuestCondition.java:7`, `:9` |
| `record DailyChanceCondition(String salt, double chance)` / `CODEC` / `test` | `content/rpg/condition/DailyChanceCondition.java:16`, `:21`, `:32` |
| `class ServerCharacterDialogManager` / `MAP` / `clearCache` / `get` | `content/rpg/core/ServerCharacterDialogManager.java:20`, `:22`, `:24`, `:28` |
| `getAllMatching` / ctor / `offers` field | `ServerCharacterDialogManager.java:32`, `:44`, `:42` |
| `List<Holder<TradeOffer>> getTradeOffers(ServerPlayer, YoukaiEntity)` | `ServerCharacterDialogManager.java:52` |
| `List<IDialogHandle> getInitialConversation(ServerPlayer, YoukaiEntity)` | `ServerCharacterDialogManager.java:97` |
| `record TradeHandle(EntityType<?>)` / `open` | `content/rpg/handle/TradeHandle.java:19`, `:30` |
| `interface IDialogHandle` / `open` / `getQuest` | `content/rpg/handle/IDialogHandle.java:11`, `:27`, `:29` |
| `record ClientHandle(Component, @Nullable ResourceLocation)` | `content/rpg/handle/ClientHandle.java:17` |
| `class FirstDialogSession` / `open` / `click` | `content/ui/dialog/FirstDialogSession.java:28`, `:30`, `:82` |
| `abstract class DialogSession` / `id` / `activate` / `close` / `release` / `resolve` | `content/ui/dialog/DialogSession.java:17`, `:25`, `:39`, `:67`, `:75`, `:82` |
| `record DialogClickToServer(int session, int character, int index)` | `content/rpg/network/DialogClickToServer.java:10` |
| `record FirstDialogToClient(int session, int character, @Nullable Component body, ArrayList<ClientHandle>)` | `content/rpg/network/FirstDialogToClient.java:15` |
| `class TalkModule` / `interact` / `tickServer` / `delayTrade` / `closeDialog` / `beginTalking` / `ITalkMenu` | `content/entity/behavior/module/TalkModule.java:20`, `:44`, `:57`, `:87`, `:97`, `:105`, `:162` |
| `record TradeProvider(ServerPlayer, YoukaiEntity)` / `open(sp,ch)` / `open()` / `write` / `createMenu` | `content/ui/trade/TradeProvider.java:14`, `:18`, `:27`, `:31`, `:36` |
| `class TradeMenu` / ctor / `fromNetwork` / `create` | `content/ui/trade/TradeMenu.java:34`, `:75`, `:50`, `:62` |
| `TradeMenu.refreshOffers` / `getOffers` / `removed` / `clickMenuButton` | `TradeMenu.java:92`, `:116`, `:143`, `:151` |
| `TradeMenu.filterButtonId` / `getPage` / `getMaxPage` / `getFilter` / `isAvailable` / `getTradeSlots` / `getCharacter` | `TradeMenu.java:41`, `:197`, `:201`, `:205`, `:211`, `:215`, `:220` |
| `class TradeScreen` / ctor / `init` / `renderLabels` / `price` / `actionText` / `renderTooltip` | `content/ui/trade/TradeScreen.java:37`, `:90`, `:98`, `:145`, `:199`, `:237`, `:264` |
| `class TradeSlot` / `isHighlightable` / `allowModification` / `mayPickup` | `content/ui/trade/TradeSlot.java:7`, `:14`, `:19`, `:24` |
| `CoinPurse.coins` / `money` / `asCoins` / `split` / `pay` | `content/item/currency/CoinPurse.java:21`, `:31`, `:41`, `:52`, `:74` |
| `GLItems.COIN` / `COIN_STACK` / `COIN_STACK_VALUE` / `DC_OFFER` | `init/registrate/GLItems.java:103`, `:104`, `:105`, `:191` |
| `GLTagGen.CURRENCY` / tag generation | `init/data/GLTagGen.java:26`, `:199` |
| `GLMeta.TRADE` | `init/registrate/GLMeta.java:71` |
| `GLMisc.TRADE` (menu) | `init/registrate/GLMisc.java:35` |
| `GLPackets.create(int)` / `TradeStatusToClient` registration | `init/GLPackets.java:45`, `:68` |
| `GensokyoLegacy.HANDLER` / `attach` | `init/GensokyoLegacy.java:73`, `:115` |
| `GLMetaEventHandlers.reload` / `clearCache()` call | `event/GLMetaEventHandlers.java:39`, `:43` |
| `YoukaiAnim.SHOP_START/SHOP_END` / `play` | `content/entity/youkai/impl/YoukaiAnim.java:36`, `:37`, `:90` |
| `GeoYoukaiAnim.tradeIntroTicks` / `broadcastAnim` | `content/entity/youkai/impl/GeoYoukaiAnim.java:97`, `:190` |
| `YoukaiFlags.TRADING` / `getFlag` / `setFlag` | `content/entity/youkai/impl/YoukaiFlags.java:32`; `YoukaiBaseImpl.java:33`, `:41` |
| `NitoriEntity.tradeIntroTicks` = 45 | `content/entity/characters/nitori/NitoriEntity.java:101-103` |
| `InventoryMapper.testCached` / ctor / `test` / `consume` | `util/InventoryMapper.java:19`, `:52`, `:59`, `:88` |
| JEI `TRADE` type / `addRecipes` / catalyst | `compat/jei/GLJEIPlugin.java:40`, `:81`, `:104` |
| `TradeRecipeCategory` / `setRecipe` / `createRecipeExtras` / `getRegistryName` | `compat/jei/TradeRecipeCategory.java:26`, `:58`, `:71`, `:89` |
| `GLLang.Trade` enum | `init/data/GLLang.java:324` |
| `GLCommands` trade nodes / helpers | `content/command/GLCommands.java:261`, `:296`, `:382`, `:394`, `:968`, `:1145`, `:1310` |
| `ShelfBlock` / `useItemOn` / `onReplaced` | `content/block/deco/shelf/ShelfBlock.java:38`, `:66`, `:96` |
| `ShelfBlockEntity` / `set` / `withdraw` / `restock` / `flushDrops` / `getTitle` / `buy` | `content/block/deco/shelf/ShelfBlockEntity.java:23`, `:43`, `:99`, `:117`, `:130`, `:165`, `:169` |
| `MorichikaOfferData` / `DEFAULT` / `rollPrice` / `rollStock` | `content/block/deco/shelf/MorichikaOfferData.java:9`, `:14`, `:16`, `:21` |
| `YoukaiRestockShelfTask` / `checkExtraStartConditions` / `pickOffer` / `doRestock` | `content/entity/behavior/task/home/YoukaiRestockShelfTask.java:34`, `:67`, `:108`, `:151` |
| `HomeBlockKind.SHELF` / `HomeSearchUtil.isValidShelf` / `isEmptyShelf` | `content/attachment/home/core/HomeBlockKind.java:17`; `HomeSearchUtil.java:52`, `:60` |
| donation: `DonationBoxBlock.useItemOn` / `entityInside` | `content/block/deco/donation/DonationBoxBlock.java:142`, `:166` |
| donation: `DonationBoxBlockEntity.CREDIT_COST` / `coinsOf` / `insert` / `take` | `content/block/deco/donation/DonationBoxBlockEntity.java:49`, `:123`, `:150`, `:208` |
| donation: `DonationBoxData` / `pick` / `of` | `content/block/deco/donation/DonationBoxData.java:21`, `:47`, `:61` |
| treasure basket: `TreasureBasketBlock.useWithoutItem` / `TreasureBasketMenu` / `SLOTS` | `content/block/functional/treasure/TreasureBasketBlock.java:89`; `TreasureBasketMenu.java:26`; `TreasureBasketEffectData.java:31` |
| treasure tower: `TreasureTower.use` / `TreasureTowerManager.get` | `content/item/treasure/TreasureTower.java:48`; `TreasureTowerManager.java:45` |
| `NitoriWrenchItem` / `canRepair` / `use` | `content/item/tool/NitoriWrenchItem.java:44`, `:59`, `:79` |
| `WaterPistolItem` | `content/item/tool/WaterPistolItem.java:42` |
| `DevilScrollItem` | `content/item/devil/DevilScrollItem.java:51` |

---

# 10. Appendix B — full shipped offer catalogue

Generated from
`_src183/src/generated/resources/data/gensokyolegacy/gensokyolegacy/trade/**` (83 files; identical set
in `gensokyolegacy-1.0.8.3-1.20.1.jar`). `kind` reproduces `TradeOffer#kind()` exactly
(`CURRENCY = {gensokyolegacy:coin, minecraft:gold_ingot}`; result wins ties).

### `alice` (5 offers)

| offer id | kind | maxStock | restockTime | #cond | result |
| --- | --- | ---: | ---: | ---: | --- |
| `gensokyolegacy:alice/offer_doll` | TRADE | 1 | 24000 | 1 | `gensokyolegacy:doll` |
| `gensokyolegacy:alice/offer_doll_glove` | PROCESSING | 1 | 168000 | 1 | `gensokyolegacy:doll_glove` |
| `gensokyolegacy:alice/offer_doll_lance` | PROCESSING | 1 | 24000 | 1 | `gensokyolegacy:doll_lance` |
| `gensokyolegacy:alice/offer_mini_shield` | TRADE | 1 | 24000 | 1 | `gensokyolegacy:mini_shield` |
| `gensokyolegacy:alice/sell_mystical_thread` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |

### `marisa` (24 offers)

| offer id | kind | maxStock | restockTime | #cond | result |
| --- | --- | ---: | ---: | ---: | --- |
| `gensokyolegacy:marisa/offer_broom` | PROCESSING | 1 | 24000 | 1 | `gensokyolegacy:broom` |
| `gensokyolegacy:marisa/offer_explosive` | TRADE | 4 | 24000 | 1 | `gensokyolegacy:explosive_hexbrew_bottle` |
| `gensokyolegacy:marisa/offer_hakkero` | TRADE | 1 | 168000 | 2 | `gensokyolegacy:mini_hakkero` |
| `gensokyolegacy:marisa/offer_hyphae` | TRADE | 8 | 24000 | 1 | `gensokyolegacy:hyphae_hexbrew_bottle` |
| `gensokyolegacy:marisa/offer_miasma` | TRADE | 4 | 24000 | 0 | `gensokyolegacy:miasma_hexbrew_bottle` |
| `gensokyolegacy:marisa/offer_sealing_pot` | TRADE | 1 | 48000 | 1 | `gensokyolegacy:sealing_pot` |
| `gensokyolegacy:marisa/offer_shield` | TRADE | 8 | 24000 | 1 | `gensokyolegacy:shield_hexbrew_bottle` |
| `gensokyolegacy:marisa/offer_star_wand` | TRADE | 4 | 24000 | 2 | `gensokyolegacy:star_wand` |
| `gensokyolegacy:marisa/offer_starlight` | TRADE | 8 | 24000 | 1 | `gensokyolegacy:starlight_hexbrew_bottle` |
| `gensokyolegacy:marisa/offer_witch_fire` | TRADE | 4 | 12000 | 1 | `gensokyolegacy:witch_hexbrew_bottle` |
| `gensokyolegacy:marisa/offer_witch_leaping` | TRADE | 16 | 12000 | 1 | `gensokyolegacy:witch_hexbrew_bottle` |
| `gensokyolegacy:marisa/offer_witch_regen` | TRADE | 16 | 12000 | 1 | `gensokyolegacy:witch_hexbrew_bottle` |
| `gensokyolegacy:marisa/offer_witch_speed` | TRADE | 16 | 12000 | 1 | `gensokyolegacy:witch_hexbrew_bottle` |
| `gensokyolegacy:marisa/offer_witch_strength` | TRADE | 16 | 12000 | 1 | `gensokyolegacy:witch_hexbrew_bottle` |
| `gensokyolegacy:marisa/process_elixir` | PROCESSING | 16 | 24000 | 2 | `gensokyolegacy:hexbrew_elixir_bottle` |
| `gensokyolegacy:marisa/process_golden_apple` | PROCESSING | 1 | 24000 | 2 | `minecraft:enchanted_golden_apple` |
| `gensokyolegacy:marisa/sell_blaze_rod` | BUYING | 4 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:marisa/sell_dream_shroom` | BUYING | 10 | 24000 | 0 | `gensokyolegacy:coin` |
| `gensokyolegacy:marisa/sell_miasma_shroom` | BUYING | 8 | 24000 | 0 | `gensokyolegacy:coin` |
| `gensokyolegacy:marisa/sell_mod_shroom` | BUYING | 10 | 24000 | 0 | `gensokyolegacy:coin` |
| `gensokyolegacy:marisa/sell_nether_fungus` | BUYING | 4 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:marisa/sell_nether_wart` | BUYING | 4 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:marisa/sell_shroomlight` | BUYING | 4 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:marisa/sell_spider_eye` | BUYING | 4 | 24000 | 0 | `gensokyolegacy:coin` |

### `minamitsu` (1 offer)

| offer id | kind | maxStock | restockTime | #cond | result |
| --- | --- | ---: | ---: | ---: | --- |
| `gensokyolegacy:minamitsu/offer_anchor` | PROCESSING | 1 | 168000 | 1 | `gensokyolegacy:minamitsu_anchor` |

### `morichika` (18 offers)

| offer id | kind | maxStock | restockTime | #cond | result |
| --- | --- | ---: | ---: | ---: | --- |
| `gensokyolegacy:morichika/brew_golden_lotus_tea` | PROCESSING | 16 | 24000 | 1 | `gensokyolegacy:golden_lotus_tea` |
| `gensokyolegacy:morichika/offer_dagger_glove` | TRADE | 1 | 168000 | 1 | `gensokyolegacy:dagger_glove` |
| `gensokyolegacy:morichika/offer_gift_box` | TRADE | 16 | 24000 | 0 | `gensokyolegacy:gift_box` |
| `gensokyolegacy:morichika/offer_guide_book` | TRADE | 1 | 24000 | 1 | `patchouli:guide_book` |
| `gensokyolegacy:morichika/offer_koishi_hat` | TRADE | 1 | 168000 | 1 | `gensokyolegacy:koishi_hat` |
| `gensokyolegacy:morichika/offer_sekibanki_head` | TRADE | 1 | 168000 | 1 | `gensokyolegacy:sekibanki_head` |
| `gensokyolegacy:morichika/offer_strange_glasses` | TRADE | 1 | 24000 | 0 | `gensokyolegacy:strange_glasses` |
| `gensokyolegacy:morichika/sell_bread` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:morichika/sell_carrot` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:morichika/sell_cooked_beef` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:morichika/sell_cooked_chicken` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:morichika/sell_cooked_mutton` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:morichika/sell_cooked_porkchop` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:morichika/sell_leather` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:morichika/sell_potato` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:morichika/sell_wool` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:morichika/swap_coin_to_emerald` | TRADE | 16 | 24000 | 0 | `minecraft:emerald` |
| `gensokyolegacy:morichika/swap_emerald_to_coin_stack` | PROCESSING | 16 | 24000 | 0 | `gensokyolegacy:coin_stack` |

### `nazrin` (1 offer)

| offer id | kind | maxStock | restockTime | #cond | result |
| --- | --- | ---: | ---: | ---: | --- |
| `gensokyolegacy:nazrin/process_dowser` | PROCESSING | 1 | 24000 | 1 | `gensokyolegacy:dowser` |

### `nitori` (15 offers)

| offer id | kind | maxStock | restockTime | #cond | result |
| --- | --- | ---: | ---: | ---: | --- |
| `gensokyolegacy:nitori/buy_amethyst` | BUYING | 4 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/buy_andesite` | BUYING | 8 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/buy_blaze_rod` | BUYING | 8 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/buy_coal` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/buy_copper` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/buy_diorite` | BUYING | 8 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/buy_echo_shard` | BUYING | 4 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/buy_gold` | BUYING | 8 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/buy_iron` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/buy_redstone` | BUYING | 16 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/buy_slime_ball` | BUYING | 8 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/buy_smooth_stone` | BUYING | 4 | 24000 | 1 | `gensokyolegacy:coin` |
| `gensokyolegacy:nitori/sell_kappa_bento` | TRADE | 16 | 24000 | 0 | `gensokyolegacy:kappa_bento` |
| `gensokyolegacy:nitori/sell_nitori_wrench` | TRADE | 1 | 24000 | 0 | `gensokyolegacy:nitori_wrench` |
| `gensokyolegacy:nitori/sell_water_pistol` | TRADE | 1 | 24000 | 0 | `gensokyolegacy:water_pistol` |

### `reimu` (18 offers)

| offer id | kind | maxStock | restockTime | #cond | result |
| --- | --- | ---: | ---: | ---: | --- |
| `gensokyolegacy:reimu/gap_portal` | PROCESSING | 1 | 6000 | 1 | `gensokyolegacy:gap_portal` |
| `gensokyolegacy:reimu/offer_border_umbrella` | TRADE | 1 | 168000 | 1 | `gensokyolegacy:border_umbrella` |
| `gensokyolegacy:reimu/offer_heal_talisman` | TRADE | 16 | 24000 | 1 | `gensokyolegacy:heal_talisman` |
| `gensokyolegacy:reimu/offer_hydrophobic_talisman` | TRADE | 16 | 24000 | 1 | `gensokyolegacy:hydrophobic_talisman` |
| `gensokyolegacy:reimu/offer_lava_talisman` | TRADE | 16 | 24000 | 1 | `gensokyolegacy:lava_talisman` |
| `gensokyolegacy:reimu/offer_lucky_tea` | TRADE | 16 | 24000 | 1 | `gensokyolegacy:lucky_tea` |
| `gensokyolegacy:reimu/offer_shelter_talisman` | TRADE | 16 | 24000 | 1 | `gensokyolegacy:shelter_talisman` |
| `gensokyolegacy:reimu/offer_speed_talisman` | TRADE | 16 | 24000 | 1 | `gensokyolegacy:speed_talisman` |
| `gensokyolegacy:reimu/offer_talisman_pocket` | TRADE | 4 | 24000 | 1 | `gensokyolegacy:talisman_pocket` |
| `gensokyolegacy:reimu/sell_bread` | BUYING | 1 | 24000 | 2 | `gensokyolegacy:coin` |
| `gensokyolegacy:reimu/sell_chicken` | BUYING | 1 | 24000 | 2 | `gensokyolegacy:coin` |
| `gensokyolegacy:reimu/sell_gunpowder` | BUYING | 4 | 24000 | 2 | `gensokyolegacy:coin` |
| `gensokyolegacy:reimu/sell_paper` | BUYING | 16 | 24000 | 2 | `gensokyolegacy:coin` |
| `gensokyolegacy:reimu/sell_potato` | BUYING | 1 | 24000 | 2 | `gensokyolegacy:coin` |
| `gensokyolegacy:reimu/sell_redstone` | BUYING | 16 | 24000 | 2 | `gensokyolegacy:coin` |
| `gensokyolegacy:reimu/sell_salmon` | BUYING | 1 | 24000 | 2 | `gensokyolegacy:coin` |
| `gensokyolegacy:reimu/sell_string` | BUYING | 4 | 96000 | 2 | `gensokyolegacy:coin` |
| `gensokyolegacy:reimu/sell_wool` | BUYING | 4 | 96000 | 2 | `gensokyolegacy:coin` |

### `sakuya` (1 offer)

| offer id | kind | maxStock | restockTime | #cond | result |
| --- | --- | ---: | ---: | ---: | --- |
| `gensokyolegacy:sakuya/offer_iron_dagger` | PROCESSING | 16 | 24000 | 0 | `gensokyolegacy:iron_dagger` |

---

## Verification log (how the claims above were checked)

1. **Source reads** — every class/method/line quoted above was read from `_src183` (working tree at
   git `6ca3207`). Line numbers come from `grep -n` / numbered reads.
2. **Jar cross-check** — `gen…1.20.1.jar` contains all 83 trade JSONs and the expected class files;
   `javap -p -s` on `TradeOffer`, `TradeAttachment`, `TradeMenu`, `ServerCharacterDialogManager` from
   the jar matches the source declarations quoted.
3. **JSON statistics** — the per-character counts, kind split, stock/restock distributions, condition
   counts and the Appendix B catalogue were computed by parsing all 83 files
   (`data/gensokyolegacy/gensokyolegacy/trade/**`), reproducing `TradeOffer#kind()` in the script.
4. **1.20.1 vanilla contracts** — `Holder` (11 abstract methods) and
   `RegistryFileCodec.create`'s 2-arg overload passing `allowInline = true` were read from
   `javap -p -s` / `javap -c` on the 1.20.1 Minecraft jar in the local Gradle cache
   (`minecraft-merged-1.20.1`, mojmap-ish official names).
5. **Not verified at runtime** — nothing was executed in a game. Codec round-trips (§8.5),
   mixin refmap behaviour and the `Holder` implementation are compile-time/reasoning-only and are
   listed as manual verification items in `docs/DESIGN.md` §6.
