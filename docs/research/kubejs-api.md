# KubeJS `2001.6.5` (Forge 1.20.1) addon API — verified research

Status: authoritative for the jars this project compiles against.
Target: **NitoriJS** — KubeJS addon for MC **1.20.1 / Forge 47.4.28**, Java **17**.

Sources used, in order of authority:

1. `NitoriJS/libs/kubejs-forge-2001.6.5-build.26.jar` (extracted to `/tmp/kjs`, 830 classes).
2. `NitoriJS/libs/rhino-forge-2001.2.3-build.10.jar` (`dev.latvian.mods.rhino.*`).
3. `NitoriJS/libs/architectury-9.2.14-forge.jar` (`dev.architectury.platform.Mod#findResource`).
4. Runtime behaviour of Rhino bean/record/list wrapping was **measured** by compiling a standalone
   probe against `rhino-forge-2001.2.3-build.10.jar` (results in §9).
5. Official KubeJS docs/source only as a sanity cross-check. The `1.20.1` branch/source tree on
   GitHub could not be fetched anonymously (404/rate-limited); the decompiled bytecode in this jar
   is the ground truth and is what every statement below is based on.

Everything below is about the **2001.6.5** API. Do not copy snippets from KubeJS 1.21/2101 docs
(`@KubeJSPlugin` annotation, `EventGroup.of(...).server()` fluent variants, event phases,
`BindingsEvent#addClass`, `KubeFileSystem`, …) — none of those exist in this jar (see §11).

---

## 0. Executive summary

| Question | Short answer | §  |
|---|---|---|
| How is an addon plugin discovered? | Resource file **`kubejs.plugins.txt` at the jar root** (one FQCN per line). No annotation, no `mods.toml` entry, no ModList scanning. | 1 |
| Where do custom events become script globals? | `EventGroup#register()` in `registerEvents()`; every registered group is auto-added as a global binding by `BuiltinKubeJSPlugin#registerBindings`. | 2 |
| How do you fire a custom event? | `EventHandler#post(ScriptTypeHolder, EventJS)` / `post(ScriptTypeHolder, Object extraId, EventJS)` from `onServerReload()` or from a server-side hook. | 3 |
| How do scripts listen? | `NitoriJS.offers(event => { ... })` in `server_scripts` (group name + event name). Return value of the callback is **ignored**; use `event.exit()/cancel()/success()`. | 3 |
| How to expose helpers/classes? | `BindingsEvent#add("Name", Object)`; `ScriptType` gate via `event.getType()`. | 4 |
| ClassFilter? | `ClassFilter#allow/deny` in `registerClasses`; default is *allow*, so it is a deny-list, plus jar-root `kubejs.classfilter.txt`. | 5 |
| JS→Java coercion? | `registerTypeWrappers(ScriptType, TypeWrappers)` + `TypeWrappers#register/registerSimple`. | 6 |
| Java→JS view? | `registerCustomJavaToJsWrappers(CustomJavaToJsWrappersEvent)` + a `CustomJavaToJsWrapper` (e.g. `NativeJavaMap`). | 6 |
| Custom recipe schema? | `registerRecipeSchemas(RegisterRecipeSchemasEvent)`; **requires a registered `RecipeSerializer`** with the same id or it throws at recipe parse time. Not the right tool for trade offers. | 7 |
| When do server scripts run vs datapack load? | Server scripts load **inside the datapack reload**, *before* the wrapped pack is parsed into `ReloadableServerResources`; `onServerReload()` runs after scripts, before tags/recipes; `ServerEvents.loaded` runs later at `SERVER_STARTING`. | 8 |
| Records or POJOs in `event.xxx`? | Use **getters** (`getFoo()`) or public fields. A raw record exposes `foo.id` as a *function object*; you must call `offer.id()`. A `CustomJavaToJsWrapper` can fix that. `java.util.List` is fully mutable from JS. | 9 |
| Item/id parsing helpers? | `ItemStackJS`, `IngredientJS`, `UtilsJS`, `MapJS`, `ListJS`, `JsonIO`, `KubeJSPaths`, `ConsoleJS`. No `KubeFileSystem` in this version. | 10 |

---

## 1. Plugin discovery on Forge 1.20.1

### 1.1 The exact mechanism

KubeJS does **not** use an annotation and does **not** scan classes. It enumerates the loaded mods
(`Platform.getMods()`) and reads a simple text file from **every** mod file:

```
kubejs.plugins.txt
```

`dev.latvian.mods.kubejs.util.KubeJSPlugins#load(List<Mod>, boolean isClient)` is called from the
`dev.latvian.mods.kubejs.KubeJS` constructor (which itself is created by the `@Mod("kubejs")` class
`dev.latvian.mods.kubejs.forge.KubeJSForge`'s constructor). Per mod it does:

```java
// KubeJSPlugins.load(Mod, boolean) — decompiled behaviour
mod.findResource("kubejs.plugins.txt")            // root of the mod's jar
   .ifPresent(path -> loadFromFile(Files.lines(path), mod.getModId(), isClient));
mod.findResource("kubejs.classfilter.txt")        // root of the mod's jar (optional)
   .ifPresent(path -> GLOBAL_CLASS_FILTER.addAll(Files.readAllLines(path)));
BINDINGS.readBindings(mod);                       // optional kubejs.bindings.txt
```

`dev.architectury.platform.Mod#findResource(String...)` on Forge is
`IModFile#findResource(...)`, i.e. a path **relative to the mod file root**. A file under
`assets/...` or `data/...` will *not* be found.

Each plugin class is loaded with `Class.forName(name)` (the addon's own class loader), verified to
be assignable to `dev.latvian.mods.kubejs.KubeJSPlugin`, and instantiated through its **public
no-arg constructor**:

```java
LIST.add((KubeJSPlugin) Class.forName(line[0]).getDeclaredConstructor().newInstance());
```

Failure modes are logged and swallowed (the plugin is then silently missing at runtime):

* `"Failed to init KubeJS plugin {} from source {}: {}"` — bad class name / no no-arg ctor / ctor threw.
* `"Failed to load plugin {} from source {}: {}"` — `Class.forName` failed.
* Also check `KubeJSPlugins.load`'s wrapper `"Failed to load KubeJS plugin"` RuntimeException.

Always grep the log for `Found plugin source` (info, logged once per mod that ships the file) and the
two error strings above when a plugin does not seem to run.

### 1.2 File format

```
# comments are stripped (everything from the first '#')
top.fractureray.nitorijs.NitoriJSPlugin
dev.example.OtherPlugin client
dev.example.ThirdPlugin client optionalmodid
```

Parser rules, from `KubeJSPlugins#loadFromFile` bytecode:

* Each line is trimmed and split at `#` (limit 2); only the first part is used; blank lines skipped.
* Line is split on whitespace. **Token 0 = fully-qualified class name.**
* Remaining tokens are filters:
  * `client` → the plugin is only loaded when `isClient` is true
    (`Platform.getEnvironment() == Env.CLIENT`).
  * any other token → `Platform.isModLoaded(token)` must be true, otherwise the plugin is skipped.
* `DevProperties#logSkippedPlugins` (dev property) logs skipped plugins; not needed for us.

KubeJS' own jar shows the format (`/tmp/kjs/kubejs.plugins.txt`):

```
dev.latvian.mods.kubejs.forge.BuiltinKubeJSForgePlugin
dev.latvian.mods.kubejs.forge.BuiltinKubeJSForgeClientPlugin client
dev.latvian.mods.kubejs.integration.forge.gamestages.GameStagesIntegration gamestages
```

### 1.3 Where it goes in our project

Already correct in `NitoriJS`:

```
NitoriJS/
  src/main/resources/kubejs.plugins.txt      <-- resource root, NOT under assets/ or data/
      top.fractureray.nitorijs.NitoriJSPlugin
  src/main/java/dev/endavid/nitorijs/NitoriJSPlugin.java
```

`src/main/resources` maps to the jar root, so Gradle/`processResources` produces the required
root-level resource. No extra `mods.toml` entry is needed (but see §1.5 for the dependency).

> `@KubeJSPlugin` **does not exist** in this jar. A recursive search over all 830 classes finds no
> annotation type named `KubeJSPlugin`, and `KubeJSPlugin` is a normal `public class` in
> `dev.latvian.mods.kubejs`. Adding `@KubeJSPlugin` (1.21 docs) or `@Mod`/`@Mod.EventBusSubscriber`
> to the plugin class does nothing.

### 1.4 Lifecycle callback order (bytecode-verified)

`KubeJSPlugin` is a plain class with empty default methods; the ordering below is what KubeJS
actually calls. All of it happens **before any `server_scripts` are parsed**.

| # | Callback | When (evidence) |
|---|---|---|
| 1 | `KubeJSPlugins.load(...)` | very top of `KubeJS` ctor (after `Platform.getMods()`, with `kubejs` moved to index 0) |
| 2 | `init()` | `KubeJS` ctor `forEachPlugin(KubeJSPlugin::init)` |
| 3 | `registerEvents()` | `KubeJS` ctor `forEachPlugin(KubeJSPlugin::registerEvents)` — **once per game start, never again on `/reload`** |
| 4 | `registerClasses(ScriptType, ClassFilter)` | `ScriptManager` ctor calls `KubeJSPlugins.createClassFilter(type)`; STARTUP + CLIENT managers built in `KubeJS` ctor, SERVER manager on every reload |
| 5 | `registerTypeWrappers(ScriptType, TypeWrappers)` | first, inside `ScriptManager#load()` |
| 6 | `registerBindings(BindingsEvent)` | inside `ScriptManager#load()`, right after type wrappers |
| 7 | `registerCustomJavaToJsWrappers(CustomJavaToJsWrappersEvent)` | inside `ScriptManager#load()`, right after bindings |
| 8 | scripts execute (`startup_scripts` in ctor) | `ScriptManager#reload(...)` → `loadFromDirectory()` + `load()` |
| 9 | `initStartup()` | `KubeJS` ctor, after startup scripts were loaded |
| 10 | (`StartupEvents.INIT` posted) | end of `KubeJS.setup()`, called from `KubeJSForge` ctor |
| 11 | `afterInit()` | `KubeJS#loadComplete()` on Forge `FMLLoadCompleteEvent` |
| 12 | (`StartupEvents.POST_INIT` posted, then recipe schemas registered) | `KubeJS#loadComplete()` → `RecipeNamespace.getAll()` |
| 13 | `onServerReload()` | `ServerScriptManager#wrapResourceManager()` on **every** server datapack load/reload |
| 14 | `clearCaches()` | start of every `ScriptManager#reload(...)` |

Consequence for us: `registerEvents()`/`registerBindings()`/`registerTypeWrappers()` etc. are the
only place to declare API surface. `onServerReload()` is the only "scripts just ran again" hook.

### 1.5 `mods.toml` / Forge wiring

The plugin class is *not* a Forge mod class. The addon still ships a normal `@Mod` class; the plugin
is instantiated by KubeJS through the file above. Keep a hard dependency on KubeJS so that load order
is deterministic (project already has this):

```toml
[[dependencies.nitorijs]]
modId = "kubejs"
mandatory = true
versionRange = "[2001.6.5,)"
ordering = "AFTER"
side = "BOTH"
```

Do **not** add `@Mod.EventBusSubscriber` to `NitoriJSPlugin`; register Forge-bus listeners in the
normal `@Mod` class (`NitoriJS`) if you need them.

### 1.6 Pitfalls

* The resource must be at the **jar root**: `src/main/resources/kubejs.plugins.txt`. Inside a package
  it will never be found.
* Class name must be the binary FQCN (`top.fractureray.nitorijs.NitoriJSPlugin`), no `.class`, no `/`.
* The plugin needs a public no-arg constructor (implicit is fine). A private ctor → silent failure.
* Constructor must not touch Minecraft registries or `ItemStack`s: it runs during **mod
  construction**, before `RegisterEvent`, before items exist. Keep `init()` to plain data.
* Keep static initialisers of the plugin class minimal — the class is loaded at that same early
  phase, and a static initialiser that references an MC object can hard-crash startup.
* List the plugin only once (in our own mod jar). Two mods listing the same FQCN create two
  instances.
* A plugin listed for the wrong `MODID` token is skipped without a hard error.
* `kubejs.plugins.txt` may be regenerated/packaged by resource processors; verify in the built jar
  (`unzip -l build/libs/nitorijs-*.jar | grep kubejs.plugins.txt`) and that it is at root, not
  `assets/...`.

---

## 2. Custom `EventGroup`

### 2.1 API (exact, from `javap -p dev/latvian/mods/kubejs/event/EventGroup.class`)

```java
package dev.latvian.mods.kubejs.event;

public final class EventGroup {
    public final String name;
    public static EventGroup of(String name);
    public void register();                            // adds this group to the global static MAP

    public EventHandler add(String name, ScriptTypePredicate scriptTypePredicate,
                            Supplier<Class<? extends EventJS>> eventType);
    public EventHandler startup(String name, Supplier<Class<? extends EventJS>> eventType);
    public EventHandler server (String name, Supplier<Class<? extends EventJS>> eventType);
    public EventHandler client (String name, Supplier<Class<? extends EventJS>> eventType);
    public EventHandler common (String name, Supplier<Class<? extends EventJS>> eventType);

    public static Map<String, EventGroup> getGroups();
    public Map<String, EventHandler> getHandlers();
}
```

`startup/server/client` are just `add(name, ScriptType.STARTUP/SERVER/CLIENT, supplier)`;
`common` uses `ScriptTypePredicate.COMMON` (startup+server+client where KubeJS considers common).

`EventHandler` (same package) is the interesting object:

```java
public final class EventHandler extends dev.latvian.mods.rhino.BaseFunction {
    public final EventGroup group;
    public final String name;
    public final ScriptTypePredicate scriptTypePredicate;
    public final Supplier<Class<? extends EventJS>> eventType;
    public EventHandler extra(Extra extra);   // enable extra-id filtering, returns this
    public EventHandler hasResult();          // mark result-bearing, returns this
    public boolean getHasResult();
    public boolean hasListeners();
    public boolean hasListeners(Object extraId);
    public EventResult post(ScriptTypeHolder holder, EventJS event);
    public EventResult post(ScriptTypeHolder holder, Object extraId, EventJS event);
    public void listen(ScriptType type, Object extraId, IEventHandler handler);   // Java-side listener
    public void clear(ScriptType type);
}
```

`ScriptType` implements `ScriptTypeHolder`, so `handler.post(ScriptType.SERVER, event)` is valid.

### 2.2 How the group becomes a script global

`EventGroup#register()` only does `MAP.put(name, this)` — it does **not** touch bindings.

The global binding is added later by KubeJS' built-in plugin
(`dev.latvian.mods.kubejs.BuiltinKubeJSPlugin#registerBindings`), which iterates
`EventGroup.getGroups().values()` on **every** `ScriptManager#load()` and does:

```java
for (EventGroup group : EventGroup.getGroups().values()) {
    event.add(group.name, new EventGroupWrapper(event.getType(), group));
}
```

`EventGroupWrapper` is a `HashMap<String, BaseFunction>` filtered by script type: an event handler
is only visible if `handler.scriptTypePredicate.test(currentScriptType)`. Therefore:

* registering the group in `registerEvents()` (which runs before any script manager loads) is
  sufficient — no manual binding needed;
* a `server(...)` event is **only** visible in `server_scripts`; in `startup_scripts`/`client_scripts`
  the property is `undefined` (the wrapper's `get` returns `null` and the property is simply absent);
* `ScriptType` itself is the predicate and tests with **enum identity** (`other == this`), so
  `server(...)` handlers are visible only when the current type is exactly `SERVER`;
* `common(...)` uses `ScriptTypePredicate.COMMON` = `type != STARTUP` → visible in **server_scripts
  and client_scripts** (not startup);
* the other built-in predicates: `ALL` = always, `STARTUP_OR_CLIENT` = `type != SERVER`,
  `STARTUP_OR_SERVER` = `type != CLIENT`;
* the group name must be a valid JS identifier because it becomes a global; use `"NitoriJS"`, not
  `"nitori-js"` or `"nitori js"`.

Listener registration in JS goes through `EventHandler#call(Context, ...)`. Bytecode-verified
conventions:

```js
NitoriJS.offers(event => { ... })                       // 1 arg  -> listen(ScriptType, null, cb)
NitoriJS.tradeOpen('gensokyo:reimu', event => { ... })  // 2 args -> listen(ScriptType, 'gensokyo:reimu', cb)
NitoriJS.tradeOpen(['a:b', 'c:d'], event => { ... })    // first arg may be an array of extra ids
```

`EventHandler#listen` throws (logged into the script console) when:

* `manager.canListenEvents == false` — scripts are not in a loadable/listening state;
* the current script type is not accepted by the predicate — e.g. registering `NitoriJS.offers`
  from `startup_scripts` throws `UnsupportedOperationException`;
* an extra id is passed but `.extra(...)` was never set, or the extra is required and null.

### 2.3 Extra ids (`Extra`)

`dev.latvian.mods.kubejs.event.Extra` constants (verified):

```java
Extra.STRING / Extra.REQUIRES_STRING       // any string
Extra.ID / Extra.REQUIRES_ID               // ResourceLocation
Extra.REGISTRY / Extra.REQUIRES_REGISTRY   // ResourceKey<? extends Registry<?>>
```

`Extra.REQUIRES_*` are the same transformers with `required = true`. Both `listen` and `post`
normalise the id through `Extra#transformer` and key handlers by the normalised object, so
`NitoriJS.tradeOpen('gensokyo:reimu', cb)` from JS and
`post(ScriptType.SERVER, new ResourceLocation("gensokyo", "reimu"), event)` from Java match.

Use extras to key an event per merchant/entity without inventing one event per id
(`NitoriJS.tradeOpen('gensokyo:reimu', ...)` vs. `NitoriJS.tradeOpenReimu`).

### 2.4 Minimal plugin class

```java
package top.fractureray.nitorijs;

import top.fractureray.nitorijs.event.TradeOffersEventJS;
import top.fractureray.nitorijs.event.TradeOpenEventJS;
import dev.latvian.mods.kubejs.KubeJSPlugin;
import dev.latvian.mods.kubejs.event.EventGroup;
import dev.latvian.mods.kubejs.event.EventHandler;
import dev.latvian.mods.kubejs.event.Extra;

public final class NitoriJSPlugin extends KubeJSPlugin {

    /** Global name in scripts: NitoriJS.<event>(...) */
    public static final EventGroup GROUP = EventGroup.of("NitoriJS");

    /** server_scripts: NitoriJS.offers(event => { ... }) */
    public static final EventHandler OFFERS =
            GROUP.server("offers", () -> TradeOffersEventJS.class);

    /** server_scripts: NitoriJS.tradeOpen('<merchant id>', event => { ... }) */
    public static final EventHandler TRADE_OPEN =
            GROUP.server("tradeOpen", () -> TradeOpenEventJS.class)
                 .extra(Extra.REQUIRES_ID)
                 .hasResult();

    @Override
    public void registerEvents() {
        GROUP.register();          // exactly once; must be before any script manager loads
    }
}
```

Do **not** call `GROUP.register()` from `init()` *and* `registerEvents()`; `register()` is idempotent
(`MAP.put`) but calling it in `init()` works only by accident of ordering — keep it in
`registerEvents()` as the single canonical place.

### 2.5 Pitfalls

* Registering the group **after** a script manager has loaded scripts (e.g. in
  `onServerReload()`, or lazily on first event fire) means it is missing from the bindings of that
  load → scripts see `NitoriJS` as `undefined`.
* `registerEvents()` is called **once**, never on `/reload`; event handlers themselves are
  re-created for SERVER on every reload (`ScriptType#unload()` → `EventHandler#clear(SERVER)`), so
  never cache `IEventHandler` instances on the Java side.
* Two groups with the same name overwrite each other in `MAP` and the first group's handlers become
  unreachable. Namespace-prefix the global (`NitoriJS`, not `Trade`).
* The event class referenced by `() -> MyEvent.class` must extend `EventJS`; the class literal is not
  initialised at registration time, which is why this is safe to put in static fields.

---

## 3. Event JS base classes, firing, and receiving

### 3.1 Classes (all in `dev.latvian.mods.kubejs.event`)

```java
public class EventJS {
    protected Object defaultExitValue();       // null
    protected Object mapExitValue(Object o);   // identity
    public Object cancel()  throws EventExit;  // -> EventResult.Type.INTERRUPT_FALSE
    public Object success() throws EventExit;  // -> INTERRUPT_TRUE
    public Object exit()    throws EventExit;  // -> INTERRUPT_DEFAULT
    public Object cancel(Object value)  throws EventExit;
    public Object success(Object value) throws EventExit;
    public Object exit(Object value)    throws EventExit;
    protected void afterPosted(EventResult result);   // override to inspect result
}

public class StartupEventJS extends EventJS {}      // marker for startup-phase events

public class EventResult {
    public static final EventResult PASS;
    public EventResult.Type type();
    public Object value();
    public boolean override();          // not PASS
    public boolean pass();
    public boolean error();
    public boolean interruptDefault();
    public boolean interruptFalse();    // "cancelled"
    public boolean interruptTrue();     // "success"
    public dev.architectury.event.EventResult arch();
    public <T> dev.architectury.event.CompoundEventResult<T> archCompound();
}

public class EventExit extends Exception { public final EventResult result; }
```

**There are no event "phases" (map/exit pipeline) in 2001.6.5.** A JS callback is a single
`IEventHandler#onEvent(EventJS)` invocation; controlling the result can only be done by throwing
`EventExit` through `event.exit()/cancel()/success()` (or by returning nothing). The *return value of
the JS callback is discarded* — verified in `EventHandlerContainer#handle`:
`handler.onEvent(event);` result is popped. So `return false` in a script does **not** cancel
anything in this KubeJS version (that is a 1.21 behaviour).

`EventExceptionHandler` (functional interface, same package) can be supplied to `post(...)`:

```java
public interface EventExceptionHandler {
    Throwable handle(EventJS event, EventHandlerContainer container, Throwable throwable);
}
```

### 3.2 Firing from Java (payload = constructor args on your `EventJS`)

```java
package top.fractureray.nitorijs.event;

import top.fractureray.nitorijs.NitoriJSPlugin;
import top.fractureray.nitorijs.trade.TradeRegistry;
import dev.latvian.mods.kubejs.event.EventResult;
import dev.latvian.mods.kubejs.script.ScriptType;
import net.minecraft.resources.ResourceLocation;

public final class NitoriEvents {

    /** Called from NitoriJSPlugin#onServerReload() after the script handlers were re-registered. */
    public static void rebuild() {
        TradeRegistry.clear();
        EventResult result = NitoriJSPlugin.OFFERS.post(ScriptType.SERVER, new TradeOffersEventJS());
        if (result.error()) {
            // listener threw; the error is already in the server script console
        }
    }

    /** Called when a player opens a trade menu. Must be on the server thread. */
    public static void tradeOpened(ResourceLocation merchantId, TradeOpenEventJS event) {
        EventResult result = NitoriJSPlugin.TRADE_OPEN.post(ScriptType.SERVER, merchantId, event);
        if (result.interruptFalse()) {
            event.cancelled = true;
        }
    }
}
```

`post(ScriptTypeHolder, EventJS)` = `post(holder, null, event)`; posting a non-null extra id against
a handler that was never `.extra(...)` throws `IllegalArgumentException`.

`post` shortcut: if `hasListeners()` is false the event is not created/dispatched and `PASS` is
returned (bytecode `post` prologue). So you can always fire unguarded.

### 3.3 Receiving in JS

```js
// kubejs/server_scripts/nitorijs_trades.js
NitoriJS.offers(event => {
    // Java getters become plain JS properties (see §9)
    event.addOffer('gensokyo:reimu', 'minecraft:emerald', 64, 3)
    console.info(`offers so far: ${event.offers.length}`)
})

NitoriJS.tradeOpen('gensokyo:reimu', event => {
    console.info(`opened trade for ${event.merchantId}`)
    if (event.offers.length === 0) {
        event.cancel()          // -> EventResult.interruptFalse() on the Java side
    }
})
```

### 3.4 Pitfalls

* Firing must happen **after** the relevant script type was loaded. For server events that means
  after `ServerScriptManager#wrapResourceManager` ran (`onServerReload()` is the safe hook), or from
  a later server-thread callback such as a Forge event handler / `ServerEvents.loaded`.
* Fire on the **server thread**. `post` itself is not thread-safe and touches `ScriptType.SERVER`
  state; if you must fire from another thread, schedule onto the server via
  `server.execute(...)`/`MinecraftServer#tell`-style hops.
* `onServerReload()` is called on the reload thread inside datapack loading; it is before recipes/tags
  are applied, but that is fine for our trade data. Do not block there for long.
* If you want to inspect/modify results, mark the handler `.hasResult()`; otherwise inspect the
  returned `EventResult` anyway (it is always returned), but scripts' `event.cancel()` is only
  meaningful if you treat it as such.
* Custom event classes are plain `EventJS` subclasses. Getters and public fields are visible to JS;
  do not expect `private` fields to be reachable.
* `StartupEventJS` only marks a startup event; it has no extra API.

---

## 4. `BindingsEvent` and `ScriptType`

### 4.1 API (complete)

```java
package dev.latvian.mods.kubejs.script;

public class BindingsEvent {
    public final ScriptManager manager;
    public final dev.latvian.mods.rhino.Scriptable scope;

    public ScriptType getType();
    public void add(String name, Object value);   // NO addClass(), NO register()
}
```

`add` is a no-op for `null` values. It forwards to `Context#addToScope(scope, name, value)` on the
manager's Rhino context, so both **instances** and **raw `Class` objects** work:

```java
event.add("TradeOffers", TradeOffers.class);      // static Java "class" binding -> TradeOffers.offer(...)
event.add("TradeOffers", new TradeOffers());      // instance (methods callable as obj.method(...))
```

### 4.2 Per-script-type gating

`registerBindings` is called once per loaded script type (`STARTUP`, `CLIENT` at game start,
`SERVER` on every reload), so:

```java
@Override
public void registerBindings(BindingsEvent event) {
    if (event.getType() == ScriptType.SERVER) {
        event.add("TradeOffers", TradeOffers.class);
    }
    // available everywhere:
    event.add("NitoriJSConfig", NitoriJSConfig.INSTANCE);
}
```

If you only want a server-side helper, gate with `getType() == ScriptType.SERVER` (or `.isServer()`).
Because bindings are rebuilt per reload, re-register in `registerBindings` — do not try to mutate the
scope elsewhere.

### 4.3 Static class with builder methods (the `GLTrade` pattern)

```java
package top.fractureray.nitorijs.trade;

import dev.latvian.mods.kubejs.core.ItemStackKJS;
import dev.latvian.mods.kubejs.item.ItemStackJS;
import net.minecraft.world.item.ItemStack;

public final class TradeOffers {

    private TradeOffers() {}

    /** JS: TradeOffers.offer('minecraft:diamond', 2, 8) */
    public static TradeOffer offer(Object item, int count, int cost) {
        return new TradeOffer(itemId(item), count, cost);
    }

    // The `of(Object)` parser used by registerTypeWrappers is shown in full in §12.4.

    /** Resolve any KubeJS item expression ("minecraft:diamond", "#c:gems", ItemStack, {item:...}) to an id. */
    public static String itemId(Object item) {
        ItemStack stack = ItemStackJS.of(item);
        return ((ItemStackKJS) (Object) stack).kjs$getId();   // "minecraft:diamond"
    }
}
```

```js
// kubejs/server_scripts/helpers.js
NitoriJS.offers(event => {
    event.addOffer(TradeOffers.offer('minecraft:diamond', 2, 8))
    console.info(TradeOffers.itemId('#minecraft:coals'))     // -> a concrete item id
})
```

### 4.4 Pitfalls

* No `addClass`/`register` methods exist; only `add(String, Object)`.
* Scripts can shadow bindings with `let/const` of the same name in their own file; nothing you can
  do about that — use a distinctive name (`TradeOffers`, not `Utils`).
* Do not hold onto the `BindingsEvent`, `scope`, or `manager` after `registerBindings` returns; the
  manager is replaced on every reload (`ServerScriptManager.instance` is a new instance each time).
* A binding value that holds reload-dependent data will go stale. Bind **stateless helper classes**
  and put reload-dependent data behind a static registry you rebuild in `onServerReload()`.
* A `Class` binding still respects the script class filter for *member access* in some paths; see §5.

---

## 5. `ClassFilter` — whitelisting / hiding Java classes

### 5.1 API

```java
package dev.latvian.mods.kubejs.util;

public class ClassFilter {
    public void allow(String name);
    public void allow(Class<?> type);
    public void deny(String name);
    public void deny(Class<?> type);
    public boolean isAllowed(String className);
}
```

`registerClasses(ScriptType type, ClassFilter filter)` is called for each `ScriptManager`
construction (`KubeJSPlugins.createClassFilter(type)`), i.e. STARTUP + CLIENT once, SERVER on every
reload.

### 5.2 Semantics (bytecode `ClassFilter#isAllowed0`, exact order)

1. exact-name `denyStrong.contains(name)` → **deny**
2. exact-name `allowStrong.contains(name)` → **allow**
3. `denyWeak` package prefixes: `name.startsWith(prefix)` → **deny**
4. otherwise → **allow** (default is open!)

So `ClassFilter` is effectively a **deny-list**, with exact `allow` overriding a broader deny (that is
how KubeJS denies `java.lang` then re-allows `java.lang.String`/`Number`/…). Package rules are plain
`String#startsWith` prefixes, so use trailing-dot-free prefixes deliberately:
`deny("top.fractureray.nitorijs.internal")` also denies `...internalX`.

### 5.3 When we need it

* `Java.loadClass('...')` / direct class references from Rhino go through
  `ScriptManager#isClassAllowed` (→ `ClassFilter`). Our own classes are **allowed by default**;
  nothing to do to make `TradeOffer` referenceable from scripts.
* Do add a `deny` for implementation packages we do not want scripts to touch, if any.
* To whitelist a *global* class in every script type (also affects classes from other mods), ship
  an optional **`kubejs.classfilter.txt` at the jar root**; `KubeJSPlugins#load` appends its lines to
  the global list, and each line starting with `+` is `allow(line.substring(1))`, with `-` is
  `deny(line.substring(1))`; lines shorter than 2 chars are ignored.

```java
@Override
public void registerClasses(ScriptType type, ClassFilter filter) {
    filter.allow(TradeOffer.class);
    filter.deny("top.fractureray.nitorijs.internal");
}
```

### 5.4 Pitfalls

* The class filter does **not** gate objects passed as bindings/arguments; it gates class-by-name
  access. Scripts can still call public methods on an object you hand them.
* Exact strings are binary class names (`top.fractureray.nitorijs.trade.TradeOffer`), not file paths.
* The filter is per `ScriptManager`; SERVER filter is recreated on each reload.
* KubeJS caches `isAllowed` results; a `deny` added after the first script load may not take effect
  for already-cached names — decide in `registerClasses`.

---

## 6. `registerTypeWrappers` and `CustomJavaToJsWrappersEvent`

Two opposite directions:

* **JS → Java** (coercing script values to Java parameter types): `TypeWrappers` via
  `KubeJSPlugin#registerTypeWrappers`.
* **Java → JS** (custom view of a Java object inside scripts): `CustomJavaToJsWrappersEvent` via
  `KubeJSPlugin#registerCustomJavaToJsWrappers`.

### 6.1 `registerTypeWrappers` (JS → Java)

Rhino API (`rhino-forge-2001.2.3`):

```java
package dev.latvian.mods.rhino.util.wrap;

public interface TypeWrapperFactory<T> { T wrap(dev.latvian.mods.rhino.Context cx, Object value); }

public interface TypeWrapperFactory.Simple<T> extends TypeWrapperFactory<T> {
    T wrapSimple(Object value);
    default T wrap(Context cx, Object value) { return wrapSimple(value); }
}

public class TypeWrappers {
    public <T> void register(Class<T> target, Predicate<Object> validator, TypeWrapperFactory<T> factory);
    public <T> void register(Class<T> target, TypeWrapperFactory<T> factory);
    public <T> void registerSimple(Class<T> target, Predicate<Object> validator, TypeWrapperFactory.Simple<T> factory);
    public <T> void registerSimple(Class<T> target, TypeWrapperFactory.Simple<T> factory);
    public TypeWrapperFactory<?> getWrapperFactory(Class<?> target, Object value);
}
```

Usage:

```java
@Override
public void registerTypeWrappers(ScriptType type, TypeWrappers wrappers) {
    // Any JS value -> TradeOffer (string, JS object, existing instance)
    wrappers.registerSimple(TradeOffer.class, TradeOffers::of);

    // Fine-grained control with a validator:
    wrappers.register(TradeOffer.class,
            obj -> obj instanceof CharSequence,
            (cx, obj) -> TradeOffer.parse(obj.toString()));
}
```

This is what makes `event.addOffer(TradeOffers.offer(...))` (already a Java object) and
`NitoriJS.someEvent(MyJavaMethodExpectingTradeOffer)`/`new TradeOffer(...)` style calls work when
Rhino coerces a JS value into a Java method parameter of type `TradeOffer`.

How KubeJS itself uses it (from `BuiltinKubeJSPlugin#registerTypeWrappers`, verified):
`registerSimple(ItemStack.class, ItemStackJS::of)`, `registerSimple(Ingredient.class, IngredientJS::of)`,
`registerSimple(InputItem.class, …)`, `registerSimple(OutputItem.class, …)`,
`registerSimple(java.util.List.class, …)`, `registerSimple(java.util.Map.class, …)`,
`registerSimple(JsonObject.class, …)`, `register(ResourceLocation.class, …)`, etc.

**Because KubeJS already registers `ItemStack`, `Ingredient`, `List`, `Map`, `JsonObject`,
`ResourceLocation`, NBT types, `Path`, `File`, `Duration`…** you do not need to wrap those yourself;
KubeJS already coerces them in method parameters.

### 6.2 `CustomJavaToJsWrappersEvent` (Java → JS)

```java
package dev.latvian.mods.kubejs.script;

public class CustomJavaToJsWrappersEvent {
    public final ScriptManager manager;
    public ScriptType getScriptType();
    public <T> void add(Class<T> type, dev.latvian.mods.rhino.util.CustomJavaToJsWrapperProvider<T> provider);
    public <T> void add(Predicate<T> predicate, CustomJavaToJsWrapperProvider<T> provider);
}

// dev.latvian.mods.rhino.util:
public interface CustomJavaToJsWrapperProvider<T> { CustomJavaToJsWrapper create(T value); }
public interface CustomJavaToJsWrapper {
    dev.latvian.mods.rhino.Scriptable convertJavaToJs(Context cx, Scriptable scope, Class<?> staticType);
}
```

Minimal working pattern for 1.20.1, mirroring how the jar wraps `CompoundTag`
(`dev.latvian.mods.rhino.mod.util.CompoundTagWrapper` returns a `NativeJavaMap` over a `Map` view):

```java
import dev.latvian.mods.rhino.NativeJavaMap;
import dev.latvian.mods.kubejs.script.CustomJavaToJsWrappersEvent;

@Override
public void registerCustomJavaToJsWrappers(CustomJavaToJsWrappersEvent event) {
    event.add(TradeOffer.class, offer -> (cx, scope, staticType) ->
            new NativeJavaMap(cx, scope, offer, offer.asMap()));
}
```

with

```java
/** Property view used by scripts: event.offers[0].item -> "minecraft:diamond" */
public Map<String, Object> asMap() {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("id", id);
    map.put("item", item);
    map.put("count", count);
    map.put("cost", cost);
    return map;
}
```

After that, in JS:

```js
event.offers.forEach(o => console.info(`${o.item} x${o.count} for ${o.cost} emeralds`))
```

Without the custom wrapper a Java object is still usable (Rhino `NativeJavaObject`): getters/fields/
methods are visible (§9). The wrapper is only needed when you want map-like/duck-typed access,
serialization, or a stable property set.

### 6.3 Pitfalls

* Wrappers are registered per script type and per reload; keep them in
  `registerTypeWrappers`/`registerCustomJavaToJsWrappers` only.
* The type wrapper `validator` is matched against the **runtime** JS value (`NativeObject`,
  `NativeArray`, `String`, …); do not assume Java types.
* `CustomJavaToJsWrapper` must return a `Scriptable`; returning `null` or a raw Java object breaks the
  wrapper contract. `NativeJavaMap`/`NativeObject`/`NativeJavaObject` are the practical choices.
* Custom Java→JS wrappers run on every conversion; keep them allocation-cheap and side-effect free.
* Do not wrap `ItemStack`/`Ingredient`/`List`/`Map` again — KubeJS already does; a second registration
  for the same class replaces or conflicts with KubeJS' wrapper.

---

## 7. Custom recipe schemas (`RegisterRecipeSchemasEvent`, `RecipeSchema`, …)

### 7.1 API (verified)

```java
// dev.latvian.mods.kubejs.recipe.schema.RegisterRecipeSchemasEvent  (a record)
public final class RegisterRecipeSchemasEvent {
    public RecipeNamespace namespace(String name);
    public void register(ResourceLocation id, RecipeSchema schema);
    public void mapRecipe(String name, ResourceLocation recipeType);
    public void mapRecipe(String name, String recipeType);
    public Map<String, RecipeNamespace> namespaces();
    public Map<String, ResourceLocation> mappedRecipes();
}

// dev.latvian.mods.kubejs.recipe.schema.RecipeNamespace extends LinkedHashMap<String, RecipeSchemaType>
public RecipeNamespace register(String name, RecipeSchema schema);
public RecipeNamespace registerBasic(String name, RecipeKey<?>... keys);
public RecipeNamespace shaped(String name);      // reuse kubejs:shaped schema
public RecipeNamespace shapeless(String name);
public RecipeNamespace special(String name);

// dev.latvian.mods.kubejs.recipe.schema.RecipeSchema
public RecipeSchema(RecipeKey<?>... keys);
public RecipeSchema(Class<? extends RecipeJS> recipeType, Supplier<? extends RecipeJS> factory, RecipeKey<?>... keys);
public RecipeSchema constructor(RecipeKey<?>... keys);
public RecipeSchema uniqueOutputId(RecipeKey<OutputItem> key);

// dev.latvian.mods.kubejs.recipe.RecipeKey<T>
public RecipeKey(RecipeComponent<T> component, String name);
public RecipeKey<T> optional(T defaultValue);
public RecipeKey<T> alt(String... alternateNames);

// components: dev.latvian.mods.kubejs.recipe.component.ItemComponents.INPUT / OUTPUT /
//             INPUT_ARRAY / OUTPUT_ARRAY / UNWRAPPED_INPUT_ARRAY / OUTPUT_ID_WITH_COUNT
//             NumberComponent.INT / LONG / FLOAT / DOUBLE
//             StringComponent.ANY / NON_EMPTY / NON_BLANK / ID
// recipes: dev.latvian.mods.kubejs.recipe.schema.minecraft.ShapedRecipeSchema.SCHEMA etc.
```

### 7.1.1 Custom recipe components (`registerRecipeComponents`)

```java
// dev.latvian.mods.kubejs.recipe.schema.RecipeComponentFactoryRegistryEvent
public void register(String name, RecipeComponent<?> component);
public void registerDynamic(String name, DynamicRecipeComponent component);
public Map<String, RecipeComponentFactory> getComponents();     // on the JS event
```

```java
@Override
public void registerRecipeComponents(RecipeComponentFactoryRegistryEvent event) {
    event.register("tradeOffer", TRADE_OFFER_COMPONENT);        // your RecipeComponent<TradeOffer>
}
```

This hook is **lazy**: it is invoked by `RecipeSchemaRegistryEventJS#getComponents()` (the JS object
passed to `StartupEvents.recipeSchemaRegistry`), i.e. only when a startup script actually asks for the
component map (`event.getComponents()`). By then all plugin `registerRecipeSchemas` calls have run,
because that same JS event is posted at the end of `RecipeNamespace.getAll()` (§7.2). A component
factory must implement `RecipeComponentFactory#create(Context, Scriptable, Map<String,Object>)`
(usually extend one of the existing component classes instead of writing a factory from scratch).

### 7.2 Where and when it is registered

`registerRecipeSchemas` is invoked lazily, exactly once, via `RecipeNamespace#getAll()`:

```java
// RecipeNamespace.<clinit> / getAll()
KubeJSPlugins.forEachPlugin(event, KubeJSPlugin::registerRecipeSchemas);
StartupEvents.RECIPE_SCHEMA_REGISTRY.post(ScriptType.STARTUP, new RecipeSchemaRegistryEventJS(...));
```

`KubeJS#loadComplete()` (Forge `FMLLoadCompleteEvent`) triggers `RecipeNamespace.getAll()` as its last
step, so plugin schemas are registered **after startup scripts loaded but before any world/recipes
load**, and immediately before the JS `StartupEvents.recipeSchemaRegistry` event fires. The JS event
exposes the same surface: `event.namespace('x').register('id', schema)` /
`event.mapRecipe('name', 'id')` / `event.getComponents()`.

### 7.3 A custom recipe type needs a real `RecipeSerializer`

`RecipeSchemaType#getSerializer()` resolves the serializer from
`RegistryInfo.RECIPE_SERIALIZER.getValue(id)` and **throws `RecipeExceptionJS`** if there is none:

```java
if (serializer == null) {
    throw new RecipeExceptionJS("Unknown recipe serializer/type " + id);
}
```

So a KubeJS recipe schema is only a *scripting schema* on top of an already-registered Forge
`RecipeSerializer`. To define `nitorijs:trade` as a "recipe" you would have to:

1. register a `RecipeType` + `RecipeSerializer` in the addon (Forge/DeferredRegister), and
2. register a matching KubeJS `RecipeSchema` in `registerRecipeSchemas`,

and the JSON would be read by vanilla's recipe manager as a craftable recipe — semantically wrong for
trade offers, adds recipe-book pollution, and cannot be edited through `ServerEvents.recipes`
without extra work.

### 7.4 Verdict: do **not** model trade offers as recipes

Trade offers are not crafting: they have merchant → (offer list) structure, no crafting grid, no
recipe book, no serializer semantics. The clean approach:

* a custom `EventGroup` (`NitoriJS.offers`) + a Java-side `TradeRegistry` rebuilt on
  `onServerReload()` (see §8),
* optionally persisted as NBT/JSON via your own `SavedData` or KubeJS' `server.kjs$getData()`.

Recipes remain useful only if you genuinely want a *crafting/processing* recipe. If you need a
datapack JSON type of your own (e.g. `data/nitorijs/trades/*.json`), register your **own** reload
listener in the addon or a Forge **dynamic registry** and let scripts populate it via
`ServerEvents.lowPriorityData`/`highPriorityData` (§8.5) — that is less coupling than faking recipes.

### 7.5 Example (only if you actually need a schema)

```java
import dev.latvian.mods.kubejs.recipe.RecipeKey;
import dev.latvian.mods.kubejs.recipe.component.ItemComponents;
import dev.latvian.mods.kubejs.recipe.component.NumberComponent;
import dev.latvian.mods.kubejs.recipe.schema.RecipeSchema;
import dev.latvian.mods.kubejs.recipe.schema.RegisterRecipeSchemasEvent;

@Override
public void registerRecipeSchemas(RegisterRecipeSchemasEvent event) {
    event.namespace("nitorijs").register("grind", new RecipeSchema(
            new RecipeKey<Integer>(NumberComponent.INT, "count"),
            new RecipeKey<>(ItemComponents.INPUT, "input"),
            new RecipeKey<>(ItemComponents.OUTPUT, "output")
    ));
}
```

Remember: the `nitorijs:grind` `RecipeSerializer` must exist, otherwise this throws as soon as a
recipe using it is parsed.

### 7.6 Pitfalls

* Registering a schema for an id without a serializer is not an early error; it fails at recipe
  load/`ServerEvents.recipes` time with `RecipeExceptionJS`.
* Recipe schemas are global and one-shot; they are not reloaded with `/reload` (schemas are needed to
  parse the recipes again, but plugin registration happens once).
* `mapRecipe` is for vanilla type names whose id differs from the JSON name (e.g.
  `minecraft:crafting_shaped` → `minecraft:shaped`); keep the two namespaces consistent.
* The JS-side event (`StartupEvents.recipeSchemaRegistry`) runs **after** plugin schemas; a JS schema
  can override/add to the same namespace but plugin registration wins for duplicates unless JS runs
  later (it does).

---

## 8. Server data lifecycle: scripts vs datapack load and `/reload`

### 8.1 Startup (once)

1. `KubeJSForge` ctor (mod construction): mod-bus listeners registered → `new KubeJS()`.
2. `KubeJS` ctor: plugin load → `init()` → `registerEvents()` → STARTUP/CLIENT `ScriptManager`s →
   `startupScriptManager.reload(null)` (**startup_scripts execute here**) → `initStartup()` →
   internal event handlers → `KubeJSCommon#init()`.
3. `KubeJS#setup()`: posts `StartupEvents.INIT` (startup listeners registered in step 2).
4. Forge `RegisterEvent`s / `FMLCommonSetupEvent` / … happen after mod construction.
5. `FMLLoadCompleteEvent` → `KubeJS#loadComplete()`: `afterInit()` → `ScriptsLoadedEvent.EVENT` →
   `StartupEvents.POST_INIT` → `UtilsJS.postModificationEvents()` → `RecipeNamespace.getAll()`
   (recipe schema registration + `StartupEvents.recipeSchemaRegistry`).

So: **no server_scripts exist during mod construction or registry events.** Script data can never
influence Forge's static registries (items/blocks/…) — those are frozen earlier.

### 8.2 Server datapack load and `/reload` — exact sequence

Entry points on Forge 1.20.1 (`KubeJS` mixins, verified):

* world load: `dev.latvian.mods.kubejs.core.mixin.common.inject_resources.WorldLoaderPackConfigMixin`
  (`injectKubeJSPacks`) → `new ServerScriptManager(null)` then `wrapResourceManager(...)`;
* `/reload` and server start resource load:
  `dev.latvian.mods.kubejs.core.mixin.common.inject_resources.MinecraftServerMixin`
  (`wrapResourceManager`) → `new ServerScriptManager(server)` stored in
  `ServerScriptManager.instance` → `wrapResourceManager(...)`.

`ServerScriptManager#wrapResourceManager(CloseableResourceManager)` does, in order:

1. builds `VirtualKubeJSDataPack(false)` ("low priority data", added **first** to the pack list),
   `GeneratedServerResourcePack`, `data/*.zip`, then `VirtualKubeJSDataPack(true)` ("high priority
   data", added **last**; last wins in `MultiPackResourceManager`);
2. `new MultiPackResourceManager(PackType.SERVER_DATA, packs)`;
3. `this.reload(wrappedManager)`:
   * `KubeJSPlugins.forEachPlugin(KubeJSPlugin::clearCaches)` (start of `ScriptManager#reload`);
   * `unload()` → `ScriptType.SERVER.unload()` → `EventHandler#clear(SERVER)` for **all** groups →
     previous server listeners are gone;
   * `loadFromDirectory()` + `loadFromResources(wrappedManager)` (server_scripts collected from both
     `kubejs/server_scripts/` and datapack resource locations) + `load()`:
     * new Rhino `Context`, `registerTypeWrappers`, `BindingsEvent` → `registerBindings`,
       `CustomJavaToJsWrappersEvent` → `registerCustomJavaToJsWrappers`, sided bindings,
       `ScriptFile#load()` per file (**server_scripts execute here**);
4. posts `ServerEvents.LOW_PRIORITY_DATA` with `DataPackEventJS(lowPack, wrappedManager)`;
5. posts `ServerEvents.HIGH_PRIORITY_DATA` with `DataPackEventJS(highPack, wrappedManager)`;
   — `DataPackEventJS#add(id, String)` / `addJson(id, JsonElement)` write into the virtual packs that
   are part of the *same* resource manager;
6. resets recipe caches, posts `ServerEvents.SPECIAL_RECIPE_SERIALIZERS`;
7. `KubeJSPlugins.forEachPlugin(KubeJSPlugin::onServerReload)` ← **our rebuild hook**;
8. `PreTagEventJS.handle(preTagEvents)`;
9. if any `ServerEvents.recipes` listeners exist, instantiates `RecipesEventJS.instance`;
10. returns the wrapped manager, which Minecraft then uses to build `ReloadableServerResources`
    (tags + recipes parsed/loaded), then `ReloadableServerResources` ctor mixin calls
    `ServerScriptManager#updateResources(resources, registryAccess)`
    (`KubeJSReloadListener.resources`, `recipeContext`, `UtilsJS.staticRegistryAccess`),
    then `updateRegistryTags` sets `TagContext` and `ServerEvents.tags` are fired by
    `TagLoaderKJS#kjs$customTags`;
11. `ServerEvents.recipes` fires during `RecipeManager` reload (mixin `RecipeManagerMixin`);
12. `MinecraftServer#kjs$afterResourcesLoaded(true)` (Runnable on the server executor, injected at the
    end of resource reload) → `KubeJSReloadListener#postAfterRecipes()` →
    `ServerEvents.RECIPES_AFTER_LOADED`;
13. `LifecycleEvent.SERVER_STARTING` → `KubeJSServerEventHandler#serverStarting` posts
    `ServerEvents.LOADED` (on world load; before players join);
    `SERVER_STOPPING` posts `ServerEvents.UNLOADED`.

Summary for our feature:

* **server_scripts are parsed before datapack JSON is parsed** and before `RecipeManager`/tags exist.
* Script-generated data written through the data events is visible to that same reload.
* `onServerReload()` runs after scripts (and data events), before recipe/tag parsing — a safe place
  to rebuild in-memory trade offers from listener callbacks that scripts registered.
* `ServerEvents.loaded` is later (server starting, after recipes/tags), useful to refresh
  player/menu-dependent state, but it does **not** fire on `/reload` of datapacks (it fires on server
  start/stop only).

### 8.3 `ServerEvents.loaded` timing

Posted in `KubeJSServerEventHandler#serverStarting` (`LifecycleEvent.SERVER_STARTING`, i.e. Forge
`ServerStartingEvent`/`ServerAboutToStartEvent` era): server exists, datapack registries and recipes
loaded, world loaded, **before any player joins**. So:

* Good for: validating trade data, registering commands/network hooks, pushing initial data.
* Not re-fired on `/reload`; use `onServerReload()` for anything that must be rebuilt on reload.
* `ServerEvents.unloaded` fires on `SERVER_STOPPING`; clear global caches there if needed.

### 8.4 Persisting script-defined data across `/reload`

Handler registrations are wiped on each reload (`ScriptType.SERVER.unload()`), but Java static state
and the server object persist. The working pattern is **clear-and-rebuild**:

```java
package top.fractureray.nitorijs;

import dev.latvian.mods.kubejs.KubeJSPlugin;
import top.fractureray.nitorijs.trade.TradeRegistry;

public final class NitoriJSPlugin extends KubeJSPlugin {

    @Override
    public void onServerReload() {
        // 1. throw away everything derived from the previous scripts
        TradeRegistry.clear();
        // (and any other script-derived cache)

        // 2. let the freshly-loaded server scripts refill it
        NitoriEvents.rebuild();   // -> NitoriJSPlugin.OFFERS.post(ScriptType.SERVER, new TradeOffersEventJS())
    }
}
```

Server scripts must therefore *register* a listener (not push data at top level):

```js
// kubejs/server_scripts/nitorijs_trades.js
NitoriJS.offers(event => {
    event.addOffer('gensokyo:reimu', 'minecraft:emerald', 64, 3)
})
```

Top-level pushes would also work during script load, but they run *before* `onServerReload`, and you
would have to clear right after loading — the listener pattern is deterministic and survives both
first load and `/reload`.

If data must survive a full game restart (not just `/reload`), persist it explicitly: KubeJS'
`AttachedData` (`server.kjs$getData()`; plugin hook `attachServerData(AttachedData<MinecraftServer>)`)
is in-memory per `MinecraftServer` — use it for reload-safe caches, but write to disk
(`KubeJSPaths.DATA`, `JsonIO.write`, NBT, or your own `SavedData`) if you need real persistence.
Never rely on static Java collections surviving a world change.

### 8.5 Injecting datapack JSON at reload time

Two supported options:

1. **KubeJS virtual data packs** (recommended, no custom reload listener): server scripts write JSON
   in `ServerEvents.lowPriorityData` / `highPriorityData`:

   ```js
   ServerEvents.highPriorityData(event => {
       event.addJson('nitorijs:trades/reimu', {
           offers: [{ item: 'minecraft:emerald', count: 64, cost: 3 }]
       })
   })
   ```

   `DataPackEventJS#addJson(ResourceLocation, JsonElement)` (and `add(id, String)` for raw text)
   writes into `data/<namespace>/...`-addressable JSON that the *same* datapack load reads. High
   priority overrides other packs, low priority is overridden by them.
2. **Own reload listener / dynamic registry** in the addon (Forge `SimpleJsonResourceReloadListener`,
   or a dynamic registry registered via `DataPackRegistryEvent.NewRegistry`). Scripts still can
   populate it via option 1, so a KubeJS addon rarely needs its own listener.

We do **not** need either for trade offers: the in-memory clear-and-rebuild pattern (§8.4) is simpler
and keeps the Java model authoritative. Use option 1 only if offers should be editable as datapack
JSON.

### 8.6 Pitfalls

* `ServerScriptManager.instance` is replaced on every reload; a cached reference can outlive its
  scripts. Call `ServerScriptManager.getScriptManager()` when you need it.
* Data events (`lowPriorityData`/`highPriorityData`) fire *before* `onServerReload` — if a plugin hook
  reads those generated files, it must do so after the manager is returned, not inside the data event.
* `server_scripts` cannot create items/blocks/registries; those are startup-only (`StartupEvents.registry`)
  and registration happens at mod construction, far earlier.
* Do not fire custom server events from `init()`/`registerEvents()`/startup scripts — no server
  listeners exist yet.
* `/reload` re-runs the whole flow above, including `clearCaches()` and `onServerReload()`; any code
  that assumes “only once” must be guarded idempotent (e.g. don't append to a static list without
  clearing).
* `onServerReload()` is also called on **initial** world load, so it is a valid single place to build
  the registry (no need to special-case first load).
* If a script listener throws during `OFFERS.post`, the error is logged into the server script console
  and the event result is `error()`; it does not abort the reload — but the registry will be partial.
  Validate in `ServerEvents.loaded` or at menu-open time.

---

## 9. JS-visible data classes (records / POJOs / Maps) and list mutation

Measured with a standalone Rhino probe (`rhino-forge-2001.2.3-build.10`, same `Context` machinery
KubeJS uses; `Context.enter()`, `initStandardObjects()`, `Context.javaToJS(...)`):

| JS expression | Java type | Result |
|---|---|---|
| `pojo.id` | class with `getId()` | **value** (`"emerald"`) — bean getters work |
| `pojo.price` | class with `getPrice()` | value (`7`) |
| `pojo.publicField` | `public String` field | value (`"pfval"`, `pojo.publicField === 'pfval'` → `true`) |
| `record.id` | `record Offer(String id, int price)` | **function object**, `JSON.stringify`/`Object.keys` are useless |
| `record.id()` | record accessor | value (`"diamond"`) |
| `record.id` after `CustomJavaToJsWrapper` | wrapper returning `NativeJavaMap` | value (property access works) |
| `list.add(x); list.size()` | `java.util.List` | works (`1`); wrapped as `NativeJavaList` |
| `for (const v of list)` | `java.util.List` | works |
| `Array.isArray(list)` | `java.util.List` | **true** in this Rhino fork |
| JS array → Java `List<String>` parameter | `sink.count(['a','b'])` | works (`2`) |
| JS array → Java `TradeOffer` parameter | `sink.offer([...])` | needs a `TypeWrappers` registration (§6) |

### 9.1 Recommendations

1. **Event payloads / POJOs**: use plain classes with `getX()` getters (or `public final` fields).
   That gives the natural `event.player`, `event.offers`, `offer.item` access. This is exactly how
   KubeJS' own `*EventJS` classes work (`ItemClickedEventJS#getItem()`, `getEntity()`, …).
2. **Records**: fine as Java-side value objects, but do **not** hand them straight to scripts if you
   want `event.offer.item` property access — either call `event.offer.item()` in JS, or register a
   `CustomJavaToJsWrapper` returning `NativeJavaMap` (§6.2).
3. **Maps**: `LinkedHashMap<String, Object>` viewed through `NativeJavaMap` gives the most JS-idiomatic
   shape and survives schema changes; use it for dynamic payloads.
4. **Mutable lists**: use `List<T>` with a getter. JS can `.add/.size/.forEach/for..of` and even
   treats it as an array, but **generics are erased**: adding a raw JS object into `List<TradeOffer>`
   from script side gives you an `Object` element; Java code that iterates and casts later throws
   `ClassCastException`. Prefer an `addXxx(...)` method that constructs the typed object in Java, or
   run values through `TypeWrappers`/`TradeOffers.of` on the Java side.

### 9.2 Example Java payload

```java
package top.fractureray.nitorijs.event;

import top.fractureray.nitorijs.trade.TradeOffer;
import dev.latvian.mods.kubejs.event.EventJS;

import java.util.ArrayList;
import java.util.List;

public class TradeOffersEventJS extends EventJS {

    /** JS: event.offers / event.offers.length / event.offers.forEach(...) */
    public final List<TradeOffer> offers = new ArrayList<>();

    /** JS: event.addOffer('minecraft:diamond', 2, 8) */
    public void addOffer(Object item, int count, int cost) {
        offers.add(TradeOffers.offer(item, count, cost));  // typed construction in Java
    }

    /** JS: event.addOffer(TradeOffers.offer(...)) */
    public void addOffer(TradeOffer offer) {
        offers.add(offer);
    }

    public List<TradeOffer> getOffers() {
        return offers;
    }
}
```

```js
// kubejs/server_scripts/nitorijs_trades.js
NitoriJS.offers(event => {
    event.addOffer('minecraft:emerald', 64, 0)
    event.addOffer(TradeOffers.offer('minecraft:diamond', 2, 8))

    // list is a real java.util.List: mutation + iteration work
    event.offers.add(TradeOffers.offer('minecraft:gold_ingot', 8, 1))
    event.offers.forEach(o => console.info(`${o.item} x${o.count} / cost ${o.cost}`))
})
```

`NitoriEvents.rebuild()` then reads the (already typed) list:

```java
TradeRegistry.put(merchantId, List.copyOf(event.offers));
```

Do not keep the `EventJS` instance after posting if it retains script-created objects; copy/convert
what you need into plain Java data during/after `post`.

### 9.3 Hiding/renaming members from scripts

`dev.latvian.mods.rhino.util.HideFromJS` (marker annotation) hides a method/field from Rhino member
lookup; `dev.latvian.mods.rhino.util.RemapForJS("name")` renames a member for scripts. Useful when a
public helper must stay public for Java but should not be callable from scripts.

### 9.4 Pitfalls

* Records' accessors are not bean getters: `offer.id` is a method object, not a value. Do not assume
  "record works like POJO" — the probe proves otherwise.
* `private` fields are invisible; `protected` too. Use public getters.
* Returning `List` directly is fine, but returning arrays is less ergonomic in this Rhino fork
  (`Array.isArray` is true only for `List`, not Java arrays); prefer `List`.
* Script-created lists (`const arr = [...]`) are `NativeArray`s; they can be passed to `List`
  parameters (Rhino/KubeJS wrappers handle it) but are not the same object as a Java list.
* Do not expose `Stream`/`Optional`/`Iterator` in payloads; materialize to `List`/`Map`/String/int.

---

## 10. KubeJS utilities we can reuse

All verified present in `kubejs-forge-2001.6.5-build.26.jar`.

| Class | Members to use | For |
|---|---|---|
| `dev.latvian.mods.kubejs.KubeJS` | `id(String)` → `ResourceLocation("kubejs", s)`, `appendModId(String)`, `verifyFilePath(Path)`, `LOGGER`, `getGameDirectory()` | mod-local ids, safe paths |
| `dev.latvian.mods.kubejs.KubeJSPaths` | `DATA`, `ASSETS`, `SERVER_SCRIPTS`, `STARTUP_SCRIPTS`, `CLIENT_SCRIPTS`, `CONFIG`, `EXPORT`, `dir(Path)` | file access |
| `dev.latvian.mods.kubejs.item.ItemStackJS` | `of(Object)`, `parse(String)`, `getList()`, `getTypeList()`, `getTypeToStacks()`, `clearAllCaches()` | item stack parsing from any JS value |
| `dev.latvian.mods.kubejs.item.ingredient.IngredientJS` | `of(Object)`, `parse(String)`, `ofJson(JsonElement)` | ingredient parsing |
| `dev.latvian.mods.kubejs.core.ItemStackKJS` | `kjs$getId()`, `kjs$getIdLocation()`, `kjs$withCount(int)`, `kjs$getTags()`, `kjs$getNbtString()`, `kjs$asIngredient()` | KubeJS' injected ItemStack helpers (see cast note below) |
| `dev.latvian.mods.kubejs.util.UtilsJS` | `cast(Object)`, `getMCID(Context, Object)` → `ResourceLocation`, `getUniqueId(JsonElement)`, `findCreativeTab(ResourceLocation)`, `rollChestLoot(...)` | id/parse helpers |
| `dev.latvian.mods.kubejs.util.MapJS` | `of(Object)`, `orEmpty(Object)`, `json(Object)`, `nbt(Object)` | JS object → Map/JsonObject/NBT |
| `dev.latvian.mods.kubejs.util.ListJS` | `of(Object)`, `orSelf(Object)`, `ofSet(Object)`, `json(Object)` | JS array → List/JsonArray |
| `dev.latvian.mods.kubejs.util.JsonIO` | `GSON`, `parse(String)`, `of(Object)`, `toString/toPrettyString(JsonElement)`, `readJson(Path)`, `write(Path, JsonObject)` | JSON I/O |
| `dev.latvian.mods.kubejs.util.ConsoleJS` | `SERVER` / `STARTUP` / `CLIENT`; `info(Object)`, `warn(Object)`, `error(...)`, `setCapturingErrors(boolean)`, `flush(boolean)` | log into `logs/kubejs/server.log` and the script console |
| `dev.latvian.mods.kubejs.script.ScriptManager` | `scriptType`, `canListenEvents`, `getCurrentContext()`, `isClassAllowed(String)`, `loadJavaClass(String, boolean)` | script state |
| `dev.latvian.mods.kubejs.server.ServerScriptManager` | `getScriptManager()`, `instance`, `server`, `preTagEvents` | current server script manager |
| `dev.latvian.mods.kubejs.server.KubeJSReloadListener` | `resources` (`ReloadableServerResources`), `recipeContext`, `postAfterRecipes()` | access to current reload state / trigger afterRecipes |
| `dev.latvian.mods.kubejs.util.ClassWrapper` | `new ClassWrapper(Class)` (`CustomJavaToJsWrapper`) | expose a class with controlled JS view |
| `dev.latvian.mods.rhino.NativeJavaMap` | `(Context, Scriptable, Object, Map)` ctor | Java→JS object view |
| `dev.latvian.mods.rhino.util.HideFromJS` / `RemapForJS` | annotations | hide/rename members for scripts |
| `dev.latvian.mods.kubejs.bindings.event.ServerEvents` | `LOADED`, `UNLOADED`, `RECIPES`, `RECIPES_AFTER_LOADED`, `TAGS`, `LOW_DATA`, `HIGH_DATA`, `TICK`, … (`GROUP.server("lowPriorityData"|"highPriorityData"|"loaded"|"unloaded"|"tick"|"tags"|"recipes"|"afterRecipes"|…, …)`) | firing/inspecting built-in server events |
| `dev.latvian.mods.kubejs.script.data.DataPackEventJS` | `add(ResourceLocation, String)`, `addJson(ResourceLocation, JsonElement)` | write generated datapack JSON from scripts |

**Not in this version** (don't look for them): `KubeFileSystem`, `ItemStackJS`-only APIs from 1.21,
`BindingsEvent#addClass`, `@KubeJSPlugin`, `EventPhase`, `KubeJSPlugin#registerBindings` overloads.

Cast note for `kjs$` helpers: `ItemStack` does not *statically* implement `ItemStackKJS` (KubeJS
mixin adds it at runtime), so write
`((ItemStackKJS) (Object) stack).kjs$getId()`. All `kjs$…` methods are KubeJS interface defaults, so
they are safe to link against the SRG-published jar.

`KubeJS.id("foo")` returns `kubejs:foo`; for arbitrary ids construct
`new ResourceLocation(namespace, path)` / `new ResourceLocation(namespace + ":" + path)` (constructors
are not remapped, so this compiles against the published jars).

---

## 11. Pitfalls checklist

1. **Discovery**: `kubejs.plugins.txt` at **jar root**, one FQCN per line, optional `client` / mod-id
   filters; no `@KubeJSPlugin` annotation in this version; no ModList scan.
2. **Ordering**: plugins load during KubeJS **mod construction** — before `RegisterEvent`, before
   items/registries, before any script. `registerEvents()` runs once, *before* any script manager.
3. **Bindings are rebuilt** on every load/reload: only register them in `registerBindings`, and bind
   stateless helpers/classes, not per-reload data.
4. **Custom groups must be registered in `registerEvents()`**; registering later means the global is
   missing for scripts that already loaded. `EventGroup#register()` is idempotent but late calls are
   useless.
5. **Events cannot be re-registered**: `registerEvents` is once-only; `ScriptType#unload()` clears
   listeners for SERVER on each reload, so scripts must re-add them each reload (they do, by running
   again).
6. **Fire custom server events from the server thread**, after scripts loaded. `onServerReload()` is
   the canonical rebuild point (called on initial load *and* `/reload`).
7. **`ServerEvents.loaded`** fires at `SERVER_STARTING` (after tags/recipes, before players join) and
   is **not** re-fired by `/reload`; use it for validation/refresh, not rebuild.
8. **Avoid client-only classes** in the plugin class: the plugin is loaded on both sides. Do not put
   `net.minecraft.client.*` references in the plugin's method signatures/static init or in
   `registerEvents`; if needed, put client-only hooks behind `DistExecutor.unsafeRunWhenOn(Dist.CLIENT, …)`
   in the `@Mod` class, or use the `client` token in `kubejs.plugins.txt` for a separate client plugin
   class.
9. **No annotation needed**: `KubeJSPlugin` subclasses are *not* Forge mods and do not need `@Mod` or
   `@Mod.EventBusSubscriber`. Forge-bus listeners belong to the `@Mod` class.
10. **Java 17**: KubeJS 2001.6.5 is a Java 17 (class file 61) mod; Java 17 language level is safe
    (records, sealed-free pattern matching, text blocks); no Java 21 APIs.
11. **SRG compile caveat**: the four `libs/*.jar` are *published* (SRG) jars. If you compile only
    against them (plain `javac`), official-named Minecraft methods (`ItemStack#getItem`, …) are not
    there — use KubeJS' `kjs$…` helpers or KubeJS parsers. With the project's ForgeGradle
    `minecraft "net.minecraftforge:forge:…"` dependency the dev-mapped MC classes are on the
    classpath and official names compile + `reobfJar` fixes the output; mixing the two styles within
    one call chain is what causes `NoSuchMethodError` at runtime.
12. **Silent plugin failures**: check `logs/latest.log` for `Found plugin source`,
    `Failed to init KubeJS plugin`, `Failed to load plugin`.
13. **Event callback return values are ignored**; only `event.exit()/cancel()/success()` produce an
    `EventResult`.
14. **No event phases** in 2001.6.5 — one callback per event handler.
15. **`BindingsEvent#add`** ignores `null`; don't use it to “declare” something.
16. **ClassFilter is a deny-list by default**; explicit `deny`/`allow` strings are binary class names
    and package prefixes are `startsWith` matches.
17. **Rhino record behaviour**: `record.id` is a function object; use getters on POJOs or a
    `CustomJavaToJsWrapper` (`NativeJavaMap`).
18. **List generics are erased**: script-added elements are untyped; construct typed objects in Java
    inside `addXxx` helper methods.
19. **Custom recipe schemas require a real `RecipeSerializer`**; don't model trade offers as recipes.
20. **Don't retain `EventJS` / script objects after posting**; copy the data you need.

---

## 12. Full minimal example addon (reference for the impl team)

> Compile status: the Java sources in §12.2–§12.8 were extracted verbatim into a scratch project
> and compiled with `javac --release 17` against `kubejs-forge-2001.6.5-build.26.jar`,
> `rhino-forge-2001.2.3-build.10.jar`, `architectury-9.2.14-forge.jar`, gson, commons-lang3,
> fastutil, slf4j and datafixerupper — **exit code 0, no warnings/errors**. Only `ItemStack` and
> `ResourceLocation` needed stubs because the scratch project had no Minecraft/Forge dependency; in
> the real project those come from ForgeGradle. Earlier sections contain fragments/API listings and
> are not individually compilable units.

The skeleton already exists in the project. This is the shape to copy/extend; every API call below was
checked against the 2001.6.5 jar. Package `top.fractureray.nitorijs` matches the project.

### 12.1 `src/main/resources/kubejs.plugins.txt`

```
top.fractureray.nitorijs.NitoriJSPlugin
```

### 12.2 `src/main/java/dev/endavid/nitorijs/NitoriJSPlugin.java`

```java
package top.fractureray.nitorijs;

import top.fractureray.nitorijs.event.NitoriEvents;
import top.fractureray.nitorijs.event.TradeOffersEventJS;
import top.fractureray.nitorijs.event.TradeOpenEventJS;
import top.fractureray.nitorijs.trade.TradeOffer;
import top.fractureray.nitorijs.trade.TradeOffers;
import top.fractureray.nitorijs.trade.TradeRegistry;
import dev.latvian.mods.kubejs.KubeJSPlugin;
import dev.latvian.mods.kubejs.event.EventGroup;
import dev.latvian.mods.kubejs.event.EventHandler;
import dev.latvian.mods.kubejs.event.Extra;
import dev.latvian.mods.kubejs.script.BindingsEvent;
import dev.latvian.mods.kubejs.script.CustomJavaToJsWrappersEvent;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.kubejs.util.ClassFilter;
import dev.latvian.mods.rhino.NativeJavaMap;
import dev.latvian.mods.rhino.util.wrap.TypeWrappers;

public final class NitoriJSPlugin extends KubeJSPlugin {

    public static final EventGroup GROUP = EventGroup.of("NitoriJS");

    /** server_scripts: NitoriJS.offers(event => { ... }) — rebuilt on every reload. */
    public static final EventHandler OFFERS =
            GROUP.server("offers", () -> TradeOffersEventJS.class);

    /** server_scripts: NitoriJS.tradeOpen('<merchant id>', event => { ... }) */
    public static final EventHandler TRADE_OPEN =
            GROUP.server("tradeOpen", () -> TradeOpenEventJS.class)
                 .extra(Extra.REQUIRES_ID)
                 .hasResult();

    @Override
    public void registerEvents() {
        GROUP.register();
    }

    @Override
    public void registerBindings(BindingsEvent event) {
        // available to every script type
        event.add("TradeOffers", TradeOffers.class);

        if (event.getType() == ScriptType.SERVER) {
            // server-only helpers, if any
        }
    }

    @Override
    public void registerClasses(ScriptType type, ClassFilter filter) {
        filter.allow(TradeOffer.class);
        filter.deny("top.fractureray.nitorijs.internal");
    }

    @Override
    public void registerTypeWrappers(ScriptType type, TypeWrappers wrappers) {
        // JS value -> TradeOffer for Java method parameters / bindings
        wrappers.registerSimple(TradeOffer.class, TradeOffers::of);
    }

    @Override
    public void registerCustomJavaToJsWrappers(CustomJavaToJsWrappersEvent event) {
        // property-style access in scripts: offer.item, offer.count, ...
        event.add(TradeOffer.class, offer -> (cx, scope, staticType) ->
                new NativeJavaMap(cx, scope, offer, offer.asMap()));
    }

    /**
     * Called on the initial server datapack load AND on every /reload, after server_scripts ran.
     * Clear-and-rebuild pattern: everything script-derived is rebuilt from the listeners below.
     */
    @Override
    public void onServerReload() {
        TradeRegistry.clear();
        NitoriEvents.rebuild();
    }
}
```

### 12.3 `trade/TradeOffer.java`

```java
package top.fractureray.nitorijs.trade;

import java.util.LinkedHashMap;
import java.util.Map;

public final class TradeOffer {

    private final String item;
    private final int count;
    private final int cost;

    public TradeOffer(String item, int count, int cost) {
        this.item = item;
        this.count = count;
        this.cost = cost;
    }

    public String getItem()  { return item; }
    public int getCount()    { return count; }
    public int getCost()     { return cost; }

    /** Map view used by the CustomJavaToJsWrapper in §12.2. */
    public Map<String, Object> asMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("item", item);
        map.put("count", count);
        map.put("cost", cost);
        return map;
    }

    @Override
    public String toString() {
        return item + " x" + count + " for " + cost;
    }
}
```

### 12.4 `trade/TradeOffers.java` (binding helper, JS-visible static class)

```java
package top.fractureray.nitorijs.trade;

import dev.latvian.mods.kubejs.core.ItemStackKJS;
import dev.latvian.mods.kubejs.item.ItemStackJS;
import dev.latvian.mods.kubejs.util.MapJS;
import net.minecraft.world.item.ItemStack;

import java.util.Map;

public final class TradeOffers {

    private TradeOffers() {}

    /** JS: TradeOffers.offer('minecraft:diamond', 2, 8) */
    public static TradeOffer offer(Object item, int count, int cost) {
        return new TradeOffer(itemId(item), count, cost);
    }

    /** TypeWrapper + JS: TradeOffers.of('minecraft:diamond 2 8') / TradeOffers.of({...}) */
    public static TradeOffer of(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("trade offer can't be null");
        }
        if (value instanceof TradeOffer offer) {
            return offer;
        }
        if (value instanceof CharSequence s) {
            String[] parts = s.toString().trim().split("\\s+");
            if (parts.length < 3) {
                throw new IllegalArgumentException("expected '<item> <count> <cost>', got: " + s);
            }
            return new TradeOffer(itemId(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
        }
        Map<?, ?> map = MapJS.of(value);
        if (map == null) {
            throw new IllegalArgumentException("unsupported trade offer: " + value);
        }
        return new TradeOffer(
                itemId(map.get("item")),
                map.get("count") instanceof Number n ? n.intValue() : 1,
                map.get("cost") instanceof Number n ? n.intValue() : 0
        );
    }

    /** Any KubeJS item expression -> "namespace:path" (uses KubeJS' ItemStack wrapper). */
    public static String itemId(Object item) {
        ItemStack stack = ItemStackJS.of(item);
        return ((ItemStackKJS) (Object) stack).kjs$getId();
    }
}
```

### 12.5 `trade/TradeRegistry.java`

```java
package top.fractureray.nitorijs.trade;

import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TradeRegistry {

    private static final Map<ResourceLocation, List<TradeOffer>> OFFERS = new LinkedHashMap<>();

    private TradeRegistry() {}

    public static synchronized void clear() {
        OFFERS.clear();
    }

    public static synchronized void put(ResourceLocation merchant, List<TradeOffer> offers) {
        OFFERS.put(merchant, List.copyOf(offers));
    }

    public static synchronized List<TradeOffer> get(ResourceLocation merchant) {
        return OFFERS.getOrDefault(merchant, List.of());
    }

    public static synchronized List<TradeOffer> all(ResourceLocation merchant) {
        return new ArrayList<>(get(merchant));
    }
}
```

### 12.6 `event/TradeOffersEventJS.java` (merchant-keyed payload)

`NitoriJS.offers` is fired once per reload, so the payload carries a merchant→offers map. This avoids
firing one event per merchant (an alternative is `extra(Extra.REQUIRES_ID)` + a per-merchant list —
useful if merchants are dynamic; for a static merchant list the map is simpler).

```java
package top.fractureray.nitorijs.event;

import top.fractureray.nitorijs.trade.TradeOffer;
import top.fractureray.nitorijs.trade.TradeOffers;
import dev.latvian.mods.kubejs.event.EventJS;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class TradeOffersEventJS extends EventJS {

    /** JS: event.merchants['gensokyo:reimu'] */
    public final Map<String, List<TradeOffer>> merchants = new LinkedHashMap<>();

    /** JS: event.addOffer('gensokyo:reimu', 'minecraft:diamond', 2, 8) */
    public void addOffer(String merchantId, Object item, int count, int cost) {
        offersFor(merchantId).add(TradeOffers.offer(item, count, cost));
    }

    /** JS: event.addOffer('gensokyo:reimu', TradeOffers.offer(...)) */
    public void addOffer(String merchantId, TradeOffer offer) {
        offersFor(merchantId).add(offer);
    }

    /** JS: event.offers('gensokyo:reimu') */
    public List<TradeOffer> getOffers(String merchantId) {
        return merchants.getOrDefault(merchantId, List.of());
    }

    private List<TradeOffer> offersFor(String merchantId) {
        return merchants.computeIfAbsent(merchantId, k -> new ArrayList<>());
    }
}
```

### 12.7 `event/TradeOpenEventJS.java`

```java
package top.fractureray.nitorijs.event;

import top.fractureray.nitorijs.trade.TradeOffer;
import dev.latvian.mods.kubejs.event.EventJS;

import java.util.ArrayList;
import java.util.List;

public class TradeOpenEventJS extends EventJS {

    /** The ServerPlayer that opened the menu (kept as Object to avoid SRG coupling in the addon). */
    public final Object player;
    public final String merchantId;
    public final List<TradeOffer> offers;
    public boolean cancelled;

    public TradeOpenEventJS(Object player, String merchantId, List<TradeOffer> offers) {
        this.player = player;
        this.merchantId = merchantId;
        this.offers = new ArrayList<>(offers);
    }

    public Object getPlayer()           { return player; }
    public String getMerchantId()       { return merchantId; }
    public List<TradeOffer> getOffers() { return offers; }
}
```

### 12.8 `event/NitoriEvents.java`

```java
package top.fractureray.nitorijs.event;

import top.fractureray.nitorijs.NitoriJSPlugin;
import top.fractureray.nitorijs.trade.TradeOffer;
import top.fractureray.nitorijs.trade.TradeRegistry;
import dev.latvian.mods.kubejs.event.EventResult;
import dev.latvian.mods.kubejs.script.ScriptType;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;

public final class NitoriEvents {

    private NitoriEvents() {}

    /** Called from NitoriJSPlugin#onServerReload() after server_scripts re-registered listeners. */
    public static void rebuild() {
        TradeOffersEventJS event = new TradeOffersEventJS();
        EventResult result = NitoriJSPlugin.OFFERS.post(ScriptType.SERVER, event);

        if (result.error()) {
            return; // the listener error is already in the server script console
        }
        for (Map.Entry<String, List<TradeOffer>> entry : event.merchants.entrySet()) {
            TradeRegistry.put(new ResourceLocation(entry.getKey()), entry.getValue());
        }
    }

    /** Called by the trade-menu code on the server thread. */
    public static boolean tradeOpened(Object serverPlayer, ResourceLocation merchantId) {
        TradeOpenEventJS event = new TradeOpenEventJS(
                serverPlayer, merchantId.toString(), TradeRegistry.get(merchantId));

        EventResult result = NitoriJSPlugin.TRADE_OPEN.post(ScriptType.SERVER, merchantId, event);
        return !result.interruptFalse() && !event.cancelled;
    }
}
```

### 12.9 Example `kubejs/server_scripts/nitorijs_trades.js` (in the modpack)

```js
// Rebuilt on every server resource reload (`/reload`, world load).
NitoriJS.offers(event => {
    // 'item' accepts KubeJS item expressions: 'minecraft:diamond', '#c:gems', an ItemStack, ...
    event.addOffer('gensokyo:reimu', 'minecraft:emerald', 64, 3)
    event.addOffer('gensokyo:reimu', TradeOffers.offer('minecraft:diamond', 2, 8))

    event.addOffer('gensokyo:marisa', 'minecraft:stick', 1, 16)
})

// Fired by NitoriJS when a player opens a merchant menu.
NitoriJS.tradeOpen('gensokyo:reimu', event => {
    console.info(`[NitoriJS] trade menu opened for ${event.merchantId} by ${event.player}`)

    if (event.offers.length === 0) {
        // no offers -> let NitoriJS decide to show the empty menu / deny opening
        event.cancel()
    }
})
```

### 12.10 Wiring the trade menu (addon side, sketch)

```java
// e.g. in a Forge menu-open hook or custom menu constructor, on the server thread:
if (NitoriEvents.tradeOpened(serverPlayer, merchantId)) {
    // open the trade menu with TradeRegistry.get(merchantId)
}
```

### 12.11 `mods.toml` dependency (already present)

```toml
[[dependencies.nitorijs]]
modId = "kubejs"
mandatory = true
versionRange = "[2001.6.5,)"
ordering = "AFTER"
side = "BOTH"
```

---

## 13. Verification appendix (how to re-check anything here)

```bash
export https_proxy=http://127.0.0.1:7897 http_proxy=http://127.0.0.1:7897   # if network needed
JAVAP="D:/codename_EndDavid/hello java/jdk-21.0.2/bin/javap.exe"
mkdir -p /tmp/kjs && cd /tmp/kjs
unzip -q -o "D:/codename_EndDavid/hello java/NitoriJS/libs/kubejs-forge-2001.6.5-build.26.jar" -d .

# 1. plugin discovery / lifecycle
"$JAVAP" -p dev/latvian/mods/kubejs/util/KubeJSPlugins.class
"$JAVAP" -p -c dev/latvian/mods/kubejs/util/KubeJSPlugins.class | sed -n '1,260p'
"$JAVAP" -p dev/latvian/mods/kubejs/KubeJSPlugin.class
"$JAVAP" -p -c dev/latvian/mods/kubejs/KubeJS.class

# 2./3. events
"$JAVAP" -p -c dev/latvian/mods/kubejs/event/EventGroup.class
"$JAVAP" -p dev/latvian/mods/kubejs/event/EventHandler.class
"$JAVAP" -p -c dev/latvian/mods/kubejs/event/EventHandler.class | sed -n '/post(dev.latvian/,/forEachListener/p'
"$JAVAP" -p dev/latvian/mods/kubejs/event/EventJS.class dev/latvian/mods/kubejs/event/EventResult.class
"$JAVAP" -p -c dev/latvian/mods/kubejs/BuiltinKubeJSPlugin.class   # registerEvents + registerBindings

# 4./5. bindings + class filter
"$JAVAP" -p -c dev/latvian/mods/kubejs/script/BindingsEvent.class
"$JAVAP" -p -c dev/latvian/mods/kubejs/util/ClassFilter.class

# 6. wrappers (rhino jar too)
mkdir -p /tmp/rhino && cd /tmp/rhino && unzip -q -o "D:/codename_EndDavid/hello java/NitoriJS/libs/rhino-forge-2001.2.3-build.10.jar" -d .
"$JAVAP" -p dev/latvian/mods/rhino/util/wrap/TypeWrappers.class dev/latvian/mods/rhino/util/CustomJavaToJsWrapper.class
"$JAVAP" -p -c dev/latvian/mods/rhino/mod/util/CompoundTagWrapper.class

# 7. recipe schemas
"$JAVAP" -p dev/latvian/mods/kubejs/recipe/schema/RegisterRecipeSchemasEvent.class
"$JAVAP" -p -c dev/latvian/mods/kubejs/recipe/schema/RecipeSchemaType.class | sed -n '/getSerializer/,/toString/p'
"$JAVAP" -p -c dev/latvian/mods/kubejs/recipe/schema/RecipeNamespace.class | tail -60

# 8. server reload ordering
"$JAVAP" -p -c dev/latvian/mods/kubejs/server/ServerScriptManager.class | sed -n '/wrapResourceManager/,/^  }/p'
"$JAVAP" -p -c dev/latvian/mods/kubejs/server/KubeJSReloadListener.class
"$JAVAP" -p -c dev/latvian/mods/kubejs/core/mixin/common/ReloadableServerResourcesMixin.class
"$JAVAP" -p -c dev/latvian/mods/kubejs/core/MinecraftServerKJS.class | grep -A6 'kjs$afterResourcesLoaded'

# 9. Rhino record/POJO/list behaviour: compile a probe like
#    Context.enter(); Scriptable scope = cx.initStandardObjects();
#    ScriptableObject.putProperty(scope, "x", Context.javaToJS(cx, value, scope), cx);
#    cx.evaluateString(scope, "x.id", "t", 1, null);
```

Binary-grep the extracted tree to find call sites of anything (constant-pool strings survive in
`.class` files):

```bash
cd /tmp/kjs
grep -ral "onServerReload" dev/          # -> ServerScriptManager only
grep -ral "registerRecipeSchemas" dev/   # -> RecipeNamespace + Builtin plugin
grep -ral "attachServerData" dev/        # -> MinecraftServerMixin.kjs$getData()
```

Measured Rhino results (§9) come from a probe compiled with `javac` against
`rhino-forge-2001.2.3-build.10.jar` + `gson` + `commons-lang3` (Rhino's runtime deps), run on JDK 21:

```
typeof offer                 -> object
offer.id    (record)         -> function object        <-- pitfall
offer.id()  (record)         -> "diamond"
offer.price (record)         -> function object
offer.price() (record)       -> 5
pojo.id     (getter)         -> "emerald"
pojo.price  (getter)         -> 7
pojo.publicField             -> "pfval", === 'pfval' -> true
pojo.tags.add('a') / size() -> works
for (var v of pojo.tags)    -> iterates
Array.isArray(pojo.tags)    -> true
sink.count(['a','b'])       -> 2   (JS array -> List parameter)
```

### 13.1 Compilation validation performed

The Java sources in §12.2–§12.8 were extracted verbatim from this document into a scratch Maven-less
project and compiled on JDK 21 with **`--release 17`**:

```
javac --release 17 -proc:none \
  -cp kubejs-forge-2001.6.5-build.26.jar;rhino-forge-2001.2.3-build.10.jar;architectury-9.2.14-forge.jar;gson.jar;commons-lang3-3.14.0.jar;fastutil-8.3.1.jar;slf4j-api-1.7.30.jar;datafixerupper-4.1.27.jar;authlib-3.3.39.jar \
  -d out <all §12 sources>
# -> exit code 0, no errors
```

Only `net.minecraft.world.item.ItemStack` (empty class) and `net.minecraft.resources.ResourceLocation`
(two constructors) were stubbed in the scratch project, because it intentionally had no
Minecraft/Forge dependency; in the real project those classes come from the ForgeGradle
`minecraft "net.minecraftforge:forge:…"` dependency. The API fragments in §2–§11, §13 that are marked
as `API (...)` listings or partial method bodies are not standalone compilation units.

Also compile-checked the same way: the §2.4 plugin class, the §3.2 firing class, the §6.1 /
§6.2 wrapper methods, the §7.5 recipe-schema override and the §9.2 payload class (all exit code 0
against the same classpath).
