# NitoriJS 1.20.1 → NeoForge 1.21.1 迁移说明

本文记录本轮移植的**技术决策、证据和对外行为差异**。1.20.1 工程（父目录 `NitoriJS/`）保持不变，
1.21.1 是独立工程（`NitoriJS/1.21.1/`），共用同一份设计/脚本 API 形状。

来源证据：
- `_research121/reports/gl-api.md`（GensokyoLegacy 1.0.8.2 + 1.21.1 API 勘察，816 行）
- `_research121/reports/kubejs-neo-api.md`（KubeJS 2101 + NeoForge 21.1.154 API 勘察，1110 行）
- `_research121/reports/deps.md`（compileOnly 依赖来源与完备性）

---

## 1. 版本组合（关键决策）

| 项 | 1.20.1 | 1.21.1 | 说明 |
| --- | --- | --- | --- |
| 加载器 | Forge 47.4.28 | NeoForge `[21.1.62,)`，**编译用 21.1.154** | 运行实例是 NeoForge **21.1.265** |
| 构建 | ForgeGradle 6.0.54 + MixinGradle 0.7 | **ModDevGradle 2.0.90** | 不沿用 ForgeGradle |
| Java | 17 | **21** | `jdk-21.0.2` |
| Gradle | 8.12 | 8.12 | 复用同一 wrapper |
| GL | 1.0.8.3+1.20.1 | **1.0.8.2+1.21.1** | `libs/` 内 jar 为准 |
| KubeJS | 2001.6.5 (Forge) | **2101.7.2-build.368** (NeoForge) | |
| 映射 | SRG + refmap | **官方 Mojang 名，无 SRG/reobf、无 refmap** | NeoForge 1.21.x 现状 |

**为什么编译用 21.1.154**：本机到 `maven.neoforged.net` 不通，离线缓存里最新的 NeoForge 是
**21.1.154**（`~/.gradle/caches/modules-2/files-2.1/net.neoforged/neoforge/21.1.154/` 含
universal/userdev/sources/moddev-config 全套，neoform runtime 与 1.21.1 client/server jar 也已缓存）。
KubeJS 2101 自身要求 NeoForge `[21.1.199,)`，但那是**运行期** FML 依赖声明：编译期把 KubeJS jar 当
flat-file `compileOnly` 依赖，不解析它的传递依赖，因此 21.1.154 编译完全可行；用户实机实例是 21.1.265，
满足 KubeJS 要求。21.1.x 都是 patch 级兼容、无 reobf，所以「低版本编译、高版本运行」安全。

**依赖 jar 从哪来**：GL 1.0.8.2 jar 自带 `META-INF/jarjar/` 13 个依赖（l2core/l2serial/l2library/
l2modularblocks/l2itemselector/l2damagetracker/l2menustacker/l2tabs/danmaku_api/fast_projectile_api/
Registrate/GeckoLib/TerraBlender），已逐字节复制进 `libs/` 供 `compileOnly`。curios / patchouli / jei
本地没有 1.21.1 版本，但 NitoriJS 的 API 面不触碰它们（见 `deps.md` 的 javac 探针证据）。

---

## 2. 构建脚本差异

- `plugins { id 'java-library'; id 'net.neoforged.moddev' version '2.0.90' }`，无 MixinGradle。
- `neoForge { version = neo_version; runs { client/server } ; mods { ... } }`；**不配置 parchment**
  （需要联网，且对本项目无收益）。
- `compileOnly fileTree(dir: 'libs', include: ['*.jar'])`：GL/KubeJS/Rhino 及其依赖闭包。
- Mixin 支持由 MDG 自带：`net.fabricmc:sponge-mixin:0.15.2+mixin.0.8.7` 与
  `io.github.llamalad7:mixinextras-neoforge:0.4.1` 已在 compile classpath（`net.neoforged:neoforge`
  的 compile scope），**不需要** `annotationProcessor org.spongepowered:mixin:processor`。
- `compileJava` 目标 Java 21（toolchain 在 `gradle.properties` 显式指向 `jdk-21.0.2`，禁止自动下载）。
- `processResources` 仍展开 `neoforge.mods.toml` 的 `${...}` 占位符。
- `jar` manifest 保留 `MixinConfigs`（与 GL 自身一致，兼容两种注册方式）。

离线构建命令：

```bash
cd "D:/codename_EndDavid/hello java/NitoriJS/1.21.1"
./gradlew build --offline --console=plain
```

---

## 3. 入口层

| 1.20.1 | 1.21.1 |
| --- | --- |
| `@Mod(MOD_ID)` + 无参构造器 | `@Mod(MOD_ID)` + `NitoriJS(IEventBus modBus, ModContainer container)`（FML 按类型注入） |
| `MinecraftForge.EVENT_BUS.addListener(...)` | `NeoForge.EVENT_BUS.addListener(...)` |
| `net.minecraftforge.event.server.ServerStoppedEvent` | `net.neoforged.neoforge.event.server.ServerStoppedEvent` |
| `net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent` | `net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent` |
| `net.minecraftforge.event.RegisterCommandsEvent` | `net.neoforged.neoforge.event.RegisterCommandsEvent` |
| `SimpleChannel`/`NetworkRegistry.newSimpleChannel` + `messageBuilder` | `RegisterPayloadHandlersEvent` → `PayloadRegistrar.playToClient` + `CustomPacketPayload` + `StreamCodec` + `PacketDistributor.sendToPlayer` |

注意（教训）：**不要用 `@EventBusSubscriber`**。编译目标 21.1.154 的 FML（4.0.38）里它默认走 GAME
总线，模组事件会直接抛异常；运行实例 21.1.265 的 FML（4.0.45）会忽略 `bus` 自动分派——同一份代码
在两个版本行为不同。统一在 `@Mod` 构造器里显式 `modBus.addListener(...)` / `NeoForge.EVENT_BUS.addListener(...)`。

`net/SyncedOffersPacket`：手写 DTO，`ItemStack` 走 `ItemStack.OPTIONAL_STREAM_CODEC`（1.21.1 的
ItemStack 已 DataComponents 化，`save(CompoundTag)`/`ItemStack.of(tag)` 不存在）；ingredient 仍传
候选 stack 列表，客户端只用于显示。

命令 `/nitorijs selftest` 原样保留；`EntityType#create(Level)` 仍可用。

---

## 4. KubeJS 插件层（2101）

| 1.20.1 (KubeJS 2001) | 1.21.1 (KubeJS 2101) |
| --- | --- |
| `extends dev.latvian.mods.kubejs.KubeJSPlugin`（抽象类） | `implements dev.latvian.mods.kubejs.plugin.KubeJSPlugin`（接口，全 default 方法） |
| `void registerEvents()` + `EventGroup#register()` | `void registerEvents(EventGroupRegistry registry)` + `registry.register(GROUP)` |
| `registerBindings(BindingsEvent e)`，`e.getType()`/`e.add` | `registerBindings(BindingRegistry b)`，`b.type()`/`b.add` |
| `void onServerReload()` | **不存在**；用 `clearCaches()`（KubeJS 在每次 `ScriptManager#reload` 开头调用）或 `afterScriptsLoaded(ScriptManager)` |
| 脚本事件类 `extends EventJS` | 脚本事件类 `implements KubeEvent` |
| 插件发现：jar 根 `kubejs.plugins.txt` | **不变**（仍是唯一发现机制，无注解、不扫类） |

`GL` 全局名仍自动生成：KubeJS 把注册过的 `EventGroup`（按 name）绑定到脚本全局，与 1.20.1 相同。

---

## 5. 运行时交易层（mixin）

**4 个 1.20.1 mixin 全部平移成功**，只有一处实质改动：

| mixin | 1.21.1 改动 |
| --- | --- |
| `ServerCharacterDialogManagerMixin#getTradeOffers` | 无（签名/包名不变） |
| `DatapackRegMixin#get` | `@Mixin` 目标 `dev.xkmc.gensokyolegacy.compat.l2lib.DatapackReg` → **`dev.xkmc.l2core.init.reg.datapack.DatapackReg`**；registry key 比较改用 `CodecRegistry.TRADE.key()` |
| `TradeProviderMixin#open` | 无（`TradeProvider` 仍是 record，`sp()`/`ch()` 不变） |
| `TradeOfferMixin#doTrade` | 无（`TradeOffer` 的 javap 与 1.20.1 逐行一致） |

补充事实（调查中得到，避免以后重复踩）：

1. **record 是 final 不阻止 `@Inject`**。Mixin 0.8.7 没有「目标类 final 就拒绝」的校验（只有
   `@Shadow target is final`、`@Overwrite` 禁止作用于 final 方法等限制）；1.20.1 实机也证明了
   record 目标可注入。所以不需要 `@WrapOperation` 或事件替代方案。
2. **GL 1.21.1 的 `CodecRegistry.Keys.TRADE` 是缺陷值** `gensokyolegacy:trade_offer`，而真实注册的
   registry key 是 `gensokyolegacy:trade`（jar 内数据目录可证，`trade_offer` 出现 0 次）。
   `TradeOffer.HOLDER` 因此是死代码。NitoriJS 所有需要该 key 的地方都用 `CodecRegistry.TRADE.key()`
   （`DatapackReg` 的 record 组件），静态数据目录用 `gensokyolegacy/trade`。
3. GL 1.21.1 **没有任何交易相关 NeoForge 事件**；`TradeOffer#doTrade` 仍是唯一结算点，
   `DatapackReg#get` 仍是 4 处 id→Holder 解析的唯一入口，所以 hook 结构不变。
4. Mixin 配置：`compatibilityLevel: "JAVA_21"`、**无 refmap**、用 `neoforge.mods.toml` 的
   `[[mixins]] config="nitorijs.mixins.json"` 注册（GL 自己也是这么做的，同时保留 manifest 的
   `MixinConfigs`）。

---

## 6. 静态数据层（GLData）——变化最大的一块

### 6.1 脚本入口：`ServerEvents.highPriorityData` 已移除

KubeJS 2101 删除了 `DataPackEventJS` / `ServerEvents.highPriorityData`。替代是
`ServerEvents.generateData(stage, event => ...)`，`stage ∈ {'before_mods','after_mods','last'}`（必填），
事件对象实现 `dev.latvian.mods.kubejs.generator.KubeDataGenerator`（`KubeResourceGenerator extends KubeEvent`）。

GLData 中 `event.addJson(id, json)` → `event.json(id, json)`，path 语义完全一致（id →
`data/<namespace>/<path>.json`）。包作者的新写法：

```js
ServerEvents.generateData('after_mods', event => {
    GLData.tradeOffer(event, { id: 'nitorijs:...', character: '...', ... })
})
```

### 6.2 datapack registry：路径不变

`data/<entry namespace>/gensokyolegacy/<dir>/<entry path>.json`（dir ∈
`dialog` / `dialog_starter` / `quest` / `trade`）。GL 1.21.1 的 registry id 与 1.20.1 相同。
注意 datapack registry 只在**世界加载**时读取，`/reload` 不重建它们（与 1.20.1 一致）。

### 6.3 data map：整体换成 NeoForge `data_maps`

1.20.1 走 l2library 自建 loader：`data/<ns>/gensokyolegacy_config/<map>/<key ns>/<key path>.json`。
1.21.1 GL 改用 **NeoForge DataMap**：

```
data/<mapId 命名空间>/data_maps/<registry 目录>/<map 名>.json
```

- registry 目录映射：`item` / `block` / `entity_type` / `worldgen/structure`。
- 文件名必须是 map 名（`character_config.json`、`gift_data.json`…），且文件命名空间必须等于
  map id 的命名空间 → NitoriJS 写的是 **`data/gensokyolegacy/data_maps/...`**。
- JSON 结构：`{"replace": bool?, "values": {id: value}, "remove": [...]}`。
- **同一个 (namespace, map) 只能有一个文件**；多个数据包写同一路径会按 pack 顺序合并。
  因此 GLData 的多次 emitter 调用必须**累积到内存、一次性写出**（1.20.1 是「一条一文件」）。
- DataMap 在每次资源重载时刷新 → **`/reload` 即可生效**（比 datapack registry 友好）。
- 不能用 `KubeDataGenerator.dataMap(...)` 的类型化 API：GL 的 `DataMapType` 在 GL jar 内嵌的 l2core
  jarjar 里，编译期不可见。只能写 JSON。
- 合并实现：`DataFiles#dataMap` 每次 emitter 调用时用 `event.getGenerated(同一 id)` 读回已写的
  `payload.values`，把新 key 合并进去再整体重写（KubeJS `VirtualResourcePack#add` 按 id 覆盖，
  `/reload` 前会 `reset()` 清空 → 不需要额外状态）。
- `GLData.dataMap` 的 `mapName` 只接受 11 个已知 GL map 名，或显式的 `"<registry 目录>/<map 名>"`
  （例如 `item/future_map`）；未知名字直接报错（1.20.1 是静默写一个无效路径）。
- 覆盖 GL 自带 data map 时脚本必须用 stage `'after_mods'`（虚拟包排在 mod jar 之后）；
  用 `'before_mods'` 会被 GL 的默认值盖掉。

### 6.4 JSON 细节变化

- `ItemStack` → JSON：1.21.1 用 `ItemStack.CODEC.encodeStart(RegistryOps<JsonElement>, stack)`，
  `RegistryOps` 从 `event.getRegistries().json()` 取；**必须用 RegistryOps**（裸 `JsonOps` 对引用
  registry 的 DataComponents 不可靠）。产出形态 `{id, count, components}`（小写 `count`，无 `tag`，
  空栈要用 `OPTIONAL_CODEC`）。
  实现上 `GLData` 的方法参数直接声明为 `JsonObject`/`JsonElement`，由 KubeJS 2101 的内置 type
  wrapper（`JsonUtils`；`ItemStack` 通过 KubeJS 的 `WithCodec` 实现 `JsonSerializable`）在调用边界
  把脚本值转成 JSON，因此脚本里 `output: Item.of('minecraft:diamond', 3)` 仍然可用。
- `Ingredient` 字段形态：1.21.1 用 `Ingredient.MAP_CODEC_NONEMPTY` → **`{"item": ...}` 或
  `{"tag": ...}`（+ `count`/`text`）**；1.20.1 的 `{"items":[...]}` 不再被接受。
- `ResourceLocation` 无 public 构造器：`ResourceLocation.fromNamespaceAndPath(ns, path)` /
  `ResourceLocation.parse(s)`。
- DFU 8.0.16 删除了 `Codec#getOrThrow(boolean, Consumer)`，改用
  `getOrThrow(Function<String, E>)` / `result()` / `getPartial().ifSuccess()`。
- 静态层不再依赖运行期 `trade.TradeSpecParser`/`trade.GLRefs`（coin id 与 `Nx id` 解析自包含在
  `api/data` 内），避免两个包互相耦合。

### 6.5 `GLData` 对外签名变化（脚本无感）

| 方法 | 1.20.1 | 1.21.1 |
| --- | --- | --- |
| 全部 17 个 emitter | 第一参数 `DataPackEventJS` | 第一参数 `KubeDataGenerator` |
| `tradeOffer` / `tradeOffers` | 第二参数 `Object` | 第二参数 `JsonElement`（JS 对象/数组写法不变；Java 侧不再接受裸 `List`/`Map`） |
| 其余 15 个 emitter | — | 仅第一参数变，方法名/参数形状/字段名不变 |

调用方式：`event.addJson(...)` 概念在脚本层不存在（GLData 内部处理），脚本仍是
`GLData.tradeOffer(event, { ... })`。

---

## 7. 包作者需要改的东西（脚本）

1. 静态数据：`ServerEvents.highPriorityData(event => ...)` → `ServerEvents.generateData('after_mods', event => ...)`，
   **stage 参数必填**；其余参数不变。
2. data map 类 emitter（`characterConfig` / `giftData` / …）的**值对象 JSON 形状不变**（字段名 1.21.1 未变），
   但落盘路径和生效时机变了：现在是 NeoForge data map，`/reload` 生效；`GLData.dataMap` 的 map 名
   只接受已知 11 个或显式 `"<registry 目录>/<map 名>"`。
3. 交易报价（静态或动态）的 `inputs` 里**不要**再写 `{items: [...]}`；用 `{item: 'id', count: n}` 或
   `{tag: '#tag', count: n}`。静态 `output` 仍是 1.21.1 的 `{id, count, components?}` 形态，
   但也支持字符串 `'4x minecraft:iron_ingot'` 和 `Item.of(...)`。
4. `GL.trade` / `GL.tradeComplete` 的脚本代码**不需要改**。
5. 物品 id 里 `gensokyolegacy:coin`、`#gensokyolegacy:currency` 标签不变。
6. 动态报价 spec 里不再支持 1.20.1 的 `tag`/`nbt` 物品 NBT 字段（1.21.1 换 data components）：
   用 `Item.of(...)` 或在 spec 里给 `components`。
7. **0.4.0 新增**（与 1.20.1 写法一致，只有下面几处 1.21.1 特有差异，详见 §9）：
   - 多产出：运行期 `GL.trade` 的 `outputs: [...]`（TRADE/BUYING）；PROCESSING 写了多条也只保留第一条并 WARN；
     静态 `GLData.tradeOffer` 仍只有单个 `result`。
   - 宴会赠礼：`GLData.partyGift` / `partyGiftDefault` 写在 `ServerEvents.generateData('after_mods', ...)` 里；
     1.21.1 的 loot 表目录是单数 `loot_table`（`data/<实体命名空间>/loot_table/party_gift/<实体>.json`）。
   - 拜访事件：`GL.visit(event => {...})`，写法同 1.20.1。
   - tag 继续用 `#c:...`（如 02 示例的 `#c:ingots/zinc`），不要写 `#forge:`。

---

## 8. 验证状态

| 项 | 状态 |
| --- | --- |
| 1.21.1 编译验证（`./gradlew build --offline`） | ✅ 见 `VERIFY.md` |
| jar 内容（neoforge.mods.toml / kubejs.plugins.txt / mixins.json / logo.png） | ✅ 见 `VERIFY.md` |
| 实机：mod 加载、KubeJS 插件发现、payload 注册、**7 个 mixin** 应用 | ✅ 1.21.1-NeoForge 实例（NeoForge 21.1.265） |
| 实机：`GL.trade` 触发 + 动态报价进入板面 + `DatapackReg#get` 解析 | ✅ 23/23（0.4.0 轮） |
| 实机：`GLData` 静态条目进入 `gensokyolegacy:trade`（87 条，含 4 条脚本条目） | ✅ |
| 实机：data map（NeoForge `data_maps`）生效（gift_data / default_dialog） | ✅ |
| 实机：`TradeOffer#doTrade` + `GL.tradeComplete`（含 synthetic id） | ✅ |
| 实机：真实点击路径 `TradeMenu#clickMenuButton`（扣款/发货/库存递减） | ✅ |
| 实机：客户端渲染动态报价 + 定义同步包（tooltip 显示脚本库存） | ✅ |
| 实机：空 tag 防护（`#forge:`→`#c:` 命名空间迁移） | ✅ `emptyIngredients=0`，日志 WARN + 拒绝上架空 tag 报价 |
| **0.4.0** 实机：多产出 `outputs` 点击（首项 + extras 全部到手） | ✅ `delta: emerald=3 iron=-2 coin=7 PASS` |
| **0.4.0** 实机：PROCESSING 多产出裁剪 + WARN | ✅ `keeping only the first`；板上 `1x` 首项 |
| **0.4.0** 实机：`GL.visit`（cancel / chance+stay 覆盖） | ✅ `cancel=0 chance1=10979 default=0 fired=3 PASS` |
| **0.4.0** 实机：`GLData.partyGift` 表生成/加载 + `PartyGiftMixin` 普通档 1 件 / bundle 档整包 | ✅ `1 件` vs `2 件` |
| **0.4.0** 实机：02 示例「河童合金」`#c:ingots/zinc` 解析 | ✅ `[铜锭x1, 锌锭x1]`，无空 tag 警告 |
| 未测：60/70 号测试脚本的其它 data map（donation_box / morichika_offer / bed_data / party_food / party_taste / structure_config） | ❓ 代码路径相同，仅值形状不同 |
| 未测：完整宴会离席流程（用 `PartyGift.give` 直接调用替测）、专服、双人、`/gensokyo visit info` | ❓ |

实机细节、复现命令和当场修掉的问题见 `VERIFY.md` §3–§5。

### 8.1 物品 tag 命名空间（1.20.1 → 1.21.1）

`#forge:...` 是 Forge 1.20.1 的公共 tag 命名空间，**NeoForge 1.21.1 不存在**；对应的是
`#c:...`（例如 `#forge:ingots/iron` → `#c:ingots/iron`、`#forge:gems/emerald` → `#c:gems/emerald`）。
`#minecraft:wool` 等原版 tag 不变。写错时游戏里会显示 NeoForge 的占位条目
`Empty Tag: forge:ingots/iron`，NitoriJS 会 WARN 并拒绝该报价上架。

---

## 9. 0.4.0 同步（party gifts / 多产出交易 / GL.visit）

行为、脚本写法与文档以 Forge 1.20.1 根目录（tag `v0.4.0`，commit `6bd9c13`）为准；本节只列
**1.21.1 的替换点与实现差异**。完整 API 参考看根目录
`docs/RUNTIME-API.md` §4（`addOffer`，含 `outputs`）/ §4.5（`GL.visit`）和
`docs/DATA-API.md` §3.1（`tradeOffer`）/ §3.8.1（`partyGift`），读的时候套用下面的 1.21.1 替换。

| 根目录（1.20.1）写法 | 1.21.1 写法 |
| --- | --- |
| `ServerEvents.highPriorityData(event => ...)` | `ServerEvents.generateData('after_mods', event => ...)` |
| loot table 目录 `loot_tables/` | 单数 `loot_table/` |
| `#forge:ingots/zinc` 等公共 tag | `#c:ingots/zinc` 等 |
| 脚本事件类 `extends EventJS` | `implements KubeEvent`（仅 mod 内部实现，脚本无感） |
| `PartyGift.DEFAULT_TABLE` / `keyOf` 是 `ResourceLocation`，取表 `server.getLootData()` | 是 `ResourceKey<LootTable>`，取表 `server.reloadableRegistries().getLootTable(key)`（缺失返回 `LootTable.EMPTY`） |

### 9.1 新增/修改的文件

新增：
- `trade/MultiOutputs.java`（按 `TradeOffer` 实例 identity 存 extra outputs）
- `api/GLVisitEventJS.java`、`api/VisitContext.java`
- `mixin/PartyGiftMixin.java`、`mixin/VisitTableMixin.java`、`mixin/StructureConfigCharacterVisitMixin.java`

修改：
- `api/GLEvents.java`（`VISIT`）、`api/data/DataFiles.java`（`LOOT_TABLE_ROOT="loot_table"` + `lootTable`）、
  `api/data/GLData.java`（`partyGift` / `partyGiftDefault`）
- `trade/TradeOfferView.java`（`outputs`/`extraOutputs`/`getOutputs`/`setOutputs`/`keepFirstOutputOnly`，`autoId` 多输出）、
  `trade/TradeOfferResolver.java`（PROCESSING 裁剪 + `MultiOutputs.register`）、
  `trade/ServerOfferCache.java`（`clearAll` 清 `MultiOutputs`）、`mixin/TradeOfferMixin.java`（补发 extras）
- `resources/nitorijs.mixins.json`（7 个 mixin）、`gradle.properties`（0.4.0）

### 9.2 宴会赠礼 `GLData.partyGift` / `partyGiftDefault`

`party_gift` 是 **loot table**（不是 data map）：GL 在被邀请角色离席时按她吃到的 appeal 从表里抽礼物。
1.21.1 写在 `ServerEvents.generateData('after_mods', ...)` 里：

```js
ServerEvents.generateData('after_mods', event => {
	GLData.partyGift(event, 'gensokyolegacy:kawashiro_nitori', {
		tiers: [
			{ min: 0, max: 50, gifts: [{ item: 'minecraft:cherry_sapling', weight: 1 }] },
			{ min: 50, max: 200, gifts: [
				{ item: 'gensokyolegacy:kappa_bento', weight: 20 },
				{ item: 'gensokyolegacy:tengu_sake', weight: 10 },
				{ item: 'gensokyolegacy:ghost_sake', weight: 10 }
			] },
			// bundle: true → 该档 gifts 全部发放（每件一个 pool）
			{ min: 200, max: 500, bundle: true, gifts: [
				{ item: 'gensokyolegacy:nitori_wrench' },
				{ item: 'minecraft:iron_ingot' }
			] },
			{ min: 500, gifts: [   // 省略 max / max=0 = 最高档开口
				{ item: 'gensokyolegacy:water_pistol', weight: 10 },
				{ item: 'gensokyolegacy:nitori_wrench', weight: 5 }
			] }
		]
	})

	// 没有自己表的角色使用 gensokyolegacy:party_gift/default
	// GLData.partyGiftDefault(event, { tiers: [{ min: 0, gifts: [{ item: 'minecraft:apple' }] }] })
})
```

- 输出文件：`data/<实体命名空间>/loot_table/party_gift/<实体 path>.json`（`partyGiftDefault` 是
  `data/gensokyolegacy/loot_table/party_gift/default.json`）；文件命名空间跟实体走，**不是** `nitorijs`。
- JSON：`type=minecraft:advancement_reward`；每档一个 pool（`rolls=1.0`、`bonus_rolls=0.0`、
  `conditions: [{condition:"gensokyolegacy:appeal_consumed", min, max, invert:false}]`）；`bundle:true`
  时该档每个 gift 单独一个同 band 的 pool，所以一次抽取返回多件，由 `PartyGiftMixin` 全部掉出。
- 普通档内多个 gift 按 `weight` 竞争、只抽 1 件；档位必须升序且不重叠；`max=0` 表示开口档；`/reload`
  生效（loot table 是 reload listener）。
- `PartyGiftMixin` 在 1.21.1 的差异仅在取表：`server.reloadableRegistries().getLootTable(PartyGift.keyOf(type))`，
  取不到（`LootTable.EMPTY`）再试 `PartyGift.DEFAULT_TABLE`；其余照根目录（`getRandomItems` 全部
  `Block.popResource`、`party.markGifted()`）。
- 与 GL 自带「礼物图鉴」（`PartyGiftReader`）的兼容：bundle 档表现为同 band 的多个 tier，图鉴里会各列一条。

### 9.3 多产出交易 `outputs`

运行期 `GL.trade` 里 `addOffer` / 现有 `offer` 可以用 `outputs: [...]`（JS 数组）代替 `output`（两者
不能同时给）。**只有 TRADE / BUYING 支持多产出**：第一项就是 GL 的 visible/charged result（商店格子里
显示、`GL.tradeComplete` 的 `event.output` 也是它），其余项在 `TradeOffer#doTrade` 结算成功后由
`TradeOfferMixin` 补发进背包。

```js
GL.trade(event => {
	if (event.characterId !== 'gensokyolegacy:kawashiro_nitori') return
	event.addOffer({
		id: 'test/multi',
		outputs: ['gensokyolegacy:coin x7', 'minecraft:emerald x3'], // 第一项是 result，其余是赠品
		inputs: ['minecraft:iron_ingot x2'],
		stock: 10,
		restockTime: 24000
	})
})
```

- **PROCESSING** 报价写多条 `outputs` 时：resolver 打 WARN（`keeping only the first`）并裁剪成第一条；
  加工台只有一格结果。
- 现有 `offer.setOutputs([...])`（或 `offer.outputs = [...]`）；`offer.getOutputs()` 返回含首项在内的全部，
  `offer.getExtraOutputs()` 只返回 extras；`offer.keepFirstOutputOnly()` 手动裁剪。
- `autoId`（未写 `id` 时）按全部 outputs 的 `itemId|count|serialized` 拼接 + `|coin` 求 hash；1.21.1 用
  `ItemStack.saveOptional(RegistryAccess)` 取序列化（替代 1.20.1 的 `save(CompoundTag)`）。
- 补发时机：`TradeOfferMixin` 在 `doTrade` 返回、库存确实变化之后先补发 extras 再 post
  `GL.tradeComplete`，所以 `GL.tradeComplete` 里看到的是完整收货后的背包；`TradeOffer` 必须与解析时
  同一实例（`MultiOutputs` 用 identity key；`ServerOfferCache.clearAll()` 会清空）。
- 静态 `GLData.tradeOffer` 仍只有单个 `result`（GL 的 datapack trade 数据模型如此）；要一次给多件用
  运行期 `outputs`。02 示例新增「河童合金」：铜锭 + `#c:ingots/zinc` → `create:brass_ingot x2`。

### 9.4 `GL.visit` 拜访事件

脚本写法同 1.20.1（`GL.visit(event => {...})`）。事件在 GL 询问「某角色今天是否拜访某结构」时触发
（`VisitTable.remaining` → `StructureConfig.CharacterVisit.roll/rollStay`），只能调整
`structure_config.visitors` 里**已有**的角色。

| 属性/方法 | 说明 |
|---|---|
| `structureId` | 结构 id，如 `gensokyolegacy:marisa_house` |
| `guestId` | 角色实体 id，如 `gensokyolegacy:kawashiro_nitori` |
| `dimensionId` / `pos` | 住所实例的维度与位置 |
| `chance` / `defaultChance` | 当前概率（float）/ datapack 原值 |
| `stayMin` / `stayMax` / `defaultMinStay` / `defaultMaxStay` | 当前/默认停留 tick |
| `setChance(v)` | 覆盖概率（clamp 0..1） |
| `setStay(min, max)` | 覆盖停留 tick；GL 的全局 `visitStayMultiplier` 仍生效 |
| `cancelVisit()` | 今天这个组合不出现（`remaining` 返回 0） |

- 1.21.1 实现：`GLEvents.VISIT` + `GLVisitEventJS implements KubeEvent`；`VisitTableMixin` 在
  `remaining` HEAD 建 `VisitContext`/post 事件、RETURN 清理；`StructureConfigCharacterVisitMixin`
  在 `CharacterVisit#roll/rollStay` 读取覆盖值。GL 1.21.1 的 `VisitTable`/`StructureConfig`/
  `StructureKey` 与 1.20.1 同源（类名、签名不变），所以两个 mixin 逻辑与根目录一致。
- 高频查询：访客模块每 tick、生成器每秒都会问一次；回调里只做轻量判断。`setChance(1)` 是「每天都来」
  而不是「立刻生成」。`/reload` 后脚本重载即生效。
- 实机验证（见 `VERIFY.md` §3）：`cancelVisit` → 0；`setChance(1)+setStay(12000,12000)` → 10979；
  未修改 → 默认 0.3 判决结果 0。

### 9.5 示例

`1.21.1/examples/kubejs/server_scripts/nitorijs/`：
- `01-trade-basics.js`、`02-nitori-shop.js`：与根目录同名示例一致（`#forge:` → `#c:`；02 含「河童合金」）。
- `03-party-gift.js`：根目录 03 的 1.21.1 版（`ServerEvents.generateData('after_mods', ...)`）。
- `04-visit.js`：与根目录一致。
- `05-static-data.js`：1.21.1 专属（演示 `ServerEvents.generateData` + 静态 trade/dialog/data map）；
  1.20.1 根目录没有这个文件。
