package top.fractureray.nitorijs.api;

import top.fractureray.nitorijs.trade.TradeOfferList;
import top.fractureray.nitorijs.trade.TradeOfferView;
import dev.latvian.mods.kubejs.event.EventJS;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import dev.xkmc.gensokyolegacy.content.entity.youkai.YoukaiEntity;

import java.util.Map;
import java.util.function.Consumer;

/**
 * {@code GL.trade(event => {...})}: the mutable offer board of one character for one player.
 *
 * <p>Fired from {@code ServerCharacterDialogManager#getTradeOffers}, i.e. both when the topic list
 * decides whether to show the "trade" option and when the {@code TradeMenu} is filled. The resolver
 * rebuilds the board from the registry every time, so re-running a script must be idempotent:
 * scripts may mutate {@link #getOffers()} but must not accumulate state outside the event.
 */
public class GLTradeEventJS extends EventJS {

	private final ServerPlayer player;
	private final YoukaiEntity entity;
	private final TradeOfferList offers;

	public GLTradeEventJS(ServerPlayer player, YoukaiEntity entity, TradeOfferList offers) {
		this.player = player;
		this.entity = entity;
		this.offers = offers;
	}

	public ServerPlayer getPlayer() {
		return player;
	}

	public YoukaiEntity getEntity() {
		return entity;
	}

	public ServerLevel getLevel() {
		return (ServerLevel) entity.level();
	}

	public EntityType<?> getCharacter() {
		return entity.getType();
	}

	public String getCharacterId() {
		return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
	}

	/** The mutable board. Element type {@link TradeOfferView}; array/forEach access works (Rhino). */
	public TradeOfferList getOffers() {
		return offers;
	}

	/**
	 * Add a script-defined offer. Accepts a plain JS object (converted to a {@link Map}) with the keys
	 * documented in {@code docs/DESIGN.md} section 3.3: {@code id, output, inputs, coin, stock,
	 * restockTime, conditions}.
	 */
	public void addOffer(Map<?, ?> spec) {
		TradeOfferView view = TradeOfferView.fromScript(player, entity.getType(), spec, offers);
		offers.add(view);
	}

	/** Remove an offer by registry id (original) or synthetic id (script-defined). */
	public void removeOffer(Object id) {
		offers.removeById(String.valueOf(id));
	}

	/**
	 * Iterate the board without relying on JS array methods being available on a Java list.
	 * Scripts can normally use {@code event.offers.forEach(...)} or index access instead.
	 */
	public void forEachOffer(Consumer<TradeOfferView> action) {
		for (var view : offers) {
			action.accept(view);
		}
	}

}
