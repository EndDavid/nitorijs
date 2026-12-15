# 1.21.1 构建与实机验证记录

本文件记录 `NitoriJS/1.21.1`（NeoForge 1.21.1）的构建与实机验证。最近一次更新：**0.4.0 同步**（2026-12-14）。

## 1. 主构建（0.4.0）

```bash
cd "D:/codename_EndDavid/hello java/NitoriJS/1.21.1"
./gradlew build --offline --console=plain
```

结果：`clean build` `BUILD SUCCESSFUL in 10s`（从零编译）；增量构建同样成功。

- NeoForge `21.1.154`（本地缓存），ModDevGradle `2.0.90`，Gradle `8.12`，toolchain JDK `21.0.2`。
- 仅有一条 `NitoriJSPlugin.java uses or overrides a deprecated API` 提示：`KubeJSPlugin#clearCaches()`
  在 KubeJS 2101 标了 `@Deprecated`，但它仍是 `ScriptManager#reload` 之前唯一可用的清缓存钩子，有意为之。
- Mixin 注解处理器（sponge-mixin 0.8.7）运行正常；所有 mixin 都是 `remap = false`，1.21.x 无 SRG，不需要 refmap。

## 2. 产物检查（0.4.0）

`build/libs/nitorijs-0.4.0.jar`（**186,875 B**，`clean build` 于 2026-12-14 23:13；sha256
`3213e5baf5d93a33744067c6e2df7237e45c871e9b18c567e07c79329b073b77`；大小/hash 随构建时间戳有 ±1 B 差异）

```text
META-INF/neoforge.mods.toml      # ${...} 已展开；含 [[mixins]]、logoFile、4 条依赖；version = 0.4.0
META-INF/MANIFEST.MF             # MixinConfigs: nitorijs.mixins.json
kubejs.plugins.txt               # top.fractureray.nitorijs.NitoriJSPlugin
nitorijs.mixins.json             # JAVA_21、7 个 mixin、无 refmap
logo.png                         # 256×256 mod 图标
top/fractureray/nitorijs/**      # 34 个源文件（4832 行）编译结果
```

`nitorijs.mixins.json` 的 7 个 mixin：
`DatapackRegMixin`、`PartyGiftMixin`、`ServerCharacterDialogManagerMixin`、
`StructureConfigCharacterVisitMixin`、`TradeProviderMixin`、`TradeOfferMixin`、`VisitTableMixin`。

`neoforge.mods.toml` 依赖：neoforge `[21.1.62,)`、minecraft `[1.21.1,1.22)`、gensokyolegacy `[1.0.8.2,)`、kubejs `[2101.7.2,)`。

## 3. 实机验证（0.4.0，2026-12-14，实例 `D:/MCHMCL/.minecraft/versions/1.21.1-NeoForge`）

实例：NeoForge **21.1.265**、GensokyoLegacy 1.0.8.2+1.21.1、KubeJS 2101.7.2-build.**381**、Create 6.0.10 等。
用 `--quickPlaySingleplayer` 自动进世界；临时脚本 `kubejs/server_scripts/00_auto_0400.js`（实例内，现默认关闭）
在 `PlayerEvents.loggedIn` 后 2s 以服务端控制台权限执行 0.4.0 检查与 `/nitorijs selftest`。

### 3.1 结果（`logs/latest.log` 的 `[AUTO0400]` / `[selftest]` 行）

```text
[AUTO0400] visit results: cancel=0 chance1=10979 default=0 fired=3 -> PASS
[AUTO0400] loot nitori key=gensokyolegacy:party_gift/kawashiro_nitori loaded=true
[AUTO0400] loot nitori roll count=1 items=[樱花树苗x1]
[AUTO0400] partyGift gensokyolegacy:murasa_minamitsu give=true gifted=true itemEntities=1 items=[钻石x1]
[AUTO0400] partyGift gensokyolegacy:nazrin give=true gifted=true itemEntities=2 items=[钻石x1,苹果x1]
[AUTO0400] multi click returned=true delta: diamond=0 emerald=3 iron=-2 coin=7 -> PASS
[selftest] SUMMARY offers=23 dynamic=23 datapackResolve=23/23 PASS registry=87
          staticEntries=4 dataMaps=PASS emptyIngredients=0 settlement=PASS click=PASS
```

| 项 | 结果 | 证据 |
| --- | --- | --- |
| mod 加载、KubeJS 插件发现、payload、7 个 mixin 全部注入 | ✅ | `Mixing PartyGiftMixin/.../VisitTableMixin ... into ...`；`latest.log` 与 `kubejs/server.log` 的 `[ERROR]` 均为 0 |
| server scripts 加载 | ✅ | `Loaded 15/15 KubeJS server scripts ... with 0 errors`（含 01/02/03-party-gift/04-visit/05-static-data 与测试脚本） |
| **多产出交易**（BUYING 报价 `outputs: ['gensokyolegacy:coin x7','minecraft:emerald x3']`） | ✅ | `multi click ... delta: emerald=3 iron=-2 coin=7 PASS`；`tradeComplete output=铜钱x7 extras=1[绿宝石x3]` |
| **PROCESSING 多产出裁剪** | ✅ | `WARN: PROCESSING offer '.../test/multi_proc' has 1 extra outputs; keeping only the first`；板上该条 `PROCESSING:1xminecraft:iron_ingot` |
| **`GL.visit`**（alice_house × kawashiro_nitori，默认 0.3 / 2400–6000） | ✅ | 事件触发 3 次；`cancelVisit()` → 0；`setChance(1)+setStay(12000,12000)` → 10979；未改 → 0 |
| **`party_gift` loot table 生成/加载**（03-party-gift.js） | ✅ | `key=gensokyolegacy:party_gift/kawashiro_nitori loaded=true`；抽取 1 件 `樱花树苗`（appeal=0 → 第一档） |
| **`PartyGiftMixin`（普通档 1 件 / bundle 档整包）** | ✅ | 普通档 murasa → 1 件；bundle 档 nazrin → 2 件（`钻石x1,苹果x1`），`give=true` |
| 02 示例「河童合金」`#c:ingots/zinc` | ✅ | 板上 `pack/nitori/brass_from_copper_zinc PROCESSING:2xcreate:brass_ingot ingredients=2 [铜锭x1, 锌锭x1]`（未触发空 tag 警告） |
| 既有功能回归（`GL.trade`/`GL.tradeComplete`/静态 registry/data map/点击路径） | ✅ | 见上面 `SUMMARY`；`registry=87 staticEntries=4`（GL 自带 83 + 4 条静态报价） |
| 客户端 | ✅ | 无 decode/渲染异常；`latest.log` 0 ERROR（0.2.0 轮次已截图确认动态报价/价格渲染） |

### 3.2 本轮实机中修掉的测试脚手架问题（不是 mod 缺陷）

- KubeJS/Rhino 中 `const`/`let` 在脚本作用域会报 `redeclaration of var ...` → 测试脚本统一改用 `var`。
- `Ingredient#getItems` 在 Rhino 里不可直接调用、`Inventory` 用 `inventory.items` 访问 → 测试脚本改用可用的 JS 路径。
- 01-trade-basics 的全局 25% 涨价会把 `test/multi`（TRADE）价格从 5 改成 7；测试改用 BUYING 报价（`outputs` 首项为铜钱）规避。

### 3.3 复现方法

```bash
# 实例 mods/ 放 nitorijs-1.21.1-0.4.0.jar（= build/libs/nitorijs-0.4.0.jar 改名）
# 实例 kubejs/server_scripts/ 放 1.21.1/examples/kubejs/server_scripts/nitorijs/ 的 01~05
# 把 00_auto_0400.js 的 NJS_AUTO0400 改 true 后启动游戏（--quickPlaySingleplayer 自动进世界）
grep "AUTO0400\|selftest" logs/latest.log
# 或手动：进世界后在聊天栏执行 /nitorijs selftest <玩家名>
```

## 4. 历史记录（0.2.0，2026-12-05 / 0.3.0，2026-12-07）

- 0.2.0：`./gradlew clean build --offline` 成功，`nitorijs-0.2.0.jar` 87,388 B → 加 logo 后 171,028 B；
  实机验证 `GL.trade` / 动态报价 / `DatapackReg#get`（14/14）/ 静态 registry / data map / `doTrade` +
  `GL.tradeComplete` / `TradeMenu#clickMenuButton` / 客户端定义同步全部通过；期间修掉：
  `ServerEvents.highPriorityData` 已移除（改用 `generateData('after_mods')`）、重复报价 id 遮蔽、
  `#forge:` 空 tag（改用 `#c:` 并拒绝上架空 tag 报价）。
- 0.3.0：用户侧提交（新增 `NitoriJSCommands` selftest 断言、resolver 空 ingredient / 重复 id 防护、
  `TradeSpecParser.hasNoItems` 等）；版本号升到 0.3.0，实机验证（同上的 selftest `SUMMARY` 全 PASS）。
- 历史实机截图与旧 jar hash 见会话记录；仓库不保留截图。

## 5. 未验证 / 边界（0.4.0）

- **真实宴会离席流程**（完整举办一场派对到 `PartyGift.give` 被 GL 自然调用）未跑；用
  `PartyModule.arrive(...)` + `PartyGift.give(...)` 直接验证了 mixin 的普通档/整包掉落行为。
- 专服（dedicated server）未测。
- 双人（每玩家独立动态报价 / 库存隔离）未测。
- 1.21.1 测试脚本 60/70 的高级 data map（donation_box / morichika_offer / bed_data / party_food /
  party_taste / structure_config）仍未触发。
- `GL.visit` 只直接调用了 `VisitTable.remaining`，未通过 `/gensokyo visit info` 或真实造访流程确认
  （命令需要站在 GL 住所旁）。
