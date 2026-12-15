package top.fractureray.nitorijs;

import dev.latvian.mods.kubejs.event.EventGroupRegistry;
import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingRegistry;
import dev.latvian.mods.kubejs.script.ScriptType;
import top.fractureray.nitorijs.api.GLEvents;
import top.fractureray.nitorijs.api.data.GLData;
import top.fractureray.nitorijs.trade.ClientOfferCache;
import top.fractureray.nitorijs.trade.ServerOfferCache;

/**
 * KubeJS plugin entry point, discovered through {@code kubejs.plugins.txt} at the root of the mod
 * jar (KubeJS 2101 still uses the jar-root plugin list; there is no annotation).
 *
 * <p>Responsibilities, and nothing else:
 * <ul>
 *   <li>{@link #registerEvents(EventGroupRegistry)}: register the script-facing {@code GL} event
 *       group once, before any script manager is created. Server handlers only ({@code GL.trade},
 *       {@code GL.tradeComplete}, {@code GL.visit}); no client event group in v1.</li>
 *   <li>{@link #registerBindings(BindingRegistry)}: expose the stateless {@code GLData} helper class
 *       to {@code server_scripts} only. Never expose server internals to startup/client scripts.</li>
 *   <li>{@link #clearCaches()}: drop runtime offer caches before a script reload. KubeJS 2101 calls
 *       this for every plugin at the start of {@code ScriptManager#reload}, which is the replacement
 *       for 1.20.1's {@code onServerReload()}.</li>
 * </ul>
 *
 * <p>This class is loaded during NeoForge mod construction (before registries, before items, before
 * any script). Keep its static initialisers free of Minecraft/KubeJS runtime state.
 *
 * <p>See {@code docs/INTEGRATION.md} for the runtime contract and
 * {@code docs/research/kubejs-api.md} for the bytecode-verified KubeJS API notes.
 */
public final class NitoriJSPlugin implements KubeJSPlugin {

	@Override
	public void init() {
		NitoriJS.LOGGER.info("NitoriJS KubeJS plugin initialised");
	}

	/**
	 * Called once per game start, before any script is loaded. Registering the group here makes
	 * KubeJS bind it as a global ({@code GL}) on every subsequent script-manager load.
	 */
	@Override
	public void registerEvents(EventGroupRegistry registry) {
		GLEvents.register(registry);
	}

	/**
	 * Called once per loaded script type (STARTUP/CLIENT at game start, SERVER on every reload).
	 *
	 * <p>{@code GLData} is a static-method facade, so binding the {@link Class} object is enough and
	 * keeps no script-visible state. The class filter does not gate bindings, so no
	 * {@code kubejs.classfilter.txt} entry is needed for it.
	 */
	@Override
	public void registerBindings(BindingRegistry bindings) {
		if (bindings.type() == ScriptType.SERVER) {
			bindings.add("GLData", GLData.class);
		}
	}

	/**
	 * Called by KubeJS before every script (re)load. The registries themselves are rebuilt lazily
	 * when a trade board is opened, so this only has to invalidate the caches.
	 *
	 * <p>{@link ClientOfferCache} is a plain common class (no client-only imports), so calling it on
	 * a dedicated server is safe; on an integrated server it drops stale client-side definitions
	 * until the next sync packet.
	 */
	@Override
	public void clearCaches() {
		ServerOfferCache.clearAll();
		ClientOfferCache.clearAll();
		NitoriJS.LOGGER.debug("NitoriJS offer caches cleared after script reload");
	}
}
