package top.fractureray.nitorijs.trade;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Drops the per-player runtime offer caches when the player leaves, so a long-running server does not
 * keep holders/boards for players who logged out mid-session.
 *
 * <p>Registered from the {@code @Mod} constructor through {@code NeoForge.EVENT_BUS} instead of
 * {@code @EventBusSubscriber}: the latter lives in the separate fml artifact, and keeping this class
 * free of it lets the whole source tree be type-checked without the full modding toolchain.
 * (1.21.1 moved the event class from {@code net.minecraftforge.event.entity.player} to
 * {@code net.neoforged.neoforge.event.entity.player}; the event still carries a {@code Player}.)
 */
public final class TradeCacheEvents {

	private TradeCacheEvents() {
	}

	public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
		if (event.getEntity() instanceof ServerPlayer player) {
			ServerOfferCache.clear(player);
		}
	}

}
