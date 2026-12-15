package top.fractureray.nitorijs.api.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.latvian.mods.kubejs.generator.KubeDataGenerator;
import dev.latvian.mods.kubejs.script.data.GeneratedData;
import net.minecraft.resources.ResourceLocation;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resource-path rules for the two kinds of JSON {@link GLData} emits, on the KubeJS 2101 data
 * generation event.
 *
 * <p>Paths are the part most likely to be copied wrong, so they live in one place:
 * <ul>
 *   <li>datapack registries: {@code data/<id namespace>/gensokyolegacy/<registry dir>/<id path>.json}
 *       (the registry id is {@code gensokyolegacy:<dir>}, so the folder name is the registry
 *       namespace, not the entry namespace);</li>
 *   <li>NeoForge data maps: {@code data/gensokyolegacy/data_maps/<registry folder>/<map name>.json}.
 *       NeoForge's {@code DataMapLoader} derives the data-map id from the <b>file namespace + file
 *       name</b> ({@code FileToIdConverter#fileToId} keeps the namespace), and GensokyoLegacy's maps
 *       are all registered as {@code gensokyolegacy:<map name>} — so the file namespace must be
 *       {@code gensokyolegacy}, not the addon's own mod id.</li>
 * </ul>
 *
 * @see "docs/DATA-API.md"
 */
final class DataFiles {

	/** Namespace used for datapack-registry files; {@code nitorijs} is the addon's own (loaded) mod id. */
	static final String DEFAULT_NAMESPACE = "nitorijs";

	/** Registry namespace shared by all four GensokyoLegacy RPG registries. */
	static final String REGISTRY_ROOT = "gensokyolegacy";

	/**
	 * Namespace used for data-map files. NeoForge derives the data-map id from the file namespace and
	 * name, so it must be the namespace the map itself is registered under (GensokyoLegacy's mod id).
	 */
	static final String DATA_MAP_NAMESPACE = "gensokyolegacy";

	/** NeoForge data-map root folder inside a data pack ({@code DataMapLoader.PATH}). */
	static final String DATA_MAP_ROOT = "data_maps";

	/** The four datapack registries this layer can write. */
	static final Set<String> REGISTRY_DIRS = Set.of("dialog", "dialog_starter", "quest", "trade");

	/** Datapack folder for loot tables (1.21.1; plural {@code loot_tables} in 1.20.1). */
	static final String LOOT_TABLE_ROOT = "loot_table";

	/**
	 * GensokyoLegacy data-map name → the vanilla registry folder NeoForge looks it up under
	 * ({@code DataMapLoader#getFolderLocation(registryKey.location())}).
	 */
	static final Map<String, String> DATA_MAP_FOLDERS = Map.ofEntries(
			Map.entry("bed_data", "block"),
			Map.entry("donation_box", "block"),
			Map.entry("party_food", "block"),
			Map.entry("character_config", "entity_type"),
			Map.entry("default_dialog", "entity_type"),
			Map.entry("gift_dialog", "entity_type"),
			Map.entry("gift_preference", "entity_type"),
			Map.entry("party_taste", "entity_type"),
			Map.entry("gift_data", "item"),
			Map.entry("morichika_offer", "item"),
			Map.entry("structure_config", "worldgen/structure"));

	private DataFiles() {
	}

	/**
	 * Writes one datapack-registry entry.
	 *
	 * <p>Entry ids are validated by the caller; a malformed path would fail the whole registry load,
	 * so the id rules are enforced in {@link ScriptJson#rl(String, String)} before this runs.
	 */
	static ResourceLocation registry(KubeDataGenerator event, String dir, ResourceLocation id, JsonObject json) {
		if (!REGISTRY_DIRS.contains(dir)) {
			throw ScriptJson.fail("internal: unknown registry directory '" + dir + "'");
		}
		ResourceLocation file = ResourceLocation.fromNamespaceAndPath(
				id.getNamespace(), REGISTRY_ROOT + "/" + dir + "/" + id.getPath());
		event.json(file, json);
		ScriptJson.debug("GLData: wrote datapack registry entry {} -> data/{}.json", id, file);
		return file;
	}

	/**
	 * Writes one data-map entry.
	 *
	 * <p>NeoForge allows <b>one file per (namespace, map)</b>, and the file holds every key of that
	 * map. KubeJS's virtual data pack stores one {@code GeneratedData} per file id and
	 * {@code VirtualResourcePack#add} replaces it, so this method accumulates: every call merges the
	 * new key into the values already written for the same file id (looked up through
	 * {@code KubeDataGenerator#getGenerated}, which also gives free reset semantics — KubeJS clears
	 * the pack before each reload, so a missing entry means "new reload, start empty") and rewrites
	 * the same file with the full {@code {"values": {...}}} payload. Last write wins, and re-emitting
	 * the same key overwrites that key only.
	 *
	 * <p>{@code mapName} is either one of the GensokyoLegacy maps in {@link #DATA_MAP_FOLDERS}, or an
	 * explicit {@code <registry folder>/<map name>} path for a map added by a future GL version.
	 */
	static ResourceLocation dataMap(KubeDataGenerator event, String mapName, ResourceLocation key, JsonObject value) {
		String plainName = mapName;
		String folder;
		int slash = mapName.lastIndexOf('/');
		if (slash >= 0) {
			// Explicit "<registry folder>/<map name>" form (e.g. "item/my_future_map").
			folder = mapName.substring(0, slash);
			plainName = mapName.substring(slash + 1);
			requireFolder(folder);
		} else {
			folder = DATA_MAP_FOLDERS.get(mapName);
			if (folder == null) {
				throw ScriptJson.fail("dataMap: unknown data map '" + mapName + "'; known maps are "
						+ sorted(DATA_MAP_FOLDERS.keySet())
						+ ", or write an explicit '<registry folder>/<map name>' (e.g. 'item/my_map')");
			}
		}
		if (!plainName.matches("[a-z0-9_]+")) {
			throw ScriptJson.fail("dataMap: map name must be lowercase [a-z0-9_], got '" + plainName + "'");
		}
		ResourceLocation file = ResourceLocation.fromNamespaceAndPath(
				DATA_MAP_NAMESPACE, DATA_MAP_ROOT + "/" + folder + "/" + plainName + ".json");
		JsonObject values = existingValues(event, file);
		values.add(key.toString(), ScriptJson.copy(value));
		JsonObject payload = new JsonObject();
		payload.add("values", ScriptJson.copy(values));
		event.json(file, payload);
		// The ResourceLocation already carries the ".json" suffix; do not append it again.
		ScriptJson.debug("GLData: wrote data map {} entry {} -> data/{}", mapName, key, file);
		return file;
	}

	/**
	 * The values object already written to {@code file} during this reload, so a later emitter call
	 * can merge into it instead of replacing the whole file. Empty on the first call (KubeJS resets
	 * the virtual pack before every reload, so {@code getGenerated} returns {@code null} again).
	 */
	private static JsonObject existingValues(KubeDataGenerator event, ResourceLocation file) {
		GeneratedData existing = event.getGenerated(file);
		if (existing == null) {
			return new JsonObject();
		}
		try {
			String text = new String(existing.data().get(), StandardCharsets.UTF_8);
			JsonElement parsed = JsonParser.parseString(text);
			if (parsed.isJsonObject()) {
				JsonElement values = parsed.getAsJsonObject().get("values");
				if (values != null && values.isJsonObject()) {
					return ScriptJson.copy(values.getAsJsonObject());
				}
			}
		} catch (RuntimeException exception) {
			ScriptJson.warn("GLData: could not merge into the existing data map file " + file
					+ "; it will be overwritten (" + exception.getClass().getSimpleName() + ")");
		}
		return new JsonObject();
	}

	/**
	 * Writes one loot table, e.g. a {@code party_gift} ladder. Loot tables are ordinary datapack
	 * resources, not registries or NeoForge data maps: the file id keeps the table's own namespace and
	 * the path is {@code loot_table/<table path>.json} (singular {@code loot_table} in 1.21.1).
	 * GensokyoLegacy looks party gift tables up under the guest entity's namespace
	 * ({@code <entity ns>:party_gift/<entity path>}), so the caller must pass the table id in that
	 * namespace.
	 */
	static ResourceLocation lootTable(KubeDataGenerator event, ResourceLocation tableId, JsonObject json) {
		String path = tableId.getPath();
		if (!path.startsWith("party_gift/")) {
			throw ScriptJson.fail("internal: unsupported loot table root '" + path + "'");
		}
		ResourceLocation file = ResourceLocation.fromNamespaceAndPath(
				tableId.getNamespace(), LOOT_TABLE_ROOT + "/" + path);
		event.json(file, json);
		ScriptJson.debug("GLData: wrote loot table {} -> data/{}.json", tableId, file);
		return file;
	}

	private static void requireFolder(String folder) {
		if (!folder.matches("[a-z0-9_]+(/[a-z0-9_]+)*")) {
			throw ScriptJson.fail("dataMap: registry folder must be lowercase [a-z0-9_/], got '" + folder + "'");
		}
	}

	private static List<String> sorted(Set<String> values) {
		List<String> list = new ArrayList<>(values);
		list.sort(String::compareTo);
		return list;
	}
}
