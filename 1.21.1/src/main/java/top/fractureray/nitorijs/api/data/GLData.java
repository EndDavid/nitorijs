package top.fractureray.nitorijs.api.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.latvian.mods.kubejs.generator.KubeDataGenerator;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Static-data authoring facade for KubeJS server scripts.
 *
 * <p>Bound by the NitoriJS plugin as the {@code GLData} class object for {@code server_scripts} only,
 * so every method is {@code public static} and stateless. The intended call site is the KubeJS 2101
 * data generation event ({@code dev.latvian.mods.kubejs.generator.KubeDataGenerator}):
 *
 * <pre>{@code
 * ServerEvents.generateData('after_mods', event => {
 *     GLData.quest(event, 'nitorijs:marisa/errand', { ... });
 * });
 * }</pre>
 *
 * <p>Emitters write JSON into the KubeJS virtual data pack of that stage. Two families exist:
 * <ul>
 *   <li><b>datapack registries</b> ({@code dialog}, {@code dialog_starter}, {@code quest}, {@code trade})
 *       — loaded by {@code RegistryDataLoader} at world/server load. These entries are real registry
 *       objects: visible to JEI's {@code gensokyolegacy:trade}/{@code quest} categories, to
 *       {@code /gensokyo}, and to other mods' datapack tooling. {@code /reload} does not rebuild
 *       datapack registries, so an added/changed registry entry takes effect on the next world load
 *       (on 1.21.1 it may also be reloaded on {@code /reload} for non-builtin registries).</li>
 *   <li><b>NeoForge data maps</b> ({@code gift_data}, {@code gift_preference}, {@code gift_dialog},
 *       {@code default_dialog}, {@code character_config}, {@code structure_config}, {@code party_food},
 *       {@code party_taste}, {@code bed_data}, {@code donation_box}, {@code morichika_offer}) — read by
 *       NeoForge's {@code DataMapLoader}, so they take effect on {@code /reload}. GensokyoLegacy
 *       registers each map as {@code gensokyolegacy:<name>}, and NeoForge derives the data-map id from
 *       the file namespace; the emitter therefore writes
 *       {@code data/gensokyolegacy/data_maps/<registry folder>/<map>.json} and merges every key of a
 *       map into that one file.</li>
 * </ul>
 *
 * <p>Everything is validated before it is written: a malformed entry would otherwise fail the whole
 * datapack registry load at world creation, where the registry id is the only diagnostic. Validation
 * failures throw an {@link IllegalArgumentException} with a message that names the emitter and the
 * offending field; the message is also logged through {@code ConsoleJS.SERVER}.
 *
 * <p>These emitters are the <b>static</b> half of the NitoriJS content API. The runtime half is the
 * {@code GL.trade} event, where scripts mutate the offer board of one player/character. Static offers
 * show up in JEI and are ordinary registry data; runtime offers are dynamic and appear only in the
 * current conversation (see {@code docs/DATA-API.md}).
 *
 * @see "docs/DATA-API.md"
 */
public final class GLData {

	private static final Set<String> GIFT_TYPES = Set.of(
			"TOY", "FOOD", "DRINK", "ALCOHOL", "BOOK", "MAGIC", "COLLECTION", "TOOL", "FROG");

	private static final String GIFT_DATA = "gift_data";
	private static final String GIFT_PREFERENCE = "gift_preference";
	private static final String GIFT_DIALOG = "gift_dialog";
	private static final String DEFAULT_DIALOG = "default_dialog";
	private static final String CHARACTER_CONFIG = "character_config";
	private static final String STRUCTURE_CONFIG = "structure_config";
	private static final String PARTY_FOOD = "party_food";
	private static final String PARTY_TASTE = "party_taste";
	private static final String BED_DATA = "bed_data";
	private static final String DONATION_BOX = "donation_box";
	private static final String MORICHIKA_OFFER = "morichika_offer";

	/** Sensible runtime default when a script does not name a gift cooldown: the value GL content uses. */
	private static final int GIFT_DEFAULT_COOLDOWN = 1000;

	/** Defaults for the per-character respawn/despawn numbers, matching the mod's generated data. */
	private static final int DEFAULT_DISCARD_TIME = 6000;
	private static final int DEFAULT_RESPAWN_TIME = 12000;
	private static final int DEFAULT_WANDER_RADIUS = 12;
	private static final int DEFAULT_NO_PLAYER_VANISH_TIME = 30;

	/** Defaults for the behavioural half of {@code party_taste}; thresholds are required. */
	private static final int DEFAULT_FULFILLMENT = 20;
	private static final int DEFAULT_HUNGRY_SEAT = 60;
	private static final int DEFAULT_FULL_SEAT = 160;
	private static final double DEFAULT_LEAVE_CHANCE = 0.05;
	private static final double DEFAULT_REP_GAIN = 0.05;
	private static final double DEFAULT_REP_BONUS = 0.5;

	private GLData() {
	}

	// ================================================================== trade (registry)

	/**
	 * Writes any number of trade offers.
	 *
	 * @param specs a JS array of spec objects, a JSON array, a single spec object, or an object with an
	 *              {@code offers: [...]} array. Each spec needs its own {@code id}.
	 */
	public static void tradeOffers(KubeDataGenerator event, JsonElement specs) {
		ScriptJson.requireEvent(event);
		if (specs == null || specs.isJsonNull()) {
			throw ScriptJson.fail("tradeOffers: specs are missing");
		}
		if (specs.isJsonArray()) {
			for (JsonElement element : specs.getAsJsonArray()) {
				tradeOffer(event, element);
			}
			return;
		}
		JsonObject object = ScriptJson.object(specs, "tradeOffers");
		JsonElement offers = object.get("offers");
		if (offers != null && offers.isJsonArray()) {
			for (JsonElement element : offers.getAsJsonArray()) {
				tradeOffer(event, element);
			}
			return;
		}
		tradeOffer(event, object);
	}

	/**
	 * Writes one trade offer into {@code gensokyolegacy:trade}.
	 *
	 * <p>Accepts the friendlier script shape documented in {@code docs/DATA-API.md} and converts it to
	 * the codec shape; {@code output}/{@code inputs} may be strings, {@link net.minecraft.world.item.ItemStack}s
	 * or item objects, and {@code coin} is an input shorthand. See {@link StaticTrade} for the rules.
	 */
	public static void tradeOffer(KubeDataGenerator event, JsonElement spec) {
		ScriptJson.requireEvent(event);
		StaticTrade.Parsed parsed = StaticTrade.parse(spec);
		DataFiles.registry(event, "trade", parsed.id(), parsed.offer());
	}

	// ================================================================== dialog / quest (registries)

	/**
	 * Writes one dialog into {@code gensokyolegacy:dialog}. Only needed for dialogs that must be
	 * addressed by id from outside a tree — e.g. the three gift reactions named by the
	 * {@code gift_dialog} data map. Ordinary conversations are inlined in their starter/quest.
	 *
	 * <p>Required: {@code text} (a lang key, not a literal), {@code options} (array of option objects,
	 * each with a {@code type}). Optional: {@code animations} (array of {@code YoukaiAnim} trigger ids,
	 * e.g. {@code dialog_talk_01}, {@code dialog_agree}).
	 */
	public static void dialog(KubeDataGenerator event, String id, JsonObject dialog) {
		ScriptJson.requireEvent(event);
		ResourceLocation key = ScriptJson.rl(id, "dialog id");
		JsonObject source = ScriptJson.object(dialog, "dialog '" + key + "'");
		JsonObject out = new JsonObject();
		out.addProperty("text", ScriptJson.requireString(source, "text", "dialog '" + key + "'"));
		JsonArray options = ScriptJson.requireArray(source, "options", "dialog '" + key + "'");
		validateTypedArray(options, "dialog '" + key + "' options");
		out.add("options", ScriptJson.copy(options));
		JsonArray animations = ScriptJson.optArray(source, "animations");
		if (animations != null) {
			for (String animation : ScriptJson.stringList(animations, "dialog '" + key + "' animations")) {
				if (animation.isBlank()) {
					throw ScriptJson.fail("dialog '" + key + "' has a blank animation trigger");
				}
			}
			out.add("animations", ScriptJson.copy(animations));
		}
		DataFiles.registry(event, "dialog", key, out);
	}

	/**
	 * Writes one chat topic into {@code gensokyolegacy:dialog_starter}.
	 *
	 * <p>Required: {@code character}, {@code dialog}. Optional: {@code conditions} (default {@code []}),
	 * {@code text} (the player's starter line; optional for an {@code override} chat), {@code weight}
	 * (default 1; conventions: 1 greeting, 30 misc, 100 info, 1000 item-driven), {@code override}
	 * (takes over the conversation instead of joining the weighted topic roll).
	 */
	public static void dialogStarter(KubeDataGenerator event, String id, JsonObject starter) {
		ScriptJson.requireEvent(event);
		ResourceLocation key = ScriptJson.rl(id, "dialog_starter id");
		JsonObject source = ScriptJson.object(starter, "dialog_starter '" + key + "'");
		JsonObject out = new JsonObject();
		out.addProperty("character", ScriptJson.entity(
				ScriptJson.requireString(source, "character", "dialog_starter '" + key + "'"),
				"dialog_starter '" + key + "' character").toString());
		out.add("conditions", ScriptJson.conditionArray(source.get("conditions"), "dialog_starter '" + key + "'"));
		String text = ScriptJson.optString(source, "text");
		if (text != null) {
			out.addProperty("text", text);
		}
		out.add("dialog", dialogBodyValue(source.get("dialog"), "dialog_starter '" + key + "' dialog"));
		if (source.has("weight")) {
			int weight = ScriptJson.optInt(source, "weight", 1);
			if (weight < 0) {
				throw ScriptJson.fail("dialog_starter '" + key + "' weight must not be negative, got " + weight);
			}
			out.addProperty("weight", weight);
		}
		if (source.has("override")) {
			out.addProperty("override", ScriptJson.optBool(source, "override", false));
		}
		DataFiles.registry(event, "dialog_starter", key, out);
	}

	/**
	 * Writes one quest into {@code gensokyolegacy:quest}.
	 *
	 * <p>Required: {@code character}, {@code title}, {@code description}, {@code requirements} (map of
	 * key → requirement object), {@code rewards} (array of reward objects), and the three dialogs
	 * {@code initialDialog}, {@code followUpDialog}, {@code completionDialog} (option objects; not dialog ids).
	 * Optional: {@code conditions} (default {@code []}), {@code recurrence: {cooldown: ticks}} — present
	 * means repeatable, absent means one-time.
	 */
	public static void quest(KubeDataGenerator event, String id, JsonObject quest) {
		ScriptJson.requireEvent(event);
		ResourceLocation key = ScriptJson.rl(id, "quest id");
		JsonObject source = ScriptJson.object(quest, "quest '" + key + "'");
		JsonObject out = new JsonObject();
		out.addProperty("character", ScriptJson.entity(
				ScriptJson.requireString(source, "character", "quest '" + key + "'"),
				"quest '" + key + "' character").toString());
		out.add("conditions", ScriptJson.conditionArray(source.get("conditions"), "quest '" + key + "'"));
		out.addProperty("title", ScriptJson.requireString(source, "title", "quest '" + key + "'"));
		out.addProperty("description", ScriptJson.requireString(source, "description", "quest '" + key + "'"));
		JsonObject recurrence = ScriptJson.optObject(source, "recurrence", null);
		if (recurrence != null) {
			int cooldown = ScriptJson.requireInt(recurrence, "cooldown", "quest '" + key + "' recurrence");
			if (cooldown < 0) {
				throw ScriptJson.fail("quest '" + key + "' recurrence cooldown must not be negative, got " + cooldown);
			}
			JsonObject normalized = new JsonObject();
			normalized.addProperty("cooldown", cooldown);
			out.add("recurrence", normalized);
		}
		JsonObject requirements = ScriptJson.requireObject(source, "requirements", "quest '" + key + "'");
		validateTypedObjectMap(requirements, "quest '" + key + "' requirements");
		out.add("requirements", ScriptJson.copy(requirements));
		JsonArray rewards = ScriptJson.requireArray(source, "rewards", "quest '" + key + "'");
		validateTypedArray(rewards, "quest '" + key + "' rewards");
		out.add("rewards", ScriptJson.copy(rewards));
		out.add("initialDialog", dialogValue(source.get("initialDialog"), "quest '" + key + "' initialDialog"));
		out.add("followUpDialog", dialogValue(source.get("followUpDialog"), "quest '" + key + "' followUpDialog"));
		out.add("completionDialog", dialogValue(source.get("completionDialog"), "quest '" + key + "' completionDialog"));
		DataFiles.registry(event, "quest", key, out);
	}

	// ================================================================== gift data maps

	/**
	 * Writes one {@code gift_data} entry (what one item is worth to any character greedy for its
	 * category): {@code favor} (required), {@code cooldown} (default 1000), {@code type} (required,
	 * one of {@code TOY}, {@code FOOD}, {@code DRINK}, {@code ALCOHOL}, {@code BOOK}, {@code MAGIC},
	 * {@code COLLECTION}, {@code TOOL}, {@code FROG}).
	 */
	public static void giftData(KubeDataGenerator event, String itemId, JsonObject value) {
		ScriptJson.requireEvent(event);
		ResourceLocation item = ScriptJson.item(itemId, "gift_data key");
		JsonObject source = ScriptJson.object(value, "gift_data '" + item + "'");
		int favor = ScriptJson.requireInt(source, "favor", "gift_data '" + item + "'");
		int cooldown = ScriptJson.optInt(source, "cooldown", GIFT_DEFAULT_COOLDOWN);
		if (favor < 0) {
			throw ScriptJson.fail("gift_data '" + item + "' favor must not be negative, got " + favor);
		}
		if (cooldown < 0) {
			throw ScriptJson.fail("gift_data '" + item + "' cooldown must not be negative, got " + cooldown);
		}
		JsonObject out = new JsonObject();
		out.addProperty("favor", favor);
		out.addProperty("cooldown", cooldown);
		out.addProperty("type", giftType(ScriptJson.requireString(source, "type", "gift_data '" + item + "'"), item.toString()));
		DataFiles.dataMap(event, GIFT_DATA, item, out);
	}

	/**
	 * Writes one {@code gift_preference} entry (a character's opinion): {@code preference} maps a
	 * {@link dev.xkmc.gensokyolegacy.content.item.gift.GiftType} name to a factor, {@code override} maps
	 * one item id to a factor that wins outright. Both default to {@code {}}. 1.0 is neutral, &gt; 1 is
	 * liked, 0 is a refusal.
	 */
	public static void giftPreference(KubeDataGenerator event, String characterId, JsonObject value) {
		ScriptJson.requireEvent(event);
		ResourceLocation character = ScriptJson.entity(characterId, "gift_preference key");
		JsonObject source = ScriptJson.object(value, "gift_preference '" + character + "'");
		JsonObject rawPreference = ScriptJson.optObject(source, "preference", new JsonObject());
		JsonObject preference = new JsonObject();
		for (Map.Entry<String, JsonElement> entry : rawPreference.entrySet()) {
			String type = entry.getKey().toUpperCase(Locale.ROOT);
			if (!GIFT_TYPES.contains(type)) {
				throw ScriptJson.fail("gift_preference '" + character + "' has unknown gift type '" + entry.getKey()
						+ "'; expected one of " + GIFT_TYPES);
			}
			requireFactor(entry.getValue(), "gift_preference '" + character + "' preference " + entry.getKey());
			preference.add(type, entry.getValue());
		}
		JsonObject rawOverride = ScriptJson.optObject(source, "override", new JsonObject());
		JsonObject override = new JsonObject();
		for (Map.Entry<String, JsonElement> entry : rawOverride.entrySet()) {
			String item = ScriptJson.item(entry.getKey(), "gift_preference '" + character + "' override key").toString();
			requireFactor(entry.getValue(), "gift_preference '" + character + "' override " + entry.getKey());
			override.add(item, entry.getValue());
		}
		JsonObject out = new JsonObject();
		out.add("preference", preference);
		out.add("override", override);
		DataFiles.dataMap(event, GIFT_PREFERENCE, character, out);
	}

	/**
	 * Writes one {@code gift_dialog} entry: the three reaction dialog ids ({@code like},
	 * {@code neutral}, {@code dislike}, required), the favor {@code threshold} that buys a gift back
	 * (default 0 = she never pays one) and the optional loot table {@code returnTable}.
	 */
	public static void giftDialog(KubeDataGenerator event, String characterId, JsonObject value) {
		ScriptJson.requireEvent(event);
		ResourceLocation character = ScriptJson.entity(characterId, "gift_dialog key");
		JsonObject source = ScriptJson.object(value, "gift_dialog '" + character + "'");
		JsonObject out = new JsonObject();
		out.addProperty("like", dialogRef(ScriptJson.requireString(source, "like", "gift_dialog '" + character + "'"),
				"gift_dialog '" + character + "' like"));
		out.addProperty("neutral", dialogRef(ScriptJson.requireString(source, "neutral", "gift_dialog '" + character + "'"),
				"gift_dialog '" + character + "' neutral"));
		out.addProperty("dislike", dialogRef(ScriptJson.requireString(source, "dislike", "gift_dialog '" + character + "'"),
				"gift_dialog '" + character + "' dislike"));
		int threshold = ScriptJson.optInt(source, "threshold", 0);
		if (threshold < 0) {
			throw ScriptJson.fail("gift_dialog '" + character + "' threshold must not be negative, got " + threshold);
		}
		out.addProperty("threshold", threshold);
		String returnTable = ScriptJson.optString(source, "returnTable");
		if (returnTable == null) {
			if (threshold > 0) {
				throw ScriptJson.fail("gift_dialog '" + character + "' has threshold " + threshold
						+ " but no 'returnTable'; she would owe a gift she cannot roll");
			}
		} else {
			out.addProperty("returnTable", ScriptJson.rl(returnTable,
					"gift_dialog '" + character + "' returnTable").toString());
		}
		DataFiles.dataMap(event, GIFT_DIALOG, character, out);
	}

	// ================================================================== character / home data maps

	/**
	 * Writes one {@code default_dialog} entry: the topic-list labels per context. {@code greeting} is
	 * required; {@code visitGreeting}, {@code partyGreeting} and {@code trade} default to an empty
	 * string, which GL reads as "fall back to the previous context".
	 */
	public static void defaultDialog(KubeDataGenerator event, String characterId, JsonObject value) {
		ScriptJson.requireEvent(event);
		ResourceLocation character = ScriptJson.entity(characterId, "default_dialog key");
		JsonObject source = ScriptJson.object(value, "default_dialog '" + character + "'");
		JsonObject out = new JsonObject();
		out.addProperty("greeting", ScriptJson.requireString(source, "greeting", "default_dialog '" + character + "'"));
		out.addProperty("visitGreeting", orEmpty(ScriptJson.optString(source, "visitGreeting")));
		out.addProperty("partyGreeting", orEmpty(ScriptJson.optString(source, "partyGreeting")));
		out.addProperty("trade", orEmpty(ScriptJson.optString(source, "trade")));
		DataFiles.dataMap(event, DEFAULT_DIALOG, character, out);
	}

	/**
	 * Writes one {@code character_config} entry: {@code structure} (required, a structure id),
	 * plus {@code discardTime} (6000), {@code respawnTime} (12000), {@code wanderRadius} (12) and
	 * {@code noPlayerVanishTime} (30).
	 */
	public static void characterConfig(KubeDataGenerator event, String characterId, JsonObject value) {
		ScriptJson.requireEvent(event);
		ResourceLocation character = ScriptJson.entity(characterId, "character_config key");
		JsonObject source = ScriptJson.object(value, "character_config '" + character + "'");
		JsonObject out = new JsonObject();
		out.addProperty("structure", ScriptJson.rl(
				ScriptJson.requireString(source, "structure", "character_config '" + character + "'"),
				"character_config '" + character + "' structure").toString());
		out.addProperty("discardTime", nonNegative(source, "discardTime", DEFAULT_DISCARD_TIME,
				"character_config '" + character + "'"));
		out.addProperty("respawnTime", nonNegative(source, "respawnTime", DEFAULT_RESPAWN_TIME,
				"character_config '" + character + "'"));
		out.addProperty("wanderRadius", nonNegative(source, "wanderRadius", DEFAULT_WANDER_RADIUS,
				"character_config '" + character + "'"));
		out.addProperty("noPlayerVanishTime", nonNegative(source, "noPlayerVanishTime", DEFAULT_NO_PLAYER_VANISH_TIME,
				"character_config '" + character + "'"));
		DataFiles.dataMap(event, CHARACTER_CONFIG, character, out);
	}

	/**
	 * Writes one {@code structure_config} entry for a home structure: {@code entities} (required),
	 * {@code house} (required, list of {@code [minX,minY,minZ,maxX,maxY,maxZ]} boxes), {@code interior}
	 * (required, the room/node graph), plus optional {@code visitors}
	 * ({@code {entityId: {chance, minStay, maxStay}}}), {@code rooms}, {@code outsideBlock},
	 * {@code primaryFix} and {@code wouldFix}.
	 *
	 * <p>This is the most intricate data map in the mod; {@code tools/checkconfig.py} in the GL repo
	 * validates a generated config against the structure's {@code .nbt}. Use this emitter to tweak an
	 * existing config (visitors, tags) rather than to author a whole interior graph by hand.
	 */
	public static void structureConfig(KubeDataGenerator event, String structureId, JsonObject value) {
		ScriptJson.requireEvent(event);
		ResourceLocation structure = ScriptJson.rl(structureId, "structure_config key");
		JsonObject source = ScriptJson.object(value, "structure_config '" + structure + "'");
		JsonObject out = new JsonObject();

		JsonArray entities = ScriptJson.requireArray(source, "entities", "structure_config '" + structure + "'");
		JsonArray normalizedEntities = new JsonArray();
		for (String entity : ScriptJson.stringList(entities, "structure_config '" + structure + "' entities")) {
			normalizedEntities.add(ScriptJson.entity(entity,
					"structure_config '" + structure + "' entity").toString());
		}
		out.add("entities", normalizedEntities);

		JsonObject visitors = ScriptJson.optObject(source, "visitors", new JsonObject());
		JsonObject normalizedVisitors = new JsonObject();
		for (Map.Entry<String, JsonElement> entry : visitors.entrySet()) {
			ResourceLocation guest = ScriptJson.entity(entry.getKey(),
					"structure_config '" + structure + "' visitor key");
			if (!entry.getValue().isJsonObject()) {
				throw ScriptJson.fail("structure_config '" + structure + "' visitor '" + entry.getKey()
						+ "' must be an object {chance, minStay, maxStay}");
			}
			JsonObject visit = new JsonObject();
			JsonObject visitSource = entry.getValue().getAsJsonObject();
			double chance = ScriptJson.optDouble(visitSource, "chance", 1.0D);
			if (chance < 0 || chance > 1) {
				throw ScriptJson.fail("structure_config '" + structure + "' visitor '" + entry.getKey()
						+ "' chance must be between 0 and 1, got " + chance);
			}
			int minStay = ScriptJson.optInt(visitSource, "minStay", 2400);
			int maxStay = ScriptJson.optInt(visitSource, "maxStay", Math.max(minStay, 6000));
			if (minStay < 1 || maxStay < minStay) {
				throw ScriptJson.fail("structure_config '" + structure + "' visitor '" + entry.getKey()
						+ "' needs 1 <= minStay <= maxStay");
			}
			visit.addProperty("chance", chance);
			visit.addProperty("minStay", minStay);
			visit.addProperty("maxStay", maxStay);
			normalizedVisitors.add(guest.toString(), visit);
		}
		out.add("visitors", normalizedVisitors);

		JsonArray house = ScriptJson.requireArray(source, "house", "structure_config '" + structure + "'");
		out.add("house", validateBoundBoxes(house, "structure_config '" + structure + "' house"));
		JsonArray rooms = ScriptJson.optArray(source, "rooms");
		out.add("rooms", rooms == null ? new JsonArray()
				: validateBoundBoxes(rooms, "structure_config '" + structure + "' rooms"));
		out.add("interior", ScriptJson.copy(
				ScriptJson.requireObject(source, "interior", "structure_config '" + structure + "'")));

		copyOptionalId(source, out, "outsideBlock", structure, "outsideBlock");
		copyOptionalId(source, out, "primaryFix", structure, "primaryFix");
		copyOptionalId(source, out, "wouldFix", structure, "wouldFix");
		DataFiles.dataMap(event, STRUCTURE_CONFIG, structure, out);
	}

	// ================================================================== party data maps

	/** Writes one {@code party_food} entry: {@code appeal} (the serving's value at a party table). */
	public static void partyFood(KubeDataGenerator event, String blockId, JsonObject value) {
		ScriptJson.requireEvent(event);
		ResourceLocation block = ScriptJson.block(blockId, "party_food key");
		JsonObject source = ScriptJson.object(value, "party_food '" + block + "'");
		int appeal = ScriptJson.requireInt(source, "appeal", "party_food '" + block + "'");
		if (appeal < 0) {
			throw ScriptJson.fail("party_food '" + block + "' appeal must not be negative, got " + appeal);
		}
		JsonObject out = new JsonObject();
		out.addProperty("appeal", appeal);
		DataFiles.dataMap(event, PARTY_FOOD, block, out);
	}

	/**
	 * Writes one {@code party_taste} entry. The data map is the party eligibility list: a character
	 * with no entry never attends.
	 *
	 * <p>Required: {@code weight}, {@code minReputation}, {@code minAppeal}. Defaults for the rest:
	 * {@code maxReputation} = {@code minReputation}, {@code repBonus} = 0.5, {@code maxAppeal} =
	 * {@code minAppeal}, {@code fulfillment} = 20, {@code hungrySeat} = 60, {@code fullSeat} = 160,
	 * {@code leaveChance} = 0.05, {@code repGain} = 0.05.
	 */
	public static void partyTaste(KubeDataGenerator event, String entityId, JsonObject value) {
		ScriptJson.requireEvent(event);
		ResourceLocation entity = ScriptJson.entity(entityId, "party_taste key");
		JsonObject source = ScriptJson.object(value, "party_taste '" + entity + "'");
		int weight = ScriptJson.requireInt(source, "weight", "party_taste '" + entity + "'");
		int minReputation = ScriptJson.requireInt(source, "minReputation", "party_taste '" + entity + "'");
		int minAppeal = ScriptJson.requireInt(source, "minAppeal", "party_taste '" + entity + "'");
		int maxReputation = Math.max(minReputation,
				ScriptJson.optInt(source, "maxReputation", minReputation));
		int maxAppeal = Math.max(minAppeal, ScriptJson.optInt(source, "maxAppeal", minAppeal));
		int fulfillment = Math.max(1, ScriptJson.optInt(source, "fulfillment", DEFAULT_FULFILLMENT));
		int hungrySeat = Math.max(1, ScriptJson.optInt(source, "hungrySeat", DEFAULT_HUNGRY_SEAT));
		int fullSeat = Math.max(1, ScriptJson.optInt(source, "fullSeat", DEFAULT_FULL_SEAT));
		double leaveChance = ScriptJson.optDouble(source, "leaveChance", DEFAULT_LEAVE_CHANCE);
		double repGain = ScriptJson.optDouble(source, "repGain", DEFAULT_REP_GAIN);
		double repBonus = ScriptJson.optDouble(source, "repBonus", DEFAULT_REP_BONUS);
		if (weight < 0) {
			throw ScriptJson.fail("party_taste '" + entity + "' weight must not be negative, got " + weight);
		}
		requireUnitInterval(leaveChance, "party_taste '" + entity + "' leaveChance");
		requireUnitInterval(repGain, "party_taste '" + entity + "' repGain");
		if (repBonus < 0) {
			throw ScriptJson.fail("party_taste '" + entity + "' repBonus must not be negative, got " + repBonus);
		}
		JsonObject out = new JsonObject();
		out.addProperty("weight", weight);
		out.addProperty("minReputation", minReputation);
		out.addProperty("maxReputation", maxReputation);
		out.addProperty("repBonus", repBonus);
		out.addProperty("minAppeal", minAppeal);
		out.addProperty("maxAppeal", maxAppeal);
		out.addProperty("fulfillment", fulfillment);
		out.addProperty("hungrySeat", hungrySeat);
		out.addProperty("fullSeat", fullSeat);
		out.addProperty("leaveChance", leaveChance);
		out.addProperty("repGain", repGain);
		DataFiles.dataMap(event, PARTY_TASTE, entity, out);
	}

	/**
	 * Writes one guest's {@code party_gift} loot table. GensokyoLegacy rolls
	 * {@code <entity namespace>:party_gift/<entity path>} when a guest leaves after a party; a loot
	 * table is a datapack resource, not a data map, so it refreshes with {@code /reload}.
	 *
	 * <p>On 1.21.1 the file is written to {@code data/<entity namespace>/loot_table/party_gift/<entity path>.json}
	 * (the folder is singular {@code loot_table}, and the namespace must be the guest entity's, not
	 * the addon's).
	 *
	 * <p>Spec: {@code {tiers: [{min, max?, bundle?, gifts: [{item|tag, weight?}]}]}}. Bands must be
	 * ascending and must not overlap; an omitted/{@code 0} {@code max} is the open-ended top band.
	 * A normal tier gives one item (like GL's own tables); {@code bundle: true} makes every gift in
	 * that tier drop together (NitoriJS's PartyGiftMixin handles the extra stacks). A tag entry is
	 * expanded by the loot system.
	 */
	public static void partyGift(KubeDataGenerator event, String entityId, JsonElement spec) {
		ScriptJson.requireEvent(event);
		ResourceLocation entity = ScriptJson.entity(entityId, "party_gift entity");
		JsonObject source = ScriptJson.object(spec, "party_gift '" + entity + "'");
		ResourceLocation table = ResourceLocation.fromNamespaceAndPath(
				entity.getNamespace(), "party_gift/" + entity.getPath());
		DataFiles.lootTable(event, table, partyGiftTable(source, table));
	}

	/**
	 * Writes the fallback {@code gensokyolegacy:party_gift/default} table used by every party guest
	 * without a table of her own. Same spec as {@link #partyGift}.
	 */
	public static void partyGiftDefault(KubeDataGenerator event, JsonElement spec) {
		ScriptJson.requireEvent(event);
		JsonObject source = ScriptJson.object(spec, "party_gift default");
		ResourceLocation table = ResourceLocation.fromNamespaceAndPath("gensokyolegacy", "party_gift/default");
		DataFiles.lootTable(event, table, partyGiftTable(source, table));
	}

	private static JsonObject partyGiftTable(JsonObject source, ResourceLocation table) {
		String what = "party_gift '" + table + "'";
		JsonArray tiers = ScriptJson.requireArray(source, "tiers", what);
		if (tiers.isEmpty()) {
			throw ScriptJson.fail(what + " needs at least one tier");
		}
		JsonArray pools = new JsonArray();
		int nextMin = 0;
		boolean open = false;
		for (int i = 0; i < tiers.size(); i++) {
			String tierName = what + " tier #" + (i + 1);
			JsonObject tier = ScriptJson.object(tiers.get(i), tierName);
			int min = ScriptJson.requireInt(tier, "min", tierName);
			if (min < 0) {
				throw ScriptJson.fail(tierName + " min must not be negative, got " + min);
			}
			if (open) {
				throw ScriptJson.fail(tierName + " appears after an open-ended tier; only the last tier may omit max");
			}
			if (min < nextMin) {
				throw ScriptJson.fail(tierName + " overlaps the previous tier (min " + min + " < " + nextMin + ")");
			}
			int max = ScriptJson.optInt(tier, "max", 0);
			if (max < 0) {
				throw ScriptJson.fail(tierName + " max must be 0 (open) or positive, got " + max);
			}
			if (max > 0 && max <= min) {
				throw ScriptJson.fail(tierName + " needs max > min, got min=" + min + ", max=" + max);
			}
			JsonArray gifts = ScriptJson.requireArray(tier, "gifts", tierName);
			if (gifts.isEmpty()) {
				throw ScriptJson.fail(tierName + " needs at least one gift");
			}
			boolean bundle = ScriptJson.optBool(tier, "bundle", false);
			JsonArray entries = new JsonArray();
			for (int j = 0; j < gifts.size(); j++) {
				String giftName = tierName + " gift #" + (j + 1);
				JsonObject gift = ScriptJson.object(gifts.get(j), giftName);
				int weight = ScriptJson.optInt(gift, "weight", 1);
				if (weight < 1) {
					throw ScriptJson.fail(giftName + " weight must be at least 1, got " + weight);
				}
				JsonObject entry = new JsonObject();
				String item = ScriptJson.optString(gift, "item");
				String tag = ScriptJson.optString(gift, "tag");
				if ((item == null) == (tag == null)) {
					throw ScriptJson.fail(giftName + " needs exactly one of 'item' or 'tag'");
				}
				if (item != null) {
					entry.addProperty("type", "minecraft:item");
					entry.addProperty("name", ScriptJson.item(item, giftName).toString());
				} else {
					entry.addProperty("type", "minecraft:tag");
					entry.addProperty("name", ScriptJson.stripTagHash(tag, giftName));
					entry.addProperty("expand", true);
				}
				entry.addProperty("weight", weight);
				entries.add(entry);
			}
			if (bundle) {
				// Bundle tier: every listed gift is a separate pool with the same appeal band, so the
				// loot roll yields all of them and PartyGiftMixin drops the whole bundle.
				for (var entry : entries) {
					JsonArray single = new JsonArray();
					single.add(entry.deepCopy());
					pools.add(partyGiftPool(single, min, max));
				}
			} else {
				pools.add(partyGiftPool(entries, min, max));
			}
			if (max == 0) {
				open = true;
			} else {
				nextMin = max;
			}
		}
		JsonObject out = new JsonObject();
		out.addProperty("type", "minecraft:advancement_reward");
		out.add("pools", pools);
		return out;
	}

	private static JsonObject partyGiftPool(JsonArray entries, int min, int max) {
		JsonObject pool = new JsonObject();
		pool.addProperty("rolls", 1.0D);
		pool.addProperty("bonus_rolls", 0.0D);
		JsonArray conditions = new JsonArray();
		JsonObject condition = new JsonObject();
		condition.addProperty("condition", "gensokyolegacy:appeal_consumed");
		condition.addProperty("min", min);
		condition.addProperty("max", max);
		condition.addProperty("invert", false);
		conditions.add(condition);
		pool.add("conditions", conditions);
		pool.add("entries", entries);
		return pool;
	}

	// ================================================================== block data maps

	/** Writes one {@code bed_data} entry: the Yōkai bed block → the character entity type it belongs to. */
	public static void bedData(KubeDataGenerator event, String blockId, JsonObject value) {
		ScriptJson.requireEvent(event);
		ResourceLocation block = ScriptJson.block(blockId, "bed_data key");
		JsonObject source = ScriptJson.object(value, "bed_data '" + block + "'");
		JsonObject out = new JsonObject();
		out.addProperty("type", ScriptJson.entity(
				ScriptJson.requireString(source, "type", "bed_data '" + block + "'"),
				"bed_data '" + block + "' type").toString());
		DataFiles.dataMap(event, BED_DATA, block, out);
	}

	/**
	 * Writes one {@code donation_box} entry: {@code structure} (required) plus the weighted effect list
	 * {@code effects: [{effect, level, weight}]} (each required; {@code level} is 1-based).
	 */
	public static void donationBox(KubeDataGenerator event, String blockId, JsonObject value) {
		ScriptJson.requireEvent(event);
		ResourceLocation block = ScriptJson.block(blockId, "donation_box key");
		JsonObject source = ScriptJson.object(value, "donation_box '" + block + "'");
		JsonObject out = new JsonObject();
		out.addProperty("structure", ScriptJson.rl(
				ScriptJson.requireString(source, "structure", "donation_box '" + block + "'"),
				"donation_box '" + block + "' structure").toString());
		JsonArray effects = ScriptJson.requireArray(source, "effects", "donation_box '" + block + "'");
		if (effects.isEmpty()) {
			throw ScriptJson.fail("donation_box '" + block + "' needs at least one effect");
		}
		JsonArray normalizedEffects = new JsonArray();
		for (JsonElement element : effects) {
			if (!element.isJsonObject()) {
				throw ScriptJson.fail("donation_box '" + block + "' effects must be objects {effect, level, weight}");
			}
			JsonObject effectSource = element.getAsJsonObject();
			JsonObject effect = new JsonObject();
			effect.addProperty("effect", ScriptJson.mobEffect(
					ScriptJson.requireString(effectSource, "effect", "donation_box '" + block + "' effect"),
					"donation_box '" + block + "' effect").toString());
			int level = ScriptJson.optInt(effectSource, "level", 1);
			int effectWeight = ScriptJson.optInt(effectSource, "weight", 1);
			if (level < 1) {
				throw ScriptJson.fail("donation_box '" + block + "' effect level must be at least 1, got " + level);
			}
			if (effectWeight < 0) {
				throw ScriptJson.fail("donation_box '" + block + "' effect weight must not be negative, got " + effectWeight);
			}
			effect.addProperty("level", level);
			effect.addProperty("weight", effectWeight);
			normalizedEffects.add(effect);
		}
		out.add("effects", normalizedEffects);
		DataFiles.dataMap(event, DONATION_BOX, block, out);
	}

	/**
	 * Writes one {@code morichika_offer} entry: the shelf price and stock band of one item, i.e.
	 * {@code minPrice}, {@code maxPrice}, {@code minStock}, {@code maxStock} (all required). Items
	 * without an entry are sold at stock 1, price 1.
	 */
	public static void morichikaOffer(KubeDataGenerator event, String itemId, JsonObject value) {
		ScriptJson.requireEvent(event);
		ResourceLocation item = ScriptJson.item(itemId, "morichika_offer key");
		JsonObject source = ScriptJson.object(value, "morichika_offer '" + item + "'");
		int minPrice = ScriptJson.requireInt(source, "minPrice", "morichika_offer '" + item + "'");
		int maxPrice = ScriptJson.requireInt(source, "maxPrice", "morichika_offer '" + item + "'");
		int minStock = ScriptJson.requireInt(source, "minStock", "morichika_offer '" + item + "'");
		int maxStock = ScriptJson.requireInt(source, "maxStock", "morichika_offer '" + item + "'");
		if (minPrice < 0 || maxPrice < minPrice) {
			throw ScriptJson.fail("morichika_offer '" + item + "' needs 0 <= minPrice <= maxPrice");
		}
		if (minStock < 1 || maxStock < minStock) {
			throw ScriptJson.fail("morichika_offer '" + item + "' needs 1 <= minStock <= maxStock");
		}
		JsonObject out = new JsonObject();
		out.addProperty("minPrice", minPrice);
		out.addProperty("maxPrice", maxPrice);
		out.addProperty("minStock", minStock);
		out.addProperty("maxStock", maxStock);
		DataFiles.dataMap(event, MORICHIKA_OFFER, item, out);
	}

	// ================================================================== generic data map

	/**
	 * Writes a single entry into any data map, without per-map schema validation. Use the typed
	 * emitters above for the maps they cover; this is the escape hatch for a map added by a future
	 * GensokyoLegacy version (or by another mod).
	 *
	 * @param mapName known GensokyoLegacy map name (e.g. {@code "gift_data"}), or an explicit
	 *                {@code "<registry folder>/<map name>"} such as {@code "item/my_map"} for a map
	 *                this class does not know about yet
	 * @param id      the map key as a registry id (item/block/entity/structure depending on the map)
	 * @param value   the map value object
	 */
	public static void dataMap(KubeDataGenerator event, String mapName, String id, JsonObject value) {
		ScriptJson.requireEvent(event);
		if (mapName == null || !mapName.matches("[a-z0-9_]+(/[a-z0-9_]+)*")) {
			throw ScriptJson.fail("dataMap: map name must be lowercase [a-z0-9_] or "
					+ "'<registry folder>/<map name>', got '" + mapName + "'");
		}
		ResourceLocation key = ScriptJson.rl(id, "dataMap key");
		JsonObject object = ScriptJson.object(value, "dataMap '" + mapName + "' value");
		DataFiles.dataMap(event, mapName, key, object);
	}

	// ================================================================== helpers

	/**
	 * A {@code DialogOption}: an inline option object with a {@code type} (what a quest's
	 * {@code initialDialog}/{@code followUpDialog}/{@code completionDialog} are). The option codec has
	 * no registry-reference form, so a bare string is rejected here rather than at load time.
	 */
	private static JsonElement dialogValue(JsonElement element, String what) {
		if (element == null || element.isJsonNull()) {
			throw ScriptJson.fail(what + " is missing (an option object)");
		}
		if (!element.isJsonObject()) {
			throw ScriptJson.fail(what + " must be an option object with a 'type' "
					+ "(quest dialogs cannot be dialog registry ids)");
		}
		validateTypedObject(element.getAsJsonObject(), what);
		return ScriptJson.copy(element);
	}

	/**
	 * A {@code Dialog} body: {@code {text, options, animations?}}, or the id of one in the
	 * {@code dialog} registry. What {@code dialog_starter.dialog} holds, as opposed to the option
	 * objects a quest names.
	 */
	private static JsonElement dialogBodyValue(JsonElement element, String what) {
		if (element == null || element.isJsonNull()) {
			throw ScriptJson.fail(what + " is missing (a dialog object or a dialog id)");
		}
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
			return new JsonPrimitive(ScriptJson.rl(element.getAsString(), what).toString());
		}
		if (!element.isJsonObject()) {
			throw ScriptJson.fail(what + " must be a dialog object or a dialog id string");
		}
		JsonObject body = element.getAsJsonObject();
		JsonElement text = body.get("text");
		if (text == null || !text.isJsonPrimitive() || !text.getAsJsonPrimitive().isString()) {
			throw ScriptJson.fail(what + " needs a 'text' lang key");
		}
		JsonElement options = body.get("options");
		if (options == null || !options.isJsonArray()) {
			throw ScriptJson.fail(what + " needs an 'options' array");
		}
		validateTypedArray(options.getAsJsonArray(), what + " options");
		return ScriptJson.copy(body);
	}

	private static String dialogRef(String raw, String what) {
		return ScriptJson.rl(raw, what).toString();
	}

	private static void validateTypedObject(JsonObject object, String what) {
		String type = ScriptJson.optString(object, "type");
		if (type == null || type.isEmpty()) {
			throw ScriptJson.fail(what + " is missing its 'type'");
		}
		ScriptJson.rl(type, what + " type");
	}

	private static void validateTypedArray(JsonArray array, String what) {
		for (JsonElement element : array) {
			if (element == null || !element.isJsonObject()) {
				throw ScriptJson.fail(what + " must contain objects with a 'type'");
			}
			validateTypedObject(element.getAsJsonObject(), what);
		}
	}

	private static void validateTypedObjectMap(JsonObject map, String what) {
		for (Map.Entry<String, JsonElement> entry : map.entrySet()) {
			if (entry.getKey().isBlank()) {
				throw ScriptJson.fail(what + " has a blank key");
			}
			if (!entry.getValue().isJsonObject()) {
				throw ScriptJson.fail(what + " entry '" + entry.getKey() + "' must be an object with a 'type'");
			}
			validateTypedObject(entry.getValue().getAsJsonObject(), what + " entry '" + entry.getKey() + "'");
		}
	}

	private static String orEmpty(String value) {
		return value == null ? "" : value;
	}

	private static void requireFactor(JsonElement element, String what) {
		if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
			throw ScriptJson.fail(what + " must be a number");
		}
		double factor = element.getAsDouble();
		if (Double.isNaN(factor) || Double.isInfinite(factor) || factor < 0) {
			throw ScriptJson.fail(what + " must be a non-negative finite number, got " + factor);
		}
	}

	private static String giftType(String raw, String what) {
		String type = raw.trim().toUpperCase(Locale.ROOT);
		if (!GIFT_TYPES.contains(type)) {
			throw ScriptJson.fail(what + " has unknown gift type '" + raw + "'; expected one of " + GIFT_TYPES);
		}
		return type;
	}

	private static int nonNegative(JsonObject source, String key, int fallback, String what) {
		int value = ScriptJson.optInt(source, key, fallback);
		if (value < 0) {
			throw ScriptJson.fail(what + " '" + key + "' must not be negative, got " + value);
		}
		return value;
	}

	private static void requireUnitInterval(double value, String what) {
		if (Double.isNaN(value) || value < 0 || value > 1) {
			throw ScriptJson.fail(what + " must be between 0 and 1, got " + value);
		}
	}

	private static JsonArray validateBoundBoxes(JsonArray boxes, String what) {
		JsonArray ans = new JsonArray();
		for (JsonElement element : boxes) {
			if (element == null || !element.isJsonArray()) {
				throw ScriptJson.fail(what + " must contain [minX,minY,minZ,maxX,maxY,maxZ] arrays");
			}
			JsonArray box = element.getAsJsonArray();
			if (box.size() != 6) {
				throw ScriptJson.fail(what + " box must have exactly 6 numbers, got " + box.size());
			}
			JsonArray normalized = new JsonArray();
			for (int i = 0; i < 6; i++) {
				JsonElement value = box.get(i);
				if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
					throw ScriptJson.fail(what + " box entries must be numbers");
				}
				normalized.add(ScriptJson.number(value.getAsNumber()));
			}
			ans.add(normalized);
		}
		return ans;
	}

	private static void copyOptionalId(JsonObject source, JsonObject target, String key,
									   ResourceLocation owner, String what) {
		String raw = ScriptJson.optString(source, key);
		if (raw != null) {
			target.addProperty(key, ScriptJson.rl(raw, "structure_config '" + owner + "' " + what).toString());
		}
	}
}
