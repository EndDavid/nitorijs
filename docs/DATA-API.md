# NitoriJS 静态数据 API（`GLData`）

> 面向整合包作者。用 KubeJS `server_scripts` 直接写 GensokyoLegacy 的 **datapack registry** 与
> **l2library data map** JSON，不建 datapack、不写 Java。
>
> 适用版本：Minecraft **1.20.1** / Forge **47.4.28** / GensokyoLegacy **1.0.8.3** / KubeJS **2001.6.5**。
> 对应实现：`src/main/java/dev/endavid/nitorijs/api/data/`（`GLData` + 校验/转换辅助类）。
> 相关研究：`docs/research/rpg-and-content.md`（GL 侧全部 codec / 数据形状）、
> `docs/research/kubejs-api.md` §8（KubeJS 数据事件时序）。

---

## 0. 它是什么，和 `GL.trade` 有什么区别

`GLData` 是一个**纯静态方法门面**，由插件以 `BindingsEvent.add("GLData", GLData.class)` 只绑定给
**server_scripts**（startup / client 脚本里 `GLData` 是 `undefined`）。所有方法都必须在一个
`ServerEvents.highPriorityData(event => ...)` 回调里调用，并把 `event` 作为第一个参数：

```js
ServerEvents.highPriorityData(event => {
	GLData.tradeOffer(event, { ... });
});
```

它写的是**真正的数据文件**（KubeJS high-priority 虚拟数据包，路径见 §2），所以：

| | 静态数据（本 API） | 运行时 API（`GL.trade`，见 `docs/INTEGRATION.md`） |
|---|---|---|
| 载体 | datapack registry `gensokyolegacy:trade` / `dialog` / `dialog_starter` / `quest`，以及 l2 data map | 服务端内存里的一次性报价板 |
| 是否进 JEI | **是**：GL 的 `gensokyolegacy:trade` / `quest` JEI 分类直接读 registry | 否：动态报价只存在于当前对话/菜单 |
| 能否按玩家/世界状态变化 | 只有数据本身能表达的 gates（conditions） | 任意 JS 逻辑，按玩家/时间/其它 mod 状态实时决定 |
| 生效时机 | registry：**重新进入世界/重启服务器**；data map：`/reload`（见 §1.3） | `/reload` 后下一次触发即生效 |
| 典型用途 | 作者编写的"固定商品目录"、角色赠礼偏好、任务线、结构访客表 | 活动商店、随机库存、按任务进度改价、联动其它 mod |

**选择建议**：内容本身是策划好的固定数据 → 用 `GLData`（能被 JEI/`/gensokyo`/其它数据工具看到）；
需要运行时判断 → 用 `GL.trade` 事件。两者可以同时用：静态 offer 作为底表，运行时事件在它上面增删改。

---

## 1. 调用位置、生命周期与生效时机

### 1.1 正确写法

```js
// kubejs/server_scripts/nitorijs_static.js
ServerEvents.highPriorityData(event => {
	GLData.bedData(event, 'mypack:my_bed', { type: 'gensokyolegacy:kirisame_marisa' });
});
```

* 必须包在 `ServerEvents.highPriorityData` 里：`event` 是写入虚拟数据包的句柄（`DataPackEventJS`）。
* `event` 不能在回调外保存后使用。每个 emitter 都可以在同一个回调里调用任意多次。
* emitter 会**先校验后写**：非法输入抛出带字段名的 `IllegalArgumentException`，并同时写进 KubeJS
  服务端 console（`ConsoleJS.SERVER`）。不要用 `try/catch` 把错误吞掉——坏数据会拖垮整个 datapack
  registry 加载，早失败比进世界时崩更省事。
* 输出 JSON 在 KubeJS 的 **high-priority 虚拟数据包**里，和同一批 datapack 的解析处于同一次资源加载。

### 1.2 为什么 `highPriorityData` 能被 datapack registry 看到（已核对源码）

KubeJS 2001.6.5 在**创建资源管理器时**就注入虚拟包，然后才让 Minecraft 解析数据：

* 世界加载：`WorldLoader.PackConfig#createResourceManager` 被
  `dev.latvian.mods.kubejs.core.mixin.common.inject_resources.WorldLoaderPackConfigMixin` 注入 →
  `ServerScriptManager#wrapResourceManager(...)`；
* `/reload` 与服务器资源加载：`MinecraftServer` 的同类 mixin 包装 `CloseableResourceManager`。

`ServerScriptManager#wrapResourceManager` 的顺序是：建 `VirtualKubeJSDataPack(false)`（低优先级，放最前）、
原版/整合包 pack、`VirtualKubeJSDataPack(true)`（高优先级，放最后，**后者覆盖前者**）→ 建
`MultiPackResourceManager` → 执行 server_scripts → **post `lowPriorityData` / `highPriorityData`** →
返回包装后的 manager。随后 Minecraft 才用这个 manager 构建 `ReloadableServerResources` 与 datapack
registries（`RegistryDataLoader`）。所以高优先级数据与 datapack 本身**同批可见**，自定义 registry
（`gensokyolegacy:trade` 等）也能读到。源码位置：
`kubejs-2001/common/src/main/java/dev/latvian/mods/kubejs/server/ServerScriptManager.java`（`wrapResourceManager`）。

> 注意：这成立的前提是"资源管理器创建路径"。若别的 mod 完全绕过 `WorldLoader` / `MinecraftServer`
> 的资源加载（极少见），虚拟包不会被挂上，本 API 写的数据也就不会被读到。

### 1.3 生效时机（重要，最常被误解）

| 写入内容 | 生效时机 | 原因 |
|---|---|---|
| datapack registry：`trade`、`dialog`、`dialog_starter`、`quest` | **下一次世界/服务器加载** | Forge 1.20.1 的 `/reload` 只重建 `ReloadableServerResources`（配方/标签/战利品/数据监听器），不会再跑 `RegistryDataLoader`；registry 内容在加载世界时就固定了 |
| l2 data map：`gift_data`、`gift_preference`、`gift_dialog`、`default_dialog`、`character_config`、`structure_config`、`party_food`、`party_taste`、`bed_data`、`donation_box`、`morichika_offer` | `/reload` | 它们是 GL 注册的 reload listener（`AddReloadListenerEvent`），属于 `ReloadableServerResources` |
| 脚本本身 | `/reload` | KubeJS 重跑 `server_scripts`，虚拟包重建 |

因此调 registry emitter 的验证流程是：改脚本 → `./gradlew`/打包 → 启动游戏（或退出重进世界）→
检查 `/gensokyo trade ... info` 或 JEI；**只按 `/reload` 看不到新 registry 条目**。data map emitter
则可以 `/reload` 后立刻验证（例如重开对话看问候语、重开商店看货架价格）。

### 1.4 脚本执行时能拿到什么

`highPriorityData` 在 server_scripts 执行之后、datapack JSON 解析之前触发。此时：

* **可以**：读 `BuiltInRegistries`（物品/方块/实体/状态效果已注册完）、读 GL 的注册表常量、写 JSON。
* **不可以**：依赖世界/玩家/区块状态；`MinecraftServer` 还没有完整资源；不要在 emitter 里做游戏逻辑。
  `GLData` 自身只做"值 → JSON + 路径"的工作，不访问世界。

---

## 2. 命名、路径与覆盖规则

### 2.1 id 规则

* 所有 id 参数都接受 `namespace:path` 或省略命名空间的 `path`；省略时命名空间默认 **`nitorijs`**。
* 必须是合法 `ResourceLocation`：小写，字符 `[a-z0-9/._-]`。大写、空格、中文都会在调用点报错。
* registry emitter 的 id **就是数据项的 registry id**（也是命令/JEI 里看到的 id），例如
  `GLData.quest(event, 'nitorijs:marisa/lost_book', ...)` → `nitorijs:marisa/lost_book`。
* 普通 `GLData` 内容建议统一用 `nitorijs:` 命名空间，避免与 GL 自带内容冲突；覆盖 GL 的内容需要
  使用同名 namespace 见 §2.4。

### 2.2 datapack registry 文件路径

| registry | 写法 | 实际文件 |
|---|---|---|
| `gensokyolegacy:trade` | `GLData.tradeOffer(event, {id:'nitorijs:nitori/emerald', ...})` | `data/nitorijs/gensokyolegacy/trade/nitori/emerald.json` |
| `gensokyolegacy:dialog` | `GLData.dialog(event, 'nitorijs:marisa/gift/like', {...})` | `data/nitorijs/gensokyolegacy/dialog/marisa/gift/like.json` |
| `gensokyolegacy:dialog_starter` | `GLData.dialogStarter(event, 'nitorijs:marisa/chat', {...})` | `data/nitorijs/gensokyolegacy/dialog_starter/marisa/chat.json` |
| `gensokyolegacy:quest` | `GLData.quest(event, 'nitorijs:marisa/lost_book', {...})` | `data/nitorijs/gensokyolegacy/quest/marisa/lost_book.json` |

目录 `gensokyolegacy` 是 **registry 的命名空间**，不是数据项的命名空间；数据项命名空间取 id 的
`namespace` 部分（上例都是 `nitorijs`）。

### 2.3 l2 data map 文件路径与"命名空间陷阱"

```
data/nitorijs/gensokyolegacy_config/<mapName>/<key 的 namespace>/<key 的 path>.json
```

例：`GLData.giftPreference(event, 'gensokyolegacy:kirisame_marisa', {...})` →
`data/nitorijs/gensokyolegacy_config/gift_preference/gensokyolegacy/kirisame_marisa.json`。

**陷阱（已在 l2library 2.5.7 源码核对）**：GL 的数据 map 加载器
（`PacketHandlerWithConfig.ConfigReloadListener#apply`）会跳过文件命名空间既不是 `_` 开头、也
不是**已加载 mod id** 的文件。所以：

* 文件命名空间固定为 `nitorijs`（本模组的 mod id，已加载）——`GLData` 已经硬编码，脚本无需关心；
* 如果你手写 datapack，把文件放在 `data/mypack/gensokyolegacy_config/...` 会被**静默忽略**，
  必须用 `data/nitorijs/...`（或 `kubejs`、`gensokyolegacy` 等已加载 mod id）。

每个 emitter 调用写**独立文件**，文件里只有它自己的那一个 key：

```json
{
  "values": {
    "gensokyolegacy:kirisame_marisa": { "...": "..." }
  }
}
```

### 2.4 覆盖规则与顺序（HashMap 不确定性）

l2 数据 map 的所有文件按 `MAP_OVERWRITE` 合并：**同一个 key 以最后读到的文件为准**，不同 key 互不影响。
但"最后"取决于 reload 时文件 map 的迭代顺序（`HashMap` 顺序），**不是包优先级**。因此：

* 不同 key → 可以放心分开写；
* **同一个 key**（例如你既想改 GL 自带的 `gensokyolegacy:kirisame_marisa` 的 gift preference）→
  只在一个文件里写完整值，不要两个文件抢同一个 key；
* data map 是**整值覆盖**、不是深合并：改 `structure_config` 里某结构的 `visitors` 时必须把
  `entities` / `house` / `interior` 一起重写（这些字段 emitter 也强制要求）。

重复调用同一个 emitter、同一个 id → 写到**同一个文件**，后一次覆盖前一次（脚本内顺序确定），
不会产生重复条目。

### 2.5 语言文本

对话/任务里的 `text`、`title`、`description` 都是**翻译键**（`Component.translatable`），不是字面量。
两种方式提供翻译：

```js
// kubejs/client_scripts/nitorijs_lang.js
ClientEvents.lang('zh_cn', event => {
	event.add('nitorijs:quest/lost_book/title', '遗失的书');
	event.add('nitorijs:quest/lost_book/desc', '魔理沙把借来的书弄丢了。');
});
```

或做成资源包（`assets/<ns>/lang/*.json`）。GL 自带的对话同理，只是它们的键在
`assets/gensokyolegacy/lang/` 里。

---

## 3. Emitter 参考

通用约定：第一个参数是 `event`；id 参数按 §2.1 校验；对象参数里的字段名必须与下文一致。
所有 emitter 返回 `void`；写入成功只记 debug 日志。同一 id 重复写是幂等的（覆盖同一文件），
`/reload` 重跑脚本不会累积重复条目。

| 方法 | 写入目标 | key 类型 |
|---|---|---|
| `tradeOffer(event, spec)` / `tradeOffers(event, specs)` | registry `gensokyolegacy:trade` | `id` 字段 |
| `dialog(event, id, obj)` | registry `gensokyolegacy:dialog` | dialog id |
| `dialogStarter(event, id, obj)` | registry `gensokyolegacy:dialog_starter` | starter id |
| `quest(event, id, obj)` | registry `gensokyolegacy:quest` | quest id |
| `giftData(event, itemId, obj)` | data map `gift_data` | 物品 id |
| `giftPreference(event, characterId, obj)` | data map `gift_preference` | 实体类型 id |
| `giftDialog(event, characterId, obj)` | data map `gift_dialog` | 实体类型 id |
| `defaultDialog(event, characterId, obj)` | data map `default_dialog` | 实体类型 id |
| `characterConfig(event, characterId, obj)` | data map `character_config` | 实体类型 id |
| `structureConfig(event, structureId, obj)` | data map `structure_config` | 结构 id |
| `partyFood(event, blockId, obj)` | data map `party_food` | 方块 id |
| `partyTaste(event, entityId, obj)` | data map `party_taste` | 实体类型 id |
| `partyGift(event, entityId, obj)` | loot table `party_gift/<path>` | 实体类型 id |
| `partyGiftDefault(event, obj)` | loot table `party_gift/default` | — |
| `bedData(event, blockId, obj)` | data map `bed_data` | 方块 id |
| `donationBox(event, blockId, obj)` | data map `donation_box` | 方块 id |
| `morichikaOffer(event, itemId, obj)` | data map `morichika_offer` | 物品 id |
| `dataMap(event, mapName, id, obj)` | 任意 data map | 由 map 决定 |

### 3.1 `tradeOffer(event, spec)` / `tradeOffers(event, specs)`

写 `gensokyolegacy:trade`。`tradeOffers` 接受数组、`{offers:[...]}`、或单个对象（逐个转调 `tradeOffer`）。

脚本友好形状：

```js
{
  id: 'nitorijs:nitori/emerald',                 // 必填，registry id（JEI/命令用）
  character: 'gensokyolegacy:kawashiro_nitori',  // 必填，实体类型 id
  output: Item.of('minecraft:emerald', 4),       // 必填：玩家得到什么
  inputs: [                                      // 选填：玩家付出什么（可为空 = 白送）
    '16x minecraft:coal',                        // 字符串支持 'Nx id' / 'id xN' / '#tag'
    { item: 'minecraft:iron_ingot', count: 8 },
    { tag: 'forge:ingots/iron', count: 4 },
  ],
  coin: 6,                                       // 选填：等价于再加一条 gensokyolegacy:coin 输入
  stock: 16,                                     // 选填，默认 1（recurrence.maxStock）
  restockTime: 24000,                            // 选填，默认 24000 tick（1 天；0 = 立即补货）
  conditions: [                                  // 选填，默认 []
    { type: 'gensokyolegacy:self_reputation', reputation: 50 }
  ]
}
```

`output` 接受：字符串（`'minecraft:diamond'`、`'4x minecraft:diamond'`）、`Item.of(...)`、或对象
`{item:'...', count:3}` / `{id:'minecraft:diamond', Count:3, tag:{...}}`。

> 静态 `tradeOffer` 的 `result` 只有**一个** ItemStack；多原料写在 `inputs` 数组里已经支持，
> 但**多产出需要运行期 `GL.trade` 的 `outputs`**（见 `RUNTIME-API.md` §4）。GL 的 datapack trade
> 数据模型本身只有一个 result，静态表无法在不改 GL 代码的情况下一次给多件不同物品。

写出的实际 JSON（codec 形状，和 GL 自带 trade 完全一致）：

```json
{
  "character": "gensokyolegacy:kawashiro_nitori",
  "conditions": [{ "type": "gensokyolegacy:self_reputation", "reputation": 50 }],
  "ingredients": [
    { "count": 16, "item": "minecraft:coal" },
    { "count": 6, "item": "gensokyolegacy:coin" }
  ],
  "recurrence": { "maxStock": 16, "restockTime": 24000 },
  "result": { "Count": 4, "id": "minecraft:emerald" }
}
```

注意：

* `result` 的 `Count` 由 emitter 补齐；数量上限 99（`ItemStack.CODEC` 的限制）。
* 静态 ingredient **不支持物品 NBT**（`IngredientEntry` 没有 NBT 字段）；带 NBT 的堆会明确报错，
  请改用 item/tag id。
* `conditions` 里的元素必须是带 `type` 的 condition 对象；可用类型见
  `docs/research/rpg-and-content.md` §2.3（`self_reputation`、`has_quest_completed`、`has_item`、
  `daily_chance`、`missing_tower_near` 等）。
* 静态 offer 会出现在 GL 的 JEI `gensokyolegacy:trade` 分类里，也能被
  `/gensokyo trade <player> <offerId> info|restock` 管理。

### 3.2 `dialog(event, id, obj)`

写 `gensokyolegacy:dialog`，只用于**需要在树外按 id 引用**的对话（最典型是 `gift_dialog` 的三条
赠礼反应）。普通对话请内联在 starter/quest 里。

```js
GLData.dialog(event, 'nitorijs:marisa/gift/like', {
	text: 'nitorijs:marisa/gift/like/text',           // 必填，翻译键
	options: [                                        // 必填，选项对象数组
		{ type: 'gensokyolegacy:simple', text: 'nitorijs:bye', actions: [], conditions: [] }
	],
	animations: ['dialog_like']                       // 选填；省略时随机播放她的 talk 片段
});
```

`animations` 取值是 `YoukaiAnim` 的 trigger：`dialog_greet`、`dialog_talk_01`..`05`、`dialog_think`、
`dialog_agree`、`dialog_decline`、`dialog_confused`、`dialog_like`、`dialog_dislike` 等（未知值会被
静默忽略，不会崩）。

### 3.3 `dialogStarter(event, id, obj)`

写 `gensokyolegacy:dialog_starter`，即角色话题列表里的一条（问候/闲聊/任务入口）。

```js
GLData.dialogStarter(event, 'nitorijs:marisa/chat_book', {
	character: 'gensokyolegacy:kirisame_marisa',   // 必填
	conditions: [{ type: 'gensokyolegacy:home_bound' }],
	text: 'nitorijs:marisa/chat_book/starter',     // 玩家选项文本；override 时可省略
	weight: 100,                                   // 默认 1；惯例 1/30/100/1000
	override: false,                               // true = 覆盖整场对话，不参与权重抽取
	dialog: {                                      // 必填：对话对象（text+options）或 dialog registry id
		text: 'nitorijs:marisa/chat_book/npc',
		options: [
			{ type: 'gensokyolegacy:simple', text: 'nitorijs:bye', actions: [], conditions: [] }
		]
	}
});
```

`override: true` 适合"一见面就强制发生"的剧情（GL 自带用法是还礼）；它需要 `GiftReturnCondition`
之类的条件精确控制，否则会一直抢占对话。

### 3.4 `quest(event, id, obj)`

写 `gensokyolegacy:quest`。三个对话字段是 `DialogOption`（带 `type` 的选项对象），**不能**直接写
dialog registry id；对话树内联在选项的 `next` 里。

```js
GLData.quest(event, 'nitorijs:marisa/lost_book', {
	character: 'gensokyolegacy:kirisame_marisa',
	conditions: [{ type: 'gensokyolegacy:has_quest_completed', quest: 'gensokyolegacy:marisa/first_mushroom' }],
	title: 'nitorijs:quest/lost_book/title',        // 必填，翻译键
	description: 'nitorijs:quest/lost_book/desc',   // 必填，翻译键
	// recurrence: { cooldown: 24000 },             // 选填；给了就是可重复任务
	requirements: {                                 // 必填；key 会显示在任务页
		'a-books': {
			type: 'gensokyolegacy:submit_item',
			ingredients: [{ item: 'minecraft:book', count: 4 }]
		}
	},
	rewards: [                                      // 必填
		{ type: 'gensokyolegacy:exp', point: 40 },
		{ type: 'gensokyolegacy:reputation', reputation: 10, soft_cap: 300, cap_increase: 10, max_cap: 300 }
	],
	initialDialog: {                                // 必填：话题列表上的入口选项
		type: 'gensokyolegacy:simple',
		text: 'nitorijs:quest/lost_book/start',
		actions: [],
		conditions: [],
		next: {
			text: 'nitorijs:quest/lost_book/start/npc',
			options: [
				{ type: 'gensokyolegacy:simple', text: 'nitorijs:quest/lost_book/accept',
				  actions: [{ type: 'gensokyolegacy:start_quest' }], conditions: [] },
				{ type: 'gensokyolegacy:simple', text: 'nitorijs:bye', actions: [], conditions: [] }
			]
		}
	},
	followUpDialog: {                               // 必填：任务进行中的话题
		type: 'gensokyolegacy:simple',
		text: 'nitorijs:quest/lost_book/follow',
		actions: [], conditions: [],
		next: { text: 'nitorijs:quest/lost_book/follow/npc',
		        options: [{ type: 'gensokyolegacy:simple', text: 'nitorijs:bye', actions: [], conditions: [] }] }
	},
	completionDialog: {                             // 必填：可交付时的话题
		type: 'gensokyolegacy:simple',
		text: 'nitorijs:quest/lost_book/complete',
		actions: [], conditions: [],
		next: { text: 'nitorijs:quest/lost_book/complete/npc',
		        options: [{ type: 'gensokyolegacy:simple', text: 'nitorijs:quest/lost_book/handover',
		                    actions: [{ type: 'gensokyolegacy:complete_quest' }], conditions: [] }] }
	}
});
```

可用 requirement / reward / action / condition 类型与字段见 `docs/research/rpg-and-content.md` §1.2、§2.3–§2.5。

### 3.5 赠礼 data map

| emitter | map | key | 必填字段 | 默认值 |
|---|---|---|---|---|
| `giftData(event, itemId, obj)` | `gift_data` | 物品 id | `favor`, `type` | `cooldown: 1000` |
| `giftPreference(event, characterId, obj)` | `gift_preference` | 实体类型 id | 无（`preference`/`override` 默认 `{}`） | — |
| `giftDialog(event, characterId, obj)` | `gift_dialog` | 实体类型 id | `like`, `neutral`, `dislike` | `threshold: 0`；`threshold > 0` 时必须给 `returnTable` |

```js
GLData.giftData(event, 'minecraft:emerald', { favor: 4, cooldown: 1000, type: 'COLLECTION' });

GLData.giftPreference(event, 'gensokyolegacy:kirisame_marisa', {
	preference: { BOOK: 2.0, MAGIC: 1.5, FROG: 0.0 },  // GiftType: TOY/FOOD/DRINK/ALCOHOL/BOOK/MAGIC/COLLECTION/TOOL/FROG
	override: { 'minecraft:emerald': 3.0 }             // 单物品覆盖，优先级最高；0 = 拒收
});

GLData.giftDialog(event, 'gensokyolegacy:kirisame_marisa', {
	like: 'nitorijs:marisa/gift/like',       // 需先用 GLData.dialog 写进 dialog registry
	neutral: 'nitorijs:marisa/gift/neutral',
	dislike: 'nitorijs:marisa/gift/dislike',
	threshold: 12,                            // 攒够多少 favor 触发还礼；0 = 不还礼（>0 时 returnTable 必填）
	returnTable: 'gensokyolegacy:gift_return/kirisame_marisa'  // 选填，loot table
});
```

注意：`gift_preference` / `gift_dialog` 都是**整条记录覆盖**（一个实体一行）；同一个角色不要分成两个
文件写，否则会互相覆盖且顺序不确定。

### 3.6 角色标签 / 家

```js
GLData.defaultDialog(event, 'gensokyolegacy:kirisame_marisa', {
	greeting: 'nitorijs:marisa/greeting',          // 必填
	visitGreeting: 'nitorijs:marisa/visit',        // 选填，默认 ""
	partyGreeting: 'nitorijs:marisa/party',        // 选填，默认 ""
	trade: 'nitorijs:marisa/trade'                 // 选填，默认 ""
});

GLData.characterConfig(event, 'gensokyolegacy:kirisame_marisa', {
	structure: 'gensokyolegacy:marisa_house',      // 必填
	discardTime: 6000,                             // 选填
	respawnTime: 12000,                            // 选填
	wanderRadius: 12,                              // 选填
	noPlayerVanishTime: 30                         // 选填
});
```

空字符串对 `default_dialog` 有意义：表示"该场景没有专属台词，回退到上一级"（见
`docs/research/rpg-and-content.md` §1.3）。

### 3.7 `structureConfig(event, structureId, obj)`

写 `gensokyolegacy:structure_config`（家的房间图 / 访客表）。这是 GL 最复杂的数据，**整值覆盖**：

```js
GLData.structureConfig(event, 'gensokyolegacy:marisa_house', {
	entities: ['gensokyolegacy:kirisame_marisa'],       // 必填
	house: [[1, 1, 12, 15, 12, 24],                     // 必填：[minX,minY,minZ,maxX,maxY,maxZ]
	        [16, 1, 7, 28, 12, 24]],
	interior: { /* 从 GL 生成的 structure_config 原样复制 */ }, // 必填
	visitors: {                                         // 选填
		'gensokyolegacy:alice_margatroid': { chance: 0.2, minStay: 2400, maxStay: 3600 },
		'gensokyolegacy:kawashiro_nitori': { chance: 0.3, minStay: 2400, maxStay: 6000 }
	},
	rooms: [],                                          // 选填
	// outsideBlock / primaryFix / wouldFix：选填，block tag id
	primaryFix: 'gensokyolegacy:structure_fix/marisa_house/primary',
	wouldFix: 'gensokyolegacy:structure_fix/marisa_house/would_fix'
});
```

实践建议：想改某个结构的访客，先把 GL 的 `data/gensokyolegacy/gensokyolegacy_config/structure_config/main.json`
里该结构的完整值抄过来，再改 `visitors`，不要试图只写 `visitors`。房间图/节点是否合法可用 GL 仓库的
`tools/checkconfig.py` 校验。

### 3.8 宴会 data map

```js
GLData.partyFood(event, 'minecraft:cake', { appeal: 30 });   // appeal 必填

// party_taste 是宴会"可邀请名单"：没有条目的角色永远不会来。
GLData.partyTaste(event, 'gensokyolegacy:kirisame_marisa', {
	weight: 100,          // 必填
	minReputation: 0,     // 必填
	minAppeal: 50,        // 必填
	// 以下选填，默认：maxReputation=minReputation, repBonus=0.5, maxAppeal=minAppeal,
	// fulfillment=20, hungrySeat=60, fullSeat=160, leaveChance=0.05, repGain=0.05
	maxReputation: 200, maxAppeal: 300, repBonus: 1.0, repGain: 0.05
});
```

#### 3.8.1 宴会赠礼（`party_gift` loot table）

GL 的“宴会赠礼”不是 data map，而是**每个角色一份战利品表**：
`data/<实体命名空间>/loot_tables/party_gift/<实体 path>.json`，表内每个 pool 是一条吸引力档位，
条件为 `gensokyolegacy:appeal_consumed` 的 `min`/`max`，每次离席只抽 1 件。没有自己表的角色使用
`gensokyolegacy:party_gift/default` 兜底。KubeJS 里手写整份 loot table 很容易写错，用这个 emitter：

```js
// 保留河城荷取原版四档结构：改一档 + 保一档 + 两档追加
// 官方原表：0–49 star_flower 100%；50–199 kappa_bento 50%/tengu_sake 25%/ghost_sake 25%；
//           200–499 nitori_wrench 100%；500+ water_pistol 100%
GLData.partyGift(event, 'gensokyolegacy:kawashiro_nitori', {
	tiers: [
		// ① 改：原版 star_flower 100% → 苹果
		{ min: 0, max: 50, gifts: [
			{ item: 'minecraft:apple', weight: 1 }
		] },
		// ② 不变：原版三件套及权重
		{ min: 50, max: 200, gifts: [
			{ item: 'gensokyolegacy:kappa_bento', weight: 20 },
			{ item: 'gensokyolegacy:tengu_sake', weight: 10 },
			{ item: 'gensokyolegacy:ghost_sake', weight: 10 }
		] },
		// ③ 追加：赠礼包，扳手 + 铁锭都掉（bundle: true）
		{ min: 200, max: 500, bundle: true, gifts: [
			{ item: 'gensokyolegacy:nitori_wrench' },
			{ item: 'minecraft:iron_ingot' }
		] },
		// ④ 追加：原版水枪/钻石二选一（省略 max = 最高档开口）
		{ min: 500, gifts: [
			{ item: 'gensokyolegacy:water_pistol', weight: 10 },
			{ item: 'minecraft:diamond', weight: 5 }
		] }
	]
});

// 选填：覆盖所有“没有自己赠礼表”的角色的兜底表
// GLData.partyGiftDefault(event, {
// 	tiers: [{ min: 0, gifts: [{ item: 'minecraft:apple', weight: 1 }] }]
// });
```

> 上面的官方原表只是注释说明：示例演示了**替换一档、保留一档、赠礼包、二选一**，不会把
> 原版扳手/水枪整档删掉。
>
> - 普通 tier 内多个 gift 是**按 `weight` 竞争、只抽 1 件**（原物品中奖率会按比例下降）。
> - tier 加 `bundle: true` 后，该档的 `gifts` **全部发放**（NitoriJS 的 `PartyGiftMixin` 会把 loot
>   表返回的所有 stack 都掉出来）；bundle 档内的 `weight` 不作为概率。
> - 非 bundle 档仍然只掉 1 件。

- 表 id 由实体 id 决定，**不需要手写文件路径**；`/reload` 生效（战利品表是 reload listener）。
- 每个 tier 的 `gifts` 至少 1 条；`item` / `tag` 二选一（tag 写 `#ns:path` 或 `ns:path` 均可）。
- 默认每档只掉 1 件；tier 加 `bundle: true` 则整档全部发放（多物品赠礼）。
- 档位之间的空隙意味着该吸引力区间**不会掉礼物**；一般应像官方表一样连续覆盖到最高档。

### 3.9 床 / 赛钱箱 / 货架

```js
GLData.bedData(event, 'mypack:my_bed', { type: 'gensokyolegacy:kirisame_marisa' });

GLData.donationBox(event, 'gensokyolegacy:donation_box', {
	structure: 'gensokyolegacy:hakurei_shrine',        // 必填
	effects: [                                          // 必填，至少一条，权重抽取
		{ effect: 'minecraft:resistance', level: 1, weight: 1 },
		{ effect: 'gensokyolegacy:looting', level: 1, weight: 1 }
	]
});

GLData.morichikaOffer(event, 'minecraft:emerald', {
	minPrice: 8, maxPrice: 16, minStock: 1, maxStock: 3   // 四个都必填
});
```

### 3.10 `dataMap(event, mapName, id, obj)`（通用逃生口）

未来 GL 新增 data map 时使用；不做 per-map 字段校验，只校验 map 名、id、值对象：

```js
GLData.dataMap(event, 'gift_data', 'minecraft:emerald', { favor: 4, cooldown: 1000, type: 'COLLECTION' });
```

已知 map 名以 §1.3 表格为准；`<mapName>` 只允许 `[a-z0-9_]`。

---

## 4. 校验与错误

`GLData` 在写入前做以下检查，失败**抛异常并写 KubeJS 服务端 console**：

1. `event` 非空（只能在高优先级数据事件里调用）；
2. id 合法（§2.1）、实体/物品/方块/状态效果 id 必须已在注册表里存在
   （结构 id、loot table id、dialog registry id 此时**尚未加载**，只校验格式，存在性由加载期决定）；
3. 必填字段存在、类型正确、数值范围合法（数量 ≥ 1、价格/几率区间、`chance`/`leaveChance` 在 0–1 等）；
4. 多态对象必须带 `type`（option / condition / requirement / reward），防止写出必然解析失败的 JSON；
5. 物品数量 1–99、静态 ingredient 不允许 NBT；
6. trade 的 `id`/`character`/`output` 必填，`inputs` 与 `coin` 至少能构成合法输入（允许空 = 赠送）。

**不会**被校验的：`structure` 是否存在、loot table 是否存在、`gift_dialog` 引用的 dialog id 是否存在、
tag 的成员。这些都能在加载/运行时才确定；写法错误会在 server log 里以 GL 的 registry 错误出现。

---

## 5. 完整示例脚本

`kubejs/server_scripts/nitorijs_static.js`：

```js
// 1) 静态商品：荷取的宝石收购 + 魔理沙的刷子货架
ServerEvents.highPriorityData(event => {
	GLData.tradeOffers(event, [
		{
			id: 'nitorijs:nitori/emerald',
			character: 'gensokyolegacy:kawashiro_nitori',
			output: '4x minecraft:emerald',
			inputs: ['16x minecraft:coal'],
			stock: 8,
			restockTime: 24000,
			conditions: [{ type: 'gensokyolegacy:self_reputation', reputation: 50 }]
		},
		{
			id: 'nitorijs:nitori/diamond',
			character: 'gensokyolegacy:kawashiro_nitori',
			output: 'minecraft:diamond',
			coin: 12,
			stock: 4,
			restockTime: 24000
		}
	]);

	// 2) 一条带完整三阶段对话的任务
	GLData.quest(event, 'nitorijs:marisa/lost_book', {
		character: 'gensokyolegacy:kirisame_marisa',
		title: 'nitorijs:quest/lost_book/title',
		description: 'nitorijs:quest/lost_book/desc',
		conditions: [{ type: 'gensokyolegacy:has_quest_completed', quest: 'gensokyolegacy:marisa/first_mushroom' }],
		requirements: {
			'a-books': { type: 'gensokyolegacy:submit_item', ingredients: [{ item: 'minecraft:book', count: 4 }] }
		},
		rewards: [
			{ type: 'gensokyolegacy:exp', point: 40 },
			{ type: 'gensokyolegacy:reputation', reputation: 10, soft_cap: 300, cap_increase: 10, max_cap: 300 }
		],
		initialDialog: {
			type: 'gensokyolegacy:simple', text: 'nitorijs:quest/lost_book/start', actions: [], conditions: [],
			next: {
				text: 'nitorijs:quest/lost_book/start/npc',
				options: [
					{ type: 'gensokyolegacy:simple', text: 'nitorijs:quest/lost_book/accept',
					  actions: [{ type: 'gensokyolegacy:start_quest' }], conditions: [] },
					{ type: 'gensokyolegacy:simple', text: 'nitorijs:quest/lost_book/decline', actions: [], conditions: [] }
				]
			}
		},
		followUpDialog: {
			type: 'gensokyolegacy:simple', text: 'nitorijs:quest/lost_book/follow', actions: [], conditions: [],
			next: {
				text: 'nitorijs:quest/lost_book/follow/npc',
				options: [{ type: 'gensokyolegacy:simple', text: 'nitorijs:bye', actions: [], conditions: [] }]
			}
		},
		completionDialog: {
			type: 'gensokyolegacy:simple', text: 'nitorijs:quest/lost_book/complete', actions: [], conditions: [],
			next: {
				text: 'nitorijs:quest/lost_book/complete/npc',
				options: [{
					type: 'gensokyolegacy:simple', text: 'nitorijs:quest/lost_book/handover',
					actions: [{ type: 'gensokyolegacy:complete_quest' }], conditions: []
				}]
			}
		}
	});

	// 3) 赠礼：先写三条反应对话，再写角色的 gift_dialog / gift_preference
	const who = 'gensokyolegacy:kirisame_marisa';
	const giftKey = (side) => 'nitorijs:marisa/gift/' + side;
	['like', 'neutral', 'dislike'].forEach(side => {
		GLData.dialog(event, giftKey(side), {
			text: giftKey(side) + '/text',
			options: [{ type: 'gensokyolegacy:simple', text: 'nitorijs:bye', actions: [], conditions: [] }],
			animations: [side === 'like' ? 'dialog_like' : side === 'dislike' ? 'dialog_dislike' : 'dialog_agree']
		});
	});
	GLData.giftDialog(event, who, {
		like: giftKey('like'),
		neutral: giftKey('neutral'),
		dislike: giftKey('dislike'),
		threshold: 12,
		returnTable: 'gensokyolegacy:gift_return/kirisame_marisa'
	});
	GLData.giftPreference(event, who, {
		preference: { BOOK: 2.0, MAGIC: 1.5, ALCOHOL: 2.0, FROG: 0.0 },
		override: { 'minecraft:emerald': 3.0 }
	});
	GLData.giftData(event, 'minecraft:emerald', { favor: 4, type: 'COLLECTION' });

	// 4) 角色问候 + 家 + 访客 + 宴会口味 + 床/赛钱箱/货架
	GLData.defaultDialog(event, who, {
		greeting: 'nitorijs:marisa/greeting',
		trade: 'nitorijs:marisa/trade'
	});
	GLData.characterConfig(event, who, { structure: 'gensokyolegacy:marisa_house' });
	GLData.partyTaste(event, who, { weight: 100, minReputation: 0, minAppeal: 50 });
	GLData.partyFood(event, 'minecraft:cake', { appeal: 30 });
	GLData.bedData(event, 'gensokyolegacy:marisa_bed', { type: who });
	GLData.donationBox(event, 'gensokyolegacy:donation_box', {
		structure: 'gensokyolegacy:hakurei_shrine',
		effects: [{ effect: 'minecraft:resistance', level: 1, weight: 1 }]
	});
	GLData.morichikaOffer(event, 'minecraft:emerald', {
		minPrice: 8, maxPrice: 16, minStock: 1, maxStock: 3
	});
});
```

翻译（`kubejs/client_scripts/nitorijs_lang.js`，按需补全）：

```js
ClientEvents.lang('zh_cn', event => {
	event.add('nitorijs:marisa/gift/like/text', '嚯，你挺懂我嘛！');
	event.add('nitorijs:marisa/gift/neutral/text', '谢啦，那我收下了。');
	event.add('nitorijs:marisa/gift/dislike/text', '呃，这东西我用不上，你留着吧。');
	event.add('nitorijs:quest/lost_book/title', '遗失的书');
	event.add('nitorijs:quest/lost_book/desc', '魔理沙把借来的书弄丢了，帮她找回来。');
});
```

---

## 6. 与运行时 API 的边界（再强调一次）

* **静态**：`GLData.*` 写 registry/data map；世界加载/`/reload` 时生效（见 §1.3）；进 JEI、可被命令查询。
* **运行时**：`GL.trade`（见 `docs/INTEGRATION.md`）在每次打开商店时按玩家实时构造报价板；不进 JEI；
  `/reload` 后立即生效；不能写 JSON，也不应该尝试写。
* 不要用 `GLData` 复制 `GL.trade` 的能力：条件复杂、要读玩家状态、要随机/联动其它 mod 的报价 → `GL.trade`。
  固定目录、需要 JEI 展示、希望 `/gensokyo` 能直接管理的报价 → `GLData`。
* 同样地，`GLData` 不负责配方/标签/战利品/世界生成：那几类请用 KubeJS 自己的
  `ServerEvents.recipes` / `ServerEvents.tags` / `ServerEvents.genericLootTables` / `ServerEvents.highPriorityData`
  （自己拼 `data/nitorijs/...` 路径）。

---

## 7. 排错清单

| 现象 | 可能原因 |
|---|---|
| 进世界时 `Failed to parse ... gensokyolegacy:trade/...` | 字段拼错/必填缺失。`GLData` 会先拦；若绕过 emitter 手写 JSON 则看 registry id |
| 脚本运行但游戏里看不到内容 | registry 条目只按 §1.3 在世界加载时生效；确认已退出重进/重启，而不是只 `/reload` |
| `unknown entity type` / `unknown item` | id 拼错，或对应 mod 未加载；`GLData` 用 `BuiltInRegistries` 校验 |
| 数据 map 完全不生效 | 文件命名空间不是已加载 mod id（本 API 固定写 `nitorijs`，手写 JSON 时注意）；或只 `/reload` 了 registry 类内容 |
| 同一个角色/结构的效果时好时坏 | 两个文件/两次调用写了同一个 data map key，`HashMap` 顺序导致胜负不定（§2.4） |
| JEI 里没有你的 trade/quest | trade 需要 `output` 合法；quest 需要至少一条 item 奖励才会出现在 JEI（GL 的 `QuestRewardCategory#hasItemReward`） |
| 对话文本显示成 key | 没提供 lang：用 `ClientEvents.lang` 或资源包（§2.5） |
| `GLData is not defined` | 在 startup/client 脚本里调用；`GLData` 只绑定给 server_scripts |

查看日志：`logs/latest.log` / `logs/kubejs/server.txt`。`GLData` 的错误前缀是
`[NitoriJS] GLData:`。

---

## 8. 验证记录（实现依据）

* **KubeJS 数据事件可见性**：`kubejs-2001/common/src/main/java/dev/latvian/mods/kubejs/server/ServerScriptManager.java`
  `wrapResourceManager(...)` —— 先构造含虚拟包的 `MultiPackResourceManager`，执行脚本，再 post
  `lowPriorityData`/`highPriorityData`，最后把包装后的 manager 返回给 `WorldLoader`/`MinecraftServer`；
  注入点为 `WorldLoaderPackConfigMixin#createResourceManager` 与 `MinecraftServerMixin`（`inject_resources`）。
* **`DataPackEventJS#addJson` 路径语义**：RL `<ns>:<path>` → 文件 `data/<ns>/<path>.json`（自动补 `.json`）。
* **l2 data map 路径/合并**（l2library 2.5.7）：`ConfigTypeEntry#asPath` 为
  `data/<ns>/<modid>_config/<type>/<path>`；`ConfigReloadListener#apply` 跳过非已加载 mod 命名空间；
  `ConfigMerger` 的 `MAP_OVERWRITE` 按 key 覆盖。
* **GL codec 形状**：来自 `_src183` 的 `TradeOffer` / `Dialog` / `DialogStarter` / `Quest` /
  `IngredientEntry` / `TradeRecurrence` 源码，以及 `src/generated/resources/data/gensokyolegacy/**` 的
  真实生成数据。
* **时序结论**：registry 内容由 `RegistryDataLoader` 在世界/服务器加载时读取；Forge 1.20.1 的
  `/reload` 不重建 datapack registry。因此 registry emitter 的验收必须包含"重进世界"这一步；data map
  emitter 可以只用 `/reload` 验证。
