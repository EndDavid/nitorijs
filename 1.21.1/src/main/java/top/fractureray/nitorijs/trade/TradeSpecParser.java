package top.fractureray.nitorijs.trade;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.latvian.mods.rhino.Wrapper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.ItemLike;
import top.fractureray.nitorijs.NitoriJS;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns script values into {@link ItemStack} / {@link Ingredient} / JSON.
 *
 * <p>1.20.1 delegated to KubeJS's old {@code ItemStackJS.of} / {@code IngredientJS.of}, but KubeJS
 * 2101 (MC 1.21.1) removed both classes; the replacements, {@code ItemWrapper.wrap} and
 * {@code IngredientWrapper.wrap}, require a live Rhino {@code Context} that this pure-Java layer does
 * not have. So the parser below covers the documented script shapes directly with vanilla APIs:
 * <ul>
 *   <li>stacks: {@code 'minecraft:iron_ingot'}, {@code '4x id'}, {@code 'id x4'}, an {@link ItemStack}
 *       (e.g. from {@code Item.of(...)}), an {@link Item}/{@link ItemLike}, or a map
 *       {@code {item|id, count|Count, components}};</li>
 *   <li>inputs: the strings above plus {@code '#tag'}, map forms {@code {item: ...}} /
 *       {@code {tag: ...}} / {@code {ingredient: ...}} with optional {@code count} and {@code text}.</li>
 * </ul>
 * 1.21.1 replaced item NBT with data components, so component/NBT syntax inside an item id string is
 * not supported — use {@code Item.of(...)} on the script side, or pass a {@code components} field in
 * the map form (handled through {@link ItemStack#CODEC}).
 */
public final class TradeSpecParser {

	private static final Pattern COUNT_PREFIX = Pattern.compile("^\\s*(\\d+)\\s*[xX]\\s+(.+)$");
	private static final Pattern COUNT_SUFFIX = Pattern.compile("^(.+?)\\s+[xX]\\s*(\\d+)\\s*$");

	/** Tags already reported as empty, so a board rebuild does not spam the log. */
	private static final java.util.Set<String> WARNED_EMPTY_TAGS = java.util.concurrent.ConcurrentHashMap.newKeySet();

	private TradeSpecParser() {
	}

	/**
	 * Whether an ingredient has no items at all. Also returns {@code true} for an empty item tag:
	 * NeoForge 1.21.1 represents those with a synthetic BARRIER stack named "Empty Tag: &lt;tag&gt;",
	 * and {@link Ingredient#hasNoItems()} recognizes that placeholder.
	 */
	public static boolean hasNoItems(Ingredient ingredient) {
		return ingredient == null || ingredient.hasNoItems();
	}

	/** Parses an output/price stack. Supports {@code '2x id'}, {@code 'id x2'}, KubeJS {@code Item.of(...)} and maps. */
	public static ItemStack stack(Object value) {
		Object raw = unwrap(value);
		if (raw == null) {
			return ItemStack.EMPTY;
		}
		if (raw instanceof ItemStack itemStack) {
			return itemStack;
		}
		if (raw instanceof ItemLike itemLike) {
			return itemLike.asItem() == Items.AIR ? ItemStack.EMPTY : new ItemStack(itemLike);
		}
		if (raw instanceof CharSequence cs) {
			String s = cs.toString().trim();
			Matcher m = COUNT_PREFIX.matcher(s);
			if (m.matches()) {
				ItemStack stack = stack(m.group(2));
				return stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(Integer.parseInt(m.group(1)));
			}
			m = COUNT_SUFFIX.matcher(s);
			if (m.matches()) {
				ItemStack stack = stack(m.group(1));
				return stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(Integer.parseInt(m.group(2)));
			}
			return stackOfId(s);
		}
		if (raw instanceof Map<?, ?> map) {
			return stackOfMap(map);
		}
		return ItemStack.EMPTY;
	}

	/** Parses a bare ingredient (item id, tag, list or KubeJS ingredient map), ignoring any count. */
	public static Ingredient ingredient(Object value) {
		var input = input(value);
		return input == null ? Ingredient.EMPTY : input.getIngredient();
	}

	/** Parses one input entry. Strings may carry a count in either position; maps may use item/tag/count/text. */
	public static OfferInputView input(Object value) {
		Object raw = unwrap(value);
		if (raw == null) {
			return null;
		}
		int count = 1;
		String text = null;
		Ingredient ingredient;

		if (raw instanceof Map<?, ?> map) {
			if (map.containsKey("tag")) {
				ingredient = tagIngredient(String.valueOf(unwrap(map.get("tag"))));
			} else {
				Object itemValue = map.containsKey("item") ? map.get("item")
						: map.containsKey("ingredient") ? map.get("ingredient")
						: map.containsKey("value") ? map.get("value")
						: null;
				if (itemValue != null) {
					ingredient = ingredientOf(itemValue);
				} else {
					// Unknown map shape (e.g. a vanilla ingredient codec object): let the codec try it.
					ingredient = Ingredient.EMPTY;
					var parsed = Ingredient.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, json(map));
					if (parsed.result().isPresent()) {
						ingredient = parsed.result().get();
					}
				}
			}
			count = Math.max(1, intValue(firstValue(map, "count", "Count"), 1));
			Object textValue = map.get("text");
			if (textValue != null) {
				text = textValue.toString();
			}
		} else if (raw instanceof CharSequence cs) {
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
			ingredient = ingredientOf(s);
		} else {
			ingredient = ingredientOf(raw);
		}

		if (ingredient == Ingredient.EMPTY || ingredient.isEmpty()) {
			return null;
		}
		return new OfferInputView(ingredient, count, text);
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

	/**
	 * Converts a script value (Rhino leftover / Java map / list / primitive) to a Gson tree.
	 * Replaces KubeJS 1.20.1's {@code JsonIO.of(Object)} (removed in 2101) for the condition JSON.
	 */
	public static JsonElement json(Object value) {
		Object raw = unwrap(value);
		if (raw == null) {
			return JsonNull.INSTANCE;
		}
		if (raw instanceof JsonElement element) {
			return element;
		}
		if (raw instanceof CharSequence cs) {
			return new JsonPrimitive(cs.toString());
		}
		if (raw instanceof Boolean bool) {
			return new JsonPrimitive(bool);
		}
		if (raw instanceof Number number) {
			return new JsonPrimitive(number);
		}
		if (raw instanceof Character character) {
			return new JsonPrimitive(character);
		}
		if (raw instanceof Map<?, ?> map) {
			JsonObject object = new JsonObject();
			for (var entry : map.entrySet()) {
				object.add(String.valueOf(unwrap(entry.getKey())), json(entry.getValue()));
			}
			return object;
		}
		if (raw instanceof Iterable<?> iterable) {
			JsonArray array = new JsonArray();
			for (Object element : iterable) {
				array.add(json(element));
			}
			return array;
		}
		if (raw instanceof Object[] array) {
			JsonArray jsonArray = new JsonArray();
			for (Object element : array) {
				jsonArray.add(json(element));
			}
			return jsonArray;
		}
		return new JsonPrimitive(raw.toString());
	}

	private static ItemStack stackOfId(String s) {
		if (s.isEmpty() || s.equals("-") || s.equals("air") || s.equals("minecraft:air")) {
			return ItemStack.EMPTY;
		}
		ResourceLocation id = ResourceLocation.tryParse(s);
		if (id == null) {
			return ItemStack.EMPTY;
		}
		return BuiltInRegistries.ITEM.getOptional(id).map(Item::getDefaultInstance).orElse(ItemStack.EMPTY);
	}

	private static ItemStack stackOfMap(Map<?, ?> map) {
		Object itemValue = firstValue(map, "item", "id", "value");
		if (itemValue == null) {
			return ItemStack.EMPTY;
		}
		ItemStack base = stack(itemValue);
		if (base.isEmpty()) {
			return ItemStack.EMPTY;
		}
		int count = Math.max(1, intValue(firstValue(map, "count", "Count"), 1));
		JsonElement components = map.containsKey("components") ? json(map.get("components")) : null;
		if (components == null) {
			if (map.containsKey("tag") || map.containsKey("nbt")) {
				NitoriJS.LOGGER.warn("NitoriJS: item NBT ('tag'/'nbt') is no longer supported in 1.21.1 trade specs, use 'components' or Item.of(...)");
			}
			return base.copyWithCount(count);
		}
		// 1.21.1: {id, count, components} is the vanilla ItemStack codec shape.
		JsonObject json = new JsonObject();
		json.addProperty("id", BuiltInRegistries.ITEM.getKey(base.getItem()).toString());
		json.addProperty("count", count);
		json.add("components", components);
		var parsed = ItemStack.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, json);
		if (parsed.result().isPresent()) {
			return parsed.result().get();
		}
		NitoriJS.LOGGER.warn("NitoriJS: could not parse 'components' for '{}': {}", base.getItem(), parsed.error().map(Object::toString).orElse("?"));
		return base.copyWithCount(count);
	}

	private static Ingredient ingredientOf(Object value) {
		Object raw = unwrap(value);
		if (raw == null) {
			return Ingredient.EMPTY;
		}
		if (raw instanceof Ingredient ingredient) {
			return ingredient;
		}
		if (raw instanceof ItemStack stack) {
			return stack.isEmpty() ? Ingredient.EMPTY : Ingredient.of(stack);
		}
		if (raw instanceof ItemLike itemLike) {
			return itemLike.asItem() == Items.AIR ? Ingredient.EMPTY : Ingredient.of(itemLike);
		}
		if (raw instanceof CharSequence cs) {
			String s = cs.toString().trim();
			if (s.isEmpty() || s.equals("-") || s.equals("air") || s.equals("minecraft:air")) {
				return Ingredient.EMPTY;
			}
			if (s.startsWith("#")) {
				return tagIngredient(s);
			}
			ResourceLocation id = ResourceLocation.tryParse(s);
			if (id == null) {
				return Ingredient.EMPTY;
			}
			return BuiltInRegistries.ITEM.getOptional(id).map(item -> Ingredient.of(item)).orElse(Ingredient.EMPTY);
		}
		return Ingredient.EMPTY;
	}

	private static Ingredient tagIngredient(String raw) {
		if (raw == null) {
			return Ingredient.EMPTY;
		}
		String s = raw.trim();
		if (s.startsWith("#")) {
			s = s.substring(1);
		}
		if (s.isEmpty()) {
			return Ingredient.EMPTY;
		}
		ResourceLocation id = ResourceLocation.tryParse(s);
		if (id == null) {
			return Ingredient.EMPTY;
		}
		Ingredient ingredient = Ingredient.of(TagKey.create(Registries.ITEM, id));
		if (ingredient.hasNoItems() && WARNED_EMPTY_TAGS.add(id.toString())) {
			NitoriJS.LOGGER.warn("NitoriJS: item tag '#{}' has no entries in this game version, so offers using it"
					+ " are rejected. NeoForge 1.21.1 keeps the common item tags in the 'c' namespace"
					+ " (e.g. '#c:ingots/iron', '#c:gems/emerald', '#c:gems/diamond'); the Forge 1.20.1"
					+ " 'forge' namespace does not exist here. Use a concrete item id if no common tag fits.", id);
		}
		return ingredient;
	}

	private static Object firstValue(Map<?, ?> map, String... keys) {
		for (String key : keys) {
			if (map.containsKey(key)) {
				return map.get(key);
			}
		}
		return null;
	}

	/** Rhino wraps some values crossing the script boundary; unwrap them before switching on the type. */
	private static Object unwrap(Object value) {
		Object current = value;
		while (current instanceof Wrapper wrapper) {
			current = wrapper.unwrap();
		}
		return current;
	}

}
