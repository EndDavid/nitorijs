package top.fractureray.nitorijs.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import top.fractureray.nitorijs.net.SyncedOffersPacket;

/**
 * Client entry point. The only client-side responsibility of the mod is installing the receiver for
 * {@link SyncedOffersPacket}: the packet replaces the client-side offer cache, which the trade screen
 * reads while rendering. The cache itself is a plain common class, so nothing client-only leaks into
 * the server side.
 *
 * <p>No thread hop is needed: Fabric API dispatches typed {@code FabricPacket} receivers on the
 * client thread (only the legacy channel receiver is invoked on the network thread).
 */
public final class NitoriJSClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(SyncedOffersPacket.TYPE,
				(packet, player, responseSender) -> packet.applyClient());
	}
}
