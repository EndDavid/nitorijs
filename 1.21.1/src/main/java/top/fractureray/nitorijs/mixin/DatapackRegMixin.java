package top.fractureray.nitorijs.mixin;

import dev.xkmc.gensokyolegacy.content.rpg.core.CodecRegistry;
import dev.xkmc.l2core.init.reg.datapack.DatapackReg;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.fractureray.nitorijs.trade.DynamicOffers;
import top.fractureray.nitorijs.trade.ManagedOfferHolder;

/**
 * The single resolution hook for managed trade offers.
 *
 * <p>GensokyoLegacy resolves every offer id through this method: {@code TradeMenu#clickMenuButton},
 * {@code TradeScreen#renderLabels}, {@code TradeScreen#getBuyingOffer} and
 * {@code TradeScreen#renderTooltip} all do {@code CodecRegistry.TRADE.get(registryAccess, id)}.
 * Returning a {@link ManagedOfferHolder} here makes the id resolve on both sides without touching any
 * other call site.
 *
 * <p>1.21.1 moved the record from {@code dev.xkmc.gensokyolegacy.compat.l2lib.DatapackReg} to
 * {@code dev.xkmc.l2core.init.reg.datapack.DatapackReg} (l2core is shipped inside the GensokyoLegacy
 * jar via JarJar); {@code get(RegistryAccess, ResourceLocation)} itself is unchanged.
 *
 * <p>The registry check must use {@code CodecRegistry.TRADE.key()} — the actual datapack registry key
 * {@code gensokyolegacy:trade} — and <b>not</b> {@code CodecRegistry.Keys.TRADE}, whose value in GL
 * 1.0.8.2 is the bogus {@code gensokyolegacy:trade_offer} (verified against the jar's data layout:
 * every file lives under {@code data/<ns>/gensokyolegacy/trade/}).
 *
 * <p>{@code remap = false}: the target class and method belong to GensokyoLegacy/l2core, so their
 * names are not obfuscated and must not be looked up in the Minecraft mappings.
 */
@Mixin(value = DatapackReg.class, remap = false)
public abstract class DatapackRegMixin {

	@Inject(method = "get", at = @At("HEAD"), cancellable = true, remap = false)
	private void nitorijs$resolveManagedOffer(RegistryAccess access, ResourceLocation id, CallbackInfoReturnable<Holder<?>> cir) {
		DatapackReg<?> self = (DatapackReg<?>) (Object) this;
		if (!CodecRegistry.TRADE.key().equals(self.key())) {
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
