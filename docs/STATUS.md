# NitoriJS 当前状态（2026-12-05）

> 主目标：Minecraft 1.20.1 / Forge 47.4.28 / GensokyoLegacy 1.0.8.3 / KubeJS Forge 2001.6.5。
> **Java 包根：`top.fractureray.nitorijs`**
> 设计 [DESIGN.md](DESIGN.md)｜KubeJS 接入 [INTEGRATION.md](INTEGRATION.md)｜
> 运行期 API [RUNTIME-API.md](RUNTIME-API.md)｜静态数据 API [DATA-API.md](DATA-API.md)｜研究 `docs/research/`。

## 一句话

**源码完成 + Gradle 构建通过**，产物 `NitoriJS/build/libs/nitorijs-0.1.0.jar`（reobf 生产 jar）；
剩余工作只有**游戏内实测**与后续 v1.1/跨版本适配。

## 已完成

| 模块 | 状态 | 位置 |
|---|---|---|
| 研究：交易系统（8 角色 / 83 报价 / 全部 hook 点） | ✅ | `docs/research/trade-system.md` |
| 研究：RPG 与数据驱动内容（55 行可行性表 + top-18） | ✅ | `docs/research/rpg-and-content.md` |
| 研究：KubeJS 2001.6.5 addon API（字节码级） | ✅ | `docs/research/kubejs-api.md` |
| 设计：两条 authoring 路线 + 角色清单 + API + 架构 + 路线图 | ✅ | `docs/DESIGN.md` |
| KubeJS 集成（插件发现/生命周期//reload/测试清单） | ✅ | `docs/INTEGRATION.md` |
| 作者文档 + 可抄示例 | ✅ | `docs/RUNTIME-API.md`、`docs/DATA-API.md`、`examples/kubejs/**` |
| **运行期交易层**：`GL.trade`/`GL.tradeComplete`、视图、`ManagedOfferHolder`、resolver、双端缓存、自定义包、4 个 mixin | ✅ | `src/main/java/dev/endavid/nitorijs/{api,trade,net,mixin}/` |
| **静态数据层**：`GLData` 17 个 emitter | ✅ | `api/data/**` |
| KubeJS 插件（事件组 / `GLData` binding / reload 清缓存） | ✅ | `NitoriJSPlugin.java` |
| **Gradle 构建（compileJava + reobf + jar）** | ✅ | `build/libs/nitorijs-0.1.0.jar` |
| 代码评审 13 项修复 | ✅ | 见下 |

### 构建验证（2026-12-05）

```bash
cd "D:/codename_EndDavid/hello java/NitoriJS"
./gradlew compileJava -Dnet.minecraftforge.gradle.check.certs=false --console=plain   # BUILD SUCCESSFUL
./gradlew build       -Dnet.minecraftforge.gradle.check.certs=false --console=plain   # BUILD SUCCESSFUL
```

产物检查（全部通过）：

```text
build/libs/nitorijs-0.1.0.jar                                 78,940 B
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
