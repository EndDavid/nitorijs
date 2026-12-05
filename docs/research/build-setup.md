# Build setup — NitoriJS (Forge 1.20.1, ForgeGradle 6)

**Status: project skeleton complete; `compileJava`/`build` NOT yet green.** This is a network /
first-build-pipeline blocker, not a source error: the whole `src/main/java` tree type-checks with
manual `javac --release 17` (rc=0, verified by the Lead). Everything needed to finish is cached or
documented below; the last run reached ForgeGradle's first-build MCP pipeline and was still
downloading Minecraft libraries when the session ended.

Target: Minecraft 1.20.1, Forge 47.4.28, Java 17, ForgeGradle `[6.0,6.2)` (resolved **6.0.54**),
MixinGradle `0.7-SNAPSHOT`, mod id `nitorijs`, version `0.1.0`.

## 1. Files this setup owns

| File | Purpose |
|---|---|
| `NitoriJS/settings.gradle` | `pluginManagement` repos: `mavenLocal()`, gradlePluginPortal, `maven.minecraftforge.net`, `repo.spongepowered.org` (MixinGradle); `rootProject.name = 'nitorijs'` |
| `NitoriJS/build.gradle` | ForgeGradle + MixinGradle plugins, `minecraft { mappings channel: 'official' }`, `runClient`/`runServer` mixin-refmap props, `compileOnly files(libs/*.jar)`, `mixin { add sourceSets.main, 'nitorijs.refmap.json'; config 'nitorijs.mixins.json' }`, `jar.finalizedBy('reobfJar')`, manifest `MixinConfigs`, `processResources` expands `mods.toml` |
| `NitoriJS/gradle.properties` | proxy + retry/timeouts (currently **commented out — see §7.3**), `systemProp.fg.repo.recompile=false`, Java-17 toolchain path, mod metadata, MC/Forge/mixin versions |
| `NitoriJS/gradlew`, `gradlew.bat`, `gradle/wrapper/` | copied from `_src183`; `distributionUrl` changed 8.10 → **8.12** (8.12 is already unpacked in `~/.gradle/wrapper/dists`, 8.10 was not) |
| `NitoriJS/src/main/resources/META-INF/mods.toml` | javafml `[47,)`, mods block, `[[mixins]] config = "nitorijs.mixins.json"`, deps forge / minecraft `[1.20.1,1.21)` / gensokyolegacy `[1.0.8.3,)` / kubejs `[2001.6.5,)` |
| `NitoriJS/src/main/resources/pack.mcmeta` | `pack_format` 15 + `forge:resource_pack_format` / `forge:data_pack_format` 15 |
| `NitoriJS/src/main/resources/nitorijs.mixins.json` | package `top.fractureray.nitorijs.mixin`, `compatibilityLevel` `JAVA_17`, refmap `nitorijs.refmap.json`, 4 mixins (`DatapackRegMixin`, `ServerCharacterDialogManagerMixin`, `TradeProviderMixin`, `TradeOfferMixin`), `injectors.defaultRequire = 1`, `client: []` |
| `NitoriJS/src/main/resources/kubejs.plugins.txt` | `top.fractureray.nitorijs.NitoriJSPlugin` — KubeJS 2001.6.5 plugin discovery is a jar-root `kubejs.plugins.txt` list (verified in the KubeJS jar: `KubeJSPlugins.load(Mod, boolean)` reads it via Architectury's `Mod.findResource`; there is no `@KubeJSPlugin` annotation in this version) |
| `NitoriJS/.gitignore` | `build/`, `run/`, `.gradle/`, `localmaven/`, IDE files |
| `NitoriJS/src/main/java/dev/endavid/nitorijs/**` | mod sources (entry class + KubeJS plugin + `api/`, `trade/`, `net/`, `mixin/`, owned by the Lead) |
| `NitoriJS/docs/research/build-setup.md` | this file |

`NitoriJS/libs/*.jar` is committed as-provided and never modified.

Entry-class wiring (done): `NitoriJS()` calls `NitoriJSNetwork.init()`, registers
`ServerStoppedEvent` (clears `ServerOfferCache`/`ClientOfferCache`) and
`TradeCacheEvents::onPlayerLoggedOut` on `MinecraftForge.EVENT_BUS`. The KubeJS plugin also clears
both caches in `onServerReload()`.

## 2. Environment facts (this machine)

- Gradle wrapper **8.12**, single-use daemon (`org.gradle.daemon=false`); Gradle runs on the PATH
  JVM, Eclipse Adoptium **JRE 17.0.16**.
- Compiler toolchain **JDK 17.0.9** at `C:\Program Files\Java\jdk-17` (PATH `java` is a JRE, so
  `org.gradle.java.installations.paths=C:/Program Files/Java/jdk-17` and
  `auto-download=false` are set explicitly).
- Workspace paths contain spaces; quote them.
- Network: a local HTTP proxy at `127.0.0.1:7897` is configured in the task description, but at
  build time it **drops TLS handshakes intermittently** (`schannel: failed to receive handshake`,
  `SSL peer shut down incorrectly`, truncated bodies). **Direct connections work reliably for all
  hosts needed here** (`maven.minecraftforge.net`, `repo1.maven.org`, `repo.spongepowered.org`,
  `piston-data.mojang.com`, `piston-meta.mojang.com`) — see §7.3.

## 3. Commands

From `D:/codename_EndDavid/hello java/NitoriJS` (bash). Do **not** run two Gradle commands at
once (concurrent runs corrupt `build/` and leave stale single-use daemons).

```bash
cd "D:/codename_EndDavid/hello java/NitoriJS"
./gradlew --version          # sanity: Gradle 8.12, JRE 17 launcher
./gradlew --stop             # after any killed run

# Normal (proxy) invocation:
export https_proxy=http://127.0.0.1:7897 http_proxy=http://127.0.0.1:7897
./gradlew compileJava -Dnet.minecraftforge.gradle.check.certs=false --console=plain
./gradlew build      -Dnet.minecraftforge.gradle.check.certs=false --console=plain

# When the proxy is dropping TLS (current situation), run direct instead:
unset https_proxy http_proxy
./gradlew compileJava -Dnet.minecraftforge.gradle.check.certs=false --console=plain
```

- `-Dnet.minecraftforge.gradle.check.certs=false` **must be a Gradle CLI argument**. Putting it in
  `org.gradle.jvmargs` was not enough here: FG's `EnvironmentChecks$EnvironmentFlag` reads
  `System.getProperty`, and plugin apply failed with
  `Failed to validate certificate for host 'https://maven.minecraftforge.net/'` when only the
  jvmargs copy was present. It stays in `gradle.properties` too (harmless).
- The first successful `compileJava` runs ForgeGradle's MCP pipeline and takes **20–40 min** on
  this machine: it downloads the MC libraries and runs `decompile`/`inject`/`patch` on the joined
  1.20.1 jar. Later runs are seconds. `--offline` only works after
  `forge:1.20.1-47.4.28_mapped_official_1.20.1` has been produced.

## 4. Dependency decision: raw published jars, no `fg.deobf`

`libs/` jars (GensokyoLegacy 1.0.8.3, KubeJS 2001.6.5-build.26, rhino 2001.2.3, Architectury
9.2.14) are published, SRG-member-name Forge jars and are used raw:

```groovy
compileOnly files(
        'libs/gensokyolegacy-1.0.8.3-1.20.1.jar',
        'libs/kubejs-forge-2001.6.5-build.26.jar',
        'libs/rhino-forge-2001.2.3-build.10.jar',
        'libs/architectury-9.2.14-forge.jar'
)
testCompileOnly files(/* same four */)
```

Rationale: in 1.17+ Forge production jars, **class names are Mojang official names** (only members
are SRG), and javac compiles NitoriJS against the official-mapped Minecraft classes from the
`minecraft` configuration. `import dev.latvian.mods.kubejs.KubeJSPlugin`,
`import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer` and
`import net.minecraft.world.item.ItemStack` resolve without remapping the mod jars. No `fg.deobf`
and no local Maven repo are used. If a future source overrides an SRG member exposed by one of
those jars, switch to a local repo (`NitoriJS/localmaven/`, git-ignored) +
`compileOnly fg.deobf('local:...')`. A temporary probe (`CompileProbe.java`) importing
`TradeOffer` + `ItemStack` compiled against these raw jars and was then deleted; the real sources
now exercise the same imports.

## 5. Mixin / refmap decision

MixinGradle is used, matching `_src183`:

```groovy
buildscript { repositories { maven { url = 'https://maven.minecraftforge.net' }
                             maven { url = 'https://repo.spongepowered.org/repository/maven-public' } }
              dependencies { classpath 'org.spongepowered:mixingradle:0.7-SNAPSHOT' } }
apply plugin: 'org.spongepowered.mixin'
mixin {
    add sourceSets.main, 'nitorijs.refmap.json'
    config 'nitorijs.mixins.json'
}
```

- `annotationProcessor 'org.spongepowered:mixin:0.8.7:processor'` generates
  `nitorijs.refmap.json` (hence the `"refmap"` key in `nitorijs.mixins.json`).
- Both `mods.toml` `[[mixins]] config = "nitorijs.mixins.json"` and the jar-manifest
  `MixinConfigs` entry are set; Forge 1.20.1 loads mixin configs from them (GensokyoLegacy's
  published jar does the same).
- `runClient`/`runServer` set `mixin.env.remapRefMap=true` and
  `mixin.env.refMapRemappingFile=${projectDir}/build/createSrgToMcp/output.srg`.
- `MixinGradle did not locate the diffplug APT plugin, skipping eclipse task configuration` is
  harmless (no Eclipse APT wiring; refmap AP still runs).
- Empty-mixin builds are fine. Dropping MixinGradle would lose refmap generation in the shipped
  jar, so it is kept.

## 6. Gradle cache inventory (what a retry can rely on)

`C:/Users/Exschwasion/.gradle/caches/forge_gradle`:

| Path | Contents |
|---|---|
| `minecraft_repo/versions/1.20.1/` | `client.jar` 23,028,853 B (sha1 `0c3ec587…`, repaired §7.1), `client-extra.jar` 10,436,626 B, `server.jar` 47,791,053 B (sha1 `84194a2f…`), `client_mappings.txt` 8,001,795 B, `server_mappings.txt` 6,154,195 B, `mcp.zip` 1,740,711 B, `mcp_mappings.tsrg` 5,653,149 B, `version.json` |
| `maven_downloader/` | `de/oceanlabs/mcp/mcp_config/1.20.1/mcp_config-1.20.1.zip`; `net/minecraftforge/forge/1.20.1-47.4.28/{userdev,universal,sources}.jar`; `net/minecraftforge/installertools/1.3.2/installertools-1.3.2-fatjar.jar` **real 1.3.2** (5,716,684 B, sha1 `216361298c683887c4f0cc62988b5c3fba713fb`, MANIFEST `Implementation-Version: 1.3.2`, Main-Class `net.minecraftforge.installertools.ConsoleTool`); plus ~70 MC library jars (~53 MB) downloaded by the first build |
| `mcp_repo/` (~142 MB) | ForgeGradle's MCP runtime cache: manifest/version json, client/server jars, merged jars produced by the `downloadClient`→`merge`→`listLibraries` steps |
| `minecraft_user_repo/` | only the generated `forge:1.20.1-47.4.28_mapped_official_1.20.1` POM so far — the mapped jar itself is produced by the `rename`/`decompile`/`patch` steps and was not reached |

`~/.gradle/caches/modules-2` (~466 MB) holds the Gradle plugin and library jars (ForgeGradle
6.0.54, mixin/mixingradle deps, MC libraries).

## 7. Failures hit and what was done about them

### 7.1 Truncated `client.jar` (fixed)

The first run wrote only 4,095,428 B of the 23,028,853 B MC 1.20.1 client jar to the cache without
validating it, so `MinecraftRepo.splitJar` failed with `java.util.zip.ZipException: zip END header
not found` while creating `client-1.20.1-extra.jar`. Fix (URL/sha1 from the cached `version.json`
`downloads.client`; direct connection worked, proxy was truncating):

```bash
cd ~/.gradle/caches/forge_gradle/minecraft_repo/versions/1.20.1
mv client.jar client.jar.corrupt.bak
curl -L --retry 8 --retry-all-errors --retry-delay 3 --max-time 900 --noproxy '*' \
  -o client.jar "https://piston-data.mojang.com/v1/objects/0c3ec587af28e5a785c0b4a7b8a30f9a8f78f838/client.jar"
echo "0c3ec587af28e5a785c0b4a7b8a30f9a8f78f838" > client.jar.sha1
unzip -t client.jar                 # must be OK
```

`server.jar` was pre-seeded the same way (sha1 `84194a2f286ef7c14ed7ce0090dba59902951553`).
`extractSrg` had failed the same way on `client_mappings.txt` (ForgeGradle's
`FileUtils.copyURLToFile` has no retry and leaves a `NullPointerException` behind); both mappings
files are now cached.

### 7.2 Missing `net.minecraftforge:installertools:1.3.2:fatjar` (fixed)

ForgeGradle needs this helper to build the mapped-forge artifact; the proxy dropped it and a
temporary stub (a NeoForge 2.1.2 fatjar) was seeded, which did not work. The **real 1.3.2** was
then downloaded successfully and now sits at
`~/.gradle/caches/forge_gradle/maven_downloader/net/minecraftforge/installertools/1.3.2/installertools-1.3.2-fatjar.jar`
(see §6 for size/sha1). With it, `downloadMcpConfig`, `extractSrg` and `createMcpToSrg` pass.

### 7.3 Proxy TLS flakiness (workaround: run direct)

Every failure above after the first resolve is the same root cause: the `127.0.0.1:7897` proxy
drops TLS handshakes/truncates transfers. Direct HTTP(S) from this machine works reliably for the
hosts the build needs. Therefore the proxy lines in `gradle.properties` are currently commented
out:

```
#systemProp.http.proxyHost=... etc.
```

To go back to the proxy later, uncomment them (a backup was also written to
`/tmp/gradle.properties.proxy-backup`). Both variants keep the proxy documented for the task's
requirement; the caches mean a retry needs almost no network.

Note: direct downloads from `repo1.maven.org` were slow in the last run (~10 KB/s for
`fastutil-8.5.9.jar`, a 23 MB MC library); if that is still slow, prefetch that jar via the proxy
when it is healthy, or accept the wait — it is a one-time cost.

### 7.4 Where the last run stopped

Run started 23:08 (direct network), log:

```
> Task :downloadMcpConfig
> Task :extractSrg
> Task :createMcpToSrg
> Task :compileJava
Setting up MCP environment
 > Running 'downloadManifest' … 'downloadClient' … 'downloadServer' … 'extractServer'
 > Running 'downloadClientMappings' … 'mergeMappings' … 'stripClient' … 'stripServer'
 > Running 'merge' … 'listLibraries'        <-- still downloading MC libraries at session end
```

Remaining pipeline: `listLibraries` → `rename` → `decompile` → `inject` → `patch` → produce
`forge:1.20.1-47.4.28_mapped_official_1.20.1` → javac. This is the normal, one-time ForgeGradle 6
first-build pipeline for 1.20.1 (20–40 min on this machine); it was not reached before the session
closed.

## 8. Exact next steps for whoever retries

```bash
cd "D:/codename_EndDavid/hello java/NitoriJS"
unset https_proxy http_proxy                       # direct network, proxy TLS is unreliable
./gradlew --stop
./gradlew compileJava -Dnet.minecraftforge.gradle.check.certs=false --console=plain
# expect ~20-40 min first time (MCP decompile/rename/patch), then javac. If it succeeds:
./gradlew build -Dnet.minecraftforge.gradle.check.certs=false --console=plain

# Verification (Lead asked for these four checks):
ls build/libs/
jar tf build/libs/nitorijs-0.1.0.jar | grep -E 'kubejs.plugins.txt|nitorijs.mixins.json|nitorijs.refmap.json|META-INF/mods.toml'
jar tf build/libs/nitorijs-0.1.0.jar | grep -E 'dev/endavid/nitorijs/(NitoriJS|NitoriJSPlugin)\.class'

# After success, restore the proxy block in gradle.properties and prove offline reproducibility:
# (uncomment systemProp.http(s).proxy* lines)
./gradlew build --offline -Dnet.minecraftforge.gradle.check.certs=false
```

If `compileJava` fails with `javac` errors, they are classpath/remap-specific: paste the first ~30
lines. If it fails on a download, see §9's retry helper.

## 9. Manual download retry helper

ForgeGradle's raw `FileUtils.copyURLToFile` calls (client/server jars, mappings, MC libraries) do
not retry. Prefetch a failing URL from the cached `version.json`/`maven-metadata` with:

```bash
fetch() { # url out sha1
  local url="$1" out="$2" sha="$3" i=0
  while [ $i -lt 30 ]; do
    i=$((i+1))
    if [ $((i % 2)) -eq 1 ]; then
      curl -L --max-time 300 -s -S -x http://127.0.0.1:7897 -o "$out.tmp" "$url"
    else
      curl -L --max-time 300 -s -S --noproxy '*' -o "$out.tmp" "$url"
    fi
    [ -f "$out.tmp" ] && [ "$(sha1sum "$out.tmp" | cut -d' ' -f1)" = "$sha" ] \
      && mv -f "$out.tmp" "$out" && echo "OK $out" && return 0
    rm -f "$out.tmp"; sleep 1
  done
  echo "FAILED $out"; return 1
}
```

## 10. What is verified vs not

Verified:
- Gradle 8.12 wrapper launches; ForgeGradle 6.0.54 configures the project; MixinGradle
  `0.7-SNAPSHOT` applies.
- `settings.gradle`, `build.gradle`, `gradle.properties`, wrapper, `mods.toml`, `pack.mcmeta`,
  `nitorijs.mixins.json`, `kubejs.plugins.txt`, `.gitignore` are in place; `NitoriJS` entry wiring
  and the KubeJS plugin are written.
- MC 1.20.1 client/server jars, mappings, mcp_config, Forge 47.4.28 userdev jars and the real
  installertools 1.3.2 are cached; `extractSrg` and `createMcpToSrg` pass.
- Full `src/main/java` type-check with manual `javac --release 17` is rc=0 (Lead).

NOT verified:
- `compileJava`/`build` end-to-end; `build/libs/nitorijs-0.1.0.jar` existence and contents.
- `nitorijs.refmap.json` generation by the Mixin AP; `reobfJar`; mixin application at runtime.
- `runClient`/`runServer`/datagen; KubeJS plugin discovery at runtime (`kubejs.plugins.txt` is the
  documented 2001.6.5 mechanism but was not executed).
- `mods.toml` expansion inside a produced jar (should happen in `processResources`).

## 11. Why Gradle 8.12 instead of `_src183`'s 8.10

`_src183/gradle/wrapper.properties` points at Gradle 8.10, which is not unpacked in
`~/.gradle/wrapper/dists`; 8.12 is. ForgeGradle `[6.0,6.2)` (6.0.54) configures fine on 8.12;
only Gradle-9 deprecation warnings are printed. Stay on Gradle 8.x.

---

## 12. 2026-12-05：构建已通过（最终状态）

```text
$ ./gradlew compileJava -Dnet.minecraftforge.gradle.check.certs=false --console=plain
BUILD SUCCESSFUL

$ ./gradlew build -Dnet.minecraftforge.gradle.check.certs=false --console=plain
BUILD SUCCESSFUL (reobfJar + addMixinsToJar + processResources)

$ ls build/libs
nitorijs-0.1.0.jar        (78,940 B)

$ jar tf build/libs/nitorijs-0.1.0.jar | grep -E 'kubejs.plugins.txt|nitorijs.mixins.json|nitorijs.refmap.json|META-INF/mods.toml'
META-INF/mods.toml
kubejs.plugins.txt
nitorijs.mixins.json
nitorijs.refmap.json
```

关键修复（相对 §7 的失败状态）：

1. **`libs/` 补全为 GL 的全部传递依赖**：`danmaku_api` / `fast_projectile_api` / `l2*` /
   `Registrate` / `l2library-slim` / `l2serial` / `geckolib-1.20.1-4.8.5-named.jar` 等。
   `build.gradle` 改成 `compileOnly fileTree(dir: 'libs', include: ['*.jar'])`。
   原因：`YoukaiEntity` 的父类型引用了 `IYoukaiEntity`（danmaku_api）与 `SpellCircleHolder`
   （fast_projectile_api），javac 解析 `YoukaiEntity`/`TradeProvider` 时需要这些类。
2. **Mixin 目标架构简化**，消除 Mixin AP 无法映射的问题：
   - 删掉 `TradeMenuMixin` / `client/TradeScreenMixin`（它们要 mixin `clickMenuButton` /
     `renderLabels` / `renderTooltip` —— 这些是 **GL 类里重写的 vanilla 方法**，Mixin AP 找不到
     “mod 类 → vanilla 方法名”的映射，会报 `Unable to locate obfuscation mapping`）。
   - 新增 `DatapackRegMixin`：GL 所有“按 id 找报价”的调用都走 `DatapackReg#get(...)`，
     在这一个 GL 自己的方法上 `@Inject(HEAD, remap=false)` 即可覆盖双端点击 + 渲染。
   - 其余 3 个 mixin 目标也都是 GL 自己的方法，全部 `remap = false`；refmap 因此为空
     （`{"mappings":{},"data":{}}`），属预期。
3. **动态报价 id 加入玩家 UUID**：`nitorijs:dynamic/<uuid>/<char>/<script id>`，使全局 id→holder
   表可以在不知道“谁在查”的情况下解析；代价是动态报价库存按玩家记账（文档已说明）。

注意：`build/libs` 里是 **reobf 后的生产 jar**（已验证 `FriendlyByteBuf.m_130130_` 等 SRG 名），
可以直接丢进 Forge 1.20.1 客户端/服务端做冒烟；但**尚未做游戏内运行验证**（见 `docs/STATUS.md`）。

---

## 13. 2026-12-05：包名迁移到 `top.fractureray.*`

- Java 包根 `dev.endavid.nitorijs` → **`top.fractureray.nitorijs`**（源码目录同步移动），模组 id 仍为 `nitorijs`。
- `kubejs.plugins.txt`、`nitorijs.mixins.json#package`、`gradle.properties#mod_group_id`、
  文档/示例中的 FQCN 全部同步；`./gradlew build` 重新通过。
- 校验：jar 内 31 个类均为 `top/fractureray/nitorijs/**`，`dev/endavid/**` 为 0；reobf 仍生效。
