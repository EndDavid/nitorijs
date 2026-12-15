package top.fractureray.nitorijs.trade;

import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side maps for the runtime offer layer.
 *
 * <p>Three jobs:
 * <ul>
 *   <li>a per-player map of the managed offers currently on that player's board (used to build the
 *       client sync packet and to clean up on logout);</li>
 *   <li>a global id -> holder map. Managed ids embed the player UUID ({@link OfferId}), so they are
 *       globally unique and the registry-lookup hook can resolve an id without knowing the player;</li>
 *   <li>reuse the same holder/offer instance while content is unchanged: {@code InventoryMapper.CACHE}
 *       in GensokyoLegacy is identity-keyed and unbounded. In 1.20.1 {@code TradeOffer}/{@code ItemStack}/
 *       {@code Ingredient} all used identity equality; 1.21.1's records and {@code Ingredient} have
 *       content equality, but {@code ItemStack} still needs {@link ItemStack#matches}, so an explicit
 *       content comparison keeps the reuse stable on both sides.</li>
 * </ul>
 */
public final class ServerOfferCache {

	private static final Map<UUID, Map<ResourceLocation, ManagedOfferHolder>> BY_PLAYER = new ConcurrentHashMap<>();
	private static final Map<ResourceLocation, ManagedOfferHolder> GLOBAL = new ConcurrentHashMap<>();
	private static final Map<UUID, Resolved> LAST = new ConcurrentHashMap<>();

	private ServerOfferCache() {
	}

	public static Map<ResourceLocation, ManagedOfferHolder> of(ServerPlayer player) {
		return BY_PLAYER.computeIfAbsent(player.getUUID(), k -> new ConcurrentHashMap<>());
	}

	@Nullable
	public static ManagedOfferHolder findGlobal(ResourceLocation id) {
		return GLOBAL.get(id);
	}

	@Nullable
	public static ManagedOfferHolder find(Player player, ResourceLocation id) {
		Map<ResourceLocation, ManagedOfferHolder> map = BY_PLAYER.get(player.getUUID());
		return map == null ? null : map.get(id);
	}

	/** Reuse the existing holder when the rebuilt offer has the same content; otherwise swap in a new one. */
	public static ManagedOfferHolder holder(ServerPlayer player, ResourceLocation id, TradeOffer offer) {
		ManagedOfferHolder existing = GLOBAL.get(id);
		if (existing != null && contentEquals(existing.value(), offer)) {
			return existing;
		}
		ManagedOfferHolder holder = new ManagedOfferHolder(OfferId.keyOf(id), offer);
		GLOBAL.put(id, holder);
		return holder;
	}

	/** Replace this player's board: drop the previous ids from the global map, then publish the new ones. */
	public static void replace(ServerPlayer player, Map<ResourceLocation, ManagedOfferHolder> holders) {
		Map<ResourceLocation, ManagedOfferHolder> map = of(player);
		for (var old : map.keySet()) {
			GLOBAL.remove(old);
		}
		map.clear();
		map.putAll(holders);
		GLOBAL.putAll(holders);
	}

	/** The board resolved earlier in the same game tick, if any (keeps sync and menu construction consistent). */
	@Nullable
	public static List<Holder<TradeOffer>> lastResolved(ServerPlayer player, EntityType<?> type) {
		Resolved resolved = LAST.get(player.getUUID());
		if (resolved == null || resolved.type() != type || resolved.tick() != player.level().getGameTime()) {
			return null;
		}
		return resolved.list();
	}

	public static void rememberResolved(ServerPlayer player, EntityType<?> type, List<Holder<TradeOffer>> list) {
		LAST.put(player.getUUID(), new Resolved(player.level().getGameTime(), type, List.copyOf(list)));
	}

	public static void clear(ServerPlayer player) {
		Map<ResourceLocation, ManagedOfferHolder> map = BY_PLAYER.remove(player.getUUID());
		if (map != null) {
			for (var id : map.keySet()) {
				GLOBAL.remove(id);
			}
		}
		LAST.remove(player.getUUID());
	}

	public static void clearAll() {
		BY_PLAYER.clear();
		GLOBAL.clear();
		LAST.clear();
		MultiOutputs.clearAll();
	}

	private record Resolved(long tick, EntityType<?> type, List<Holder<TradeOffer>> list) {
	}

	private static boolean contentEquals(TradeOffer a, TradeOffer b) {
		if (a == b) {
			return true;
		}
		if (!ItemStack.matches(a.result(), b.result())) {
			return false;
		}
		if (!a.recurrence().equals(b.recurrence())) {
			return false;
		}
		if (!a.conditions().equals(b.conditions())) {
			return false;
		}
		List<dev.xkmc.gensokyolegacy.content.rpg.core.IngredientEntry> ia = a.ingredients();
		List<dev.xkmc.gensokyolegacy.content.rpg.core.IngredientEntry> ib = b.ingredients();
		if (ia.size() != ib.size()) {
			return false;
		}
		for (int i = 0; i < ia.size(); i++) {
			var x = ia.get(i);
			var y = ib.get(i);
			if (x.count() != y.count() || !x.text().equals(y.text())) {
				return false;
			}
			// 1.21.1 Ingredient has content equals/hashCode (1.20.1 compared serialised JSON because
			// the old Ingredient only had identity equality).
			if (!x.ingredient().equals(y.ingredient())) {
				return false;
			}
		}
		return true;
	}

}
