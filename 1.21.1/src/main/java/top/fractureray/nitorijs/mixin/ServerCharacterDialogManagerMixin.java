package top.fractureray.nitorijs.mixin;

import dev.xkmc.gensokyolegacy.content.entity.youkai.YoukaiEntity;
import dev.xkmc.gensokyolegacy.content.rpg.core.ServerCharacterDialogManager;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.fractureray.nitorijs.trade.TradeOfferResolver;

import java.util.List;

/**
 * The single offer-supply point, used both by the topic list and by the trade board. The resolver
 * replaces the returned list; untouched registry offers are passed through as their original
 * holders.
 *
 * <p>The class and method are unchanged between GensokyoLegacy 1.20.1 and 1.21.1, so this mixin is a
 * straight port.
 */
@Mixin(value = ServerCharacterDialogManager.class, remap = false)
public abstract class ServerCharacterDialogManagerMixin {

	@Inject(method = "getTradeOffers", at = @At("RETURN"), cancellable = true, remap = false)
	private void nitorijs$resolveOffers(ServerPlayer player, YoukaiEntity entity, CallbackInfoReturnable<List<Holder<TradeOffer>>> cir) {
		cir.setReturnValue(TradeOfferResolver.resolve(player, entity, cir.getReturnValue()));
	}

}
