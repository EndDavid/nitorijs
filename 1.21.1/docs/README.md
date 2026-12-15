# NitoriJS for NeoForge 1.21.1

KubeJS addon for **Gensokyo Legacy** — the 1.21.1 port of the 1.20.1 project in the parent
directory. Same mod id (`nitorijs`), same package root (`top.fractureray.nitorijs`), same
script-facing API shape; the engine-side hooks are the NeoForge 1.21.1 equivalents.

## Status

| Item | Value |
| --- | --- |
| Target | Minecraft 1.21.1 / NeoForge `[21.1.62,)` (compiled against 21.1.154) / Java 21 |
| Build tool | ModDevGradle 2.0.90, Gradle 8.12 |
| Gensokyo Legacy | `1.0.8.2+1.21.1` (the jar in `libs/`) |
| KubeJS | `2101.7.2-build.368` (NeoForge 2101 line; runtime test used build.381) |
| Version | **0.4.0** (synced from Forge 1.20.1 0.4.0, tag `v0.4.0`) |
| License | LGPL-2.1 |

Runtime status: verified in a real NeoForge 21.1.265 instance — mod loads, all **7 mixins** apply,
`GL.trade` / dynamic offers / `DatapackReg#get` / `GL.tradeComplete` / real click settlement /
`GLData` static registry + data maps / client definition sync all pass; 0.4.0 adds multi-output
trades (`outputs`), `GL.visit` and `party_gift` loot tables (`GLData.partyGift`), all exercised
in-game. Evidence is in `VERIFY.md` §3. In-game smoke test: `/nitorijs selftest <player> [character]`
(logs `[selftest] ... PASS/FAIL` plus a `SUMMARY` line).

## Building

The build is designed to run **fully offline** against the Gradle cache of this machine: NeoForge
21.1.154, the neoform runtime artifacts for 1.21.1 and every plugin/library needed are already
cached. `maven.neoforged.net` is currently unreachable from this machine, so do not expect to
download a different NeoForge version.

```bash
./gradlew build --offline --console=plain
```

The toolchain is pinned in `gradle.properties` (`org.gradle.java.installations.paths` points at
`D:/codename_EndDavid/hello java/jdk-21.0.2`); Gradle itself runs on the PATH JRE 17, which is fine.

Output: `build/libs/nitorijs-<version>.jar`, containing `META-INF/neoforge.mods.toml` (with
`[[mixins]]`), the jar-root `kubejs.plugins.txt`, `nitorijs.mixins.json` and the mod classes.

## Why NeoForge 21.1.154 and not 21.1.238

The target runtime instance (`D:/MCHMCL/.minecraft/versions/1.21.1-NeoForge`) runs NeoForge
**21.1.265**, which satisfies KubeJS 2101's `[21.1.199,)` requirement. The compile-time version only
has to be ≤ the runtime version: NeoForge does not reobfuscate in 1.21.x (official Mojang names at
runtime), and 21.1.x is binary-compatible within the patch line. 21.1.154 is the newest version fully
present in the local Gradle cache and is exactly what the `ImmersivePaintings` NeoForge 1.21.1
project in this workspace used, so an offline build is possible without downloading anything.

`neoforge.mods.toml` therefore declares `versionRange = "[21.1.62,)"` (same as Gensokyo Legacy
itself) so the jar loads on both the dev cache and the 21.1.265 runtime.

## Layout

| Path | Purpose |
| --- | --- |
| `src/main/java/top/fractureray/nitorijs/**` | mod sources (entry, KubeJS plugin, `api/`, `trade/`, `net/`, `mixin/`, `command/`) |
| `src/main/resources/META-INF/neoforge.mods.toml` | mod metadata, dependencies, `[[mixins]]` |
| `src/main/resources/nitorijs.mixins.json` | mixin config (`JAVA_21`, no refmap — NeoForge 1.21.x has no SRG) |
| `src/main/resources/kubejs.plugins.txt` | KubeJS plugin discovery (jar-root list, KubeJS 2101 still uses it) |
| `libs/*.jar` | `compileOnly` API surface: Gensokyo Legacy 1.0.8.2, KubeJS 2101, Rhino and GL's own JarJar dependencies |
| `MIGRATION.md` | 1.20.1 → 1.21.1 migration notes (what changed and why) + 0.4.0 sync notes (§9) |
| `VERIFY.md` | build + in-game verification records |
| `examples/kubejs/**` | script examples: 01 trade basics, 02 shop (0.4.0 brass recipe), 03 party gift, 04 visit, 05 static data (1.21.1-only) |

## Differences from the 1.20.1 project

See `MIGRATION.md`. The short version: ForgeGradle/MixinGradle are replaced by ModDevGradle,
`SimpleChannel` by NeoForge payloads, l2library's own data maps by NeoForge `data_maps`,
`ServerEvents.highPriorityData` by `ServerEvents.generateData`, and Forge's `#forge:` common tags by
NeoForge's `#c:`. The 0.4.0 additions (`party_gift` loot tables, `outputs` multi-output trades,
`GL.visit`) are documented in `MIGRATION.md` §9; the canonical script API reference is the Forge
root `docs/RUNTIME-API.md` (§4, §4.5) and `docs/DATA-API.md` (§3.1, §3.8.1) with the 1.21.1
substitutions listed there.
