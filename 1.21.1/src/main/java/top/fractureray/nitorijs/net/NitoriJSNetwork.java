package top.fractureray.nitorijs.net;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import top.fractureray.nitorijs.NitoriJS;

/**
 * NitoriJS's own payload channel.
 *
 * <p>GensokyoLegacy 1.21.1 registers all of its packets through its own
 * {@code l2serial.network.PacketHandler}, which cannot accept new payload types, so the definition
 * sync is a separate NeoForge payload channel. Stock updates stay on GL's existing
 * {@code TradeStatusToClient}, which is id-based and works with synthetic ids.
 */
public final class NitoriJSNetwork {

	private static final String VERSION = "1";

	private NitoriJSNetwork() {
	}

	/** Registered from the {@code @Mod} constructor through the mod event bus. */
	public static void register(RegisterPayloadHandlersEvent event) {
		PayloadRegistrar registrar = event.registrar(VERSION);
		registrar.playToClient(SyncedOffersPacket.TYPE, SyncedOffersPacket.STREAM_CODEC, SyncedOffersPacket::handle);
		NitoriJS.LOGGER.debug("NitoriJS payload channel registered (version {})", VERSION);
	}

	/** Push this player's current managed offers (called right before the trade screen opens). */
	public static void syncOffers(ServerPlayer player) {
		PacketDistributor.sendToPlayer(player, SyncedOffersPacket.from(player));
	}

	static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(NitoriJS.MOD_ID, path);
	}
}
