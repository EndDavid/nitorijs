package top.fractureray.nitorijs;

import com.mojang.logging.LogUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import top.fractureray.nitorijs.command.NitoriJSCommands;
import top.fractureray.nitorijs.trade.ClientOfferCache;
import top.fractureray.nitorijs.trade.ServerOfferCache;
import top.fractureray.nitorijs.trade.TradeCacheEvents;

/**
 * Mod entry point (Fabric {@code ModInitializer}). The packet type itself needs no registration on
 * the server: {@code SyncedOffersPacket} is sent through Fabric API's typed {@code FabricPacket}
 * channel and only the client has to install a receiver (see
 * {@code top.fractureray.nitorijs.client.NitoriJSClient}).
 *
 * <p>KubeJS bootstrap happens in {@link NitoriJSPlugin}, which KubeJS discovers through
 * {@code kubejs.plugins.txt} at the jar root.
 */
public final class NitoriJS implements ModInitializer {

	public static final String MOD_ID = "nitorijs";
	public static final Logger LOGGER = LogUtils.getLogger();

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			ServerOfferCache.clearAll();
			ClientOfferCache.clearAll();
			LOGGER.debug("NitoriJS offer caches cleared on server stop");
		});
		ServerPlayConnectionEvents.DISCONNECT.register(TradeCacheEvents::onDisconnect);
		CommandRegistrationCallback.EVENT.register(
				(dispatcher, registryAccess, environment) -> NitoriJSCommands.register(dispatcher));
		LOGGER.info("NitoriJS {} loading", modVersion());
	}

	/** Drops runtime offer caches when the server goes away; script reloads clear them in the plugin. */
	private static String modVersion() {
		return FabricLoader.getInstance().getModContainer(MOD_ID)
				.map(c -> c.getMetadata().getVersion().getFriendlyString())
				.orElse("dev");
	}
}
