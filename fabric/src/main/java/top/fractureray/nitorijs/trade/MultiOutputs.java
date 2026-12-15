package top.fractureray.nitorijs.trade;

import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Extra outputs attached to one managed {@link TradeOffer}.
 *
 * <p>GL's {@code TradeOffer.result()} is a single {@link ItemStack}, and its click path gives exactly
 * that one stack. Script offers may declare an {@code outputs: [...]} array; the first stack stays the
 * visible/charged result, and the remaining stacks are registered here and paid out by
 * {@code TradeOfferMixin} right after the vanilla settlement succeeds.
 *
 * <p>The map is keyed by object identity: GL constructs one {@code TradeOffer} per resolver pass and
 * hands that exact instance to the click path, while record equality would merge offers with the same
 * content from different players.
 */
public final class MultiOutputs {

	private static final Map<TradeOffer, List<ItemStack>> EXTRA =
			Collections.synchronizedMap(new IdentityHashMap<>());

	private MultiOutputs() {
	}

	/** Attach (or replace) the extra outputs of one rebuild. Empty lists remove the entry. */
	public static void register(TradeOffer offer, List<ItemStack> extras) {
		if (extras == null || extras.isEmpty()) {
			EXTRA.remove(offer);
			return;
		}
		EXTRA.put(offer, copy(extras));
	}

	public static List<ItemStack> get(TradeOffer offer) {
		List<ItemStack> list = EXTRA.get(offer);
		return list == null ? List.of() : list;
	}

	public static void remove(TradeOffer offer) {
		EXTRA.remove(offer);
	}

	public static void clearAll() {
		EXTRA.clear();
	}

	private static List<ItemStack> copy(List<ItemStack> extras) {
		List<ItemStack> ans = new ArrayList<>(extras.size());
		for (ItemStack stack : extras) {
			if (!stack.isEmpty()) {
				ans.add(stack.copy());
			}
		}
		return List.copyOf(ans);
	}

}
