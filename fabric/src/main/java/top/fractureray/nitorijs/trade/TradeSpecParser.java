package top.fractureray.nitorijs.trade;

import dev.latvian.mods.kubejs.item.ItemStackJS;
import dev.latvian.mods.kubejs.item.ingredient.IngredientJS;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns script values into {@link ItemStack}/ {@link Ingredient}. Delegates to KubeJS so the addon
 * accepts exactly the strings and maps KubeJS users already know ({@code 'minecraft:iron_ingot'},
 * {@code '4x minecraft:iron_ingot'}, {@code '#forge:ingots/iron'}, {@code {item, count, nbt}},
 * {@code Item.of(...)}).
 */
public final class TradeSpecParser {

	private static final Pattern COUNT_PREFIX = Pattern.compile("^\\s*(\\d+)\\s*[xX]\\s+(.+)$");
	private static final Pattern COUNT_SUFFIX = Pattern.compile("^(.+?)\\s+[xX]\\s*(\\d+)\\s*$");

	private TradeSpecParser() {
	}

	/** Parses an output/price stack. Supports {@code '2x id'}, {@code 'id x2'} and KubeJS item maps. */
	public static ItemStack stack(Object value) {
		if (value == null) {
			return ItemStack.EMPTY;
		}
		if (value instanceof CharSequence cs) {
			String s = cs.toString().trim();
			Matcher m = COUNT_PREFIX.matcher(s);
			if (m.matches()) {
				ItemStack stack = ItemStackJS.of(m.group(2));
				return stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(Integer.parseInt(m.group(1)));
			}
			m = COUNT_SUFFIX.matcher(s);
			if (m.matches()) {
				ItemStack stack = ItemStackJS.of(m.group(1));
				return stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(Integer.parseInt(m.group(2)));
			}
		}
		return ItemStackJS.of(value);
	}

	/** Parses a bare ingredient (item id, tag, list or KubeJS ingredient map), ignoring any count. */
	public static Ingredient ingredient(Object value) {
		var input = input(value);
		return input == null ? Ingredient.EMPTY : input.getIngredient();
	}

	/** Parses one input entry. Strings may carry a count in either position; maps may use item/tag/count/text. */
	public static OfferInputView input(Object value) {		if (value == null) {
			return null;
		}
		int count = 1;
		String text = null;
		Ingredient ingredient;

		if (value instanceof java.util.Map<?, ?> map) {
			Object itemValue = map.containsKey("item") ? map.get("item")
					: map.containsKey("tag") ? map.get("tag")
					: map.containsKey("ingredient") ? map.get("ingredient")
					: map.containsKey("value") ? map.get("value")
					: map;
			if (itemValue instanceof CharSequence cs && cs.toString().trim().startsWith("#")) {
				ingredient = tag(cs.toString().trim());
			} else {
				ingredient = IngredientJS.of(itemValue);
			}
			Object countValue = map.containsKey("count") ? map.get("count") : map.get("Count");
			if (countValue instanceof Number number) {
				count = Math.max(1, number.intValue());
			}
			Object textValue = map.get("text");
			if (textValue != null) {
				text = textValue.toString();
			}
		} else if (value instanceof CharSequence cs) {
			String s = cs.toString().trim();
			Matcher m = COUNT_PREFIX.matcher(s);
			if (m.matches()) {
				count = Integer.parseInt(m.group(1));
				s = m.group(2);
			} else {
				m = COUNT_SUFFIX.matcher(s);
				if (m.matches()) {
					s = m.group(1);
					count = Integer.parseInt(m.group(2));
				}
			}
			ingredient = s.startsWith("#") ? tag(s) : IngredientJS.of(s);
		} else {
			ingredient = IngredientJS.of(value);
		}

		if (ingredient == Ingredient.EMPTY) {
			return null;
		}
		return new OfferInputView(ingredient, count, text);
	}

	/**
	 * Builds a tag ingredient, translating a Forge-namespace tag that does not exist on the running
	 * loader into its common-tag equivalent.
	 *
	 * <p>Packs are mostly written against Forge, where {@code #forge:ingots/iron} exists; the same item
	 * set is {@code #c:iron_ingots} under the Fabric convention tags of this era. An untranslated Forge
	 * tag is simply empty on Fabric, which used to make the offer impossible to complete and crashed
	 * GL's trade tooltip while naming the ingredient. Translation only kicks in when the Forge tag is
	 * empty and the candidate resolves to at least one item, so behaviour on Forge and on packs that
	 * install a Forge-tag bridge is unchanged.
	 */
	public static Ingredient tag(String spec) {
		Ingredient direct = IngredientJS.of(spec);
		if (direct.getItems().length > 0 || !spec.startsWith("#forge:")) {
			return direct;
		}
		String rest = spec.substring("#forge:".length());
		List<String> candidates = new ArrayList<>(4);
		int slash = rest.lastIndexOf('/');
		if (slash > 0) {
			String category = rest.substring(0, slash);
			String name = rest.substring(slash + 1);
			// Forge orders category first (#forge:ingots/iron); the Fabric convention tags of this era
			// order material first (#c:iron_ingots, #c:redstone_dusts). The newer c:<category>/<name>
			// spelling is tried as well. Single-material categories (gems, tools, ...) are only present
			// as the plural/singular item tag on Fabric (#forge:gems/emerald -> #c:emeralds,
			// #forge:tools/pickaxe -> #c:pickaxes), so those spellings are candidates too.
			candidates.add("#c:" + name + "_" + category);
			candidates.add("#c:" + rest);
			candidates.add("#c:" + name + "s");
			candidates.add("#c:" + name);
		} else {
			candidates.add("#c:" + rest);
			candidates.add("#c:" + rest + "s");
		}
		for (String candidate : candidates) {
			Ingredient translated = IngredientJS.of(candidate);
			if (translated.getItems().length > 0) {
				top.fractureray.nitorijs.NitoriJS.LOGGER.info(
						"NitoriJS: tag '{}' is empty on this loader; using '{}' instead", spec, candidate);
				return translated;
			}
		}
		return direct;
	}

	/** Parses a coin amount price tag from a script value. */
	public static int intValue(Object value, int fallback) {
		if (value instanceof Number number) {
			return number.intValue();
		}
		if (value instanceof CharSequence cs) {
			try {
				return Integer.parseInt(cs.toString().trim());
			} catch (NumberFormatException ignored) {
				return fallback;
			}
		}
		return fallback;
	}

}
