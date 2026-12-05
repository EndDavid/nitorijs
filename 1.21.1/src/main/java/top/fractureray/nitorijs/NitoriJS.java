package top.fractureray.nitorijs;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;
import top.fractureray.nitorijs.command.NitoriJSCommands;
import top.fractureray.nitorijs.net.NitoriJSNetwork;
import top.fractureray.nitorijs.trade.ClientOfferCache;
import top.fractureray.nitorijs.trade.ServerOfferCache;
import top.fractureray.nitorijs.trade.TradeCacheEvents;

/**
 * Mod entry point (NeoForge 1.21.1). {@link NitoriJSNetwork} is registered once here; KubeJS
 * bootstrap happens in {@link NitoriJSPlugin}.
 */
@Mod(NitoriJS.MOD_ID)
public final class NitoriJS {

	public static final String MOD_ID = "nitorijs";
	public static final Logger LOGGER = LogUtils.getLogger();

	public NitoriJS(IEventBus modBus, ModContainer container) {
		modBus.addListener(NitoriJSNetwork::register);
		NeoForge.EVENT_BUS.addListener(this::onServerStopped);
		NeoForge.EVENT_BUS.addListener(TradeCacheEvents::onPlayerLoggedOut);
		NeoForge.EVENT_BUS.addListener(NitoriJSCommands::register);
		LOGGER.info("NitoriJS {} loading (NeoForge 1.21.1)", container.getModInfo().getVersion());
	}

	/** Drops runtime offer caches when the server goes away; script reloads clear them in the plugin. */
	private void onServerStopped(ServerStoppedEvent event) {
		ServerOfferCache.clearAll();
		ClientOfferCache.clearAll();
		LOGGER.debug("NitoriJS offer caches cleared on server stop");
	}
}
