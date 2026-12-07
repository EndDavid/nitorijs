# NitoriJS × KubeJS 集成说明（INTEGRATION）

面向：本模组开发/测试人员、整合包作者。

运行环境：Minecraft **1.20.1** / Forge **47.4.28** / KubeJS **2001.6.5** / 本模组 `nitorijs`。
所有 KubeJS 机制的字节码依据、原始类名与坑位见 `docs/research/kubejs-api.md`；本文只描述本模组
的实际接入方式，不复述研究细节（下文用 `§x.y` 引用该文档章节）。

---

## 1. 插件发现机制（为什么只需要一个 txt）

KubeJS 2001.6.5 **没有** `@KubeJSPlugin` 注解，也**不扫描类/注解**。它在构造自身 Mod 时枚举所有
已发现的 mod（`Platform.getMods()`），对每个 mod 调 `Mod.findResource("kubejs.plugins.txt")`，
读取 **jar 根目录**（不是 `assets/`、`data/`）的这个文本文件：

- 一行一个**完整类名**，`#` 之后是注释，空行忽略；
- 行内类名之后的 token 是过滤条件：`client` = 仅客户端加载；其它 token = 必须安装的 modId；
- 逐行 `Class.forName` + **public 无参构造**实例化，且必须继承 `dev.latvian.mods.kubejs.KubeJSPlugin`。

本模组对应文件（已存在、勿改）：

```
src/main/resources/kubejs.plugins.txt
    top.fractureray.nitorijs.NitoriJSPlugin
```

要点：

- **不需要**在 `mods.toml` 里声明插件；`mods.toml` 里只有 `kubejs` 的依赖与 `ordering = "AFTER"`。
- **不需要** `client` token：本模组只有一个插件类，且它引用的类型（`GLEvents`、`GLData`、
  `ServerOfferCache`、`ClientOfferCache`）都是公共类，没有 client-only 依赖。若将来拆出只在客户端
  运行的插件类，再在该文件里加一行 `... 类名 client`（`§1.2`）。
- 加载发生在 KubeJS 的 `KubeJS` 构造期：早于 `RegisterEvent`、早于物品/方块注册、早于任何脚本。
  因此插件类的**静态初始化不要碰 Minecraft registry**（`§1`、`§1.4`）。
- 失败是"静默"的：类名写错、无无参构造、构造抛异常时 KubeJS 只打日志并跳过该插件，表现为
  `GL`/`GLData` 全局不存在。排障时在 `logs/latest.log` 搜：
  - 成功：`Found plugin source nitorijs`
  - 失败：`Failed to init KubeJS plugin ...` / `Failed to load plugin ...`（`§1.1`、`§1.6`）
- 打包后自检（jar 根，而非 `assets/`）：

  ```bash
  unzip -l build/libs/nitorijs-0.3.0.jar | grep kubejs.plugins.txt
  # 期望:   kubejs.plugins.txt                     ← 根路径
  # 错误:   assets/nitorijs/kubejs.plugins.txt     ← KubeJS 找不到
  ```

- 插件类**不是** Forge mod：不要给它加 `@Mod` / `@Mod.EventBusSubscriber`；Forge 总线监听写在
  `NitoriJS`（`@Mod` 类）里（`§1.5`、`§11`）。

---

## 2. 生命周期与时序（本模组依赖这个顺序）

| 阶段 | KubeJS 行为 | 与本模组的关系 |
|---|---|---|
| Mod 构造 | `KubeJSPlugins.load(...)` → `init()` → `registerEvents()` | 这里执行 `GLEvents.register()`，把 `GL` 事件组登记进全局表 |
| Mod 构造期 | 创建 STARTUP/CLIENT `ScriptManager`：`registerTypeWrappers` → `registerBindings` → `registerCustomJavaToJsWrappers` → **startup_scripts 执行** | `registerBindings` 只对 SERVER 类型加 `GLData`；startup 脚本看不到 `GLData`，`GL.trade` 也注册不了 |
| `FMLLoadCompleteEvent` | `afterInit()` → `ScriptsLoadedEvent` → `StartupEvents.postInit` → 配方 schema 注册 | 与本模组无关（v1 不做配方） |
| 服务器 datapack 加载 或 `/reload` | `ServerScriptManager.wrapResourceManager`：`clearCaches` → 清空 SERVER 监听 → **server_scripts 执行**（在 datapack JSON 解析之前）→ `lowPriorityData`/`highPriorityData` 事件 → **`onServerReload()`** → 标签 → 配方 → `RECIPES_AFTER_LOADED` | `onServerReload()` 清空运行时报价缓存；`GL.trade` 的监听器此时已由脚本重新注册 |
| `SERVER_STARTING` | 发 `ServerEvents.loaded` | `/reload` **不会**重发；本模组不用它做重建（`§8.3`） |

由此得到三个对本模组最重要的事实（详见 `§8.1`、`§8.2`）：

1. **server_scripts 在 datapack JSON 解析之前执行**，更远早于玩家打开交易菜单。因此脚本里定义的
   报价数据在 `GL.trade` 触发时一定已就绪；反之，脚本不能影响物品/方块等静态注册表。
2. `onServerReload()` 是"脚本刚重载完"的唯一安全重建点：它拿到的是新监听器，且 run 在 tags/recipes
   之前。本模组只在里面清缓存，真正的报价在打开菜单时由 resolver 懒重建。
3. `ServerEvents.loaded` 只在服务器启动阶段发一次，`/reload` 不触发。不要把必须随 `/reload` 重建的
   逻辑放在它里面。

> `/reload` 时 KubeJS 会先 `ScriptType.SERVER.unload()` 清掉**所有** SERVER 监听，再重跑
> server_scripts（`§8.2`、`§11`）。所以监听不会重复叠加，但任何"脚本之外的缓存"必须由我们清。

---

## 3. 脚本可见的全局

| 全局 | `startup_scripts` | `server_scripts` | `client_scripts` |
|---|---|---|---|
| `GL` 事件组 | 组对象存在；`GL.trade` / `GL.tradeComplete` **不可用**（handler 按脚本类型过滤，`§2.2`） | ✅ `GL.trade`、`GL.tradeComplete` | 组对象存在；两个 handler 不可用 |
| `GLData` | 不存在（`undefined`） | ✅ 类对象（静态方法） | 不存在（`undefined`） |

说明：

- `GL` 全局名来自 `EventGroup.of("GL")`（`api/GLEvents.java`）。组名必须能作为 JS 标识符使用；
  KubeJS 会把**所有已注册的组**按名字绑定为各脚本类型的全局（`§2.2`），但 `GL` 的 handler 全部是
  `GROUP.server(...)`，所以只有 server_scripts 能注册监听。
- `GLData` 通过 `BindingsEvent.add("GLData", GLData.class)` 暴露，且只在
  `event.getType() == ScriptType.SERVER` 时添加（`NitoriJSPlugin#registerBindings`，`§4.1`、`§4.2`）。
  它是**静态方法门面**，脚本按 `GLData.xxx(...)` 调用；不要把它当数据容器（数据在 `GL.trade` 的
  event 对象里）。
- 绑定在每个脚本管理器加载时重建（SERVER 每次 `/reload` 都会重建），所以 `GLData` 不会指向旧实例。
- 事件对象/成员/`addOffer` 的字段格式见 `docs/DESIGN.md` §3.2–§3.4；事件类的实现见 `api/` 与
  `trade/` 包，插件层不参与这些对象构造。
- v1 **不写 datapack JSON、不注册自定义 datapack registry、不用 KubeJS recipe schema**：报价是
  运行期数据（原始 registry + 脚本事件），因此不需要 `DataJsonGenerator` 或
  `RegisterRecipeSchemasEvent`；`docs/research/kubejs-api.md` §7.4 说明了把 trade 建模成 recipe 为什么
  不合适。

---

## 4. `/reload` 语义与运行时缓存

一次 `/reload`（或进入世界时的等价资源加载）对本模组相关的完整顺序：

```
/ ScriptManager.reload
  clearCaches()                              ← 插件 clearCaches()（本模组未用）
  ScriptType.SERVER.unload()                 ← 清掉所有 SERVER 监听（含 GL.trade）
  执行 kubejs/server_scripts/**              ← 脚本重新注册 GL.trade 监听
  ServerEvents.lowPriorityData/highPriorityData
  KubeJSPlugin.onServerReload()              ← 本模组清 ServerOfferCache / ClientOfferCache
  tags → recipes → ServerEvents.afterRecipes
```

（对应 `§8.2` 的步骤 3–12；`ServerEvents.loaded` 不在此列，见 `§8.3`。）

本模组的缓存契约：

| 类 | 方法 | 作用 | 何时清 |
|---|---|---|---|
| `top.fractureray.nitorijs.trade.ServerOfferCache` | `clearAll()` | 按玩家 UUID 缓存 `ManagedOfferHolder`（复用同一 `TradeOffer` 实例，避免 GensokyoLegacy 的 identity 缓存随菜单刷新增长；并给合成 id 提供查找） | 每次 `onServerReload()` |
| `top.fractureray.nitorijs.trade.ClientOfferCache` | `clearAll()` | 客户端保存服务端下发的脚本书义报价定义（整包替换） | 每次 `onServerReload()`（integrated server 清旧定义；dedicated server 上该缓存为空，调用安全） |

两者都是**公共类**（没有 client-only import），所以 `onServerReload()` 里直接清空即可；dedicated
server 不会因为类加载而崩溃。若将来给 `ClientOfferCache` 引入 `net.minecraft.client.*` 依赖，必须改成
`DistExecutor.unsafeRunWhenOn(Dist.CLIENT, ...)` 或拆 client 插件（`§11` 第 8 条）。

为什么"只清缓存"就够了：

- `GL.trade` 是**幂等**的懒触发事件：resolver 每次从原始 registry 列表重新构造报价板，脚本只是在事件
  里改/加/删（见 `docs/DESIGN.md` §3.2、§4.5）。所以 `/reload` 后不需要主动"重建注册表"，只需保证
  旧缓存不会和新对象混用。
- 旧监听器已被 KubeJS 清空，新监听器随脚本重跑重建 → 不会出现"同一脚本被执行两次"的叠加。
- 玩家断线/换维度时按 UUID 区分，缓存不跨玩家串用（`docs/DESIGN.md` §4.5）。

脚本侧建议：

```js
// kubejs/server_scripts/nitorijs/trade.js
GL.trade(event => {
  // ✅ 每次都只改当前事件；addOffer 用稳定 id，重复打开菜单不会叠货
  if (event.characterId === 'gensokyolegacy:kawashiro_nitori') {
    event.addOffer({ id: 'pack/nitori/diamond', coin: 64, output: 'minecraft:diamond', stock: 2 })
  }
})

GL.tradeComplete(event => {
  console.info(`[nitorijs] traded with ${event.characterId}`)
})
```

```js
// ❌ 不要在脚本顶层往全局表里累积；/reload 后脚本会再跑一遍
globalThis.MY_OFFERS = (globalThis.MY_OFFERS ?? []).concat([...])
```

---

## 5. 类过滤器（ClassFilter）与安全

**本模组不提供 `kubejs.classfilter.txt`**，原因：

- 脚本访问 API 只经过**绑定**（`GLData` 类对象）和**事件对象**（`GL.trade(...)` 的参数）。
  `ClassFilter` 只影响"按类名访问类"的路径（如 `Java.loadClass(...)`、直接写类名），**不拦截绑定与
  事件参数**（`§5.2`、`§5.3`）。
- `GLData` 是静态方法门面：脚本拿不到服务端内部可变对象；`GL` 组只有 server handler，client_scripts
  无法改价格/库存（`docs/DESIGN.md` §3.1）。

什么时候需要加：

- 若以后要暴露 `Java.loadClass('top.fractureray.nitorijs...')` 或让脚本按类名 new 我们的类型，在插件的
  `registerClasses(ScriptType, ClassFilter)` 里 `filter.allow(...)`（默认其实是 allow，属于 deny-list，
  `§5.2`）；要隐藏内部实现则 `filter.deny("top.fractureray.nitorijs.trade.internal")`。
- 全局级隐藏/放行可放 jar 根 `kubejs.classfilter.txt`：每行 `+包/类名` 放行、`-包/类名` 禁用
  （前缀 `startsWith` 匹配，`§5.3`）。**只有确实需要时才加**——多一个文件就多一个发布期维护点。

其它安全注意：

- 插件的 `onServerReload()` 在服务端线程/资源重载流程中执行，不要在其中阻塞或发网络包。
- 不要在 `GLData` 里暴露 `ServerLevel`/`MinecraftServer` 单例的写操作；只读查询或纯函数工具。
- 事件里拿到的是服务端权威数据；客户端永远以服务端同步为准（`docs/DESIGN.md` §4.2）。

---

## 6. 开发/测试清单（逐项打勾）

### 6.1 构建与发现

- [ ] `./gradlew build` 通过（构建由 build-engineer 维护）。
- [ ] `unzip -l build/libs/nitorijs-*.jar | grep kubejs.plugins.txt` → 文件在 **jar 根**，内容为
      `top.fractureray.nitorijs.NitoriJSPlugin`（一行一个 FQCN）。
- [ ] 启动日志有 `Found plugin source nitorijs` 与 `NitoriJS KubeJS plugin initialised`，没有
      `Failed to init KubeJS plugin` / `Failed to load plugin`（`§1.1`）。

### 6.2 单机（integrated server）

1. [ ] 安装 `kubejs` + `gensokyolegacy` + `nitorijs`（开发环境 `run/mods` 或整合包）。
2. [ ] 创建世界（创造模式即可），在 `kubejs/server_scripts/nitorijs/test.js` 写上面的示例脚本。
3. [ ] 与荷取等角色对话打开交易界面 → 脚本报价出现、价格正确。
4. [ ] 成交一次 → 日志出现 `GL.tradeComplete` 的输出。
5. [ ] **幂等性**：反复关闭/打开同一菜单 → 报价不叠加；同一 `id` 不重复出现。
6. [ ] `/reload` → 重新打开菜单：新脚本生效、旧价格消失、无重复条目；日志无
       `ClassCastException` / 未知 offer 报错。
7. [ ] 全局可见性：
       - server_scripts：`console.info(typeof GLData, typeof GL.trade)` → 两者都**非 `undefined`**
         （通常都是 `function`：`GLData` 是 NativeJavaClass，`GL.trade` 是 `BaseFunction`）；
       - startup_scripts：`console.info(typeof GLData)` → `undefined`；尝试 `GL.trade(e => {})` 应失败
         （属性不可用或抛 `UnsupportedOperationException`，`§2.2`/`§2.5`），不得成功注册；
       - client_scripts：同 startup（`GLData` 为 `undefined`，`GL.trade` 不可用）。
8. [ ] 脚本语法错误：故意写错 → `logs/kubejs/server.log` 报错、服务器不崩、`GL.trade` 不生效；
       修好后 `/reload` 恢复。
9. [ ] 关闭游戏再进世界（非 `/reload`）：`onServerReload()` 再次执行，报价正常。

### 6.3 双人

10. [ ] 两名玩家同时打开同一角色的交易界面：库存/限购**各自独立**（按 UUID 的 capability），
        A 买掉库存不影响 B 的剩余量；价格修改对两人一致（同一脚本逻辑）。
11. [ ] A 打开菜单、B 触发 `/reload` 后 A 重新打开：拿到的是新报价板，不串旧 `ManagedOfferHolder`。

### 6.4 专用服务器（dedicated server）

12. [ ] `./gradlew runServer` 启动，客户端连入，重复 6.2 的 3–9。
13. [ ] 确认服务端没有因 `ClientOfferCache.clearAll()`/client 类加载而崩溃（该类是公共类，安全；
        若未来改动引入 client 依赖，见 §4 的 DistExecutor 说明）。
14. [ ] 服务器控制台执行 `/reload`，在线玩家重开菜单生效；日志无异常。

### 6.5 依赖/负面测试

15. [ ] 只装 `kubejs`+`nitorijs` 不装 `gensokyolegacy`：Forge 依赖检查应阻止加载（`mods.toml`
        声明了 mandatory 依赖），而不是运行期崩溃。
16. [ ] 只装 `gensokyolegacy`+`nitorijs` 不装 KubeJS：同上（`kubejs` mandatory）。
17. [ ] 在 `client_scripts` 里写 `GL.trade(e => {})`：不得生效（防止客户端改价）。

---

## 7. 文件与契约（谁负责什么）

| 文件/符号 | 说明 |
|---|---|
| `src/main/resources/kubejs.plugins.txt` | 根级一行 `top.fractureray.nitorijs.NitoriJSPlugin`；**不要**加 `client` token（见 §1） |
| `NitoriJSPlugin` | 只做三件事：`GLEvents.register()`、server-only 绑定 `GLData`、`onServerReload()` 清缓存（源码注释即契约） |
| `api/GLEvents` | `GROUP = EventGroup.of("GL")`；`TRADE = GROUP.server("trade", ...)`；`TRADE_COMPLETE = GROUP.server("tradeComplete", ...)`；v1 不注册 client 事件组 |
| `api/data/GLData` | 由 rpg-analyst 按契约提供：**静态方法类**，作为 server-only 绑定 `GLData` 给脚本 |
| `trade/ServerOfferCache#clearAll()` | 服务端 holder 缓存清空（公共静态方法） |
| `trade/ClientOfferCache#clearAll()` | 客户端定义缓存清空（公共静态方法） |
| `kubejs.classfilter.txt` | **故意不存在**（见 §5；只有确实需要按类名访问时才加） |

维护约定：

- 新增任何脚本 API 一律在 `registerEvents()` / `registerBindings()` 里注册，不要放到
  `onServerReload()`（那时脚本管理器已经建好，绑定不会补发，见 `§8.2` 顺序）。
- 新增"脚本数据 → 运行时对象"的缓存，必须同时在 `onServerReload()` 里清空，并考虑 dedicated server
  的类加载安全。
- 修改 `kubejs.plugins.txt` 后必须重新打包验证根路径（§1 的自检命令）。

---

## 8. 参考

- `docs/research/kubejs-api.md`
  - §1：插件发现、文件格式、生命周期回调顺序
  - §2：`EventGroup`、全局绑定、`Extra`、server/client 可见性
  - §4：`BindingsEvent`（只有 `add`，按脚本类型 gate）
  - §5：`ClassFilter` 语义（deny-list、前缀匹配）
  - §8：服务器 datapack/`/reload` 时序、`ServerEvents.loaded` 时机、数据事件
  - §11：坑位清单（含"不要给插件加 @Mod"、client 类加载）
- `docs/DESIGN.md`
  - §3.1–§3.4：作者可见 API（`GL.trade`、`addOffer` 对象格式、`GL.tradeComplete`）
  - §4.4–§4.5：包结构、数据与生命周期
- KubeJS `kubejs-forge-2001.6.5-build.26.jar` 实际字节码（本文所有行为的最终依据，见研究文档 §13 的
  复现命令）。
