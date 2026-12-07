# NitoriJS — Fabric 1.20.1 工程

NitoriJS 的 **Fabric 1.20.1** 移植工程，与用户维护的 Gensokyo Legacy Fabric 版
（`GensokyoLegacy_Futo`，GL `1.0.8.3-futo.x`）配套。

对外 API 与根目录 Forge 1.20.1 主线**完全一致**（包名 `top.fractureray.nitorijs`、mod id
`nitorijs`），脚本层不需要区分加载器：

- `GL.trade` / `GL.tradeComplete`（`EventGroup "GL"`，server 脚本）
- `GLData` 静态数据发射器（`ServerEvents.highPriorityData`）
- `/nitorijs selftest <player> [character]`

脚本写法、语义与数据格式见根目录文档：[`../docs/RUNTIME-API.md`](../docs/RUNTIME-API.md)、
[`../docs/DATA-API.md`](../docs/DATA-API.md)、[`../docs/INTEGRATION.md`](../docs/INTEGRATION.md)，
示例见 [`../examples/kubejs`](../examples/kubejs)。

## 与 Forge 主线的差异（仅平台层）

源码树与根目录共用，只有 5 个平台文件被重写，另加 1 个客户端入口：

| Fabric 文件 | 对应 Forge 实现 |
| --- | --- |
| `NitoriJS.java`（`ModInitializer`） | `@Mod` + `MinecraftForge.EVENT_BUS` |
| `net/NitoriJSNetwork.java` | `SimpleChannel` / `PacketDistributor` |
| `net/SyncedOffersPacket.java`（`FabricPacket` + `PacketType`） | `SimpleChannel` 的 encoder/decoder |
| `command/NitoriJSCommands.java`（`CommandRegistrationCallback`） | `RegisterCommandsEvent` |
| `trade/TradeCacheEvents.java`（`ServerPlayConnectionEvents.DISCONNECT`） | `PlayerEvent.PlayerLoggedOutEvent` |
| `client/NitoriJSClient.java`（`ClientModInitializer`，仅注册收包） | — |

其余 23 个文件是纯 MC/KubeJS 逻辑，与 Forge 版**逐字节相同**（KubeJS Fabric 2001.6.5 的
`dev.latvian.*` API 与 Forge 版同名同签名）。4 个 mixin 原样沿用：目标是 GL 自有类，全部
`remap = false`。

## 构建

要求（与 `GensokyoLegacy_Futo` 相同，便于共用缓存）：

- Gradle **9.3.0**（wrapper 已带）、Fabric Loom **1.15.5**
- Gradle 守护进程用 **JDK 21**（见 `gradle.properties` 的 `org.gradle.java.home`），
  产物目标 **Java 17**
- 依赖已在 `libs/`（52 个 jar），可离线构建

```bash
cd NitoriJS/fabric
./gradlew build --offline          # 产物: build/libs/nitorijs-fabric-1.20.1-0.3.0.jar
```

构建产物包含：`fabric.mod.json`、jar 根 `kubejs.plugins.txt`、`nitorijs.mixins.json`、
`LICENSE-nitorijs`；Java 目标 17。

> 版本号沿用 Forge 主线的 `0.3.0`（`gradle.properties` 的 `mod_version`）。

## 安装 / 运行

一个 Fabric 1.20.1 实例需要：

| 依赖 | 版本 |
| --- | --- |
| Fabric Loader | ≥ 0.15.7（工程测试用 0.16.14） |
| Fabric API | ≥ 0.92.2+1.20.1（工程用 0.92.2；`libs/` 内为 0.92.13） |
| Gensokyo Legacy (Fabric) | ≥ `1.0.8.3-futo.1`；建议用 **2026-12-06 23:25 之后**的修复构建（内部版本号未 bump，见 [crash_fix_1.md](crash_fix_1.md)） |
| KubeJS (Fabric) | ≥ `2001.6.5-build.26` |
| Rhino (Fabric) + Architectury | KubeJS 的硬依赖，随 KubeJS 一起装 |

把 `nitorijs-fabric-1.20.1-0.3.0.jar` 放进 `mods/` 即可；GL Fabric jar 已自带 Porting Lib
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
所以开发运行就是玩家那套 mod 组合，不需要另建实例点。

> **开发客户端限制（不是生产问题）**：GL 已发布的 Fabric jar 里有少量
> `@Inject(..., remap = false)` 且成员描述符是 intermediary（`class_XXXX`）的 mixin
> （例如 `l2screentracker` 的 `NetworkHooksMixin`）。Loom 的开发启动器在运行期重映射类，
> 但会遵守 `remap = false`，于是这些注解与 named 开发类路径对不上，`runClient` 会在 GL 自己的
> mixin 处失败。生产环境（Launcher 启动、intermediary 全链路）不受影响：同一 jar 在
> `GensokyoLegacy_Futo` 实例里工作正常。做客户端联调时，可用未混淆的 GL 构建产物或临时把
> 这些注解的 `remap` 翻成 true 的 dev-only 副本喂给 Loom（本次验证即如此，未改动仓库文件）。

## 验证记录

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
- 4 个 mixin 全部应用成功（`-PmixinDebug` 日志）：
  `DatapackRegMixin` → `DatapackReg`、`TradeOfferMixin` → `TradeOffer`、
  `ServerCharacterDialogManagerMixin` → `ServerCharacterDialogManager`、
  `TradeProviderMixin` → `TradeProvider`；导出类在 `run/.mixin.out`

开发客户端（`runClient -PjoinServer`，GL 用 dev-only 未混淆副本绕过上面的开发限制）：

- 客户端启动、加载资源、进入世界，无包处理异常
- 客户端收到并应用定义同步包：`NitoriJS: synced 10 script-defined offers to client`
  （`TradeProvider.open()` → `TradeProviderMixin` → `SyncedOffersPacket` → 客户端接收器）

未自动覆盖（需要真机/人工）：在交易界面里**成交**一次以触发 `GL.tradeComplete`；
客户端交易界面渲染的完整目视确认。

## 常见问题

### Fabric 实例比 Forge/NeoForge 实例少了一些商品

先确认两边 `kubejs/` 的内容一致——NitoriJS 只负责把脚本/数据包里的报价搬进界面，商品数量差异
多数是脚本没拷全。仓库示例的结构：

- `kubejs/server_scripts/nitorijs/01-trade-basics.js`、`02-nitori-shop.js`：整包示例（全局涨价、
  按角色加货/删货、BUYING / TRADE / PROCESSING 各若干条）
- `kubejs/server_scripts/nitorijs_test/`：自测脚本（只加 4 条 `test/*` 报价）
- `kubejs/startup_scripts/`、`kubejs/client_scripts/`：注册与客户端文案

对比日志最快：

- 两边都应出现 `Loaded script server_scripts:nitorijs/...`；只看到 `nitorijs_test/*` 说明整包
  示例脚本没拷过去。
- `GL.trade` 的 `[trade-runtime] fire: ... offers=N` 是当前板上的报价数：装了 01+02 示例的实例
  是 `23 → 28`，只装 `nitorijs_test` 的实例是 `11 → 16`。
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

## 目录

```
NitoriJS/fabric/
├── build.gradle          # Loom 1.15.5 / Mojmap / Java 17；compile 与 dev-run 依赖
├── settings.gradle
├── gradle.properties     # 版本与 JDK 21 构建宿主
├── gradlew(.bat), gradle/wrapper/
├── libs/                 # 52 个依赖 jar（已跟踪，勿删）
└── src/main/
    ├── java/top/fractureray/nitorijs/**   # 29 文件（23 与 Forge 相同 + 5 平台重写 + 1 客户端入口）
    └── resources/{fabric.mod.json, kubejs.plugins.txt, nitorijs.mixins.json}
```

## License

LGPL-2.1，与仓库根 `LICENSE` 及上游一致。
