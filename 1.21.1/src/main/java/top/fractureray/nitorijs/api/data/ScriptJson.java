package top.fractureray.nitorijs.api.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.latvian.mods.kubejs.generator.KubeDataGenerator;
import dev.latvian.mods.kubejs.script.ConsoleJS;
import top.fractureray.nitorijs.NitoriJS;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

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
 * <p>On KubeJS 2101 the conversion from script values to JSON happens at the Java method boundary:
 * the emitters take {@link JsonElement}/{@link JsonObject} parameters, and KubeJS's built-in
 * {@code JsonObject}/{@code JsonElement} type wrappers ({@code BuiltinKubeJSPlugin#registerTypeWrappers}
 * → {@code JsonUtils}, which see {@code ItemStack} as a {@code JsonSerializable}) do the work. This
 * class therefore only validates/copies/normalises the already-converted JSON tree — in particular it
 * re-emits whole {@code double}s as integers, because Rhino hands every JS number over as a
 * {@code Double} and a JSON {@code 24000.0} is not the same thing as {@code 24000} to some codecs.
 *
 * @see "docs/DATA-API.md"
 */
final class ScriptJson {

	/** Sentinels used in error messages so a script author sees which emitter rejected the value. */
	static final String TAG = "[NitoriJS] GLData: ";

	/** Accepted forms of an item/ingredient string: {@code '4x id'} and {@code 'id x4'}. */
	private static final Pattern COUNT_PREFIX = Pattern.compile("^\\s*(\\d+)\\s*[xX]\\s+(.+)$");
	private static final Pattern COUNT_SUFFIX = Pattern.compile("^(.+?)\\s+[xX]\\s*(\\d+)\\s*$");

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
	 * never modified by a failed call. Whole numbers are normalised here, once, for the whole tree.
	 */
	static JsonObject object(JsonElement value, String what) {
		if (value == null || value.isJsonNull()) {
			throw fail(what + " must not be null");
		}
		if (!value.isJsonObject()) {
			throw fail(what + " must be a JS/JSON object, got " + typeOf(value));
		}
		return copy(value.getAsJsonObject());
	}

	/** Same conversion, but a missing value is an error instead of being reported as a type problem. */
	static JsonObject requiredObject(JsonElement value, String what) {
		if (value == null || value.isJsonNull()) {
			throw fail(what + " is missing");
		}
		return object(value, what);
	}

	static JsonArray array(JsonElement value, String what) {
		if (value == null || value.isJsonNull()) {
			throw fail(what + " is missing");
		}
		if (!value.isJsonArray()) {
			throw fail(what + " must be a JS/JSON array, got " + typeOf(value));
		}
		return copy(value.getAsJsonArray());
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
		JsonPrimitive primitive = source.getAsJsonPrimitive();
		if (primitive.isNumber()) {
			return number(primitive.getAsNumber());
		}
		return primitive;
	}

	/**
	 * Normalises JS numbers: Rhino hands every number over as a {@code Double}, and a JSON
	 * {@code 24000.0} is a different thing from {@code 24000} to the codec readers. Whole values in
	 * the safe long range are re-emitted as {@code JsonPrimitive(long)}.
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
	 * Normalises a value that names an {@code ItemStack} to the 1.21.1 codec JSON
	 * {@code {id, count, components?}}. 1.20.1 used {@code {id, Count, tag}}; 1.21.1's
	 * {@code ItemStack.CODEC} uses a lowercase {@code count} plus a component patch instead of NBT.
	 *
	 * <p>Accepted forms: a string ({@code 'minecraft:coal'}, {@code '4x id'}), an item object with
	 * {@code id}/{@code item} plus {@code count}/{@code Count}, or the codec JSON an
	 * {@code Item.of(...)} already converted to (it passes straight through).
	 */
	static JsonObject itemStackElement(JsonElement element, String what) {
		if (element == null || element.isJsonNull()) {
			throw fail(what + ": item is missing");
		}
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
			return itemStackFromString(element.getAsString(), what);
		}
		if (!element.isJsonObject()) {
			throw fail(what + ": must be an item string or an item object");
		}
		JsonObject source = element.getAsJsonObject();
		if (source.has("tag") && !source.has("components")) {
			throw fail(what + ": 1.21.1 replaced item NBT ('tag') with data components; "
					+ "pass an Item.of(...) stack or a 'components' object instead");
		}
		String rawId = optString(source, "id");
		if (rawId == null) {
			rawId = optString(source, "item");
		}
		if (rawId == null) {
			throw fail(what + ": item object needs an 'id' or 'item' field");
		}
		ResourceLocation id = item(rawId, what);
		int count = optInt(source, "count", optInt(source, "Count", 1));
		if (count < 1 || count > 99) {
			throw fail(what + ": item count must be between 1 and 99, got " + count);
		}
		JsonObject ans = new JsonObject();
		ans.addProperty("id", id.toString());
		ans.addProperty("count", count);
		JsonElement components = source.get("components");
		if (components != null && !components.isJsonNull()) {
			if (!components.isJsonObject()) {
				throw fail(what + ": 'components' must be an object");
			}
			ans.add("components", copy(components));
		}
		return ans;
	}

	private static JsonObject itemStackFromString(String raw, String what) {
		ParsedCount parsed = parseCount(raw, what);
		ResourceLocation id = item(parsed.value(), what);
		JsonObject ans = new JsonObject();
		ans.addProperty("id", id.toString());
		ans.addProperty("count", parsed.count());
		return ans;
	}

	// ------------------------------------------------------------------ ingredients

	/**
	 * Normalises one ingredient entry into the JSON that 1.21.1's {@code IngredientEntry.CODEC} reads
	 * ({@code Ingredient.MAP_CODEC_NONEMPTY} + {@code count} + {@code text}): exactly one of
	 * {@code {"item": "..."}} / {@code {"tag": "..."}}, plus a count. The 1.20.1 {@code {"items":[...]}}
	 * "any-of" form no longer decodes, so it is rejected with an explanatory error instead of being
	 * emitted.
	 *
	 * <p>Static ingredients cannot carry item components ({@code IngredientEntry} has no field for
	 * them), so a component-carrying stack is reported instead of being silently flattened.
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
		if (source.has("type")) {
			throw fail(what + ": custom ingredient types are not supported by the static emitter; "
					+ "use an 'item' or 'tag' id");
		}
		if (source.has("items")) {
			throw fail(what + ": 1.21.1 ingredient JSON cannot express an 'items' list; "
					+ "use a single 'item', a 'tag', or separate trade inputs");
		}
		if (source.has("components")) {
			throw fail(what + ": static ingredient entries cannot carry item components; "
					+ "use an item or tag id");
		}
		int count = optInt(source, "count", optInt(source, "Count", 1));
		if (count < 1) {
			throw fail(what + ": ingredient count must be at least 1, got " + count);
		}
		String text = optString(source, "text");
		JsonObject ans = new JsonObject();

		JsonElement tagElement = source.get("tag");
		JsonElement itemElement = source.get("item") != null ? source.get("item") : source.get("id");
		if (tagElement != null && !tagElement.isJsonNull()) {
			if (!tagElement.isJsonPrimitive() || !tagElement.getAsJsonPrimitive().isString()) {
				throw fail(what + ": 'tag' must be a string");
			}
			ans.addProperty("tag", stripTagHash(tagElement.getAsString(), what));
		} else if (itemElement != null && !itemElement.isJsonNull()) {
			if (!itemElement.isJsonPrimitive() || !itemElement.getAsJsonPrimitive().isString()) {
				throw fail(what + ": 'item' must be an item id string");
			}
			String rawItem = itemElement.getAsString().trim();
			if (rawItem.startsWith("#")) {
				ans.addProperty("tag", stripTagHash(rawItem, what));
			} else {
				ans.addProperty("item", item(rawItem, what).toString());
			}
		} else {
			throw fail(what + ": ingredient object needs 'item' or 'tag'");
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
		ParsedCount parsed = parseCount(value, what);
		JsonObject ans = new JsonObject();
		if (parsed.value().startsWith("#")) {
			ans.addProperty("tag", stripTagHash(parsed.value(), what));
		} else {
			ans.addProperty("item", item(parsed.value(), what).toString());
		}
		ans.addProperty("count", parsed.count());
		return ans;
	}

	/** A parsed {@code 'Nx id'} / {@code 'id xN'} string: the bare id and the count (default 1). */
	private record ParsedCount(String value, int count) {
	}

	private static ParsedCount parseCount(String raw, String what) {
		String value = raw.trim();
		if (value.isEmpty()) {
			throw fail(what + ": id string is empty");
		}
		int count = 1;
		Matcher prefix = COUNT_PREFIX.matcher(value);
		Matcher suffix = COUNT_SUFFIX.matcher(value);
		if (prefix.matches()) {
			count = Integer.parseInt(prefix.group(1));
			value = prefix.group(2).trim();
		} else if (suffix.matches()) {
			value = suffix.group(1).trim();
			count = Integer.parseInt(suffix.group(2));
		}
		if (count < 1) {
			throw fail(what + ": count must be at least 1, got " + count);
		}
		return new ParsedCount(value, count);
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

	private static String typeOf(JsonElement value) {
		if (value == null || value.isJsonNull()) {
			return "null";
		}
		if (value.isJsonArray()) {
			return "an array";
		}
		if (value.isJsonPrimitive()) {
			JsonPrimitive primitive = value.getAsJsonPrimitive();
			if (primitive.isNumber()) {
				return "a number";
			}
			if (primitive.isBoolean()) {
				return "a boolean";
			}
			return "a string";
		}
		return "a value";
	}

	static void requireEvent(KubeDataGenerator event) {
		if (event == null) {
			throw fail("the data generation event is null; call GLData.* only inside "
					+ "ServerEvents.generateData('<stage>', event => ...)");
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
