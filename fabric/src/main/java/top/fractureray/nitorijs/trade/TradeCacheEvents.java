package top.fractureray.nitorijs.trade;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * Drops the per-player runtime offer caches when the player leaves, so a long-running server does not
 * keep holders/boards for players who logged out mid-session.
 *
 * <p>On Forge this was a {@code PlayerEvent.PlayerLoggedOutEvent} listener; Fabric's equivalent is
 * {@code ServerPlayConnectionEvents.DISCONNECT}, wired up from the mod initialiser.
 */
public final class TradeCacheEvents {

	private TradeCacheEvents() {
	}

	public static void onDisconnect(ServerGamePacketListenerImpl handler, MinecraftServer server) {
		if (handler.player != null) {
			ServerOfferCache.clear(handler.player);
		}
	}

}
