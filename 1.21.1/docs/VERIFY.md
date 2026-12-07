# 1.21.1 构建验证记录

日期：2026-12-05。所有命令在本仓库 `NitoriJS/1.21.1/` 下执行，离线、无网络。

## 1. 主构建

```bash
# cd to 1.21.1
./gradlew clean build --offline --console=plain
```

结果：

```text
> Task :compileJava
> Task :processResources
> Task :classes
> Task :jarJar NO-SOURCE
> Task :jar
> Task :assemble
BUILD SUCCESSFUL in 8s
5 actionable tasks: 5 executed
```

（`clean` 后从零编译，不是增量复用。）

- NeoForge `21.1.154`（本地缓存），ModDevGradle `2.0.90`，Gradle `8.12`，toolchain JDK `21.0.2`。
- 只有一条 `NitoriJSPlugin.java uses or overrides a deprecated API` 提示：`KubeJSPlugin#clearCaches()`
  在 KubeJS 2101 标了 `@Deprecated`，但它仍是 `ScriptManager#reload` 之前唯一可用的清缓存钩子，
  这是有意为之。
- Mixin 注解处理器（sponge-mixin 0.8.7，由 NeoForge 依赖带进 compile classpath）运行正常；
  因为所有 mixin 都是 `remap = false` 且 NeoForge 1.21.x 无 SRG，不需要 refmap。

## 2. 产物检查

`build/libs/nitorijs-0.2.0.jar`（**172,986 B**，含 256×256 的 `logo.png`；加 logo 前为 92,322 B。
大小与 sha256 会随构建时间戳变化，当前版本为
`edba2663bd682314863f409e6c68767cf585fba409806b04c30ac57c3e61e6b6`）

```text
META-INF/neoforge.mods.toml      # ${...} 已展开；含 [[mixins]]、logoFile 与 4 条依赖
META-INF/MANIFEST.MF             # MixinConfigs: nitorijs.mixins.json
kubejs.plugins.txt               # top.fractureray.nitorijs.NitoriJSPlugin
nitorijs.mixins.json             # JAVA_21、4 个 mixin、无 refmap
logo.png                         # 256×256 mod 图标（mods 列表里显示）
top/fractureray/nitorijs/**      # 28 个源文件编译结果（含 4 个 mixin + 3 个 payload 内部类）
```

`neoforge.mods.toml` 展开结果（节选）：

```toml
[[mods]]
modId = "nitorijs"
version = "0.2.0"

[[mixins]]
config = "nitorijs.mixins.json"

[[dependencies.nitorijs]]  modId = "neoforge"        versionRange = "[21.1.62,)"
[[dependencies.nitorijs]]  modId = "minecraft"       versionRange = "[1.21.1,1.22)"
[[dependencies.nitorijs]]  modId = "gensokyolegacy"  versionRange = "[1.0.8.2,)"
[[dependencies.nitorijs]]  modId = "kubejs"          versionRange = "[2101.7.2,)"
```

## 3. 独立 javac 全树检查（不经 Gradle）

```bash
CP=$(cat build/compile-classpath.txt)   # 由 Gradle 导出的 compileClasspath
/d/codename_EndDavid/hello\ java/jdk-21.0.2/bin/javac -J-Duser.language=en \
  --release 21 -encoding UTF-8 -d /tmp/njs-lead -cp "$CP" \
  $(find src/main/java -name "*.java")
```

结果：`JAVAC_EXIT=0`，0 error。

## 4. 回归检查：1.20.1 工程

```bash
cd "D:/codename_EndDavid/hello java/NitoriJS"
./gradlew build -Dnet.minecraftforge.gradle.check.certs=false --console=plain
```

结果：`BUILD SUCCESSFUL in 9s`；产物 `build/libs/nitorijs-0.1.0.jar` 83,278 B（与移植前一致，
sha256 `bfd32ea53c6eafb6d8941a6bc2d37a8d4db3604958f3a553b914d68cc0997275`）。

1.20.1 工程的源码/资源/脚本在本次会话中**零改动**：`git status --short` 里没有任何 tracked 文件的
修改或删除（新增的只有 `1.21.1/` 这个新工程目录本身）。

## 5. 实机验证（2026-12-05，`D:/MCHMCL/.minecraft/versions/1.21.1-NeoForge`）

实例环境：NeoForge **21.1.265**、GensokyoLegacy 1.0.8.2+1.21.1、KubeJS 2101.7.2-build.**381**、
Rhino 2101.2.8、Create/Patchouli/Curios/TerraBlender 等。用 `--quickPlaySingleplayer` 自动进世界，
由 `PlayerEvents.loggedIn` 里的临时脚本（实例内 `kubejs/server_scripts/nitorijs_test/99_auto_test.js`，
现默认 `NJS_AUTO=false`）以服务端控制台权限执行 `/nitorijs selftest <player>`，然后读日志。

### 5.1 结果（2026-12-07 最后一次运行，`logs/latest.log` 的 `[selftest] SUMMARY`）

```text
[selftest] SUMMARY offers=23 dynamic=14 datapackResolve=14/14 PASS registry=85
          staticEntries=2 dataMaps=PASS emptyIngredients=0 settlement=PASS click=PASS
```

| 项 | 结果 | 证据 |
| --- | --- | --- |
| mod 加载 + 依赖 + KubeJS 插件发现 | ✅ | `Found plugin source nitorijs`、`NitoriJS KubeJS plugin initialised` |
| payload 注册 | ✅ | `NitoriJS payload channel registered (version 1)` |
| 4 个 mixin 全部应用 | ✅ | `Mixing DatapackRegMixin/TradeProviderMixin/TradeOfferMixin/ServerCharacterDialogManagerMixin ... into ...`，无 injector 报错 |
| server scripts 加载 | ✅ | `Loaded 11/11 ... with 0 errors`；`latest.log` 中 `[ERROR]` 计数 = 0 |
| `GL.trade` 触发 + 动态报价 | ✅ | `fire: ... offers=23` → 脚本加货后 28 → 条件过滤后 24/25 条；14 条 synthetic 报价 |
| `DatapackReg#get` 解析 synthetic id（双端单点 hook） | ✅ | `datapackResolve dynamic=14 resolved=14 failed=0 PASS` |
| `GLData` 静态报价进入 `gensokyolegacy:trade` | ✅ | `tradeRegistry size=85`（GL 自带 83 + 2），`nitorijs:test/static_diamond`、`static_iron` 在册 |
| `GLData` data map（NeoForge `data_maps` 路径） | ✅ | `dataMap gift_data(minecraft:cookie)=true`、`default_dialog(kawashiro_nitori)=true` |
| `TradeOffer#doTrade` + `GL.tradeComplete` | ✅ | inventory 72→8；脚本收到 `tradeComplete: offerId=nitorijs:dynamic/...` |
| 真实点击路径 `TradeMenu#clickMenuButton` | ✅ | `click ... returned=true stock 1->0 PASS`（扣款、发货、库存递减一致） |
| 空 tag / 空 ingredient 防护 | ✅ | `emptyIngredients=0 PASS`；`test/ingots` 的 `#c:ingots/iron` 解析为 `[铁锭x4]` |
| 客户端渲染 + 定义同步 | ✅ | 交易界面显示脚本报价与铜币价格，动态报价 tooltip 显示「库存：4/4」（截图 `_research121/mc-window.png`） |
| 异常 | ✅ 无 | 唯一 WARN 是 mixin 加载 `org.jetbrains.annotations.ApiStatus$ScheduledForRemoval` 失败（可选注解类，与 NitoriJS 无关） |

### 5.2 实机中暴露并修掉的问题

1. **1.20.1 测试脚本在 1.21.1 报 `Unknown event 'ServerEvents.highPriorityData'`**（聊天栏 4 条报错，
   即用户看到的现象）。根因是 KubeJS 2101 删除了该事件，不是 NitoriJS 的 bug。脚本首行改成
   `ServerEvents.generateData('after_mods', event => {` 后 11/11 脚本 0 error。
2. **两份脚本定义了同一个报价 id**（`01-trade-basics.js` 与 `02-nitori-shop.js` 都写
   `pack/nitori/brass_ingot`）→ 合成的报价 id 相同，后一条会在 id→holder 解析时遮蔽前一条。
   已在 `TradeOfferResolver` 里加去重（保留第一条 + WARN 指名冲突 id），并给示例脚本的 id 改名。
3. `SyncedOffersPacket` 的客户端解码依赖 RegistryFriendlyByteBuf 的 `ItemStack.OPTIONAL_STREAM_CODEC`，
   实机验证通过（无 decode 异常，动态报价在客户端正常显示）。
4. **`#forge:ingots/iron` 在 1.21.1 是空 tag**，交易 tooltip 显示 NeoForge 的占位条目
   `Empty Tag: forge:ingots/iron`（`Ingredient.TagValue#getItems()` 对空 tag 返回名为
   `Empty Tag: <id>` 的屏障）。根因：1.20.1 Forge 的 `forge:` 命名空间在 NeoForge 1.21.1 不存在，
   公共 tag 是 `c:`（`#c:ingots/iron`、`#c:gems/emerald`）。已：
   - 把 1.21.1 实例脚本与示例里的 `#forge:` 改成 `#c:`；
   - NitoriJS 遇到空 tag 时 WARN（指名 tag + `c:` 提示）并在 `TradeOfferResolver` 里**拒绝上架**
     该报价（避免出现永远换不了的死条目）；
   - `/nitorijs selftest` 增加 `emptyIngredients` 检查，并改成挑「库存 > 0」的报价做点击测试，
     重复自测不会因库存耗尽误判 FAIL。
   - 证据：`[selftest] offer ... test/ingots PROCESSING:2xcreate:brass_ingot ingredients=1 [铁锭x4]`、
     `SUMMARY ... emptyIngredients=0 ... click=PASS`。

### 5.3 复现方法

```bash
# 实例 mods/ 放 nitorijs-1.21.1-0.2.0.jar（本工程 build/libs/nitorijs-0.2.0.jar 改名）
# 进入世界后在聊天栏执行：
/nitorijs selftest <你的玩家名> [角色 id]
# 然后 grep 日志：
grep "\[selftest\]" logs/latest.log
```

## 6. 仍未验证 / 边界

- 1.20.1 测试脚本里 60/70 两项默认关闭（donation_box / morichika_offer / bed_data / party_food /
  party_taste / structure_config 等 data map 未在实机触发；代码路径相同，仅 JSON 值形状不同）。
- 专服（dedicated server）未测。
- 双人（每玩家独立动态报价隔离）未测。
