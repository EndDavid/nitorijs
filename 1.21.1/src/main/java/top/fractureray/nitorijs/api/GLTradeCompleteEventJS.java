package top.fractureray.nitorijs.api;

import dev.latvian.mods.kubejs.event.KubeEvent;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * {@code GL.tradeComplete(event => {...})}: a trade was settled. Post-only; the items and coins
 * already moved, so the event cannot cancel the trade. Use it for statistics, achievements, extra
 * rewards or pack-specific bookkeeping.
 */
public class GLTradeCompleteEventJS implements KubeEvent {

	private final ServerPlayer player;
	private final TradeOffer offer;
	private final @Nullable ResourceLocation offerId;

	public GLTradeCompleteEventJS(ServerPlayer player, TradeOffer offer, @Nullable ResourceLocation offerId) {
		this.player = player;
		this.offer = offer;
		this.offerId = offerId;
	}

	public ServerPlayer getPlayer() {
		return player;
	}

	public TradeOffer getOffer() {
		return offer;
	}

	public ItemStack getOutput() {
		return offer.result();
	}

	/** Registry id for shipped offers, synthetic id for script offers; null when unknown. */
	public @Nullable ResourceLocation getOfferId() {
		return offerId;
	}

	public String getCharacterId() {
		return BuiltInRegistries.ENTITY_TYPE.getKey(offer.character()).toString();
	}

}
