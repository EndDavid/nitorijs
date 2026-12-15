package top.fractureray.nitorijs.mixin;

import dev.latvian.mods.kubejs.script.ScriptType;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.fractureray.nitorijs.NitoriJS;
import top.fractureray.nitorijs.api.GLEvents;
import top.fractureray.nitorijs.api.GLTradeCompleteEventJS;
import top.fractureray.nitorijs.trade.DynamicOffers;
import top.fractureray.nitorijs.trade.MultiOutputs;

import java.util.ArrayList;
import java.util.List;

/**
 * Posts {@code GL.tradeComplete} after a trade was actually settled. There is no NeoForge event in the
 * trade path (GensokyoLegacy only posts its own l2serial packets), so the addon hooks the settlement
 * itself.
 *
 * <p>{@code TradeOffer#doTrade} silently does nothing when {@code InventoryMapper#test} fails, which
 * is reachable from a desynced client, so the event is only posted when the inventory actually
 * changed. The clicked offer id is taken from the lookup redirect that ran just before the call.
 *
 * <p>{@code TradeOffer} is still a record with an identical bytecode signature in 1.21.1; the only
 * porting change is the KubeJS 2101 event API ({@code KubeEvent} interface, {@code ScriptType}
 * implements {@code ScriptTypeHolder}).
 */
@Mixin(value = TradeOffer.class, remap = false)
public abstract class TradeOfferMixin {

	private static final ThreadLocal<List<ItemStack>> NITORIJS_BEFORE = new ThreadLocal<>();

	@Inject(method = "doTrade", at = @At("HEAD"), remap = false)
	private void nitorijs$captureBefore(ServerPlayer player, CallbackInfo ci) {
		TradeOffer self = (TradeOffer) (Object) this;
		if (!GLEvents.TRADE_COMPLETE.hasListeners() && MultiOutputs.get(self).isEmpty()) {
			return;
		}
		NITORIJS_BEFORE.set(snapshot(player));
	}

	@Inject(method = "doTrade", at = @At("RETURN"), remap = false)
	private void nitorijs$afterTrade(ServerPlayer player, CallbackInfo ci) {
		List<ItemStack> before = NITORIJS_BEFORE.get();
		NITORIJS_BEFORE.remove();
		if (before == null) {
			return;
		}
		TradeOffer self = (TradeOffer) (Object) this;
		if (sameInventory(before, player)) {
			return;
		}
		// Multi-output script offers: GL only hands over result(), the remaining stacks are paid here.
		for (ItemStack extra : MultiOutputs.get(self)) {
			player.getInventory().placeItemBackInInventory(extra.copy());
		}
		if (!GLEvents.TRADE_COMPLETE.hasListeners()) {
			return;
		}
		try {
			GLEvents.TRADE_COMPLETE.post(ScriptType.SERVER,
					new GLTradeCompleteEventJS(player, self, DynamicOffers.currentId()));
		} catch (Throwable t) {
			NitoriJS.LOGGER.error("NitoriJS: GL.tradeComplete listener failed", t);
		}
	}

	private static List<ItemStack> snapshot(ServerPlayer player) {
		List<ItemStack> list = new ArrayList<>(player.getInventory().items.size());
		for (ItemStack stack : player.getInventory().items) {
			list.add(stack.copy());
		}
		return list;
	}

	private static boolean sameInventory(@Nullable List<ItemStack> before, ServerPlayer player) {
		if (before == null || before.size() != player.getInventory().items.size()) {
			return false;
		}
		for (int i = 0; i < before.size(); i++) {
			ItemStack a = before.get(i);
			ItemStack b = player.getInventory().items.get(i);
			if (a.getCount() != b.getCount() || !ItemStack.matches(a, b)) {
				return false;
			}
		}
		return true;
	}

}
