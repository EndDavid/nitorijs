# 1.21.1 构建验证记录

日期：2026-12-05。所有命令在本仓库 `NitoriJS/1.21.1/` 下执行，离线、无网络。

## 1. 主构建

```bash
cd "D:/codename_EndDavid/hello java/NitoriJS/1.21.1"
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

`build/libs/nitorijs-0.2.0.jar`（87,388 B；sha256 会随构建时间戳变化，某次 `clean build` 为
`a875542bbc4bbfb6744ee30946eaadfc35bc7af40f001cf7f6097b178c5355f9`）

```text
META-INF/neoforge.mods.toml      # ${...} 已展开；含 [[mixins]] 与 4 条依赖
META-INF/MANIFEST.MF             # MixinConfigs: nitorijs.mixins.json
kubejs.plugins.txt               # top.fractureray.nitorijs.NitoriJSPlugin
nitorijs.mixins.json             # JAVA_21、4 个 mixin、无 refmap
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

## 5. 未验证项

本环境无法运行游戏（缺 1.21.1 运行实例的 GL/KubeJS 依赖组合，且工作区约定不改用户实例），
所以以下**仍属 Unknown**，需要用户实机确认：

- mod 加载与 KubeJS 插件发现（`Found plugin source nitorijs`）
- `GL.trade` 在真实 NPC 报价表上触发、动态报价进入板面
- 点击成交 / 扣款 / `GL.tradeComplete`
- `GLData` 静态条目进入 `gensokyolegacy:trade` 等 registry、data map 生效
- `SyncedOffersPacket` 双端收发（定义同步 / 价格显示）
