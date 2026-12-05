package top.fractureray.nitorijs.net;

import top.fractureray.nitorijs.NitoriJS;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * NitoriJS's own channel. GensokyoLegacy's {@code HANDLER} cannot accept new packet types (its
 * builder and loader registration are private), so the definition sync is a separate channel. Stock
 * updates stay on GL's existing {@code TradeStatusToClient}, which is id-based and works with
 * synthetic ids.
 */
public final class NitoriJSNetwork {

	private static final String VERSION = "1";

	public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
			new ResourceLocation(NitoriJS.MOD_ID, "main"),
			() -> VERSION, VERSION::equals, VERSION::equals);

	private static int nextId;

	private NitoriJSNetwork() {
	}

	public static void init() {
		CHANNEL.messageBuilder(SyncedOffersPacket.class, nextId++, NetworkDirection.PLAY_TO_CLIENT)
				.encoder(SyncedOffersPacket::encode)
				.decoder(SyncedOffersPacket::decode)
				.consumerMainThread(SyncedOffersPacket::handle)
				.add();
	}

	/** Push this player's current managed offers (called right before the trade screen opens). */
	public static void syncOffers(ServerPlayer player) {
		CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), SyncedOffersPacket.from(player));
	}

}
