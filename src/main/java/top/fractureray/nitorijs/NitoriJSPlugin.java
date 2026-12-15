package top.fractureray.nitorijs;

import top.fractureray.nitorijs.api.GLEvents;
import top.fractureray.nitorijs.api.data.GLData;
import top.fractureray.nitorijs.trade.ClientOfferCache;
import top.fractureray.nitorijs.trade.ServerOfferCache;
import dev.latvian.mods.kubejs.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingsEvent;
import dev.latvian.mods.kubejs.script.ScriptType;

/**
 * KubeJS plugin entry point, discovered through {@code kubejs.plugins.txt} at the root of the mod
 * jar (KubeJS 2001.6.5 does <b>not</b> use a {@code @KubeJSPlugin} annotation).
 *
 * <p>Responsibilities, and nothing else:
 * <ul>
 *   <li>{@link #registerEvents()}: register the script-facing {@code GL} event group once, before
 *       any script manager is created. Server handlers only ({@code GL.trade},
 *       {@code GL.tradeComplete}, {@code GL.visit}); no client event group in v1.</li>
 *   <li>{@link #registerBindings(BindingsEvent)}: expose the stateless {@code GLData} helper class
 *       to {@code server_scripts} only. Never expose server internals to startup/client scripts.</li>
 *   <li>{@link #onServerReload()}: drop runtime offer caches after the server scripts were reloaded.
 *       KubeJS clears the SERVER event listeners before re-running the scripts; the caches must be
 *       invalidated in lockstep so a rebuilt board is never mixed with objects from the old one.</li>
 * </ul>
 *
 * <p>This class is loaded during Forge mod construction (before {@code RegisterEvent}, before
 * items, before any script). Keep its static initialisers free of Minecraft/KubeJS runtime state.
 *
 * <p>See {@code docs/INTEGRATION.md} for the runtime contract and
 * {@code docs/research/kubejs-api.md} for the bytecode-verified KubeJS API notes.
 */
public final class NitoriJSPlugin extends KubeJSPlugin {

	@Override
	public void init() {
		NitoriJS.LOGGER.info("NitoriJS KubeJS plugin initialised");
	}

	/**
	 * Called once per game start, before any script is loaded. Registering the group here makes
	 * KubeJS bind it as a global ({@code GL}) on every subsequent script-manager load.
	 */
	@Override
	public void registerEvents() {
		GLEvents.register();
	}

	/**
	 * Called once per loaded script type (STARTUP/CLIENT at game start, SERVER on every reload).
	 *
	 * <p>{@code GLData} is a static-method facade, so binding the {@link Class} object is enough and
	 * keeps no script-visible state. The class filter does not gate bindings, so no
	 * {@code kubejs.classfilter.txt} entry is needed for it.
	 */
	@Override
	public void registerBindings(BindingsEvent event) {
		if (event.getType() == ScriptType.SERVER) {
			event.add("GLData", GLData.class);
		}
	}

	/**
	 * Called on the initial server datapack load and on every {@code /reload}, after the freshly
	 * loaded {@code server_scripts} registered their listener callbacks and before recipes/tags are
	 * applied. The registries themselves are rebuilt lazily when a trade board is opened, so this
	 * only has to invalidate the caches.
	 *
	 * <p>{@link ClientOfferCache} is a plain common class (no client-only imports), so calling it on
	 * a dedicated server is safe; on an integrated server it drops stale client-side definitions
	 * until the next sync packet.
	 */
	@Override
	public void onServerReload() {
		ServerOfferCache.clearAll();
		ClientOfferCache.clearAll();
		NitoriJS.LOGGER.debug("NitoriJS offer caches cleared after server script reload");
	}
}
