# NitoriJS 运行期交易 API（`GL.trade` / `GL.tradeComplete`）

> 面向整合包作者。用 KubeJS `server_scripts` 在**运行时**改写某个角色、某个玩家的报价板
> （改价 / 加货 / 删货 / 物物交换 / 条件上架 / 成交后奖励），不写 datapack JSON、不写 Java。
>
> 适用版本：Minecraft **1.20.1** / Forge **47.4.28** / GensokyoLegacy **1.0.8.3** / KubeJS Forge **2001.6.5**。
> 对应实现：`src/main/java/dev/endavid/nitorijs/{api,trade,net,mixin}/`（实现快照：2026-12-04 22:52，
> 已包含首轮 review 的修复）。
> 相关文档：
> * 静态数据 API（写 registry / data map，进 JEI）：`docs/DATA-API.md`
> * 插件发现、`/reload` 时序、测试清单：`docs/INTEGRATION.md`
> * 设计稿（作者 API 草案、架构、路线图）：`docs/DESIGN.md`
> * GensokyoLegacy 侧机制依据（`TradeOffer`/`TradeMenu`/`TradeScreen`/库存/`conditions`）：
>   `docs/research/trade-system.md`
> * KubeJS 机制依据（事件组、绑定、生命周期）：`docs/research/kubejs-api.md`
>
> 标注 **【未验证】** 的条目只做过静态审查（读代码 / `javap`），没有在游戏内实测；其余条目均按源码
> 核对过。仅运行期才能确认的项见 §9.2。

---

## 0. 两套 API 怎么选（先读这一节）

NitoriJS 有两条互不重叠的 authoring 路线：

| | **运行期（本文档）**：`GL.trade` / `GL.tradeComplete` | **静态（`docs/DATA-API.md`）**：`GLData.*` |
|---|---|---|
| 载体 | 服务端内存里的一次性报价板 | 真正的 datapack registry `gensokyolegacy:trade` / `dialog` / `quest` / … |
| 是否进 JEI | **否**（JEI 读 registry，看不到运行期报价） | **是**（GL 的 `gensokyolegacy:trade` JEI 分类直接读 registry） |
| 能否被 `/gensokyo ... trade` 命令管理 | **否**（合成 id 不在 registry 里，命令按 registry id 查） | **是** |
| 生效时机 | 下一次触发 `GL.trade`（打开商店/对话）即生效；`/reload` 后立即生效 | registry：**重新进入世界/重启服务器**；data map：`/reload`（详见 DATA-API §1.3） |
| 能否读玩家/世界/其它 mod 状态 | **能**，任意 JS 逻辑 | 只能靠数据本身能表达的 `conditions` |
| 库存 | per-player（GL capability，按 offer id） | per-player（同上，registry id） |
| 典型用途 | 活动商店、随机/限量库存、按任务进度改价、联动其它 mod、临时删货 | 固定商品目录、希望被 JEI 展示、希望 `/gensokyo` 能查能改的报价 |

两者可以**同时使用**：静态 offer 作底表，运行时事件在底表上增删改（事件里拿到的 `event.offers` 就是
该角色当前可用的 registry 报价）。选择建议与边界见 `docs/DATA-API.md` §0、§6。

---

## 1. 脚本可见性与注册方式

| 全局 | `startup_scripts` | `server_scripts` | `client_scripts` |
|---|---|---|---|
| `GL` 事件组 | 组对象存在，但服务端事件不可用 | ✅ `GL.trade` / `GL.tradeComplete` / `GL.visit` | 组对象存在，服务端事件不可用 |
| `GLData` | `undefined` | ✅ 类对象（静态方法） | `undefined` |

* 这些事件都是 `EventGroup.server(...)` 注册的**服务端事件**（`api/GLEvents.java`）：
  只允许服务端脚本监听，客户端脚本改不了价格/库存/拜访。
* 监听写法（必须在 **server_scripts 的顶层**注册，不要写进别的回调里）：

```js
// kubejs/server_scripts/nitorijs/zzz_my_trade.js
GL.trade(event => {
	// ...
})

GL.tradeComplete(event => {
	// ...
})

GL.visit(event => {
	// ...
})
```

* `/reload` 时 KubeJS 会清掉所有 SERVER 监听并重跑 `server_scripts`，所以脚本改完 `/reload` 后
  新监听自动生效，**不需要**自己清理；但脚本不要用 `globalThis` 之类在事件外累积状态（每次打开都会
  重新执行事件，累积会叠货）。
* 事件组名 `GL` 由插件在 `registerEvents()` 里注册一次（`NitoriJSPlugin.java:44-47`），
  详见 `docs/INTEGRATION.md` §1–§2。

---

## 2. `GL.trade` 的触发时机（决定脚本必须幂等且确定）

`GL.trade` 由 mixin 注入在 `ServerCharacterDialogManager#getTradeOffers` 的返回处
（`mixin/ServerCharacterDialogManagerMixin.java:24`）。GL 内部会在这些时候调用它：

1. **对话话题表**：玩家和角色开始对话时，`getInitialConversation` 用它判断“交易”话题要不要出现
   （`docs/research/trade-system.md` §1.4 第 5 步）。
2. **打开交易菜单**：`mixin/TradeProviderMixin.java:30` 在打开界面前主动解析一次（用于把客户端定义
   先发出去）；紧接着的菜单构造会复用**同一游戏刻**的结果，不会重复触发事件
   （`ServerOfferCache.lastResolved/rememberResolved` 的 per-tick memo）。
3. **翻页 / 筛选**：`TradeMenu` 每次 `refreshOffers()`（新的一刻）再次触发。

结论：

* 一次“打开商店”通常触发 **2 次**（对话话题表一次、打开菜单一次；同一刻内的定义同步与菜单构造复用
  同一份结果，不再额外触发）；之后每次翻页/筛选再触发。
* **必须幂等**：每次都只基于 `event.offers` 做增删改，不能假设“只执行一次”。
* **必须确定**：对话与打开菜单发生在**不同的游戏刻**，没有跨刻缓存。不要在事件里用
  `Math.random()`、当前 tick 之类的值直接生成价格/库存/id；同一玩家同一状态下，同一份 `addOffer`
  的结果应当稳定，否则可能出现“图标是 A 价、结算按 B 价”。
* 关闭菜单不触发；`/reload` 本身不触发（只清缓存），下一次打开重新触发。

---

## 3. `GL.trade` 事件对象

`api/GLTradeEventJS.java`

| 属性 / 方法 | 类型 | 说明 |
|---|---|---|
| `event.player` | `ServerPlayer` | 当前玩家 |
| `event.entity` | `YoukaiEntity` | 当前角色实体（GL 的 `YoukaiEntity`） |
| `event.level` | `ServerLevel` | 角色所在维度 |
| `event.character` | `EntityType` | 角色实体类型（Java 对象；打印请用 `characterId`） |
| `event.characterId` | `string` | 例：`'gensokyolegacy:kawashiro_nitori'` |
| `event.offers` | 类数组（`TradeOfferView` 列表） | 当前可用的报价板，**可变**；元素类型见 §5 |
| `event.addOffer(spec)` | 方法 | 新增一条脚本报价，`spec` 是 JS 对象，见 §4 |
| `event.removeOffer(id)` | 方法 | 按 id 删除（原报价用 registry id，脚本报信用合成 id），等价于 `offer.remove()` |
| `event.forEachOffer(fn)` | 方法 | 遍历板子（`event.offers` 的 JS 方法不可用时的兜底） |

`event.offers` 是 Java `List` 的 JS 包装（Rhino 的 `NativeJavaList`）：

* `event.offers.length`、`event.offers[i]`、`event.offers.map/filter/…` 可用；
* Java 方法 `size()` / `get(i)` 也可用；
* **推荐**用索引循环（最稳）：

```js
for (var i = 0; i < event.offers.length; i++) {
	var offer = event.offers[i]
	// ...
}
```

> ⚠️ **必须用 `var` 声明循环变量，不要用 `let`。** KubeJS 2001.6.5 的 Rhino 在
> `for (let i = ...)` 上会按“每次迭代新建绑定”处理，但循环体里读到的 `i` 仍是初始值 0：
> 循环次数正确、`event.offers[i]` 却每次都拿到第 0 条报价，导致改价代码“看似执行了、实际只改了第一条”。
> 这是脚本引擎层的问题，与 NitoriJS 无关；`var` 没有该问题。

* 遍历过程中**不要** `offer.remove()`（会移动后面元素、漏掉下一条）；要删就倒序循环，或先收集 id
  再逐个 `event.removeOffer(id)`。
* `event.offers` 里的原报价是“当前对该玩家可用的 registry 报价”（GL 已经按 `conditions` 过滤过），
  所以运行时拿不到“因条件不满足而隐藏”的报价——这正好可以用来做“把某个条件报价恢复出来”的
  二次修改（例如脚本里再把某个默认隐藏的报价加回来）。

示例：把某个角色改成“只在玩家 10 级后卖某件货”：

```js
GL.trade(event => {
	if (event.characterId !== 'gensokyolegacy:kawashiro_nitori') return
	if (event.player.experienceLevel < 10) return     // 不添加 = 不卖
	event.addOffer({ id: 'pack/nitori/diamond', output: 'minecraft:diamond', coin: 64, stock: 2 })
})
```

> `event.offers` 每次事件都从 registry 重建，并且脚本报价只存在于**本次事件**的列表里；
> 所以“删除脚本报价”通常只需在同一个脚本里不添加它。`event.removeOffer(id)` 主要用来删
> registry 原报价（用其 registry id，如 `gensokyolegacy:nitori/buy_coal`）。
> 合成 id 的完整形态见 §6（含玩家 UUID）。

---

## 4. `event.addOffer({...})` 语法

`TradeOfferView.fromScript` + `TradeSpecParser` 解析（`trade/TradeOfferView.java:69-123`、
`trade/TradeSpecParser.java`）。所有字段名是**小写**的 JS 属性。

| 字段 | 必填 | 类型 | 说明 |
|---|---|---|---|
| `id` | 强烈建议 | string | 脚本 id（**同一玩家 + 同一角色内必须唯一**，跨脚本文件也算）；会与角色 path 拼成合成 id，见 §6。省略时用**内容稳定**的自动 id（输出物品 + 数量 + NBT + `coin` 的哈希；不含原料，见下方警告），但内容一变 id 就变（= 新商品、库存清零），所以需要**持久库存**时务必显式写 |
| `output` | 与 `outputs` 二选一 | 物品表达式 | 单个产出（BUYING 时是“货币产出”，即玩家卖给角色得到的东西）。必须能解析成非空物品，否则整条报价被丢弃并打 warn（`TradeOfferView#isValid`） |
| `outputs` | 与 `output` 二选一 | 物品表达式数组 | 仅用于 **TRADE/BUYING**（多产出）：第一件是 GL 界面显示/计价的主产出，其余在成交成功后由 NitoriJS 补发。**PROCESSING 只支持单一输出**：写了多条时只保留第一条并在日志打 WARN（加工配方在商店格子里只有一个结果槽） |
| `inputs` | **是** | 数组 或 单个值 | 原料，至少 1 条。每项是一个物品/标签表达式；写成数组即多条原料（GL 会逐条要求/消耗） |
| `coin` | 否 | 整数 | 便捷写法：追加一条 `gensokyolegacy:coin × coin` 的原料。等价于在 `inputs` 里写 coin。`coin: 0` 等于不写 |
| `stock` | 否 | 整数 | 每次补货可交易次数，默认 `1`；`0` 表示永远买不了（仍会显示）；负值按 0 处理 |
| `restockTime` | 否 | 整数 | 补货间隔（**游戏刻**，20 = 1 秒）。**省略 = 永不补货**；显式 `0` = 立即补满（GL 语义）；单位/语义详见 §7 |
| `conditions` | 否 | 条件数组 | GL 的 `QuestCondition` JSON 列表，格式同 datapack（`{type:'gensokyolegacy:self_reputation', …}`）。**服务端生效**：事件结束后逐条 `test(player, entity)`，任一失败则这条报价不上板；条件抛异常时该条隐藏并记日志（不会崩）。见 §4.4 |

> `isValid()` 要求 **至少 1 个产出 + 至少 1 条 input**（三种 kind 都一样）。少给 input 的报价会被丢弃并
> 在日志里出现 `dropping invalid script offer ...`——这是为了避开 GL 对 BUYING 空原料的 tooltip 越界。
>
> 多产出（`outputs`）只在 **`GL.trade` 运行期脚本报价** 的 TRADE/BUYING 上支持；`GLData.tradeOffer`
> 写进 datapack registry 的静态报价仍受 GL 数据模型限制，只有单个 `result`。
> **PROCESSING 属于“多输入 + 单一输出”**：请用 `output`，不要依赖 `outputs` 的第二条。

> ⚠️ **id 必须唯一（跨脚本文件也要唯一）。** 如果两个脚本给同一个角色写了相同的 `id`
> （例如两个示例都叫 `pack/nitori/brass_ingot`），解析器会保留先出现的那条、丢弃后面的，并在日志里
> 打 WARN：
>
> ```text
> NitoriJS: duplicate script offer id '.../pack/nitori/brass_ingot' ... keeping the first entry
> ```
>
> 因此“同一物品的多种交易方式”必须用不同的 id，例如
> `pack/nitori/brass_ingot_small` / `pack/nitori/brass_bundle`、`pack/nitori/shaft` / `pack/nitori/shaft_bulk`。
>
> 另：**省略 `id` 的自动 id 只哈希“输出物品 + 数量 + NBT + coin”，不包含原料**，所以两条“同产出、同价格、
> 不同原料”的无 id 报价也会撞 id。需要多方法时请显式写不同 id。

### 4.1 `output` / `inputs` 支持的写法

由 `TradeSpecParser` 委托 KubeJS 解析，以下写法都可用：

| 写法 | 例子 | 说明 |
|---|---|---|
| 物品 id | `'minecraft:diamond'` | 数量 1 |
| 数量前缀 | `'2x minecraft:diamond'` | 数量 2 |
| 数量后缀 | `'minecraft:diamond x2'` | 数量 2 |
| 标签 | `'#forge:gems/emerald'` | 任意匹配物品（`inputs` 用；tags 在客户端/服务端按当时标签展开） |
| `ItemStack` | `Item.of('minecraft:diamond', 3)` | KubeJS 物品对象 |
| 对象（`inputs`） | `{ item: 'minecraft:iron_ingot', count: 8 }` | 还支持 `{ tag: '#forge:ingots/iron', count: 4 }`、`{ item: …, text: '任意绿宝石' }` |
| 对象（`output` 的 `{item, count}` 形式） | `{ item: 'minecraft:diamond', count: 3 }` | 也接受 `ItemStack` |

`inputs[].text` 是显示名覆盖（GL 的 `IngredientEntry.text`，显示在 tooltip / JEI 里）。

> `output` 的 `{tag:…}` 没有意义（产出必须是具体物品），需要带 NBT 的产出直接用 `Item.of(...)`。
> 物品 id 拼错时 `output`/`input` 会解析成空并被丢弃（output 空 → 整条报价被丢弃；input 空 → 该条
> 原料不加入）。

### 4.2 最小示例

```js
GL.trade(event => {
	// 玩家用 64 铜币买 1 个钻石，每天补 2 次
	event.addOffer({
		id: 'pack/nitori/diamond',
		output: 'minecraft:diamond',
		coin: 64,
		stock: 2,
		restockTime: 24000
	})
})
```

PROCESSING（加工配方）：多原料 + **单一产出**。商店格子里只有一个结果槽，所以这里必须用
`output`，不要用多条 `outputs`：

```js
GL.trade(event => {
	if (!Item.exists('create:brass_ingot')) return
	event.addOffer({
		id: 'pack/nitori/brass_from_copper_zinc',
		output: 'create:brass_ingot x2',
		inputs: [
			'minecraft:copper_ingot x1',
			'#forge:ingots/zinc x1'
		],
		stock: 8,
		restockTime: 24000
	})
})
```

- `inputs` 的多条原料会全部要求/消耗；`#forge:ingots/zinc` 是标签，任意锌锭都算。
- 产出 `create:brass_ingot x2` 是单一 ItemStack（数量 2），不是两个结果槽。
- PROCESSING 若脚本仍写了多条 `outputs`，NitoriJS 只保留第一条并打 WARN；TRADE/BUYING 才有多产出补发逻辑。

### 4.3 三条 `OfferKind` 分别怎么写

`kind` 由“货币在哪一侧”自动推导（规则同 GL，见 §5.2）。三条路线：

```js
GL.trade(event => {
	if (event.characterId === 'gensokyolegacy:kawashiro_nitori') {
		// TRADE：玩家付铜币买产出（ingredient 里有 currency）
		event.addOffer({ id: 'pack/nitori/copper_gear', output: 'minecraft:copper_block', coin: 8, stock: 16 })
	}
	if (event.characterId === 'gensokyolegacy:hakurei_reimu') {
		// BUYING：玩家把东西卖给角色，产出是货币（结果侧是 currency）
		event.addOffer({
			id: 'pack/reimu/rotten_flesh',
			output: 'gensokyolegacy:coin x2',
			inputs: ['minecraft:rotten_flesh x8'],
			stock: 16
		})
	}
	if (event.characterId === 'gensokyolegacy:morichika_rinnosuke') {
		// PROCESSING：两侧都没有货币，物物加工
		event.addOffer({
			id: 'pack/rinnosuke/emerald_to_diamond',
			inputs: [{ item: '#forge:gems/emerald', count: 3 }],
			output: 'minecraft:diamond',
			stock: 1
		})
	}
})
```

> **BUYING 的产出必须是 `gensokyolegacy:coin` 或 `minecraft:gold_ingot`**（`#gensokyolegacy:currency`
> 标签的内容）。`coin_stack` **不在**该标签里，所以 `output: 'gensokyolegacy:coin_stack'` 会被判定为
> PROCESSING（GL 自身的偏差，见 `docs/research/trade-system.md` §2.2）。BUYING 也要给 `inputs`
> （§4 的 `isValid` 已强制）。

### 4.4 `conditions`（服务端生效）

格式与 datapack 里 GL 的条件相同：一个数组，元素是 `{ type: 'gensokyolegacy:xxx', ... }`。完整 13 种
类型与字段见 `docs/research/trade-system.md` §3.5；常用例：

```js
// 只有玩家完成过某任务才上架
event.addOffer({
	id: 'pack/reimu/after_quest',
	output: 'minecraft:diamond',
	coin: 32,
	inputs: ['gensokyolegacy:coin x32'],
	conditions: [
		{ type: 'gensokyolegacy:has_quest_completed', quest: 'gensokyolegacy:reimu/talisman_materials' }
	]
})

// 玩家有某进度才上架（vanilla 进度 id 也可以）
event.addOffer({
	id: 'pack/nitori/after_diamond',
	output: 'minecraft:diamond_block',
	coin: 128,
	inputs: ['gensokyolegacy:coin x128'],
	conditions: [
		{ type: 'gensokyolegacy:has_advancement', advancement: 'minecraft:story/mine_diamond' }
	]
})
```

* 条件在**事件执行完之后**、构建板子之前评估（`TradeOfferResolver#matchesConditions`），任一
  `test(player, entity)` 为 false → 该条报价不出现；条件抛异常 → 该条隐藏并记日志。
* 条件只影响服务端板子（客户端只收定义做展示），因此客户端不需要、也不会收到 `conditions`。
* 条件对**原版/静态报价**同样会再评估一遍（GL 之前已过滤过，重复评估无副作用）。
* 条件里能用到的状态（任务、声望、进度、结构、每日随机等）与 GL 自己的条件完全一致。

---

### 4.5 `GL.visit`（拜访/住所概率）

`GL.visit` 用来改**已经存在的**访客条目在某个结构里的到访概率/停留时长。GL 在
`StructureConfig.visitors` 里为每个结构配置 `{chance, minStay, maxStay}`；这个事件在 GL 计算
“今天她来不来”时触发（`VisitTable.remaining`），可以动态覆盖这些值：

```js
GL.visit(event => {
	if (event.structureId !== 'gensokyolegacy:marisa_house') return
	if (event.guestId !== 'gensokyolegacy:kawashiro_nitori') return

	event.setChance(0.85)              // 0..1；原来可能是 0.3
	event.setStay(3600, 6000)          // 游戏刻；20 tick = 1 秒
})
```

事件对象：

| 属性/方法 | 说明 |
|---|---|
| `structureId` | 结构 id，例如 `gensokyolegacy:marisa_house` |
| `guestId` | 角色实体 id，例如 `gensokyolegacy:kawashiro_nitori` |
| `dimensionId` / `pos` | 这个住所实例的维度和位置 |
| `chance` / `defaultChance` | 当前概率 / datapack 原值 |
| `setChance(v)` | 覆盖概率，自动 clamp 到 0..1 |
| `setStay(min,max)` | 覆盖停留时长（tick），GL 的全局 visit 倍率仍会生效 |
| `cancelVisit()` | 今天这个组合不出现（返回 0） |

注意事项：

* 只能调整 `structure_config.visitors` 里**已有**的角色；要给结构新增访客，仍需用
  `GLData.structureConfig` 整份覆盖该结构（visitors 不能单独合并）。
* 事件是**高频查询**：访客模块每 tick、生成器每秒都会问一次；回调里只做轻量判断。
* `setChance(1)` 表示“每天都来”，不是“立即强制生成”；生成仍由 GL 的时长窗口/调度器控制。
* 只影响服务端调度；客户端表现由 GL 自己的访客生成逻辑决定。

---

## 5. `TradeOfferView`（`event.offers[i]` 的元素）

`trade/TradeOfferView.java`。属性通过 JavaBean getter/setter 暴露给 JS（`offer.coin` 即
`getCoin()/setCoin()`；`offer.kind` 即 `getKind()`）。

> **0.3.0 修复**：此前 `TradeOfferView` 同时有 `getKind()` 和 public `kind()`，Rhino 把
> `offer.kind` 解析成了 `kind()` 方法对象（日志里显示为 `Function`），导致
> `if (offer.kind === 'TRADE')` 永远不成立。0.3.0 起 `kind()` 改为 private，`offer.kind`
> 恢复正常；`offer.getKind()` 仍可用。要兼容旧 jar 的脚本请显式写 `offer.getKind()`。

| 成员 | 读写 | 类型 | 说明 |
|---|---|---|---|
| `offer.id` | 只读 | string | 完整 id；原报价是 registry id（`gensokyolegacy:…`），脚本报价是合成 id（`nitorijs:dynamic/…`） |
| `offer.characterId` | 只读 | string | 所属角色 entity id |
| `offer.kind` | 只读 | string | `'TRADE'` / `'BUYING'` / `'PROCESSING'`，由当前 sides 实时推导 |
| `offer.output` | 读写 | `ItemStack` | 产出；写 `null`/解析失败时不改变 |
| `offer.inputs` | 只读（列表本身可变） | `OfferInputView` 列表 | 原料；**整体替换**用 `offer.setInputs([...])`，追加用 `offer.addInput(...)`（直接 `inputs.add` 也会生效，但不会标 `modified`，不推荐） |
| `offer.coin` | 读写 | int | 价格/收入的便捷视图，语义见 §5.3 |
| `offer.stock` | 读写 | int | 最大库存（`maxStock`）；`0` 仍显示但不可买 |
| `offer.restockTime` | 读写 | int | 补货间隔（tick）；`0` = 立即补满 |
| `offer.modified` | 只读 | boolean | 是否被改过（脚本新增恒为 true）。决定是否需要重建/下发给客户端 |
| `offer.conditions` | 只读 | 列表 | 当前条件；**没有 setter**（新增时通过 `addOffer` 的 `conditions` 字段） |
| `offer.remove()` | 方法 | — | 从板上删除自己 |
| `offer.original` | 内部 | — | 原 registry holder；除非写插件，不要在脚本里使用 |

`offer.inputs[i]`（`OfferInputView`）：

| 成员 | 读写 | 类型 | 说明 |
|---|---|---|---|
| `input.item` | 只读 | `ItemStack` | 代表物品（tag 显示第一个匹配项；空 tag 时是空） |
| `input.ingredient` | 读写 | `Ingredient` | 完整原料（标签/多物品）；写入用表达式（同 `inputs` 元素） |
| `input.count` | 读写 | int | 需要数量（最小 1） |
| `input.text` | 读写 | string | 显示名覆盖；`null`/空串 = 用物品名 |

### 5.1 修改已存在报价

直接改字段即可，渲染/结算都走新值（内容变化后缓存会自动换新 holder，无需手动处理）：

```js
GL.trade(event => {
	for (var i = 0; i < event.offers.length; i++) {
		const offer = event.offers[i]
		if (offer.id === 'gensokyolegacy:morichika/sell_wool') {
			offer.stock = 32
			offer.restockTime = 12000
		}
	}
})
```

### 5.2 `kind` 规则（与 GL 完全一致）

`#gensokyolegacy:currency` = `gensokyolegacy:coin` + `minecraft:gold_ingot`。

| 判定顺序 | 结果 |
|---|---|
| `output` 是 currency | **`BUYING`**（结果侧优先） |
| 否则任一 `input` 是 currency | **`TRADE`** |
| 否则 | **`PROCESSING`** |

UI 表现（GL）：
* `TRADE`：图标 = 产出，价格标签 `¥铜币数`，动作行 “Buy … from …”；
* `BUYING`：图标 = 第一条原料，价格标签 `¥产出数`，动作行 “Sell … to …”；
* `PROCESSING`：图标 = 产出，无价格标签，动作行 “Request … to craft …”。

### 5.3 `offer.coin` 的语义

* **BUYING**（产出是 `gensokyolegacy:coin`）：读/写的是 `output` 的**铜币数量**；
  写 `0` 会被钳到 `1`（避免空产出导致空图标）。
* **TRADE**：读 = 所有**铜币**原料的 `count` 之和；写 = 删掉铜币原料，再追加一条 `coin × n` 原料。
* **PROCESSING**：读 = 0；写 `coin > 0` 会把它变成 TRADE。

`coin` 视图**只认 `gensokyolegacy:coin`**；`#gensokyolegacy:currency` 里的其它货币（`minecraft:gold_ingot`）
**不会被读成 coin、也不会被 setCoin 改写**——GL 自带的金锭定价报价
（`gensokyolegacy:alice/offer_mini_shield`、`gensokyolegacy:marisa/offer_hakkero`）可以安全地参与全局限价：

* 这类报价的 `offer.coin` 读出来是 `0`（没有铜币原料），`if (price > 0)` 之类的过滤会自然跳过；
* 如果确实要给金锭定价报价改价，用 `offer.setInputs([...])` 精确改原料，不要依赖 `coin`。

> 想“下架”某条报价，用 `offer.remove()` / `event.removeOffer(id)`，不要写 `coin = 0`。

---

## 6. 合成 id、规范化与稳定性

脚本报价的 id 由 `trade/OfferId.java` 生成：

```
nitorijs:dynamic/<player uuid>/<character path>/<script id>
```

例如：`event.addOffer({ id: 'pack/nitori/diamond', … })` 在荷取身上得到
`nitorijs:dynamic/<玩家UUID>/kawashiro_nitori/pack/nitori/diamond`。

**为什么 id 里有玩家 UUID**：脚本可以按玩家状态给不同价格/库存（例如“10 级以上打折”），
把 UUID 放进 id 可以保证每个玩家的动态报价 id 全局唯一，服务端/客户端的“按 id 回查报价”
就不需要知道当前是谁在查；代价是**动态报价的库存/限购是按玩家各自记账**的（原版 registry
报价仍然是全服共享）。要全服共享库存时请用 A 路线（`GLData.tradeOffer`）写静态报价。

规范化规则（`OfferId#sanitize/sanitizeScript`）：

* **先转小写**，再只保留字母/数字/`_`/`-`/`/`，其它字符替换成 `_`（大写不再报错，但会被折成小写，
  所以写 id 时直接用小写字面量即可）；
* 冒号前的内容被丢弃（`'mypack:foo'` → `foo`），前缀统一是 `nitorijs:dynamic/…`；
* 去掉开头的 `/`；空 id → `offer`。

稳定性要求：

* 合成 id 是 **GL 库存的 key**（`TradeAttachment.data: Map<ResourceLocation, TradeData>`）——
  id 稳定，库存才能跨菜单/重进保留；改 id 等于换了一个新商品（库存从满开始）。
* 合成 id 也是**客户端定义缓存 + 点击回查**的 key，必须服务端/客户端一致。
* 省略 `id` 时会生成**内容稳定**的自动 id：物品 registry id + 数量 + `ItemStack.save(new CompoundTag())`
  的 NBT 文本 + `coin` 的哈希（`trade/TradeOfferView#autoId`）。同一内容重复解析得到同一 id；
  但**内容一变 id 就变**（等于新商品、库存清零），而且脚本若在事件里用随机值改内容，id 也会跟着变。
  需要**持久库存/稳定引用**时，始终显式写 `id`。
* 角色 path 会自动加进 id 前缀；同一角色内保持唯一即可。

---

## 7. 库存与补货语义（GL 原版规则）

运行期报价直接复用 GL 的库存 capability `TradeAttachment`（按 `(player, offer id)` 存
`{trades, timestamp}`），所以语义与 GL 自己的报价**完全一致**：

1. 首次（从未交易）：剩余 = `stock`。
2. 每次成功成交：剩余 −1，并把 `timestamp` 更新为当前游戏刻。
3. 距**最近一次成交**超过 `restockTime` 刻 → 剩余恢复到 `stock`（**滑动补货**，不是每天 0 点重置）。
4. 时钟回退 >20 tick 的保护：直接返回满库存。

所以：

| 写法 | 含义 |
|---|---|
| 省略 `restockTime` | **永不补货**（实现写入 `Integer.MAX_VALUE`，`trade/TradeOfferView.java:111-113`） |
| `restockTime: 24000` | 上次成交后 1 个游戏日补满 |
| `restockTime: 0` | **立即补满**（GL 语义：`now - timestamp >= 0` 恒真） |
| `stock: 0` | 永远买不了（仍在板子上占位，客户端显示 0/max） |
| `stock` 与 `restockTime` 负值 | 运行期按 0 处理（静态 `GLData` 会直接报错） |

其它要点：

* 库存 **per player**，与角色实体无关：A 买光不影响 B；A、B 看到各自剩余。
* 玩家断线、服务器重启后保留（GL 把 capability 存 NBT），前提是 **id 不变**。
* `/reload` 不会重置库存（只清 NitoriJS 的内存缓存）；库存仍在 GL capability 里。
* 管理命令：`/gensokyo trade <player> <offer> info|restock`、`/gensokyo trade <player> restockAll`
  只接受 **registry id**（静态 `GLData` 报价），运行期合成 id 不在 registry 里，**不能被命令查询/重置**
  （要用脚本换 id、等待补货或让玩家重新进服）。

---

## 8. 客户端同步、延迟与双端一致性

运行期报价的服务端权威部分（价格、库存、条件、结算）都在服务端；客户端需要拿到“定义”才能画价格
标签、tooltip，并做 `canTrade` 的本地颜色/预判。

### 8.1 同步了什么

打开交易界面前，`mixin/TradeProviderMixin.java:23-35` 会先解析一次并把**当前玩家**的脚本报价定义整体
下发（`net/SyncedOffersPacket.java`）。每个定义包含：

| 字段 | 说明 |
|---|---|
| `id` | 合成/registry id（客户端缓存 key、点击回查 key） |
| `character` | 角色 entity id |
| `result` | 产出 `ItemStack`（含 NBT） |
| `maxStock` / `restockTime` | 来自 `stock`/`restockTime` |
| `inputs[]` | 每条原料的**候选物品栈列表**（tag 已在服务端展开）+ `count` + `text` |

**没有**同步：`conditions`（服务端已经评估过，客户端不需要；客户端只用于展示）、服务端库存数值
（库存走 GL 自己的 `TradeStatusToClient`，按 id 同步，合成 id 兼容）。空原料条目/空候选列表会在
同步时被丢弃（避免客户端 tooltip 越界）。

同步时机与限制：

* 定义包在 open-screen 包**之前**发送（同一连接有序），所以客户端屏幕第一帧就有数据
  【未验证：依赖 Netty 保序，需实机确认】。
* 只在**打开菜单**时下发一次；打开后脚本再改动不会自动刷新到已开的界面（重开即可）。
* 客户端缓存是**整体替换**的：每次打开菜单，服务端把“本次玩家所有脚本报价”全量发来，客户端先清空
  再装入；未被脚本改动的原报价不进入缓存，仍按 registry 回查。
* 客户端使用同步来的原料做 `offer.canTrade(player)` 的颜色判断（绿/红）与已持有数量提示；`tag`
  在服务端展开成具体物品，因此与客户端标签内容差异极小，但**成交判定始终在服务端**。
* 第一次打开时库存 tooltip 显示 `max/max`（客户端 `TradeAttachment` 没有记录 → GL 按满库存处理）；
  成交后由 GL 的 `TradeStatusToClient` 更新。
* `/reload` 会清空两端 NitoriJS 缓存。**已经打开的菜单**里的合成报价在 reload 后点击会失败
  （服务端缓存已清、合成 id 不在 registry）；请关闭重开。
* 专用服务器安全：同步类/缓存类都不 import 客户端类（`ClientOfferCache` 是普通类），服务端不会因
  client 类加载崩溃。

### 8.2 双端一致性的作者要求

* 事件必须是**确定**的（§2）：同一玩家、同一状态下，对话刻与打开刻两次解析应得到同样的
  id/价格/原料（同一刻内的重复解析已由 memo 合并）。
* 需要**持久库存**时**显式写 `id`**；自动 id 虽然内容稳定，但内容变化会让 id 变化（库存清零）。
* 不要在事件里使用 `Math.random()` 决定 id/价格；可以决定“是否加这条”，但要保证两次解析一致，
  或者接受“对话期间看到旧的一套、打开后刷新”的风险（不推荐）。

---

## 9. 当前边界与【未验证】清单

> §9.1 是设计/GL 侧无法消除的边界（不是 bug）；§9.2 是只做了静态审查、需要实机确认的项。

### 9.1 设计边界（作者需要知道）

1. **运行期报价不进 JEI、不进 `/gensokyo` 命令**（registry-only）。需要 JEI/命令可见 → 用
   `GLData` 静态报价（`docs/DATA-API.md`）。
2. **打开中的菜单不刷新**：`GL.trade` 只在构建板子时执行；打开后脚本改动要重开菜单才生效。
3. `/reload` 时已打开的菜单需关闭重开（缓存清空，合成 id 暂时查不到）。
4. `GL.tradeComplete` 没有**角色实体**字段（`doTrade` 没有实体参数）；可用的上下文是
   `player` / `output` / `characterId` / `offer` / `offerId`（`offerId` 在极少数无法解析的情况下为
   `null`）。需要实体时请在 `GL.trade` 里按 `(player, characterId)` 自己缓存（或只用 `characterId`）。
5. 成交后的**库存扣减/补货**完全由 GL 管；NitoriJS 只提供事件，不提供“重置运行期报价库存”的接口
   （换 id 或等补货；静态报价用 `/gensokyo ... restock`）。
6. `TradeMenu` 的客户端本地库存预扣是 GL 行为：服务端若拒绝一次点击，客户端数字要等 GL 的
   `TradeStatusToClient` 纠正（正常流程由服务端成交后发）。
7. 同一个 offer 在板子上出现两次（脚本重复 `addOffer` 同一个 `id`）会共享库存/客户端定义（后者覆盖），
   不要这么做。
8. 玩家断线时的 per-player 缓存清理已实现（`trade/TradeCacheEvents`），**注册接线由构建阶段完成**；
   在接线完成前它不生效。缓存本身有 `/reload` 与服务器停止兜底。

### 9.2 【未验证】（需要实机确认；代码审查未发现明显问题）

* ~~`offer.coin = 100` 这种**属性赋值**~~：**已实测可用**（`4 -> 5 modified=true`），依赖 Rhino 的
  JavaBean 属性（`getCoin/setCoin`）。同一机制也适用于 `offer.stock` / `offer.restockTime` / `offer.output`。
  不过脚本里仍建议优先用显式 setter（`offer.setCoin(...)`），语义更清楚、也不受属性名冲突影响。
* **`for (let i = ...)` 索引 bug**：KubeJS 2001.6.5 的 Rhino 在按索引遍历 Java `List` 时，
  循环体里的 `i` 始终是 0，会反复处理第一条报价；必须用 `var i`。详见 §3 的 `event.offers` 说明。
* JS 函数传给 `Consumer`：`event.forEachOffer(fn)` 依赖 Rhino 的 interface adapter，未实测；
  用索引循环可完全绕开。
* `event.offers.forEach(fn)`：`NativeJavaList` 提供的是 JS 版 `map/filter/…` 与 `length`/索引，
  `forEach` 会落到 Java `List.forEach(Consumer)`，同样依赖上面的适配。推荐索引循环。
* `conditions` 的 JSON 解析（`RegistryOps` + `CodecRegistry.CONDITION`）：解析失败/条件抛异常都会
  记日志并隐藏该条（不崩），但“解析成功并正确门控”未在运行期验证。
* 定义包与 open-screen 包的到达顺序（Netty 同连接有序，预期正确）。
* 生产 jar 的 mixin refmap/重映射（`open()V` 等描述符依赖构建期 refmap 正确生成），未在发布 jar 里验证。
* 与其它改 `TradeMenu`/`TradeScreen` 的模组共存：注入点已尽量选 `@Redirect`，冲突行为未测。

---

## 10. `GL.tradeComplete` 事件对象

`api/GLTradeCompleteEventJS.java`。**成交真正发生之后**触发（`TradeOffer#doTrade` 前后对背包做快照
比较，只有物品/数量确实变化才发），不可取消、不可回滚。

| 属性 | 类型 | 说明 |
|---|---|---|
| `event.player` | `ServerPlayer` | 成交玩家 |
| `event.output` | `ItemStack` | 本次交易玩家得到的产出（等于 `offer.result()`） |
| `event.characterId` | string | 角色 entity id |
| `event.offerId` | `ResourceLocation` / `null` | 报价 id：静态/原版报价是 registry id，运行期报价是合成 id；无法解析时为 `null` |
| `event.offer` | GL `TradeOffer` | 原始（或脚本重建的）报价对象；用 Java 访问器：`event.offer.result()`、`event.offer.recurrence().maxStock()`、`event.offer.character()`、`event.offer.ingredients()` |

典型用途：统计、成就、额外奖励、联动其它 mod 的打点、播放音效。

```js
GL.tradeComplete(event => {
	if (event.characterId === 'gensokyolegacy:morichika_rinnosuke') {
		event.player.addItem(Item.of('minecraft:emerald', 1))
		event.player.displayClientMessage(Text.of('[NitoriJS] 霖之助送了你一点小礼物'), false)
	}
	console.info('[NitoriJS] trade complete: ' + event.characterId +
		' / ' + event.offerId + ' -> ' + event.output.getHoverName().getString())
})
```

> `event.offer` 是 GL 的 record，**没有** `getOutput()` 之类的 bean 属性；在 JS 里用 `event.output`
> （事件上的便捷 getter）最稳。也不要在 `tradeComplete` 里删除/修改报价——那是 `GL.trade` 的职责。

---

## 11. 运行期 vs 静态（含 JEI/命令/生效时机）速查

| 维度 | 运行期 `GL.trade` | 静态 `GLData`（见 `docs/DATA-API.md`） |
|---|---|---|
| 写法 | `GL.trade(event => event.addOffer({...}))` | `ServerEvents.highPriorityData(event => GLData.tradeOffer(event, {...}))` |
| 数据落地 | 内存（每次打开重建） | `data/<ns>/gensokyolegacy/trade/…json` |
| JEI | ❌ | ✅ |
| `/gensokyo … trade …` | ❌ | ✅ |
| `conditions` | ✅ 服务端生效（事件后评估） | ✅ 由 registry 评估 |
| 按玩家/世界状态变化 | ✅ 任意 JS | 只能靠 conditions 数据 |
| `/reload` 生效 | ✅ 下一次事件触发 | ❌ registry 需重进世界；data map 才 `/reload` |
| 默认补货 | 省略 `restockTime` = **永不** | 省略 = **24000**（一游戏日，`api/data/StaticTrade.java:41`/`:115`） |
| 库存 key | 合成 id | registry id |
| 推荐组合 | 静态做“底表/目录”，运行期做“活动/动态改价” | 同左 |

> 静态/运行期默认补货不同是**有意但容易踩**的差异：运行期报价通常是“活动/限量”，默认不再补；
> GL 自己的数据惯例是一天一次。写脚本时显式给 `restockTime`，不要依赖默认值。

---

## 12. 完整示例

仓库里有两个**可直接复制**的脚本，放到整合包 `kubejs/server_scripts/`（或
`kubejs/server_scripts/nitorijs/`）即可：

* `examples/kubejs/server_scripts/nitorijs/01-trade-basics.js`
  —— 全局涨价、按角色增删、非本模组物品、BUYING（玩家卖东西）、PROCESSING、条件上架、成交奖励；
  覆盖了 §4–§10 的每个 API 点。
* `examples/kubejs/server_scripts/nitorijs/02-nitori-shop.js`
  —— 一个“荷取工程商店”扩展示例：稳定 id 列表、按玩家等级/进度条件开关、批量替换原报价、
  每日限购、成交日志与奖励。

最小可运行版本（复制这两个就够）：

```js
// kubejs/server_scripts/nitorijs/zzz_hello_trade.js
GL.trade(event => {
	if (event.characterId === 'gensokyolegacy:kawashiro_nitori') {
		event.addOffer({ id: 'pack/nitori/diamond', output: 'minecraft:diamond', coin: 64, stock: 2, restockTime: 24000 })
	}
})

GL.tradeComplete(event => {
	console.info('[NitoriJS] trade complete with ' + event.characterId + ' -> ' + event.offerId)
})
```

---

## 13. 排错清单

| 现象 | 可能原因 / 处理 |
|---|---|
| `GL is not defined` / `GL.trade is not a function` | 脚本不在 `server_scripts`；或插件未加载（看日志 `Found plugin source nitorijs`、`NitoriJS KubeJS plugin initialised`，见 `docs/INTEGRATION.md` §1） |
| 事件 handler 没跑 | 监听写在了 `startup_scripts`/`client_scripts`；`GL` 只有 server 事件 |
| 报价没出现 | `isValid` 不过（output 空或没有 input，日志 `dropping invalid script offer`）；`conditions` 未满足；id 大写被折成小写后与预期不一致（用完整小写 id） |
| 报价出现但**没有价格标签/tooltip、点不动** | 客户端定义包未到（重开菜单）；或两个不同内容的 offer 用了同一 id（后者覆盖）；或 output 解析失败（会被丢弃） |
| 价格/库存改了但客户端显示旧值 | 改完要**重开菜单**；确认改的是 `offer` 字段而不是外部变量；`/reload` 后重开 |
| 玩家卖东西（BUYING）不生效 | `output` 用了 `coin_stack`（不是 currency → 变 PROCESSING）；或没有 `inputs`（会被丢弃） |
| 库存不按预期 | `restockTime` 省略 = 永不补；`0` = 立即补；`stock: 0` = 不可买；id 改动 = 新库存 |
| `/reload` 后点脚本报价没反应 | 缓存已清、菜单已开；关闭重开菜单 |
| 命令查不到运行期报价 | 正常：合成 id 不在 registry；用静态 `GLData` 报价才能被 `/gensokyo` 管理 |
| 事件里发消息/给物品导致重复 | `GL.trade` 每次打开会触发多次；副作用放 `GL.tradeComplete` |
| `tradeComplete` 没触发 | 该次 `doTrade` 没有实际改变背包（被 GL 静默跳过，例如客户端/服务端库存不同步）；或没注册监听 |
| 日志看什么 | `logs/latest.log` 搜 `NitoriJS`；KubeJS 侧：`logs/kubejs/server.log` |

---

## 14. 常量与速查

| 名称 | 值 / 说明 |
|---|---|
| 货币 | `gensokyolegacy:coin`；`gensokyolegacy:coin_stack` = 8 coin（**不在** currency 标签） |
| currency 标签 | `#gensokyolegacy:currency` = `coin` + `minecraft:gold_ingot`（只用于 `kind` 判定；`coin` 视图只认 coin） |
| `OfferKind` | `TRADE`（玩家付货币）/ `BUYING`（角色付货币）/ `PROCESSING`（物物） |
| 合成 id 前缀 | `nitorijs:dynamic/<player uuid>/<character path>/<script id>`（自动小写） |
| 补货单位 | 游戏刻（20 = 1 秒；24000 = 1 游戏日） |
| 事件组 | `GL`；事件 `GL.trade`、`GL.tradeComplete`（均仅 server_scripts） |
| `GL.tradeComplete` | `player` / `output` / `characterId` / `offerId`（可空）/ `offer` |
| 静态 API | `GLData.*`，仅在 `ServerEvents.highPriorityData(event => …)` 内使用（见 `docs/DATA-API.md`） |
| 实现入口 | `api/GLEvents.java`、`api/GLTradeEventJS.java`、`api/GLTradeCompleteEventJS.java`、`trade/TradeOfferView.java`、`trade/TradeOfferResolver.java`、`trade/OfferId.java`、`trade/DynamicOffers.java`、`mixin/DatapackRegMixin.java`、`net/SyncedOffersPacket.java` |
