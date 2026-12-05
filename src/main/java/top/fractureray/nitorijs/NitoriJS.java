package top.fractureray.nitorijs;

import com.mojang.logging.LogUtils;
import top.fractureray.nitorijs.command.NitoriJSCommands;
import top.fractureray.nitorijs.net.NitoriJSNetwork;
import top.fractureray.nitorijs.trade.ClientOfferCache;
import top.fractureray.nitorijs.trade.TradeCacheEvents;
import top.fractureray.nitorijs.trade.ServerOfferCache;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/**
 * Mod entry point. {@link NitoriJSNetwork} is registered once here; KubeJS bootstrap happens in
 * {@link NitoriJSPlugin}.
 */
@Mod(NitoriJS.MOD_ID)
public final class NitoriJS {

	public static final String MOD_ID = "nitorijs";
	public static final Logger LOGGER = LogUtils.getLogger();

	public NitoriJS() {
		NitoriJSNetwork.init();
		MinecraftForge.EVENT_BUS.addListener(this::onServerStopped);
		MinecraftForge.EVENT_BUS.addListener(TradeCacheEvents::onPlayerLoggedOut);
		MinecraftForge.EVENT_BUS.addListener(NitoriJSCommands::register);
		LOGGER.info("NitoriJS {} loading", modVersion());
	}

	/** Drops runtime offer caches when the server goes away; script reloads clear them in the plugin. */
	private void onServerStopped(ServerStoppedEvent event) {
		ServerOfferCache.clearAll();
		ClientOfferCache.clearAll();
		LOGGER.debug("NitoriJS offer caches cleared on server stop");
	}

	private static String modVersion() {
		return ModList.get().getModContainerById(MOD_ID)
				.map(c -> c.getModInfo().getVersion().toString())
				.orElse("dev");
	}
}
