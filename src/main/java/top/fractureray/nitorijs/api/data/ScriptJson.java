package top.fractureray.nitorijs.api.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import dev.latvian.mods.kubejs.script.data.DataPackEventJS;
import dev.latvian.mods.kubejs.util.ConsoleJS;
import dev.latvian.mods.kubejs.util.JsonIO;
import dev.latvian.mods.kubejs.util.ListJS;
import dev.latvian.mods.kubejs.util.MapJS;
import top.fractureray.nitorijs.NitoriJS;
import top.fractureray.nitorijs.trade.TradeSpecParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Script-value to JSON bridge plus the validation helpers shared by every {@link GLData} emitter.
 *
 * <p>Kept package-private on purpose: scripts only ever see {@link GLData}. The class is stateless,
 * which is what keeps a rebuilt virtual data pack on {@code /reload} from carrying stale state.
 *
 * <p>Two different conversions are needed, because KubeJS's own {@code MapJS} / {@code JsonIO} only
 * understand JSON-serialisable values:
 * <ul>
 *   <li>{@link #object(Object, String)} for emitter payloads: nested {@link ItemStack}s become
 *       {@code {id, Count, tag}} objects that the GensokyoLegacy codecs actually read;</li>
 *   <li>{@link #toJson(Object)} for anything else (numbers, arrays, nested maps, conditions).</li>
 * </ul>
 *
 * @see "docs/DATA-API.md"
 */
final class ScriptJson {

	/** Sentinels used in error messages so a script author sees which emitter rejected the value. */
	static final String TAG = "[NitoriJS] GLData: ";

	private ScriptJson() {
	}

	// ------------------------------------------------------------------ errors

	/**
	 * Builds the exception thrown for a malformed emitter call. The message is logged to the KubeJS
	 * server console first, so the author sees it even when the throw is swallowed by the event loop.
	 */
	static RuntimeException fail(String message) {
		String full = TAG + message;
		ConsoleJS console = ConsoleJS.SERVER;
		if (console != null) {
			console.error(full);
		} else {
			NitoriJS.LOGGER.error(full);
		}
		return new IllegalArgumentException(full);
	}

	static void warn(String message) {
		String full = TAG + message;
		ConsoleJS console = ConsoleJS.SERVER;
		if (console != null) {
			console.warn(full);
		} else {
			NitoriJS.LOGGER.warn(full);
		}
	}

	static void debug(String message, Object... args) {
		NitoriJS.LOGGER.debug(message, args);
	}

	// ------------------------------------------------------------------ ids

	/**
	 * Parses an id, defaulting to the {@code nitorijs} namespace and rejecting anything that is not a
	 * valid, lowercase {@link ResourceLocation}. Never silently drops a bad id: a malformed registry
	 * id would fail the whole datapack load later, without a line number.
	 */
	static ResourceLocation rl(String raw, String what) {
		if (raw == null) {
			throw fail(what + " is missing");
		}
		String value = raw.trim();
		if (value.isEmpty()) {
			throw fail(what + " is empty");
		}
		if (value.indexOf(':') < 0) {
			value = DataFiles.DEFAULT_NAMESPACE + ":" + value;
		}
		ResourceLocation id = ResourceLocation.tryParse(value);
		if (id == null) {
			throw fail(what + " is not a valid resource id: '" + raw
					+ "' (expected 'namespace:path', lowercase, characters [a-z0-9/._-])");
		}
		return id;
	}

	static ResourceLocation entity(String raw, String what) {
		ResourceLocation id = rl(raw, what);
		if (!BuiltInRegistries.ENTITY_TYPE.containsKey(id)) {
			throw fail(what + ": unknown entity type '" + id + "'");
		}
		return id;
	}

	static ResourceLocation item(String raw, String what) {
		ResourceLocation id = rl(raw, what);
		if (!BuiltInRegistries.ITEM.containsKey(id)) {
			throw fail(what + ": unknown item '" + id + "'");
		}
		return id;
	}

	static ResourceLocation block(String raw, String what) {
		ResourceLocation id = rl(raw, what);
		if (!BuiltInRegistries.BLOCK.containsKey(id)) {
			throw fail(what + ": unknown block '" + id + "'");
		}
		return id;
	}

	static ResourceLocation mobEffect(String raw, String what) {
		ResourceLocation id = rl(raw, what);
		if (!BuiltInRegistries.MOB_EFFECT.containsKey(id)) {
			throw fail(what + ": unknown mob effect '" + id + "'");
		}
		return id;
	}

	// ------------------------------------------------------------------ JSON conversion

	/**
	 * Deep copy of a script object. Emitters mutate their working copy so the caller's JS object is
	 * never modified by a failed call.
	 */
	static JsonObject object(Object value, String what) {
		if (value == null) {
			throw fail(what + " must not be null");
		}
		if (value instanceof JsonObject json) {
			return copy(json);
		}
		Map<?, ?> map = MapJS.of(value);
		if (map == null) {
			throw fail(what + " must be a JS/JSON object, got " + describe(value));
		}
		return mapToJson(map);
	}

	/** Same conversion, but a missing value is an error instead of being reported as a type problem. */
	static JsonObject requiredObject(Object value, String what) {
		if (value == null) {
			throw fail(what + " is missing");
		}
		return object(value, what);
	}

	static JsonArray array(Object value, String what) {
		if (value == null) {
			throw fail(what + " is missing");
		}
		if (value instanceof JsonArray json) {
			return copy(json);
		}
		List<?> list = ListJS.of(value);
		if (list == null) {
			throw fail(what + " must be a JS/JSON array, got " + describe(value));
		}
		JsonArray ans = new JsonArray();
		for (Object element : list) {
			ans.add(toJson(element));
		}
		return ans;
	}

	static JsonObject mapToJson(Map<?, ?> map) {
		JsonObject ans = new JsonObject();
		for (Map.Entry<?, ?> entry : map.entrySet()) {
			if (entry.getKey() == null) {
				continue;
			}
			ans.add(String.valueOf(entry.getKey()), toJson(entry.getValue()));
		}
		return ans;
	}

	/**
	 * Converts one arbitrary script value to JSON without losing {@link ItemStack}s. KubeJS's own
	 * {@code JsonIO.of} cannot handle a nested {@code ItemStack} (it is not a {@code JsonSerializable}),
	 * which is exactly the case a friendly trade offer hits on {@code output}/{@code inputs}.
	 */
	static JsonElement toJson(Object value) {
		if (value == null) {
			return JsonNull.INSTANCE;
		}
		if (value instanceof JsonElement element) {
			return copy(element);
		}
		if (value instanceof ItemStack stack) {
			return itemStackJson(stack, "item");
		}
		if (value instanceof Map<?, ?> map) {
			return mapToJson(map);
		}
		if (value instanceof Iterable<?> iterable) {
			JsonArray ans = new JsonArray();
			for (Object element : iterable) {
				ans.add(toJson(element));
			}
			return ans;
		}
		if (value.getClass().isArray()) {
			int size = Array.getLength(value);
			JsonArray ans = new JsonArray();
			for (int i = 0; i < size; i++) {
				ans.add(toJson(Array.get(value, i)));
			}
			return ans;
		}
		if (value instanceof CharSequence text) {
			return new JsonPrimitive(text.toString());
		}
		if (value instanceof Boolean bool) {
			return new JsonPrimitive(bool);
		}
		if (value instanceof Number number) {
			return number(number);
		}
		if (value instanceof Character character) {
			return new JsonPrimitive(character);
		}
		if (value instanceof Enum<?> enumValue) {
			return new JsonPrimitive(enumValue.name());
		}
		JsonElement viaKubeJs = JsonIO.of(value);
		if (viaKubeJs != null) {
			return copy(viaKubeJs);
		}
		throw fail("cannot convert a value of type " + describe(value)
				+ " to JSON; use a string, number, boolean, map, array or ItemStack");
	}

	static JsonArray copy(JsonArray source) {
		JsonArray ans = new JsonArray(source.size());
		for (JsonElement element : source) {
			ans.add(copy(element));
		}
		return ans;
	}

	static JsonObject copy(JsonObject source) {
		JsonObject ans = new JsonObject();
		for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
			ans.add(entry.getKey(), copy(entry.getValue()));
		}
		return ans;
	}

	static JsonElement copy(JsonElement source) {
		if (source == null || source.isJsonNull()) {
			return JsonNull.INSTANCE;
		}
		if (source.isJsonObject()) {
			return copy(source.getAsJsonObject());
		}
		if (source.isJsonArray()) {
			return copy(source.getAsJsonArray());
		}
		return source;
	}

	/**
	 * Normalises JS numbers: Rhino hands every number over as a {@code Double}, and a JSON
	 * {@code 24000.0} is a different thing from {@code 24000} to the l2library/config readers. Whole
	 * values in the safe long range are re-emitted as {@code JsonPrimitive(long)}.
	 */
	static JsonPrimitive number(Number value) {
		if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
			return new JsonPrimitive(value);
		}
		double doubleValue = value.doubleValue();
		if (!Double.isNaN(doubleValue) && !Double.isInfinite(doubleValue)
				&& doubleValue == Math.rint(doubleValue)
				&& Math.abs(doubleValue) <= 9.007_199_254_740_992E15D) {
			return new JsonPrimitive((long) doubleValue);
		}
		return new JsonPrimitive(value);
	}

	// ------------------------------------------------------------------ object accessors

	static String optString(JsonObject object, String key) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull()) {
			return null;
		}
		if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
			throw fail("'" + key + "' must be a string");
		}
		return element.getAsString();
	}

	static String requireString(JsonObject object, String key, String what) {
		String value = optString(object, key);
		if (value == null) {
			throw fail(what + " is missing required string '" + key + "'");
		}
		return value;
	}

	static int optInt(JsonObject object, String key, int fallback) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull()) {
			return fallback;
		}
		return asInt(element, key);
	}

	static int requireInt(JsonObject object, String key, String what) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull()) {
			throw fail(what + " is missing required number '" + key + "'");
		}
		return asInt(element, key);
	}

	static int asInt(JsonElement element, String key) {
		if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
			throw fail("'" + key + "' must be a whole number");
		}
		double value = element.getAsDouble();
		if (value != Math.rint(value)) {
			throw fail("'" + key + "' must be a whole number, got " + value);
		}
		if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
			throw fail("'" + key + "' is out of integer range: " + value);
		}
		return (int) value;
	}

	static double optDouble(JsonObject object, String key, double fallback) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull()) {
			return fallback;
		}
		if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
			throw fail("'" + key + "' must be a number");
		}
		return element.getAsDouble();
	}

	static boolean optBool(JsonObject object, String key, boolean fallback) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull()) {
			return fallback;
		}
		if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
			throw fail("'" + key + "' must be a boolean");
		}
		return element.getAsBoolean();
	}

	static JsonObject optObject(JsonObject object, String key, JsonObject fallback) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull()) {
			return fallback;
		}
		if (!element.isJsonObject()) {
			throw fail("'" + key + "' must be an object");
		}
		return element.getAsJsonObject();
	}

	static JsonObject requireObject(JsonObject object, String key, String what) {
		JsonObject value = optObject(object, key, null);
		if (value == null) {
			throw fail(what + " is missing required object '" + key + "'");
		}
		return value;
	}

	static JsonArray optArray(JsonObject object, String key) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull()) {
			return null;
		}
		if (!element.isJsonArray()) {
			throw fail("'" + key + "' must be an array");
		}
		return element.getAsJsonArray();
	}

	static JsonArray requireArray(JsonObject object, String key, String what) {
		JsonArray value = optArray(object, key);
		if (value == null) {
			throw fail(what + " is missing required array '" + key + "'");
		}
		return value;
	}

	// ------------------------------------------------------------------ item stacks

	/**
	 * Encodes an {@link ItemStack} the way GensokyoLegacy's {@code ItemStack.CODEC} fields read it
	 * ({@code id} / {@code Count} / {@code tag}). The codec path is tried first; the manual fallback
	 * covers stacks whose NBT trips the vanilla codec, and keeps {@code id}/{@code Count} at least.
	 */
	static JsonObject itemStackJson(ItemStack stack, String what) {
		if (stack == null || stack.isEmpty()) {
			throw fail(what + ": item stack is empty or could not be resolved");
		}
		Item item = stack.getItem();
		ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
		if (id == null) {
			throw fail(what + ": item has no registry name");
		}
		var encoded = ItemStack.CODEC.encodeStart(JsonOps.INSTANCE, stack);
		if (encoded.result().isPresent() && encoded.result().get().isJsonObject()) {
			JsonObject ans = encoded.result().get().getAsJsonObject();
			if (ans.has("id")) {
				if (!ans.has("Count")) {
					ans.addProperty("Count", stack.getCount());
				}
				return ans;
			}
		}
		JsonObject ans = new JsonObject();
		ans.addProperty("id", id.toString());
		ans.addProperty("Count", stack.getCount());
		CompoundTag tag = stack.getTag();
		if (tag != null && !tag.isEmpty()) {
			try {
				ans.add("tag", NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, tag));
			} catch (Throwable throwable) {
				warn(what + ": could not encode the item NBT of " + id + "; the static JSON keeps only id/Count ("
						+ throwable.getClass().getSimpleName() + ")");
			}
		}
		return ans;
	}

	/**
	 * Normalises a value that names a stack: a string ({@code 'minecraft:coal'}, {@code '4x id'}),
	 * or an object with {@code id}/{@code item} plus {@code Count}/{@code count}. Used for trade
	 * results, which the codec expects in full {@code ItemStack} JSON.
	 */
	static JsonObject itemStackElement(JsonElement element, String what) {
		if (element == null || element.isJsonNull()) {
			throw fail(what + ": item is missing");
		}
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
			return itemStackJson(TradeSpecParser.stack(element.getAsString()), what);
		}
		if (!element.isJsonObject()) {
			throw fail(what + ": must be an item string or an item object");
		}
		JsonObject source = element.getAsJsonObject();
		String rawId = optString(source, "id");
		if (rawId == null) {
			rawId = optString(source, "item");
		}
		if (rawId == null) {
			throw fail(what + ": item object needs an 'id' or 'item' field");
		}
		ResourceLocation id = item(rawId, what);
		int count = optInt(source, "Count", optInt(source, "count", 1));
		if (count < 1 || count > 99) {
			throw fail(what + ": item count must be between 1 and 99, got " + count);
		}
		JsonObject ans = new JsonObject();
		ans.addProperty("id", id.toString());
		ans.addProperty("Count", count);
		JsonElement tag = source.get("tag");
		if (tag != null && tag.isJsonObject()) {
			ans.add("tag", copy(tag));
		}
		return ans;
	}

	/**
	 * Normalises one ingredient entry into the vanilla ingredient JSON that
	 * {@code IngredientEntry.CODEC} reads: {@code {item|tag|items, count, text}}. Static ingredients
	 * cannot carry NBT ({@code IngredientEntry} has no field for it), so an NBT stack is reported
	 * instead of being silently flattened.
	 */
	static JsonObject ingredientElement(JsonElement element, String what) {
		if (element == null || element.isJsonNull()) {
			throw fail(what + ": ingredient is missing");
		}
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
			return ingredientFromString(element.getAsString(), what);
		}
		if (!element.isJsonObject()) {
			throw fail(what + ": ingredient must be an item/tag string or an object");
		}
		JsonObject source = element.getAsJsonObject();
		int count = optInt(source, "count", optInt(source, "Count", 1));
		if (count < 1) {
			throw fail(what + ": ingredient count must be at least 1, got " + count);
		}
		String text = optString(source, "text");
		JsonObject ans = new JsonObject();

		JsonElement tagElement = source.get("tag");
		JsonElement itemElement = source.get("item") != null ? source.get("item")
				: source.get("id") != null ? source.get("id")
				: null;
		JsonElement itemsElement = source.get("items");
		if (tagElement != null && !tagElement.isJsonNull()) {
			if (!tagElement.isJsonPrimitive() || !tagElement.getAsJsonPrimitive().isString()) {
				throw fail(what + ": 'tag' must be a string");
			}
			ans.addProperty("tag", stripTagHash(tagElement.getAsString(), what));
		} else if (itemsElement != null && !itemsElement.isJsonNull()) {
			if (!itemsElement.isJsonArray()) {
				throw fail(what + ": 'items' must be an array");
			}
			JsonArray items = new JsonArray();
			for (JsonElement entry : itemsElement.getAsJsonArray()) {
				items.add(new JsonPrimitive(itemIdOf(entry, what)));
			}
			if (items.isEmpty()) {
				throw fail(what + ": 'items' must not be empty");
			}
			ans.add("items", items);
		} else if (itemElement != null && !itemElement.isJsonNull()) {
			String itemString = itemIdOf(itemElement, what);
			if (itemString.startsWith("#")) {
				ans.addProperty("tag", stripTagHash(itemString, what));
			} else {
				ans.addProperty("item", itemString);
			}
		} else {
			throw fail(what + ": ingredient object needs 'item', 'tag' or 'items'");
		}
		ans.addProperty("count", count);
		if (text != null) {
			ans.addProperty("text", text);
		}
		return ans;
	}

	private static JsonObject ingredientFromString(String raw, String what) {
		String value = raw.trim();
		if (value.isEmpty()) {
			throw fail(what + ": ingredient string is empty");
		}
		int count = 1;
		Matcher prefix = Pattern.compile("^\\s*(\\d+)\\s*[xX]\\s+(.+)$").matcher(value);
		Matcher suffix = Pattern.compile("^(.+?)\\s+[xX]\\s*(\\d+)\\s*$").matcher(value);
		if (prefix.matches()) {
			count = Integer.parseInt(prefix.group(1));
			value = prefix.group(2).trim();
		} else if (suffix.matches()) {
			value = suffix.group(1).trim();
			count = Integer.parseInt(suffix.group(2));
		}
		if (count < 1) {
			throw fail(what + ": ingredient count must be at least 1, got " + count);
		}
		JsonObject ans = new JsonObject();
		if (value.startsWith("#")) {
			ans.addProperty("tag", stripTagHash(value, what));
		} else {
			ans.addProperty("item", item(value, what).toString());
		}
		ans.addProperty("count", count);
		return ans;
	}

	private static String itemIdOf(JsonElement element, String what) {
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
			return item(element.getAsString(), what).toString();
		}
		if (element.isJsonObject()) {
			JsonObject object = element.getAsJsonObject();
			String rawId = optString(object, "id");
			if (rawId == null) {
				rawId = optString(object, "item");
			}
			if (rawId == null) {
				throw fail(what + ": item object needs an 'id' or 'item' field");
			}
			ItemStack stack = TradeSpecParser.stack(rawId);
			if (stack.isEmpty()) {
				throw fail(what + ": unknown item '" + rawId + "'");
			}
			if (stack.hasTag()) {
				throw fail(what + ": static ingredient entries cannot carry item NBT; use an item or tag id");
			}
			return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
		}
		throw fail(what + ": item must be a string or object");
	}

	static String stripTagHash(String raw, String what) {
		String value = raw.trim();
		if (value.startsWith("#")) {
			value = value.substring(1).trim();
		}
		if (value.isEmpty()) {
			throw fail(what + ": empty tag id");
		}
		rl(value, what + " tag");
		return value;
	}

	// ------------------------------------------------------------------ conditions

	/**
	 * Normalises the {@code conditions} list of starters/quests/trades: absent becomes {@code []},
	 * a single object becomes a one-element array, and every entry must be a condition object with a
	 * {@code type}. A bare string cannot be a codec condition, so it is rejected here rather than at
	 * datapack load.
	 */
	static JsonArray conditionArray(JsonElement element, String what) {
		JsonArray ans = new JsonArray();
		if (element == null || element.isJsonNull()) {
			return ans;
		}
		if (element.isJsonObject()) {
			validateCondition(element.getAsJsonObject(), what);
			ans.add(copy(element));
			return ans;
		}
		if (!element.isJsonArray()) {
			throw fail(what + ": conditions must be an array of condition objects or one condition object");
		}
		for (JsonElement entry : element.getAsJsonArray()) {
			if (entry == null || entry.isJsonNull()) {
				continue;
			}
			if (!entry.isJsonObject()) {
				throw fail(what + ": every condition must be an object with a 'type'");
			}
			validateCondition(entry.getAsJsonObject(), what);
			ans.add(copy(entry));
		}
		return ans;
	}

	private static void validateCondition(JsonObject condition, String what) {
		String type = optString(condition, "type");
		if (type == null || type.isEmpty()) {
			throw fail(what + ": condition object is missing its 'type'");
		}
		rl(type, what + " condition type");
	}

	// ------------------------------------------------------------------ misc

	static String describe(Object value) {
		return value == null ? "null" : value.getClass().getName();
	}

	static void requireEvent(DataPackEventJS event) {
		if (event == null) {
			throw fail("the DataPackEventJS event is null; call GLData.* only inside "
					+ "ServerEvents.highPriorityData(event => ...)");
		}
	}

	/** Collects the string members of an array for validation, preserving order. */
	static List<String> stringList(JsonArray array, String what) {
		List<String> ans = new ArrayList<>(array.size());
		for (JsonElement element : array) {
			if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
				throw fail(what + ": expected a string array");
			}
			ans.add(element.getAsString());
		}
		return ans;
	}
}
