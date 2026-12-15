# NitoriJS 当前状态（2026-12-14）

> 主目标：Minecraft 1.20.1 / Forge 47.4.28 / GensokyoLegacy 1.0.8.3 / KubeJS Forge 2001.6.5。
> **Java 包根：`top.fractureray.nitorijs`**
> 设计 [DESIGN.md](DESIGN.md)｜KubeJS 接入 [INTEGRATION.md](INTEGRATION.md)｜
> 运行期 API [RUNTIME-API.md](RUNTIME-API.md)｜静态数据 API [DATA-API.md](DATA-API.md)｜研究 `docs/research/`。

## 一句话

**Forge 1.20.1 的 0.4.0 已发布**，产物 `NitoriJS/build/libs/nitorijs-0.4.0.jar`（reobf 生产 jar）；
交易多物品、宴会赠礼、拜访事件已实机验证。NeoForge 1.21.1 / Fabric 1.20.1 需按同步文档移植到 0.4.0。

## 已完成

| 模块 | 状态 | 位置 |
|---|---|---|
| 研究：交易系统（8 角色 / 83 报价 / 全部 hook 点） | ✅ | `docs/research/trade-system.md` |
| 研究：RPG 与数据驱动内容（55 行可行性表 + top-18） | ✅ | `docs/research/rpg-and-content.md` |
| 研究：KubeJS 2001.6.5 addon API（字节码级） | ✅ | `docs/research/kubejs-api.md` |
| 设计：两条 authoring 路线 + 角色清单 + API + 架构 + 路线图 | ✅ | `docs/DESIGN.md` |
| KubeJS 集成（插件发现/生命周期//reload/测试清单） | ✅ | `docs/INTEGRATION.md` |
| 作者文档 + 可抄示例 | ✅ | `docs/RUNTIME-API.md`、`docs/DATA-API.md`、`examples/kubejs/**` |
| **运行期交易层**：`GL.trade`/`GL.tradeComplete`/`GL.visit`、多产出 `outputs`、视图、resolver、双端缓存、自定义包、7 个 mixin | ✅ | `src/main/java/top/fractureray/nitorijs/{api,trade,net,mixin}/` |
| **静态数据层**：`GLData`（含 `partyGift` 赠礼表 / `bundle`） | ✅ | `api/data/**` |
| KubeJS 插件（事件组 / `GLData` binding / reload 清缓存） | ✅ | `NitoriJSPlugin.java` |
| **Gradle 构建（compileJava + reobf + jar）** | ✅ | `build/libs/nitorijs-0.4.0.jar` |
| 代码评审 13 项修复 | ✅ | 见下 |

### 构建验证（2026-12-14）

```bash
cd "D:/codename_EndDavid/hello java/NitoriJS"
./gradlew compileJava -Dnet.minecraftforge.gradle.check.certs=false --console=plain   # BUILD SUCCESSFUL
./gradlew build       -Dnet.minecraftforge.gradle.check.certs=false --console=plain   # BUILD SUCCESSFUL
```

产物检查（全部通过）：

```text
build/libs/nitorijs-0.4.0.jar                                 176,056 B
  META-INF/mods.toml          <-- ${...} 已展开，依赖 forge/minecraft/gensokyolegacy/kubejs
  kubejs.plugins.txt          <-- jar 根目录，KubeJS 2001.6.5 可发现插件
  nitorijs.mixins.json        <-- 4 个 mixin：DatapackReg/ServerCharacterDialogManager/TradeProvider/TradeOffer
  nitorijs.refmap.json        <-- 空 mappings（所有 mixin 目标都是 GL 自己的类/方法，remap=false）
  dev/endavid/nitorijs/**.class  <-- 已 reobf（如 FriendlyByteBuf.m_130130_）
```

构建细节与失败/修复全记录：`docs/research/build-setup.md`。

### 架构要点（v0.3 简化后）

- **4 个 mixin，全部 `remap = false`，全部指向 GL 自己的类/方法**：
  - `ServerCharacterDialogManagerMixin#getTradeOffers` → resolver（唯一报价供给点）
  - `DatapackRegMixin#get` → 动态报价回查（GL 的 3 处“按 id 找报价”都走这里，双端共用）
  - `TradeProviderMixin#open` → 打开界面前先解析 + 下发定义包
  - `TradeOfferMixin#doTrade` → `GL.tradeComplete`（只在库存真的变化后触发）
- 不再 mixin `TradeMenu#clickMenuButton` / `TradeScreen#renderLabels/renderTooltip`：
  那些是 **GL 类里重写的 vanilla 方法**，Mixin AP 无法生成映射（会编译失败）。
- 动态报价 id：`nitorijs:dynamic/<玩家UUID>/<角色>/<脚本id>`；库存按玩家记账；
  原版 registry 报价仍全服共享。静态报价（A 路线）仍全服共享并进 JEI。

### 代码评审修复（trade-analyst 静态评审，全部已修）

条件过滤、自动 id 内容稳定、holder 按内容复用、BUYING 价格下限、coin 只认 coin 物品、
合成 id 小写、空 ingredient 清理、同 tick 结果记忆、`tradeComplete` 真实成交判定 + `offerId`、
无效物品不污染 `ItemStack.EMPTY`、报价有效性校验、登出清缓存。

### v0.2.0（2026-12-05）

- **重复脚本报价 id 去重**：同一玩家/角色下两个脚本产出相同合成 id 时，保留首条并 WARN 指名冲突 id。
  否则后一条会在 `DatapackReg#get` 解析时遮蔽前一条（点第一条会按第二条成交）——这是 1.21.1 实机
  点击路径测试暴露出的真实缺陷，1.20.1 同源代码一并修复。
- **mod 图标**：jar 根 `logo.png` + `mods.toml` 的 `logoFile`。
- 版本号统一为 `0.2.0`（与 NeoForge 1.21.1 工程一致）。

### v0.3.0（2026-12-07）

- **修复 `offer.kind` 属性被 `kind()` 方法遮蔽**：`TradeOfferView` 同时存在 `getKind()` 与 public
  `kind()` 时，KubeJS/Rhino 把 `offer.kind` 解析成方法对象（`Function`），
  `if (offer.kind === 'TRADE')` 永远不成立，示例脚本的全局改价因此全部被跳过。现把 `kind()` 改为
  private，`offer.kind` 恢复正常；`offer.getKind()` 仍可用。
- **修复示例脚本 `for (let i = ...)` 索引 bug**：KubeJS 2001.6.5 的 Rhino 在按索引遍历 Java `List` 时，
  循环体里的 `i` 恒为 0，会反复处理第一条报价；示例与文档改用 `var i`（引擎层问题，非 NitoriJS）。
- **三端重新构建**：Forge 1.20.1、NeoForge 1.21.1、Fabric 1.20.1 均产出 `0.3.0` jar。
- 属性赋值 `offer.coin = ...` 已实测可用（`4 -> 5 modified=true`），文档去除“未验证”标记。

### v0.4.0（2026-12-13，仅 Forge 1.20.1 主线）

- **新增 `GLData.partyGift(event, entityId, spec)`**：用 KubeJS 写角色的宴会赠礼阶梯，生成
  GL 的 `data/<实体命名空间>/loot_tables/party_gift/<实体 path>.json`（`minecraft:advancement_reward`
  + `gensokyolegacy:appeal_consumed` 档位条件），支持 `{min,max,gifts:[{item|tag,weight}]}`。
- **新增 `GLData.partyGiftDefault(event, spec)`**：覆盖所有无自表角色的
  `gensokyolegacy:party_gift/default` 兜底表；tier 支持 `bundle: true` 一次掉多个物品。
- **运行期交易多产出 `outputs: [...]`**：仅用于 TRADE/BUYING；`TradeOfferView` 保存首件可见产出 +
  额外产出，`MultiOutputs` 按 TradeOffer 实例记录，`TradeOfferMixin` 在成交成功后补发其余物品。
  **PROCESSING 改为“多输入 + 单一输出”**：多余输出会打 WARN 并只保留第一条（商店格子只有一个结果槽）。
  多原料（`inputs` 数组）原本已支持。
- 新增 `PartyGiftMixin`：把 GL 的“只掉 `getRandomItems` 第一件”改成“掉全部匹配 stack”，
  官方单件表行为不变，`bundle` 表一次发整包。
- **新增运行期 `GL.visit` 拜访事件**：在 GL `VisitTable.remaining` 处按结构/角色触发，可
  `setChance` 提高/降低每日到访概率、`setStay` 改停留时长、`cancelVisit` 取消当天拜访。
  通过 `VisitTableMixin` + `StructureConfigCharacterVisitMixin` 注入 nested
  `CharacterVisit.roll/rollStay`；只适用于 `structure_config.visitors` 已有角色。
- 示例结构（0.4.0 发布版）：`01-trade-basics.js`、`02-nitori-shop.js`（含 Create 黄铜配方：
  铜锭 + `#forge:ingots/zinc` → `create:brass_ingot x2`）、`03-party-gift.js`、`04-visit.js`；
  `DATA-API.md` §3.1/§3.8.1、`RUNTIME-API.md` §4 补充多物品/拜访说明。
- **实机验证（2026-12-14，Forge 47.4.10 实例）**：0.4.0 启动正常，`02`/`03`/`04` 加载；无 loot
  table 解析错误；`/gensokyo visit info` 触发了 `GL.visit`（`gensokyolegacy:morichika_shop`），
  没有 mixin/类加载错误；用户已实测确认本轮功能无问题。
- 0.4.0 发布：`build/libs/nitorijs-0.4.0.jar`；NeoForge 1.21.1 / Fabric 1.20.1 工程尚未同步该改动
  （见 `_docs/handoff/` 对应同步文档）。

### 游戏内自测（2026-12-05，Forge 47.4.10 实例）

已在 `D:\MCHMCL\.minecraft\versions\1.20.1-Forge-test` 实机跑通（详见
[`research/selftest-2026-12-05.md`](research/selftest-2026-12-05.md)）：

| 项 | 结果 |
|---|---|
| mod 加载 + `mods.toml` 依赖（Forge 依赖范围已放宽为 `[47.1.28,)`） | ✅ |
| KubeJS 插件发现（`Found plugin source nitorijs`） | ✅ |
| `GL.trade` 在真实 NPC 报价表上触发 | ✅ offers=12 |
| `event.addOffer` 动态报价进入板面 | ✅ 最终 14 条 |
| 脚本 `conditions` 过滤 | ✅ 不满足条件的报价被排除 |
| 静态 `GLData` + `highPriorityData` 进入 trade registry | ✅ `nitorijs:selftest/static_apple` |
| 合成 id 含玩家 UUID + `ManagedOfferHolder` 路径 | ✅ |
| 打开交易界面（服务端无异常、客户端无包错误） | ✅（未采集截图） |

尚未实测（需人工操作/双人）：点击成交与扣款、库存递减/补货、价格标签与 tooltip 视觉、
`GL.tradeComplete`、两玩家隔离、`/reload` 幂等、专服用例。

## 未做 / 下一步

1. 人工冒烟剩余项（见上表）：点击成交/库存/视觉/`tradeComplete`/双人/`/reload`/专服。
2. v1.1：`GL.conversation` / `GL.quest*` / `GL.gift` / `GL.shelfPrice` / `GL.config` 只读绑定。
3. P5/P6：NeoForge 1.21.1、Fabric 适配（同 api 层）。
