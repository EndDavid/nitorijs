package top.fractureray.nitorijs.api.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

/**
 * Normalises a script-friendly trade offer into the JSON shape {@code TradeOffer.CODEC} reads.
 *
 * <p>Accepted script shape (every field except {@code id}/{@code character}/{@code output} is optional):
 * <pre>
 * {
 *   id: 'nitorijs:nitori/coal',            // registry path of the offer, required, unique
 *   character: 'gensokyolegacy:kawashiro_nitori',
 *   output: 'minecraft:diamond'            // string, '4x id', Item.of(...) or {item, count}
 *         | Item.of('minecraft:diamond', 3)
 *         | { item: 'minecraft:diamond', count: 3 },
 *   inputs: [ '16x minecraft:coal',        // strings accept 'Nx id' and '#tag'
 *             { item: 'minecraft:iron_ingot', count: 8 },
 *             { tag: '#forge:ingots/iron', count: 4 },
 *             Item.of('minecraft:redstone', 2) ],
 *   coin: 6,                               // shorthand for a gensokyolegacy:coin input
 *   stock: 16,                             // recurrence.maxStock (default 1)
 *   restockTime: 24000,                    // recurrence.restockTime (default 24000)
 *   conditions: [ { type: 'gensokyolegacy:self_reputation', reputation: 50 } ]
 * }
 * </pre>
 *
 * <p>The emitted JSON is the exact 1.21.1 codec shape:
 * {@code {character, conditions, ingredients, recurrence:{maxStock,restockTime}, result:{id,count}}}.
 * The 1.20.1 shape used {@code {id, Count, tag}} for the result; 1.21.1's {@code ItemStack.CODEC}
 * uses a lowercase {@code count} plus a {@code components} patch. Ingredient entries are single
 * {@code {item}} / {@code {tag}} objects ({@code Ingredient.MAP_CODEC_NONEMPTY}), never the old
 * {@code {items:[...]}} form.
 *
 * <p>It is validated here because a malformed trade entry fails the whole {@code trade} datapack
 * registry load at world creation, where the only diagnostic is the registry id.
 *
 * @see "docs/DATA-API.md"
 */
final class StaticTrade {

	/** Default restock interval: one in-game day, the value the mod's own trade content uses. */
	static final int DEFAULT_RESTOCK_TIME = 24000;

	/** Default stock per restock. */
	static final int DEFAULT_STOCK = 1;

	/** The GensokyoLegacy coin item id, kept local so the static layer does not depend on the runtime trade package. */
	private static final ResourceLocation COIN_ID = ResourceLocation.fromNamespaceAndPath("gensokyolegacy", "coin");

	private StaticTrade() {
	}

	/** A parsed offer: the registry id (path selector) plus the codec-shaped JSON. */
	record Parsed(ResourceLocation id, JsonObject offer) {
	}

	static Parsed parse(JsonElement spec) {
		JsonObject source = ScriptJson.object(spec, "trade offer");

		String rawId = ScriptJson.optString(source, "id");
		if (rawId == null) {
			throw ScriptJson.fail("trade offer needs an 'id' (e.g. 'nitorijs:nitori/coal'); "
					+ "it is the registry path and what JEI/commands use to address the offer");
		}
		ResourceLocation id = ScriptJson.rl(rawId, "trade offer id");

		String rawCharacter = ScriptJson.optString(source, "character");
		if (rawCharacter == null) {
			throw ScriptJson.fail("trade offer '" + id + "' is missing 'character' (an entity type id)");
		}
		ResourceLocation character = ScriptJson.entity(rawCharacter, "trade offer '" + id + "' character");

		JsonObject result = ScriptJson.itemStackElement(
				firstPresent(source, "output", "result"), "trade offer '" + id + "' result");

		JsonArray ingredients = buildIngredients(source, id);
		JsonArray conditions = ScriptJson.conditionArray(source.get("conditions"), "trade offer '" + id + "'");
		JsonObject recurrence = buildRecurrence(source, id);

		JsonObject offer = new JsonObject();
		offer.addProperty("character", character.toString());
		offer.add("conditions", conditions);
		offer.add("ingredients", ingredients);
		offer.add("recurrence", recurrence);
		offer.add("result", result);

		if (ingredients.isEmpty()) {
			ScriptJson.warn("trade offer '" + id + "' has no inputs: it hands out '"
					+ result.get("id").getAsString() + "' for free");
		}
		return new Parsed(id, offer);
	}

	private static JsonElement firstPresent(JsonObject source, String... keys) {
		for (String key : keys) {
			JsonElement element = source.get(key);
			if (element != null && !element.isJsonNull()) {
				return element;
			}
		}
		return null;
	}

	private static JsonObject buildRecurrence(JsonObject source, ResourceLocation id) {
		int stock;
		int restockTime;
		JsonElement recurrenceElement = source.get("recurrence");
		if (recurrenceElement != null && !recurrenceElement.isJsonNull()) {
			if (!recurrenceElement.isJsonObject()) {
				throw ScriptJson.fail("trade offer '" + id + "' recurrence must be an object "
						+ "{maxStock, restockTime}");
			}
			JsonObject recurrence = recurrenceElement.getAsJsonObject();
			stock = ScriptJson.requireInt(recurrence, "maxStock", "trade offer '" + id + "' recurrence");
			restockTime = ScriptJson.requireInt(recurrence, "restockTime", "trade offer '" + id + "' recurrence");
		} else {
			stock = ScriptJson.optInt(source, "stock",
					ScriptJson.optInt(source, "maxStock", DEFAULT_STOCK));
			restockTime = ScriptJson.optInt(source, "restockTime", DEFAULT_RESTOCK_TIME);
		}
		if (stock < 1) {
			throw ScriptJson.fail("trade offer '" + id + "' stock must be at least 1, got " + stock);
		}
		if (restockTime < 0) {
			throw ScriptJson.fail("trade offer '" + id + "' restockTime must not be negative, got " + restockTime);
		}
		JsonObject ans = new JsonObject();
		ans.addProperty("maxStock", stock);
		ans.addProperty("restockTime", restockTime);
		return ans;
	}

	private static JsonArray buildIngredients(JsonObject source, ResourceLocation id) {
		JsonArray ans = new JsonArray();
		JsonElement inputs = firstPresent(source, "inputs", "ingredients");
		if (inputs != null) {
			if (inputs.isJsonArray()) {
				for (JsonElement element : inputs.getAsJsonArray()) {
					if (element == null || element.isJsonNull()) {
						continue;
					}
					ans.add(ScriptJson.ingredientElement(element, "trade offer '" + id + "' input"));
				}
			} else {
				ans.add(ScriptJson.ingredientElement(inputs, "trade offer '" + id + "' input"));
			}
		}
		int coin = ScriptJson.optInt(source, "coin", 0);
		if (coin < 0) {
			throw ScriptJson.fail("trade offer '" + id + "' coin must not be negative, got " + coin);
		}
		if (coin > 0) {
			JsonObject coinEntry = new JsonObject();
			coinEntry.addProperty("item", COIN_ID.toString());
			coinEntry.addProperty("count", coin);
			ans.add(coinEntry);
		}
		return ans;
	}
}
