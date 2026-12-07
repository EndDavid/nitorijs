package top.fractureray.nitorijs.mixin;

import top.fractureray.nitorijs.trade.DynamicOffers;
import top.fractureray.nitorijs.trade.ManagedOfferHolder;
import dev.xkmc.gensokyolegacy.compat.l2lib.DatapackReg;
import dev.xkmc.gensokyolegacy.content.rpg.core.CodecRegistry;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The single resolution hook for managed trade offers.
 *
 * <p>GensokyoLegacy resolves every offer id through this method: {@code TradeMenu#clickMenuButton},
 * {@code TradeScreen#renderLabels} and {@code TradeScreen#renderTooltip} all do
 * {@code CodecRegistry.TRADE.get(registryAccess, id)}. Returning a {@link ManagedOfferHolder} here
 * makes the id resolve on both sides without touching any other call site.
 *
 * <p>{@code remap = false}: the target class and method belong to GensokyoLegacy, so their names are
 * not obfuscated and must not be looked up in the Minecraft mappings (the Mixin AP would otherwise
 * emit "Unable to locate obfuscation mapping" errors).
 */
@Mixin(value = DatapackReg.class, remap = false)
public abstract class DatapackRegMixin {

	@Inject(method = "get", at = @At("HEAD"), cancellable = true, remap = false)
	private void nitorijs$resolveManagedOffer(RegistryAccess access, ResourceLocation id, CallbackInfoReturnable<Holder<?>> cir) {
		DatapackReg<?> self = (DatapackReg<?>) (Object) this;
		if (!CodecRegistry.Keys.TRADE.equals(self.key())) {
			return;
		}
		ManagedOfferHolder holder = DynamicOffers.find(id);
		if (holder == null) {
			return;
		}
		DynamicOffers.setCurrentId(id);
		cir.setReturnValue(holder);
	}

}
