# NitoriJS 设计文档

> GensokyoLegacy × KubeJS 附属模组。给整合包作者提供**纯脚本**的商店/交易与 RPG 内容魔改接口。
>
> 状态：设计稿 v0.3（2026-12-05，**Gradle 构建通过**：`build/libs/nitorijs-0.4.0.jar`；待游戏内实测）。
> 主目标 Forge 1.20.1 / GensokyoLegacy **1.0.8.3** / KubeJS Forge **2001.6.5**。
> 研究依据：`docs/research/trade-system.md`、`rpg-and-content.md`、`kubejs-api.md`；
> 当前进度：`docs/STATUS.md`；KubeJS 接入：`docs/INTEGRATION.md`。

---

## 0. 一句话结论

商店交易在 GensokyoLegacy 里是**纯 datapack 数据**（`gensokyolegacy:trade` 注册表，83 条，8 个角色），
所以本模组给作者**两条互补的魔改路线**，都不需要作者写 Java：

| 路线 | 入口 | 特点 | 适合 |
|---|---|---|---|
| **A. 静态数据** | `ServerEvents.highPriorityData(e => GLData... )` | 写进 KubeJS 虚拟数据包 → 成为**真注册表条目**；客户端自动同步、JEI 可见、`/gensokyo` 可见 | 新增固定商品、改固定价格、新增对话/任务/gift/结构配置 |
| **B. 运行期事件** | `GL.trade(e => ...)` | 打开某角色交易界面时**动态增删改**报价；按玩家状态定价；不进 JEI | 动态涨价/折扣、按任务进度解锁、脚本限购、给任意角色开商店 |

两条路线共享同一套 `addOffer` 对象语法；A 落盘为 JSON，B 在内存里重建 `TradeOffer` 并用
自研 `Holder` + 自定义包同步到客户端。**不改 registry、不要求 datapack、不写 Java。**

---

## 1. 版本与工程策略

| 项 | 主目标（`NitoriJS/` 根目录） | 后续 |
|---|---|---|
| MC / 加载器 | 1.20.1 / Forge 47.4.28 | 1.21.1 / NeoForge 21.1.x（`NitoriJS/1.21.1/`） |
| GensokyoLegacy | 1.0.8.3（`libs/gensokyolegacy-1.0.8.3-1.20.1.jar`，源码 `_src183`） | 1.0.8.2（`1.21.1/libs`） |
| KubeJS | Forge 2001.6.5（`libs/kubejs-forge-2001.6.5-build.26.jar`） | NeoForge 2101.7.2 |
| Java | 17 | 21 |
| 构建 | ForgeGradle 6 + MixinGradle（refmap） | moddev 2.x |

> 用户口径「先做 Forge 原版，Fabric 后续」：`Forge 原版` = 上游 1.20.1 Forge 分支（不是
> `GensokyoLegacy_Futo` 里的 Fabric 移植）。所有类名/方法签名以 `_src183`（1.0.8.3）为准。
> Fabric 阶段只换 `libs` 与 `compat` 适配层，**脚本 API 不变**。

设计原则：

1. **脚本零 Java**：物品/标签/实体/任务全部从字符串或 KubeJS 对象解析。
2. **不碰 registry freeze**：A 路线走数据包（合法注册），B 路线只在内存替换「这次菜单看到的报价」。
3. **服务端权威**：价格判定、扣款、库存都在服务端；客户端只展示，B 路线用自定义包同步。
4. **可热重载**：`/reload` 后脚本重新注册监听、缓存清空；B 路线不残留旧对象。
5. **版本隔离**：`api` 层是作者可见接口，mixin/版本适配集中在 `mixin`+`compat`。

---

## 2. 相关角色与接口清单

### 2.1 弹出式商店（trade GUI）—— 8 位角色 / 83 条报价

判定：`data/gensokyolegacy/gensokyolegacy/trade/<char>/*.json` 里至少一条 `"character": "<entity id>"`。
只要有报价，玩家对话时话题表末尾就出现「交易」选项（`ServerCharacterDialogManager#getInitialConversation`）。

| 角色 | entity id | 报价 | TRADE/BUYING/PROCESSING | 家 | 备注 |
|---|---|---:|---|---|---|
| 河城荷取 Kawashiro Nitori | `gensokyolegacy:kawashiro_nitori` | 15 | 3 / 12 / 0 | 无（访客） | **唯一带 `shop_start/shop/shop_end` 演出**（`GeoYoukaiAnim#tradeIntroTicks`） |
| 森近霖之助 Morichika Rinnosuke | `gensokyolegacy:morichika_rinnosuke` | 18 | 7 / 9 / 2 | `morichika_shop` | 杂货铺 + **货架**接口（见 2.2）；`morichikaReplaceChance` 配置 |
| 雾雨魔理沙 Kirisame Marisa | `gensokyolegacy:kirisame_marisa` | 24 | 13 / 8 / 3 | `marisa_house` | 法术书/道具/炼金成品 |
| 博丽灵梦 Hakurei Reimu | `gensokyolegacy:hakurei_reimu` | 18 | 8 / 9 / 1 | `hakurei_shrine` | 符纸/护符/隙间门 |
| 爱丽丝·玛格特罗伊德 Alice Margatroid | `gensokyolegacy:alice_margatroid` | 5 | 2 / 1 / 2 | `alice_house` | 人偶/手套 |
| 十六夜咲夜 Izayoi Sakuya | `gensokyolegacy:izayoi_sakuya` | 1 | 0 / 0 / 1 | 无（访客） | 飞刀 |
| 村纱水蜜 Murasa Minamitsu | `gensokyolegacy:murasa_minamitsu` | 1 | 0 / 0 / 1 | `myouren_temple` | 锚 |
| 纳兹琳 Nazrin | `gensokyolegacy:nazrin` | 1 | 0 / 0 / 1 | `myouren_temple` | 探宝器 |

合计 **83 条 = 33 TRADE + 39 BUYING + 11 PROCESSING**。三种语义（`OfferKind`）：

- `BUYING`：`result` 是货币 → **角色付钱给玩家**，玩家交 ingredients（玩家「卖」；文件名叫 `buy_*`）。
- `TRADE`：ingredients 里有货币 → **玩家付钱买** result（文件名叫 `sell_*`/`offer_*`）。
- `PROCESSING`：两侧都没货币 → 物物加工/交换（无价格标签）。

价格 = 货币 ingredient 数量；货币 = `#gensokyolegacy:currency` 标签（默认 `coin`；`coin_stack` 值 8 会被
`CoinPurse` 自动拆币找零）。注意 `gold_ingot` 也在该标签里：它参与 `TRADE` 分类与 `¥N` 显示，
但原模组 `coinCost()` 只扣 `coin`，金锭仍是物物支付。

没有商店但有对话/gift 的角色：**琪露诺、露米娅?（以数据为准）**——研究文档列出的 no-trade 集合是
`cirno`、`nue`、`suika`、`yuyuko`；`byakuren` 只有 `character_config`，`plain_fairy` 只有 gift 偏好。
它们可以随时被 B 路线「开通商店」（`GL.trade` 里 addOffer 即可）。

### 2.2 商店之外的数据/交互接口

| 接口 | 入口 | 数据 | 可魔改方式 |
|---|---|---|---|
| 货架 Shelf（森近同款家具） | `ShelfBlockEntity#set/buy`、`YoukaiRestockShelfTask` | `morichika_offer` data map（价格/库存区间） | A：`GLData.morichikaOffer`；B：`GL.shelfPrice`（规划） |
| 赠礼 Gift | `GiftModule#interact` | `gift_data` / `gift_preference` / `gift_dialog` data map | A：`GLData.gift*`；B：`GL.gift`（规划） |
| 对话 Dialog | registry `dialog` / `dialog_starter` | 树内联 `Holder<Dialog>` + 4 种 option / 6 种 action / 13 种 condition | A：`GLData.dialog/dialogStarter`；B：`GL.conversation`（规划） |
| 任务 Quest | registry `quest` | 13 condition / 8 requirement / 3 reward / 4 trigger | A：`GLData.quest`；B：`GL.questStart/Complete`（规划） |
| 角色/家/结构配置 | data map `character_config` / `default_dialog` / `structure_config` / `bed_data` | l2library datamap JSON | A：`GLData.characterConfig/defaultDialog/structureConfig/bedData` |
| 派对 | `party_food` / `party_taste` data map + `party_gift` loot table | JSON | A：`GLData.partyFood/partyTaste/partyGift/partyGiftDefault` |
| 捐赠箱 | `donation_box` data map | JSON | A：`GLData.donationBox` |
| 好感度/拜访/家 | capability + `StructureConfig.visitors` | 代码状态 | B：`GL.visit`（✅ 概率/停留）、`GL.reputation`（规划） |
| 服务端配置 | `GLModConfig.Server`（Forge config） | toml | 脚本只读 binding（规划） |
| 炼金锅 / 世界生成 / 法术 | 自定义 `BaseRecipe` / worldgen JSON / 静态 spell map | — | v2 再评估（见 §6） |

精确签名/行号/可行性表见两份研究文档。

---

## 3. 作者 API（v1）

### 3.1 安装与加载

1. jar 放 `mods/`：依赖 Forge 1.20.1、GensokyoLegacy ≥1.0.8.3、KubeJS 2001.6.5。
2. 无需手写 `plugins.txt`：本模组 jar 根自带 `kubejs.plugins.txt` → `top.fractureray.nitorijs.NitoriJSPlugin`。
   KubeJS 2001.6.5 **没有** `@KubeJSPlugin` 注解，发现机制见 `docs/INTEGRATION.md`。
3. 脚本全局：`GL`（事件组，server_scripts 可见）、`GLData`（静态数据 helper，server_scripts 可见）。

### 3.2 路线 A：静态数据 `GLData`

写在 `kubejs/server_scripts/` 的 `ServerEvents.highPriorityData` 里（KubeJS 虚拟数据包，
世界加载时进入注册表；**datapack 注册表在 `/reload` 不会重建**，新增/修改注册表条目下次进世界生效；
data map 会在 `/reload` 生效）：

```js
ServerEvents.highPriorityData(event => {
  // 新增一条交易报价（entity/物品/条件都可以是任意已注册 id，含其它模组物品）
  GLData.tradeOffer(event, {
    id: 'mypack/nitori_diamond',          // 注册表路径；默认命名空间 nitorijs
    character: 'gensokyolegacy:kawashiro_nitori',
    output: { id: 'minecraft:diamond', Count: 1 },
    inputs: [{ item: 'minecraft:emerald', count: 3 }],   // 或用 coin
    coin: 0,
    stock: 2,
    restockTime: 24000
  })

  // data map：森近货架上的物品定价/库存区间
  GLData.morichikaOffer(event, 'minecraft:diamond', { minPrice: 32, maxPrice: 64, minStock: 1, maxStock: 3 })

  // 对话、任务、gift 同理：dialog / dialogStarter / quest / giftPreference / giftDialog /
  // defaultDialog / characterConfig / structureConfig / partyFood / partyTaste / partyGift / bedData / donationBox
  // 通用兜底：GLData.dataMap(event, 'morichika_offer', 'minecraft:coal', {...})
})
```

- 默认命名空间 `nitorijs`（l2 data map **只认已加载 mod id 或 `_` 前缀的命名空间**，用别的命名空间会被静默忽略）。
- 静态 trade 报价会出现在 **JEI 的 trade 分类**、`/gensokyo ... trade` 命令、客户端注册表同步里。
- trade JSON 编码细节（`Count` 大写、`character`、`conditions`、`recurrence`）由 `GLData` 转换，
  作者用上面的友好写法即可；完整字段与校验规则见 `docs/DATA-API.md`（rpg-analyst 编写中）。

### 3.3 路线 B：运行期事件 `GL.trade`

每次「某玩家 × 某角色」的报价表被构建时触发（对话预判 + 菜单填充各一次，**必须幂等**）。
事件给一个**可变**列表，可改价、改产出、改库存、增删条目：

```js
GL.trade(event => {
  // event.character   'gensokyolegacy:kawashiro_nitori'
  // event.player / event.entity / event.level

  // 1) 全部铜币报价涨价 25%
  event.offers.forEach(offer => {
    if (offer.kind === 'TRADE') offer.coin = Math.ceil(offer.coin * 1.25)
  })

  // 2) 只给荷取加货，物品可来自任意模组
  if (event.character === 'gensokyolegacy:kawashiro_nitori') {
    event.addOffer({
      id: 'pack/nitori/diamond',       // 稳定 id = 库存键；重排不会换 id
      coin: 64,
      output: 'minecraft:diamond',
      stock: 2,
      restockTime: 24000
    })
  }

  // 3) 物物交换
  if (event.character === 'gensokyolegacy:morichika_rinnosuke') {
    event.addOffer({
      id: 'pack/rinnosuke/emerald_to_diamond',
      inputs: [{ item: '#forge:gems/emerald', count: 3 }],
      output: Item.of('minecraft:diamond')
    })
  }

  // 4) 玩家把东西卖给角色（output 是货币 → BUYING）
  event.addOffer({
    id: 'pack/reimu/sell_rotten_flesh',
    inputs: ['minecraft:rotten_flesh x8'],
    output: '2x gensokyolegacy:coin'
  })

  // 5) 删除 / 按玩家状态隐藏
  event.removeOffer('gensokyolegacy:nitori/buy_coal')
})
```

事件成员：

| 成员 | 说明 |
|---|---|
| `event.character` / `event.characterId` | `EntityType` / String id |
| `event.entity` / `event.player` / `event.level` | `YoukaiEntity` / `ServerPlayer` / `ServerLevel` |
| `event.offers` | `TradeOfferView` 列表（索引、`size()`、`forEach` 可用） |
| `event.addOffer({...})` | 见下 |
| `event.removeOffer(id)` | 按 id 删除 |
| `event.forEachOffer(fn)` | JS 数组方法不可用时的兜底 |

`TradeOfferView` 字段（getter 即 JS 属性；改字段会标记 modified → 同步客户端）：

| 字段 | 读写 | 说明 |
|---|---|---|
| `id` | r | 原报价 registry id / 脚本报价合成 id |
| `kind` | r | `'TRADE'`/`'BUYING'`/`'PROCESSING'`（实时推导） |
| `output` | r/w | 产出（BUYING 时为货币） |
| `inputs` | r/w | `OfferInputView` 列表；`setInputs([...])` 整体替换、`addInput(...)` 追加 |
| `coin` | r/w | 铜币价格便捷视图：TRADE=花费、BUYING=收入；对 PROCESSING 写它 → 变 TRADE |
| `stock` / `restockTime` | r/w | 限购 / 补货间隔 |
| `modified` | r | 本事件里是否改过 |
| `remove()` | — | 从列表移除自身 |

`event.addOffer(spec)` 规则：

| 键 | 必填 | 值 |
|---|---|---|
| `id` | 否 | 稳定 id；缺省按 output+coin 哈希生成（`nitorijs:dynamic/<player uuid>/<char>/auto_...`），同价格同物品稳定 |
| `output` | 是 | `'minecraft:diamond'` / `'2x id'` / `Item.of(...)` / `{item, count}` |
| `inputs` | 否 | 字符串数组或 `{item 或 tag, count, text}`；`'#tag'` 支持标签 |
| `coin` | 否 | 铜币数量（等价于往 inputs 加 coin 条目） |
| `stock` | 否 | 默认 1 |
| `restockTime` | 否 | 默认 `Integer.MAX_VALUE` = **卖完不补**；显式 `0` = GL 语义「立即补满」 |
| `conditions` | 否 | GL 条件 JSON 数组（13 种内置条件，`{"type":"gensokyolegacy:daily_chance",...}`） |

**语义/限制**（作者必读）：

- 库存按 id 存在玩家 `TradeAttachment` 里：改 id = 换商品、库存清零；建议永远写稳定 id。
- GL 的补货计时是「滑动的」：每次成交重置时间戳；`restockTime=0` 是**立即补满**而非不补。
- 客户端会收到本次菜单的自定义/改价报价（打开界面前发送），未改的原报价仍走原 registry；延迟 ≤1 帧。
- 脚本报价**不进 JEI**（JEI 读注册表）；要 JEI 可见请用 A 路线。
- 服务端结算永远是权威；客户端 `canTrade` 颜色是近似提示。
- 事件会在对话预判与菜单构建各跑一次：脚本里不要累积外部状态，保证幂等。

### 3.4 路线 B：`GL.tradeComplete`

```js
GL.tradeComplete(event => {
  // event.player / event.offer（TradeOffer）/ event.output / event.characterId
  // 已结算，不可取消；用于统计、成就、额外奖励
  event.player.tell(`交易完成：${event.offer.result().getHoverName().getString()}`)
})
```

### 3.5 规划中的事件（v1.1+）

```js
GL.conversation(e => {})   // 对话话题表增删（mixin getInitialConversation）
GL.questStart(e => {})     // QuestAttachment#start
GL.questComplete(e => {})  // QuestAttachment#complete
GL.gift(e => {})           // GiftModule#interact：改好感/反应/取消
GL.shelfPrice(e => {})     // YoukaiRestockShelfTask 的 rollPrice/rollStock
GL.config                  // 只读 GLModConfig.Server
```

详细 hook 设计见 `docs/research/rpg-and-content.md` §10–11。

---

## 4. 更多可魔改内容（探索结果）

按「价值 × 成本」排序（依据 `rpg-and-content.md` 的 55 行可行性表与 top-18）：

| # | 内容 | 现有形态 | 建议 API | 成本 |
|---|---|---|---|---|
| 1 | **商店报价** | datapack registry + 运行期 UI | A：`GLData.tradeOffer`；B：`GL.trade` | ✅ v1 已实现 |
| 2 | **对话树/话题** | `dialog`/`dialog_starter` registry，树内联 | A：`GLData.dialog*`；B：`GL.conversation` | A✅ / B 需 mixin |
| 3 | **任务** | `quest` registry（condition/requirement/reward） | A：`GLData.quest`；B：`GL.questStart/Complete` | A✅ / B 轻 mixin |
| 4 | **赠礼偏好/反应** | 3 个 data map | A：`GLData.gift*`；B：`GL.gift` | A✅ / B mixin |
| 5 | **角色/家/结构/对话标签配置** | 4 个 data map | A：`GLData.characterConfig` 等 | ✅ |
| 6 | **货架定价** | `morichika_offer` data map | A✅；B `GL.shelfPrice` | A✅ / B 轻 mixin |
| 7 | **派对食物/口味** | 2 个 data map | A：`GLData.partyFood/partyTaste` | ✅ |
| 7b | **宴会赠礼阶梯** | 每角色 `party_gift` loot table | A：`GLData.partyGift/partyGiftDefault` | ✅ v0.4 |
| 8 | **捐赠箱效果** | `donation_box` data map | A：`GLData.donationBox` | ✅ |
| 9 | **好感度/拜访** | capability + visit 调度 | B：`GL.visit`（✅ 概率/停留）、`GL.reputation` | `GL.visit` ✅ v0.4 / reputation mixin |
| 10 | **配置只读** | `GLModConfig.Server` | binding `GL.config` | ✅ 易 |
| 11 | **炼金锅配方** | l2library `BaseRecipe` | 需自定义 KubeJS RecipeSchema + serializer，风险高 | v2 |
| 12 | **世界生成/结构** | worldgen JSON + `structure_config` | A：structureConfig；其余保持 datapack | 部分 ✅ |
| 13 | **法术/弹幕** | 静态 `Map<String,Supplier<SpellCard>>` | 只可覆盖已有角色，不可加新角色 | v2 |
| 14 | **物品/方块行为**（恶魔卷轴/水枪/扳手/人偶/隙间） | 代码数字 | 不建议脚本化 | ❌ |
| 15 | **新角色实体** | registry+GeckoLib | 不提供（超出附属范畴） | ❌ |

硬限制（来自研究）：

- 不能从数据/脚本新增 codec 元素类型（option/action/condition/reward 的子类要 Java `CodecRegistry.reg`）。
- 不能从脚本新增 GiftType、PATCHOULI 页面、JEI 自定义分类。
- 数据 map 跨文件覆盖顺序是 HashMap 序（多包冲突胜者未定义）；同名 key 建议写在同一文件。
- 已知 GL bug：`SimpleDialogSession#click` 用未过滤 options 下标，per-option condition 会错位；
  本模组文档会提醒作者把门控放在 starter/conditional entry 层（后续可用 mixin 修）。

---

## 5. 架构与实现（已落地）

### 5.1 包结构

```
top.fractureray.nitorijs
├── NitoriJS.java                     @Mod 入口（注册 channel、监听、版本日志）
├── NitoriJSPlugin.java               KubeJS 插件（registerEvents / GLData binding / reload 清缓存）
├── api/
│   ├── GLEvents.java                 EventGroup GL + handlers（trade / tradeComplete）
│   ├── GLTradeEventJS.java           GL.trade 事件对象
│   ├── GLTradeCompleteEventJS.java   GL.tradeComplete 事件对象
│   └── data/                         A 路线：GLData / DataFiles / ScriptJson / StaticTrade
├── trade/
│   ├── TradeOfferResolver.java       registry holders → views → GL.trade → rebuilt holders
│   ├── TradeOfferView.java           可变报价视图（JS 字段）
│   ├── OfferInputView.java           可变成分视图
│   ├── TradeSpecParser.java          脚本值 → ItemStack/Ingredient（复用 KubeJS ItemStackJS/IngredientJS）
│   ├── TradeOfferList.java           可变列表 + removeById
│   ├── ManagedOfferHolder.java       合成 id 的 Holder<TradeOffer>（11 个方法实现）
│   ├── OfferId.java                  nitorijs:dynamic/<player uuid>/<char>/<id>
│   ├── ServerOfferCache.java         每玩家 + 全局 id→holder 缓存（复用实例，防 GL InventoryMapper.CACHE 膨胀）
│   ├── ClientOfferCache.java         客户端同步缓存
│   ├── DynamicOffers.java            id→holder 统一回查 + 当前点击 id（ThreadLocal）
│   └── GLRefs.java                   coin / coin_stack / currency tag（按 id 查，不引 Registrate）
├── net/
│   ├── NitoriJSNetwork.java          独立 SimpleChannel（GL 的 HANDLER 不接受新包）
│   └── SyncedOffersPacket.java       手写 DTO 同步（Ingredient 在 1.20.1 无 codec）
└── mixin/                            （全部 remap = false：目标都是 GL 自己的类/方法）
    ├── ServerCharacterDialogManagerMixin.java   getTradeOffers RETURN → resolver
    ├── DatapackRegMixin.java                    DatapackReg#get HEAD → 动态报价（click + 客户端渲染共用）
    ├── TradeProviderMixin.java                  open HEAD → 先 resolve + 发包，再开界面
    └── TradeOfferMixin.java                     doTrade RETURN → GL.tradeComplete
```

> **为什么只有 4 个 mixin**：GL 里所有“按 id 找报价”的地方都走
> `DatapackReg#get(RegistryAccess, ResourceLocation)`（`TradeMenu#clickMenuButton` 与
> `TradeScreen#renderLabels/renderTooltip` 共 3 处）。拦这一个方法即可覆盖双端，避免去 mixin
> `clickMenuButton`/`renderLabels` 这些**在 GL 类里重写 vanilla 方法**的成员——Mixin AP 无法为
> “mod 类中重写的 vanilla 方法名”生成映射，会直接编译失败。`DatapackReg#get` 是 GL 自己的方法，
> 加 `remap = false` 即可，refmap 可以为空。

### 5.2 数据流（路线 B）

```
对话/菜单
  getInitialConversation / TradeMenu#refreshOffers
      └─ ServerCharacterDialogManager#getTradeOffers  (mixin @Inject RETURN)
           └─ TradeOfferResolver.resolve(player, entity, originals)
                1. 每个 registry Holder → TradeOfferView（保留原 Holder）
                2. post GL.trade（脚本改价/加货/删货）
                3. 未改 → 原 Holder；改/新增 → new TradeOffer + ManagedOfferHolder（合成 ResourceKey）
                4. 写 ServerOfferCache（每玩家 board + 全局 id→holder，内容相等则复用实例）
      TradeProvider.open HEAD（mixin）
           └─ 先触发一次 resolve → 发 SyncedOffersPacket（在 open-screen 包之前）
      TradeMenu 渲染/点击 / TradeScreen 绘制
           └─ toIcon / TradeAttachment（只做 unwrapKey().orElseThrow().location()）
                → 合成 id 天然可用：图标、库存、TradeStatusToClient、补货全兼容
           └─ CodecRegistry.TRADE.get(...) → DatapackReg#get（mixin）→ DynamicOffers.find(id) → 原 registry 兜底
```

客户端：`SyncedOffersPacket` 整包替换 `ClientOfferCache`；`DatapackRegMixin` 在客户端也命中同一路径。
库存更新沿用 GL 自己的 `TradeStatusToClient(id, TradeData)`（id 为合成 id，天然兼容）。

### 5.3 为什么可以零侵入

1.20.1 的 `Holder<T>` 是普通 public 接口（11 个抽象方法，`Holder.Kind` public）。`ManagedOfferHolder`
实现全部方法、`unwrapKey()` 返回合成 `ResourceKey`，于是所有只把它当 id 用的 GL 代码
（`TradeOffer#toIcon`、`TradeAttachment#getRemainingTrades/onTrade/onTradeAndSync`）**不用改**。
唯一需要改的是「按 id 找报价」的 3 处（`clickMenuButton` + `TradeScreen`×2），它们本来就走
`DatapackReg#get`，一个 `@Redirect` 即可。

### 5.4 静态层数据流（路线 A）

```
server_scripts 里的 ServerEvents.highPriorityData(e => GLData.xxx(e, ...))
    → DataPackEventJS#addJson(data/nitorijs/gensokyolegacy/{trade,dialog,...}/<path>.json)
    → KubeJS VirtualKubeJSDataPack（位于 server pack stack 最高优先级）
    → 资源管理器创建时已写入 → 世界加载时 RegistryDataLoader 读到 → 成为真注册表条目
    → 客户端注册表同步 / JEI / /gensokyo 全部可见
```

验证：KubeJS 2001 在 `WorldLoader.PackConfig#createResourceManager` 里包装 pack 并执行脚本+data 事件，
早于 `ReloadableServerResources`/`RegistryDataLoader`；因此 highPriorityData 能进 datapack 注册表。
**注意 `/reload` 不重建 datapack 注册表**，A 路线的 registry 条目需下次进世界；data map 会随 `/reload` 刷新。

---

## 6. 路线图与当前状态

| 阶段 | 内容 | 状态 |
|---|---|---|
| P0 | Gradle + ForgeGradle 骨架（mods.toml / plugins.txt / mixin config） | ✅ `./gradlew build` 通过，产出 `build/libs/nitorijs-0.4.0.jar` |
| P1 | 商店核心：`GL.trade` / `GL.tradeComplete` / resolver / Holder / 同步包 / 4 mixin | ✅ 源码完成；Gradle 编译 + reobf 通过 |
| P1.5 | 静态数据层 `GLData` + DATA-API 文档 | ✅ |
| P2 | 作者文档 + 可抄示例（RUNTIME-API / examples） | ✅ |
| P3 | 游戏内实测（8 角色/改价/非本模组物品/库存/`/reload`/双端一致） | ❌ 待游戏环境（矩阵见 §7） |
| P4 | `GL.conversation` / `GL.quest*` / `GL.gift` / `GL.shelfPrice` | 设计完成，未实现 |
| P5 | NeoForge 1.21.1（`NitoriJS/1.21.1/`，同 api 层） | 待 |
| P6 | Fabric（移植仓 shim） | 待 |

---

## 7. 验证计划

1. **类型检查**：已用独立 javac（Mojang-mapped MC + Forge universal + GL/KubeJS jars）全量通过，rc=0。
2. **Gradle**：`./gradlew build` → jar + refmap；检查 jar 根有 `kubejs.plugins.txt`、
   `nitorijs.mixins.json` 指向 5 个 mixin、`mods.toml` 依赖范围正确。
3. **运行期矩阵**（有客户端/专服后）：
   - 8 个商店角色逐个打开；原报价数量/图标/价格不变；
   - `GL.trade` 涨价/加货/删货生效；非本模组物品可成交易；
   - 自定义报价可点击成交、库存递减、到 0 拒绝、补货按 `restockTime`；
   - 客户端价格标签/tooltip/颜色正确；未改报价仍走 registry；
   - `/reload` 后脚本改价生效、无重复条目、库存 id 稳定、无残留缓存；
   - 两个玩家各自不同的动态价格互不串；
   - 不带 KubeJS 启动：本模组应安全降级（v1.1 把 kubejs 依赖改为可选并 guard）。
4. **A 路线**：`highPriorityData` 加一条 trade，重启世界后 JEI/`/gensokyo`/客户端可见；
   data map（如 `morichika_offer`）`/reload` 生效。
5. **负面测试**：错误 id/空 output/非法 condition → `GLData` 抛可读异常；`GL.trade` 监听器抛异常
   只记日志、原板面不崩。

---

## 8. 风险与未决

| 风险 | 影响 | 缓解 |
|---|---|---|
| 代理不稳导致 ForgeGradle 初始化失败 | 无法产出生产 jar/refmap | 手工 javac 已验证源码；恢复后重跑；build-setup.md 记录步骤 |
| `ItemStack`/`Ingredient` 在 1.20.1 无 codec | B 路线客户端同步 | 手写 DTO（item NBT + ingredient 候选 stack 列表）；已实现 |
| 客户端同步包与 open-screen 包顺序 | 首帧价格 | 在 `TradeProvider.open` HEAD 先发包（同连接有序）；未改报价走 registry |
| 双端 `canTrade` 颜色差异 | 提示色 | 服务端结算权威；文档说明 |
| `InventoryMapper.CACHE` 是 identity 键的无界 Map | 内存增长 | `ServerOfferCache` 复用 holder/offer 实例（内容相等不换实例） |
| 与其它改 trade 类模组冲突 | mixin 冲突 | GL 自身不 mixin trade 类；本模组不用 overwrite，必须 `require=1` |
| A 路线 `/reload` 不刷新 registry | 作者困惑 | DATA-API 文档明确说明；动态需求用 B |
| `restockTime=0` 语义 | 误配导致无限补货 | 脚本默认 `Integer.MAX_VALUE`，文档强调 |
| GL 的 dialog click 下标 bug | 条件 option 错位 | 文档提醒；后续 mixin 修复 |
| 1.21.1/KubeJS 2101 API 差异 | P5 | api 层不 import 版本类；事件类薄 |

---

## 9. 工程结构

```
NitoriJS/                        Forge 1.20.1 主工程
├── build.gradle / settings.gradle / gradle.properties / gradlew*
├── libs/                        本地依赖 jar（GL/KubeJS/Rhino/Architectury）
├── 1.21.1/libs/                 后续 NeoForge 依赖
├── src/main/java/dev/endavid/nitorijs/...
├── src/main/resources/          mods.toml / pack.mcmeta / nitorijs.mixins.json / kubejs.plugins.txt
├── docs/                        DESIGN / STATUS / INTEGRATION / DATA-API / RUNTIME-API / research
└── examples/kubejs/             可直接抄的脚本示例
```
