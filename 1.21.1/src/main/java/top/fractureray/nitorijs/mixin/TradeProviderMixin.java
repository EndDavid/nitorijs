package top.fractureray.nitorijs.mixin;

import dev.xkmc.gensokyolegacy.content.entity.youkai.YoukaiEntity;
import dev.xkmc.gensokyolegacy.content.rpg.core.ServerCharacterDialogManager;
import dev.xkmc.gensokyolegacy.content.ui.trade.TradeProvider;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.fractureray.nitorijs.api.GLEvents;
import top.fractureray.nitorijs.net.NitoriJSNetwork;
import top.fractureray.nitorijs.trade.ServerOfferCache;

/**
 * Push the managed offer definitions before the open-screen packet leaves the server, so the first
 * frame the client renders already has the script prices. Running the resolver here (through the
 * normal {@code getTradeOffers} call, which the mixin already wraps) also fills the per-player cache
 * used by the click redirect; creating the menu afterwards resolves the same board again.
 *
 * <p>{@code TradeProvider} is still a record with the {@code open()} / {@code sp()} / {@code ch()}
 * members in 1.21.1; only the packet transport changed (NeoForge payloads instead of SimpleChannel).
 */
@Mixin(value = TradeProvider.class, remap = false)
public abstract class TradeProviderMixin {

	@Inject(method = "open()V", at = @At("HEAD"), remap = false)
	private void nitorijs$syncOffersBeforeOpen(CallbackInfo ci) {
		TradeProvider self = (TradeProvider) (Object) this;
		ServerPlayer player = self.sp();
		YoukaiEntity entity = self.ch();
		if (GLEvents.TRADE.hasListeners()) {
			ServerCharacterDialogManager.get(player.serverLevel(), entity.getType()).getTradeOffers(player, entity);
		} else {
			ServerOfferCache.clear(player);
		}
		NitoriJSNetwork.syncOffers(player);
	}

}
