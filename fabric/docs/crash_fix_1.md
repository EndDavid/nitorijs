### 崩溃修复验证（2026-12-06 追加）

> **版本注（2026-12-14，0.4.0 同步）**：本页记录的是 0.3.0 时期（当时 4 个 mixin）的崩溃修复与排查，
> 行为与日志均保留原样。0.4.0 新增 `PartyGiftMixin`、`VisitTableMixin`、
> `StructureConfigCharacterVisitMixin` 三个 mixin（共 7 个，见 [README.md](README.md)）；
> GL 版本现状为实例 `1.0.9-futo.2`、`fabric/libs` 编译依赖 `1.0.8.3-futo.1`，0.4.0 新增 mixin 目标
> 在两版签名一致（详见 README 的验证记录）。

真机实例（GLF + Create）在商店界面悬停「黄铜锭」时崩溃：
`ArrayIndexOutOfBoundsException: Index 0 out of bounds for length 0` at
`IngredientEntry.getDesc(IngredientEntry.java:50)`，原因是示例脚本的原料标签 `#forge:ingots/iron`
在 Fabric 实例里为空（详见下文“崩溃排查”）。

**当前状态：已由 GLF 上游修复 + NitoriJS 侧两道防线，二者都已验证。**

- GLF 修复版（用户实例里替换后的 `1.0.8.3-futo.2` 构建，2026-12-06 23:25）相对旧构建只改了 2 个类：
  `IngredientEntry`（`getDesc` 空原料 → `?`）与 `TradeScreen`（`actionText` 的 BUYING 分支
  `ingredients().isEmpty() → "?"`）。其余类 CRC 完全一致，所以本工程其余 4 个 mixin 的目标未变。
- **NitoriJS 的临时兜底 `IngredientEntryMixin` 已按约定删除**（mixin 数回到 4 个），不再与 GLF
  方法名耦合；GLF 修好后即使不装 NitoriJS 兜底也不会崩。
- NitoriJS 侧保留的两道防线（与 GLF 独立）：
  - Forge 标签自动翻译：`tag '#forge:ingots/iron' is empty on this loader; using '#c:iron_ingots' instead`
    → `test/ingots` 正常出现在报价列表；
  - 无等价标签的原料：整条报价丢弃并打 WARN
    `dropping script offer ... ingredient '#forge:tools/definitely_missing' matches no items`。
- 修复版 GLF 复测（**不装 NitoriJS 兜底 mixin**）：
  - 纯数据包报价（`data/probe/gensokyolegacy/trade/tag_probe.json`，原料 `{"tag":"forge:ingots/iron"}`）
    通过 GLF 自己的命令输出：`Ingredients:` → `- ?: 0/4`，不再抛 AIOOBE；
  - 该报价以 `probe:tag_probe` 原始 registry holder 出现在交易板（`selftest offers=22`）；
  - 客户端仍正常收包：`NitoriJS: synced 10 script-defined offers to client`。

**追加（2026-12-06 23:58）：别名规则补全 + NeoForge 对比差异说明**

- 与 NeoForge 1.21.1 实例对比时发现：两边界面对同一个空标签的显示不同（GLF 修复版 `?`，GL 1.21.1
  `Empty Tag: forge:ingots/iron`）——**两边 tag 其实都是空的**（截图里 NeoForge 也是 `0/4`），
  只是 GL 不同分支的显示文案不同；装最新 NitoriJS 后 Fabric 会把 `#forge:ingots/iron` 自动翻译成
  `#c:iron_ingots`，显示真实铁锭，不再出现 `?`。
- `TradeSpecParser.tag(...)` 的候选补全为：`#c:<材料>_<类别>`（`#forge:ingots/iron` →
  `#c:iron_ingots`、`#forge:dusts/redstone` → `#c:redstone_dusts`）、新式 `#c:<类别>/<材料>`、
  单材料复数 `#c:<材料>s`（`#forge:gems/emerald` → `#c:emeralds`、`#forge:tools/pickaxe` →
  `#c:pickaxes`）与单数 `#c:<材料>`（coal/quartz/lapis 等）。仍然只在 Forge 标签为空且候选能解析
  出物品时启用，并打 INFO。
- 复测：dev 实例加载 `examples/kubejs` 全套脚本后，
  `#forge:gems/emerald → #c:emeralds`、`#forge:tools/pickaxe → #c:pickaxes`、`#forge:ingots/iron →
  #c:iron_ingots` 均命中；森近霖之助的 PROCESSING 报价（`pack/rinnosuke/emerald_to_diamond`）正常
  出现在板子上（原版这页 `selftest offers=11`，其中含该条）。
- 与“商品变少”无关的另一点（排查时确认）：Fabric 实例当时只装了 `nitorijs_test/*` 自测脚本，
  缺 `nitorijs/01-trade-basics.js`、`02-nitori-shop.js` 整包示例；NeoForge 实例装了。这是实例
  部署差异，不是 NitoriJS 的 bug（日志里 `GL.trade ... offers=` 计数 11→16 vs 23→28）。

> 注意：GLF 修复版 jar 内部的 `fabric.mod.json` 版本号仍是 `1.0.8.3-futo.1`（未 bump），所以
> `fabric.mod.json` 的 `gensokyolegacy >=1.0.8.3-futo.1` 无法区分“修复前/后”的同一版本号构建。
> 建议 GLF 之后 bump（如 `-futo.3`），NitoriJS 才能把依赖收紧到修复版。

## 崩溃排查：交易界面 tooltip 报 `ArrayIndexOutOfBoundsException`

症状：在商店界面把鼠标移到某个商品上时客户端崩溃，栈顶为：

```
java.lang.ArrayIndexOutOfBoundsException: Index 0 out of bounds for length 0
    at dev.xkmc.gensokyolegacy.content.rpg.core.IngredientEntry.getDesc(IngredientEntry.java:50)
    at dev.xkmc.gensokyolegacy.content.ui.trade.TradeScreen...
```

原因分三层：

1. **崩溃点曾在 GLF**：旧版 `IngredientEntry#getDesc` 直接取 `ingredient.getItems()[0]`，没有空判断
   （同一个类里 `TradeScreen#ingredientName` 反而有 `?` 兜底）。**GLF 修复版已改为 `?` 兜底**，
   并顺带修了 `TradeScreen#actionText` 的 BUYING 空原料分支。
2. **触发条件**：某条报价的原料匹配不到任何物品，典型是**Forge 命名空间的标签**（如
   `#forge:ingots/iron`）在 Fabric 实例里为空（Fabric 时代的通用标签是 `#c:iron_ingots`，由
   Fabric API 的 `fabric-convention-tags` 提供），于是 `Ingredient` 的候选物品列表为空。
   数据包/附属模组只要写出这种原料就能触发，与 NitoriJS 无关。
3. **NitoriJS 侧的职责**：脚本报价不能再把“无法成交的空原料”送进界面，并要让包作者看得懂原因。

NitoriJS 侧的两道防线（与 GLF 版本无关）：

- `TradeSpecParser.tag(...)`：`#forge:<category>/<name>` 在本加载器为空时，自动尝试等价
  common tag：`#c:<name>_<category>`（`#forge:ingots/iron` → `#c:iron_ingots`、
  `#forge:dusts/redstone` → `#c:redstone_dusts`）、新式 `#c:<category>/<name>`、
  单材料复数 `#c:<name>s`（`#forge:gems/emerald` → `#c:emeralds`、`#forge:tools/pickaxe` →
  `#c:pickaxes`）与单数 `#c:<name>`（coal/quartz/lapis 等）；只有解析出物品才采用，并打 INFO 日志。
- `TradeOfferResolver.resolve(...)`：仍然匹配不到物品的原料（例如 `#forge:tools/xxx` 没有
  Fabric 等价物）→ 丢弃整条报价并打 WARN，指出具体标签和改法，不把无法成交的报价塞进界面。

给 GLF 上游的后续建议：`IngredientEntry.CODEC` 解码或 `ServerCharacterDialogManager` 构建报价时，
对 `ingredient.getItems().length == 0` 打一条 WARN（带 offer id/tag），比只在 UI 显示 `?` 更容易
让包作者定位问题（本次修复版未加，属可选增强）。

脚本作者注意：跨加载器写标签时优先用两侧都存在的标签；只想写 Forge 标签也可以，Fabric 上会
自动翻译常见的 `forge:<类别>/<材料>`，翻译不了会在日志里明确报出来。
