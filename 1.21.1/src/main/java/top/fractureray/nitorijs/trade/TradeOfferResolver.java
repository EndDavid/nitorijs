package top.fractureray.nitorijs.trade;

import top.fractureray.nitorijs.NitoriJS;
import top.fractureray.nitorijs.api.GLEvents;
import top.fractureray.nitorijs.api.GLTradeEventJS;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.xkmc.gensokyolegacy.content.entity.youkai.YoukaiEntity;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The offer-supply pipeline: registry holders -> mutable views -> {@code GL.trade} -> rebuilt holders.
 *
 * <p>Called from {@code ServerCharacterDialogManagerMixin} at the return of {@code getTradeOffers},
 * the single point both the topic list and the board use. Idempotent: the view list is rebuilt from
 * the registry every time, so a script can safely add the same offer on every call. The board is
 * memoised for one game tick because opening a menu touches this method twice (definition sync, then
 * the menu constructor); recomputing in between would let a non-deterministic script desync the two.
 */
public final class TradeOfferResolver {

	private TradeOfferResolver() {
	}

	public static List<Holder<TradeOffer>> resolve(ServerPlayer player, YoukaiEntity entity, List<Holder<TradeOffer>> originals) {
		if (!GLEvents.TRADE.hasListeners()) {
			return originals;
		}

		var cached = ServerOfferCache.lastResolved(player, entity.getType());
		if (cached != null) {
			return cached;
		}

		TradeOfferList views = new TradeOfferList();
		for (var holder : originals) {
			views.add(TradeOfferView.fromOriginal(holder, views));
		}

		try {
			GLEvents.TRADE.post(ScriptType.SERVER, new GLTradeEventJS(player, entity, views));
		} catch (Throwable t) {
			NitoriJS.LOGGER.error("NitoriJS: GL.trade listener failed for {}", entity.getType(), t);
		}

		List<Holder<TradeOffer>> result = new ArrayList<>(views.size());
		Map<ResourceLocation, ManagedOfferHolder> managed = new HashMap<>();
		for (var view : views) {
			if (view.isRemoved()) {
				continue;
			}
			if (!matchesConditions(view, player, entity)) {
				continue;
			}
			if (!view.isModified() && view.getOriginal() != null) {
				result.add(view.getOriginal());
				continue;
			}
			if (!view.isValid()) {
				NitoriJS.LOGGER.warn("NitoriJS: dropping invalid script offer '{}' for {} (needs a result and at least one input)",
						view.getId(), entity.getType());
				continue;
			}
			String emptyIngredient = firstEmptyIngredient(view);
			if (emptyIngredient != null) {
				// An offer whose ingredient has no items can never be traded; showing it would produce a
				// dead board entry (NeoForge renders such an empty tag as a "Empty Tag: <id>" barrier).
				NitoriJS.LOGGER.warn("NitoriJS: dropping script offer '{}' for {}: ingredient '{}' has no items"
						+ " (empty item tag — check the tag id for this game version)", view.getId(), entity.getType(), emptyIngredient);
				continue;
			}
			ResourceLocation id;
			try {
				String characterPath = OfferId.characterPath(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
				String scriptId = view.getRawScriptId() != null ? view.getRawScriptId() : view.getId();
				id = OfferId.of(player.getUUID(), characterPath, scriptId);
			} catch (Exception ex) {
				NitoriJS.LOGGER.error("NitoriJS: script produced an invalid offer id '{}', dropping it", view.getId());
				continue;
			}
			if (managed.containsKey(id)) {
				// Two scripts (or two addOffer calls) produced the same synthetic id. The id is the
				// stock key and the click-resolution key, so keeping both would make the later entry
				// shadow the earlier one on every lookup; keep the first and make the conflict visible.
				NitoriJS.LOGGER.warn("NitoriJS: duplicate script offer id '{}' for {}; keeping the first entry"
						+ " and dropping the later one (give the second offer a distinct id)", id, entity.getType());
				continue;
			}
			if ("PROCESSING".equals(view.getKind()) && !view.getExtraOutputs().isEmpty()) {
				// The shop grid has one result cell per offer; multi-output is only meaningful for
				// TRADE/BUYING (where NitoriJS pays the extras after settlement). A processing offer
				// is a crafting recipe and must have exactly one result item stack.
				NitoriJS.LOGGER.warn("NitoriJS: PROCESSING offer '{}' has {} extra outputs; keeping only"
						+ " the first (processing supports one output stack)", view.getId(),
						view.getExtraOutputs().size());
				view.keepFirstOutputOnly();
			}
			ManagedOfferHolder holder = ServerOfferCache.holder(player, id, view.toOffer());
			MultiOutputs.register(holder.value(), view.getExtraOutputs());
			managed.put(id, holder);
			result.add(holder);
		}
		ServerOfferCache.replace(player, managed);
		ServerOfferCache.rememberResolved(player, entity.getType(), result);
		return result;
	}

	/** Returns the first ingredient of the offer that has no items, or {@code null} when all are usable. */
	private static String firstEmptyIngredient(TradeOfferView view) {
		for (var input : view.getInputs()) {
			var ingredient = input.getIngredient();
			if (ingredient == null || TradeSpecParser.hasNoItems(ingredient)) {
				if (input.getText() != null && !input.getText().isEmpty()) {
					return input.getText();
				}
				try {
					// NeoForge names the placeholder stack of an empty tag "Empty Tag: <tag id>".
					var items = ingredient == null ? new ItemStack[0] : ingredient.getItems();
					if (items.length > 0 && !items[0].isEmpty()) {
						return items[0].getHoverName().getString();
					}
				} catch (Throwable ignored) {
					// fall through to the generic label
				}
				return "<empty ingredient>";
			}
		}
		return null;
	}

	private static boolean matchesConditions(TradeOfferView view, ServerPlayer player, YoukaiEntity entity) {
		if (view.getConditions().isEmpty()) {
			return true;
		}
		try {
			for (var condition : view.getConditions()) {
				if (!condition.test(player, entity)) {
					return false;
				}
			}
			return true;
		} catch (Throwable t) {
			NitoriJS.LOGGER.error("NitoriJS: condition of offer '{}' failed, hiding it", view.getId(), t);
			return false;
		}
	}

}
