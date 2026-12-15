# NitoriJS — Fabric 1.20.1 工程

NitoriJS 的 **Fabric 1.20.1** 移植工程，与用户维护的 Gensokyo Legacy Fabric 版
（`GensokyoLegacy_Futo`）配套。当前版本 **0.4.0**，与根目录 Forge 1.20.1 主线 `v0.4.0`
（commit `6bd9c13`）同步。

> GL 版本：用户实例运行 `gensokyolegacy-fabric-1.20.1-1.0.9-futo.2.jar`；本工程 `fabric/libs/`
> 的编译依赖是 `gensokyolegacy-fabric-1.20.1-1.0.8.3-futo.1.jar`（`fabric.mod.json` 仍声明
> `>=1.0.8.3-futo.1`）。两者在 0.4.0 新增 mixin 目标上的签名一致，详见[验证记录](#验证记录)。

对外 API 与根目录 Forge 1.20.1 主线**完全一致**（包名 `top.fractureray.nitorijs`、mod id
`nitorijs`），脚本层不需要区分加载器：

- `GL.trade` / `GL.tradeComplete` / `GL.visit`（`EventGroup "GL"`，server 脚本）
- `GLData` 静态数据发射器（`ServerEvents.highPriorityData`），0.4.0 起含 `partyGift` / `partyGiftDefault`
- `/nitorijs selftest <player> [character]`

脚本写法、语义与数据格式见根目录文档：[`../../docs/RUNTIME-API.md`](../../docs/RUNTIME-API.md)、
[`../../docs/DATA-API.md`](../../docs/DATA-API.md)、[`../../docs/INTEGRATION.md`](../../docs/INTEGRATION.md)，
示例见 [`../../examples/kubejs`](../../examples/kubejs)。

## 与 Forge 主线的差异（仅平台层）

源码树与根目录 0.4.0 共用：`src/main/java` 共 **35** 个 Java 文件 = **29** 个共享文件
+ **5** 个平台重写 + **1** 个客户端入口。

| Fabric 文件 | 对应 Forge 实现 |
| --- | --- |
| `NitoriJS.java`（`ModInitializer`） | `@Mod` + `MinecraftForge.EVENT_BUS` |
| `net/NitoriJSNetwork.java` | `SimpleChannel` / `PacketDistributor` |
| `net/SyncedOffersPacket.java`（`FabricPacket` + `PacketType`） | `SimpleChannel` 的 encoder/decoder |
| `command/NitoriJSCommands.java`（`CommandRegistrationCallback`） | `RegisterCommandsEvent` |
| `trade/TradeCacheEvents.java`（`ServerPlayConnectionEvents.DISCONNECT`） | `PlayerEvent.PlayerLoggedOutEvent` |
| `client/NitoriJSClient.java`（`ClientModInitializer`，仅注册收包） | — |

29 个共享文件中，25 个与 Forge 0.4.0 **逐字节相同**（KubeJS Fabric 2001.6.5 的 `dev.latvian.*` API
与 Forge 版同名同签名）；另外 4 个是 Forge 0.4.0 逻辑 + Fabric 专属的“空标签防线”
（详见 [crash_fix_1.md](crash_fix_1.md) 与“常见问题”）：

- `trade/TradeSpecParser.java`：`#forge:` 标签在本加载器为空时自动翻译成等价 common tag；
- `trade/OfferInputView.java`（`resolves()` / `describe()`）、`trade/TradeOfferView.java`
  （`getUnresolvableInput()`）、`trade/TradeOfferResolver.java`：翻译后仍解析不出物品的原料会让整条
  报价被丢弃并打 WARN。

**7 个 mixin**（`nitorijs.mixins.json`，全部 `remap = false`，目标是 GL 自有类）与 Forge 0.4.0 相同：
`DatapackRegMixin`、`PartyGiftMixin`、`ServerCharacterDialogManagerMixin`、
`StructureConfigCharacterVisitMixin`、`TradeProviderMixin`、`TradeOfferMixin`、`VisitTableMixin`。
其中 `PartyGiftMixin`、`VisitTableMixin`、`StructureConfigCharacterVisitMixin` 是 0.4.0 新增，
`TradeOfferMixin` 增加多产出补发。

## 0.4.0 新增 / 变更

完整行为说明见根目录 `docs/RUNTIME-API.md` §4 / §4.5 与 `docs/DATA-API.md` §3.1 / §3.8.1；
Fabric 侧用法与 Forge 相同，要点如下。

### `GL.trade` 多产出 `outputs: [...]`

- `outputs` 与 `output` 二选一，只用于 **TRADE / BUYING**：数组第一件是 GL 界面显示/结算的主产出，
  其余在成交成功后由 NitoriJS 补发（`trade/MultiOutputs.java` 按 `TradeOffer` 实例记录；
  `TradeOfferMixin` 在确认成交后发放，`ServerOfferCache.clearAll()` 一并清理）。
- **PROCESSING 只支持单一输出**：请用 `output`；写了多条 `outputs` 时只保留第一条并打 WARN
  （`NitoriJS: PROCESSING offer '...' has N extra outputs; keeping only the first ...`）。
- `GLData.tradeOffer` 写进 datapack 的静态报价仍只有单个 `result`（GL 数据模型限制）。
- 省略 `id` 时，自动 id 会哈希**全部**产出的物品 id + 数量 + NBT 以及 `coin`（仍不含原料）。

```js
GL.trade(event => {
	event.addOffer({
		id: 'pack/nitori/gear_bundle',
		outputs: ['minecraft:iron_ingot x8', 'minecraft:copper_ingot x4'],
		coin: 64,
		stock: 4,
		restockTime: 24000
	})
})
```

`GL.tradeComplete` 的 `event.output` 仍是第一件主产出（GL 的 `result`）；补发件不在该字段里。

### `GLData.partyGift` / `GLData.partyGiftDefault`（宴会赠礼）

GL 的“宴会赠礼”是每个角色一份 `party_gift` 战利品表；用 emitter 生成，不需要手写 JSON
（示例 [`examples/kubejs/server_scripts/nitorijs/03-party-gift.js`](../../examples/kubejs/server_scripts/nitorijs/03-party-gift.js)）：

```js
ServerEvents.highPriorityData(event => {
	GLData.partyGift(event, 'gensokyolegacy:kawashiro_nitori', {
		tiers: [
			{ min: 0, max: 50, gifts: [{ item: 'minecraft:cherry_sapling', weight: 1 }] },
			{ min: 50, max: 200, gifts: [
				{ item: 'gensokyolegacy:kappa_bento', weight: 20 },
				{ item: 'gensokyolegacy:tengu_sake', weight: 10 }
			] },
			{ min: 200, max: 500, bundle: true, gifts: [
				{ item: 'gensokyolegacy:nitori_wrench' },
				{ item: 'minecraft:iron_ingot' }
			] },
			{ min: 500, gifts: [{ item: 'gensokyolegacy:water_pistol', weight: 1 }] }
		]
	})
	// 没有自己赠礼表的角色共用兜底表：
	// GLData.partyGiftDefault(event, { tiers: [{ min: 0, gifts: [{ item: 'minecraft:apple' }] }] })
})
```

- tier 语法：`{min, max?, bundle?, gifts:[{item|tag, weight?}]}`；`min` 是吸引力下界，
  `max` 省略（或写 0）= 最高档开口，只有最后一档可以开口；档位须升序、不能重叠，可以留空隙
  （落在空隙的吸引力不掉礼物）。`weight` 缺省 1；`item` / `tag` 二选一。
- 普通档按 `weight` 竞争、只抽 1 件；`bundle: true` 把该档拆成多个同条件 pool，**整档全部发放**
  （`PartyGiftMixin` 把 loot 表返回的所有 stack 都掉出来），档内 `weight` 不参与概率。
- 落盘：`data/<实体命名空间>/loot_tables/party_gift/<实体 path>.json`；
  `partyGiftDefault` 写 `data/gensokyolegacy/loot_tables/party_gift/default.json`。`/reload` 生效
  （战利品表是 reload listener）。
- 没有自己表的角色走 GL 的 `gensokyolegacy:party_gift/default`；示例 `03` 只覆盖荷取一人的表。

### `GL.visit`（拜访/住所概率）

`GL.visit` 在 GL 判断“今天她来不来”时触发（`VisitTable.remaining`），可覆盖某个
结构 + 角色组合的每日到访概率与停留时长。**只对 `structure_config.visitors` 里已有的组合触发**；
新增访客仍需用 `GLData.structureConfig` 整份覆盖该结构。事件是**高频查询**（访客模块每 tick、
生成器每秒都会问一次），回调请保持轻量，不要假设每天只触发一次。

```js
GL.visit(event => {
	if (event.structureId !== 'gensokyolegacy:marisa_house') return
	if (event.guestId !== 'gensokyolegacy:kawashiro_nitori') return

	event.setChance(0.85)      // 0..1，自动 clamp
	event.setStay(3600, 6000)  // 游戏刻；20 tick = 1 秒；GL 的全局 visit 倍率仍会生效
	// event.cancelVisit()     // 今天这个组合不出现
})
```

| 属性 / 方法 | 说明 |
|---|---|
| `structureId` / `guestId` | 结构 id / 角色实体类型 id |
| `dimensionId` / `pos` | 住所实例的维度与位置 |
| `chance` / `defaultChance` | 当前概率 / datapack 原值 |
| `setChance(v)` | 覆盖概率，自动 clamp 到 0..1 |
| `setStay(min, max)` | 覆盖停留时长（tick），`max` 至少抬到 `min` |
| `cancelVisit()` | 当天该组合不出现（返回 0） |

`setStay` 的时长仍会乘 GL 的全局 visit 倍率并 clamp 到 1..12000 tick；`setChance(1)` 表示“每天都来”，
不是“立即强制生成”，生成时机仍由 GL 的时长窗口/调度器控制。只影响服务端调度。示例见
[`examples/kubejs/server_scripts/nitorijs/04-visit.js`](../../examples/kubejs/server_scripts/nitorijs/04-visit.js)。

> 触发/调试：在住所范围内执行 `/gensokyo visit info`（权限 2）会遍历该结构的 visitors 并调用
> `VisitTable.remaining`，因此会触发 `GL.visit`；`/gensokyo visit <character>` 是强制到访
> （`VisitScheduler.force`），不经过该事件。事件在 GL 的窗口/已取消判定之前触发，当天窗口外或已
> dismiss 时也会 fire（是否真的到访仍由 GL 的状态决定）；回调里请按 `structureId` / `guestId` 过滤并保持轻量。

## 示例脚本

示例在仓库根的 [`examples/kubejs`](../../examples/kubejs)（拷到实例的 `kubejs/`；Fabric 与 Forge 共用）：

| 文件 | 内容 |
| --- | --- |
| `01-trade-basics.js` | `GL.trade` 基础：全局涨价、按角色加货/删货、BUYING / PROCESSING、conditions、`GL.tradeComplete` |
| `02-nitori-shop.js` | 主题示例：删改原版报价、按等级定价、多种物品来源；新增 Create 的 `brass_from_copper_zinc`（铜锭 + `#forge:ingots/zinc` → `create:brass_ingot x2`，PROCESSING 单产出） |
| `03-party-gift.js` | `GLData.partyGift` 宴会赠礼阶梯示例（改一档 / 保一档 / bundle 档 / 二选一档） |
| `04-visit.js` | `GL.visit` 示例：雾雨邸的河城荷取（GL 数据：chance 0.3、停留 2400–6000 tick）改成 0.85、3600–6000 tick |

- `02` 的黄铜配方原料 `#forge:ingots/zinc` 在 Fabric 上自动翻译：候选 `#c:zinc_ingots` →
  `#c:ingots/zinc` → `#c:zincs` → `#c:zinc`，Create Fabric 0.5.1 提供 `#c:zinc_ingots`；该条只在
  装了 Create 时注册（`Item.exists('create:brass_ingot')`）。
- 如果实例的 `kubejs/server_scripts/nitorijs/` 里还留有 `04-multi-io.js` / `05-visit.js`（不属于
  0.4.0 示例集，仓库里没有这两个文件），请删除，避免旧脚本额外注册报价/事件。

## 构建

要求（与 `GensokyoLegacy_Futo` 相同，便于共用缓存）：

- Gradle **9.3.0**（wrapper 已带）、Fabric Loom **1.15.5**
- Gradle 守护进程用 **JDK 21**（见 `gradle.properties` 的 `org.gradle.java.home`），
  产物目标 **Java 17**
- 依赖已在 `libs/`（52 个 jar），可离线构建

```bash
cd NitoriJS/fabric
./gradlew build --offline          # 产物: build/libs/nitorijs-fabric-1.20.1-0.4.0.jar
```

构建产物包含：`fabric.mod.json`、jar 根 `kubejs.plugins.txt`、`nitorijs.mixins.json`（7 个 mixin）、
`LICENSE-nitorijs`；Java 目标 17。

> 版本号沿用 Forge 主线的 `0.4.0`（`gradle.properties` 的 `mod_version`），jar 名为
> `nitorijs-fabric-1.20.1-0.4.0.jar`。

## 安装 / 运行

一个 Fabric 1.20.1 实例需要：

| 依赖 | 版本 |
| --- | --- |
| Fabric Loader | ≥ 0.15.7（工程测试用 0.16.14） |
| Fabric API | ≥ 0.92.2+1.20.1（工程用 0.92.2；`libs/` 内为 0.92.13） |
| Gensokyo Legacy (Fabric) | 用户实例运行 **`1.0.9-futo.2`**；`fabric/libs/` 编译依赖是 `1.0.8.3-futo.1`（`fabric.mod.json` 声明 `>=1.0.8.3-futo.1`）。两者在 0.4.0 新增 mixin 目标上的签名一致；修复构建/版本差异见 [crash_fix_1.md](crash_fix_1.md) |
| KubeJS (Fabric) | ≥ `2001.6.5-build.26` |
| Rhino (Fabric) + Architectury | KubeJS 的硬依赖，随 KubeJS 一起装 |

把 `nitorijs-fabric-1.20.1-0.4.0.jar` 放进 `mods/` 即可；GL Fabric jar 已自带 Porting Lib
等嵌套依赖，无需额外安装。

KubeJS 通过 jar 根 `kubejs.plugins.txt` 发现插件（Fabric 2001.6.5 仍然如此，已按字节码验证），
**不需要** `fabric.mod.json` 之外的入口。

## 开发运行

```bash
cd NitoriJS/fabric
./gradlew runServer                        # 开发服务器（run/ 目录，eula 已置 true）
./gradlew runClient -PjoinServer=127.0.0.1:25565   # 开发客户端直连开发服务器
./gradlew runServer -PmixinDebug           # 打印每个 mixin 的应用并导出到 run/.mixin.out
```

`libs/` 里的 GL/KubeJS 等 jar 同时作为 `modLocalRuntime` 注入 `runServer`/`runClient`，
所以开发运行就是玩家那套 mod 组合，不需要另建实例点。联调更高版本 GL 时，可临时把 `devMods`
里的 GL 换成对应版本的 dev 副本（编译依赖仍是 `libs/` 里的 `1.0.8.3-futo.1`）。

> **开发客户端限制（不是生产问题）**：GL 已发布的 Fabric jar 里有少量
> `@Inject(..., remap = false)` 且成员描述符是 intermediary（`class_XXXX`）的 mixin
> （例如 `l2screentracker` 的 `NetworkHooksMixin`）。Loom 的开发启动器在运行期重映射类，
> 但会遵守 `remap = false`，于是这些注解与 named 开发类路径对不上，`runClient` 会在 GL 自己的
> mixin 处失败。生产环境（Launcher 启动、intermediary 全链路）不受影响：同一 jar 在
> `GensokyoLegacy_Futo` 实例里工作正常。做客户端联调时，可用未混淆的 GL 构建产物或临时把
> 这些注解的 `remap` 翻成 true 的 dev-only 副本喂给 Loom（本次验证即如此，未改动仓库文件）。

## 验证记录

### 0.3.0 基线（2026-12-06 / 07，保留作回归参考）

构建：`./gradlew build --offline` 绿；jar 内 `fabric.mod.json`（version 展开）、
`kubejs.plugins.txt`、`nitorijs.mixins.json`（无 refmap）齐全，remapJar 后 MC 引用均为
intermediary，GL 类名保持原样。

开发服务器（`runServer`）：

- 全部 mod 解析/加载成功，GL、KubeJS、NitoriJS 0.3.0 同时在线；服务器 `Done (...)` 正常启动
- `NitoriJS KubeJS plugin initialised`：`kubejs.plugins.txt` 发现成功
- 脚本绑定可用：`GL = object`、`GL.trade / GL.tradeComplete = function`、`GLData = function`
- `GLData` 静态发射器落盘：trade / dialog + starter / quest / gift 数据均由测试脚本写出
- `GL.trade` 事件在 Fabric 上触发：`[trade-runtime] fire: player=... offers=20`，脚本追加后 `offers=25`
- `/nitorijs selftest`：`offers=21`（10 个 GL 静态 + 1 个脚本静态 + 10 个脚本动态 offer），
  id 列表含 `nitorijs:dynamic/<uuid>/kawashiro_nitori/...`，说明动态报价解析链路完整
- 当时的 4 个 mixin 全部应用成功（`-PmixinDebug` 日志）：
  `DatapackRegMixin` → `DatapackReg`、`TradeOfferMixin` → `TradeOffer`、
  `ServerCharacterDialogManagerMixin` → `ServerCharacterDialogManager`、
  `TradeProviderMixin` → `TradeProvider`；导出类在 `run/.mixin.out`

开发客户端（`runClient -PjoinServer`，GL 用 dev-only 未混淆副本绕过上面的开发限制）：

- 客户端启动、加载资源、进入世界，无包处理异常
- 客户端收到并应用定义同步包：`NitoriJS: synced 10 script-defined offers to client`
  （`TradeProvider.open()` → `TradeProviderMixin` → `SyncedOffersPacket` → 客户端接收器）

未自动覆盖（需要真机/人工）：在交易界面里**成交**一次以触发 `GL.tradeComplete`；
客户端交易界面渲染的完整目视确认。

### 0.4.0 同步（2026-12-14，E2E 已验证）

环境：`./gradlew clean build --offline` 绿，产物 `nitorijs-fabric-1.20.1-0.4.0.jar`（187,544 B，内含
`fabric.mod.json` version=0.4.0、7 个 mixin、新增 6 个类），`src/main/java` 35 个 Java 文件。

GL 兼容性核对（javap `-s` / 类 CRC / 字节码对照）：

- 3 个新 mixin 的全部目标签名在 `fabric/libs` 的 `1.0.8.3-futo.1` 与实例 `1.0.9-futo.2` 中逐行一致；
  `PartyGift`、`PartyModule`、`VisitTable`、`AppealConsumedCondition` 两版字节码相同，`CharacterVisit`
  仅 LineNumberTable 不同；`StructureConfig` 的 `of/visitOf/visitors` 未变（`rooms/interior/house` 改为
  `pieces`，NitoriJS 未引用旧访问器）。
- 1.20.1 战利品表路径是复数 `data/<ns>/loot_tables/party_gift/<path>.json`；`appeal_consumed` 的
  `min/max/invert` 字段与 `max:0` 开放上界语义和 GL 自带表一致。
- Create Fabric 0.5.1 提供 `#c:zinc_ingots`（不含 `#forge:ingots/zinc`）；`TradeSpecParser.tag` 第 1 个
  候选即命中。

dev E2E（`runServer -PmixinDebug` + `runClient -PjoinServer`；dev runtime 用实例 GL `1.0.9-futo.2` 的
dev-only 副本 + `examples/kubejs` 全套 + 临时探针；`run/` 探针与 `build.gradle` 临时改动已清理还原）：

- 7/7 mixin 应用（`Preparing nitorijs.mixins.json (7)`）：`DatapackRegMixin`→`DatapackReg`、
  `TradeOfferMixin`→`TradeOffer`、`StructureConfigCharacterVisitMixin`→`StructureConfig$CharacterVisit`、
  `PartyGiftMixin`→`PartyGift`、`ServerCharacterDialogManagerMixin`→`ServerCharacterDialogManager`、
  `TradeProviderMixin`→`TradeProvider`、`VisitTableMixin`→`VisitTable`。
- 脚本：`Loaded 15/15 KubeJS server scripts ... 0 errors and 0 warnings`；`01/02/03/04-visit` 与
  `nitorijs_test` 全加载；`[NitoriJS] wrote party_gift table for gensokyolegacy:kawashiro_nitori`。
- 标签翻译：`#forge:ingots/iron` → `#c:iron_ingots`、`#forge:ingots/zinc` → `#c:zinc_ingots`（INFO 日志）。
  dev 实例无 Create，`02` 的 `brass_from_copper_zinc` 按 `Item.exists` 分支不注册（符合预期；Create 实机待用户确认）。
- 多产出：`outputs: ['minecraft:diamond x2', 'minecraft:emerald x3']` 的 TRADE 报价（coin=5）；
  selftest 解析后直接 `offer.doTrade` + 补上 GL 主产出，背包 `[10 coin]` → `[5 coin, 3 emerald, 2 diamond]`：
  5 铜被扣、diamond×2 为主产出、emerald×3 由 `TradeOfferMixin` 补发；`GL.tradeComplete` 监听器同时触发。
- PROCESSING 多产出裁剪：`PROCESSING offer '.../probe/multi-process' has 1 extra outputs; keeping only the first ...` WARN。
- 宴会赠礼：`partyGift`（03）与 `partyGiftDefault`（探针 bundle 档）生成的表已进入服务端战利品表
  （`getLootTable(...)` 非 EMPTY）；pool 数 `default=2`（GL 自带 default 为 3）、`kawashiro_nitori=5`
  （GL 自带为 4；03 的 bundle 档 2 件拆 2 pool → 1+1+2+1），证明 KubeJS 高优先级数据包覆盖生效、bundle 拆 pool 正确。
- `GL.visit`：`VisitTable.remaining` 对 `marisa_house + kawashiro_nitori` 触发事件（default=0.3/2400–6000）；
  探针 `setChance(1.0)` + `setStay(12000,12000)` → `remaining=11000`（当日 time=1000）；`cancelVisit()`
  → `remaining=0`；再次 override → `11000`（`VisitContext` 每次调用后清理）。
- 客户端：`NitoriJS: synced 19 script-defined offers to client`，进服与交易界面打开无异常。

未自动覆盖（需真机目视）：Create 实机的 `brass_from_copper_zinc`（铜+锌 → 黄铜）与扣除；宴会实际离席时
`PartyGiftMixin` 的掉落（bundle 档掉全部、非 bundle 掉 1 件）；交易界面点击成交的 UI 交互（本次多产出
通过直接调用 `doTrade` 验证同一路径）。

> dev 客户端登录曾两次 `ReadTimeoutException`，同一服务器重试即成功，属本地瞬时问题，未复现为代码问题。

## 常见问题

### Fabric 实例比 Forge/NeoForge 实例少了一些商品

先确认两边 `kubejs/` 的内容一致——NitoriJS 只负责把脚本/数据包里的报价搬进界面，商品数量差异
多数是脚本没拷全。仓库示例（0.4.0）的结构：

- `kubejs/server_scripts/nitorijs/01-trade-basics.js`、`02-nitori-shop.js`：整包示例（全局涨价、
  按角色加货/删货、BUYING / TRADE / PROCESSING 各若干条；`02` 另含 Create 黄铜配方一条）
- `kubejs/server_scripts/nitorijs/03-party-gift.js`：`GLData.partyGift` 宴会赠礼表示例（不产生报价）
- `kubejs/server_scripts/nitorijs/04-visit.js`：`GL.visit` 拜访概率示例（不产生报价）
- `kubejs/server_scripts/nitorijs_test/`：自测脚本（只加 4 条 `test/*` 报价）
- `kubejs/startup_scripts/`、`kubejs/client_scripts/`：注册与客户端文案

对比日志最快：

- 两边都应出现 `Loaded script server_scripts:nitorijs/...`；只看到 `nitorijs_test/*` 说明整包
  示例脚本没拷过去。
- `GL.trade` 的 `[trade-runtime] fire: ... offers=N` 是当前板上的报价数：0.3.0 基线时装了 01+02
  示例的实例是 `23 → 28`，只装 `nitorijs_test` 的实例是 `11 → 16`；0.4.0 的 `02` 在装 Create 时
  会多一条 `brass_from_copper_zinc`（具体计数以 0.4.0 实测日志为准）。
- 脚本里的 `conditions`、等级判断（示例里红石块要 20 级）和 `Item.exists('create:...')` 分支
  也会让两边显示的条目不同（mod 列表不同时属于预期行为）。

### 界面上原料显示 `?`（Fabric）或 `Empty Tag: ...`（NeoForge）

两种显示都表示“这个原料标签在当前加载器里为空”——例如 `forge:ingots/iron` 在 Fabric 上
没有 mod 提供（Fabric 时代的通用标签是 `c:iron_ingots`），NeoForge 1.21.1 的 `forge:ingots/iron`
同样可能为空。区别只是 GL 不同分支的文案：GLF 修复版写 `?`，GL 1.21.1 写 `Empty Tag: ...`。

NitoriJS 会先把 `#forge:` 标签自动翻译成 Fabric common tag 的等价写法（`#forge:ingots/iron` →
`#c:iron_ingots`、`#forge:gems/emerald` → `#c:emeralds`、`#forge:tools/pickaxe` → `#c:pickaxes` 等，
日志打 INFO），翻译不了的标签会丢弃整条报价并打 WARN。换上包含该逻辑的最新 jar 后，示例里的
`test/ingots` 会显示 4 个铁锭而不是 `?`。详见 [crash_fix_1.md](crash_fix_1.md)。

0.4.0 的 `02-nitori-shop.js` 里 `brass_from_copper_zinc` 的原料 `#forge:ingots/zinc` 走同一规则：
Fabric 上依次尝试 `#c:zinc_ingots`、`#c:ingots/zinc`、`#c:zincs`、`#c:zinc`，Create Fabric 0.5.1
提供 `#c:zinc_ingots`，装 Create 时会命中第一条（运行期证据见验证小节）。

### 0.4.0 的 `outputs` / `partyGift` / `GL.visit` 不生效？

- `outputs` 多产出只在 **TRADE / BUYING** 上补发，且要实际成交；PROCESSING 只保留第一条并打
  WARN（见上“0.4.0 新增 / 变更”）。
- `03-party-gift.js` 写的是 GL 的 `party_gift` 表：只有宴会中客人离席时 GL 才 roll 该表；
  `/reload` 后生效。
- `GL.visit` 只对 `structure_config.visitors` 里已有的组合触发（例如雾雨邸的荷取）；它改的是
  “今天来不来”的概率/停留，不会立即生成实体，也不新增访客。

## 目录

```
NitoriJS/fabric/
├── build.gradle          # Loom 1.15.5 / Mojmap / Java 17；compile 与 dev-run 依赖
├── settings.gradle
├── gradle.properties     # 版本与 JDK 21 构建宿主
├── gradlew(.bat), gradle/wrapper/
├── libs/                 # 52 个依赖 jar（已跟踪，勿删）
├── docs/                 # 本页 + crash_fix_1.md（崩溃修复/排查）
└── src/main/
    ├── java/top/fractureray/nitorijs/**   # 35 文件（29 共享 + 5 平台重写 + 1 客户端入口）
    └── resources/{fabric.mod.json, kubejs.plugins.txt, nitorijs.mixins.json}  # 后者 7 个 mixin
```

## License

LGPL-2.1，与仓库根 `LICENSE` 及上游一致。
