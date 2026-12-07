package top.fractureray.nitorijs.net;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

/**
 * NitoriJS's own server → client channel. GensokyoLegacy's {@code HANDLER} cannot accept new packet
 * types (its builder and loader registration are private), so the definition sync uses a separate
 * channel. Stock updates stay on GL's existing {@code TradeStatusToClient}, which is id-based and
 * works with synthetic ids.
 *
 * <p>On Fabric the packet is a typed {@code FabricPacket} (see {@link SyncedOffersPacket}); the
 * server only sends it, so no server-side receiver registration is needed.
 */
public final class NitoriJSNetwork {

	private NitoriJSNetwork() {
	}

	/** Push this player's current managed offers (called right before the trade screen opens). */
	public static void syncOffers(ServerPlayer player) {
		ServerPlayNetworking.send(player, SyncedOffersPacket.from(player));
	}

}
