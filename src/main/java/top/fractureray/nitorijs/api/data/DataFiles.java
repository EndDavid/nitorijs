package top.fractureray.nitorijs.api.data;

import com.google.gson.JsonObject;
import dev.latvian.mods.kubejs.script.data.DataPackEventJS;
import net.minecraft.resources.ResourceLocation;

import java.util.Set;

/**
 * Resource-path rules for the two kinds of JSON {@link GLData} emits.
 *
 * <p>Paths are the part most likely to be copied wrong, so they live in one place:
 * <ul>
 *   <li>datapack registries: {@code data/<id namespace>/gensokyolegacy/<registry dir>/<id path>.json}
 *       (the registry id is {@code gensokyolegacy:<dir>}, so the folder name is the registry
 *       namespace, not the entry namespace);</li>
 *   <li>l2library data maps: {@code data/nitorijs/gensokyolegacy_config/<map name>/<key namespace>/<key path>.json}.
 *       The file namespace must be a loaded mod id (or {@code _}-prefixed) or l2library silently skips
 *       the file, which is why it is hardcoded to {@code nitorijs} instead of following the key.</li>
 * </ul>
 *
 * @see "docs/DATA-API.md"
 */
final class DataFiles {

	/** Namespace used for every emitted file; {@code nitorijs} is the addon's own (loaded) mod id. */
	static final String DEFAULT_NAMESPACE = "nitorijs";

	/** Registry namespace shared by all four GensokyoLegacy RPG registries. */
	static final String REGISTRY_ROOT = "gensokyolegacy";

	/** l2library config folder ({@code <packet handler namespace>_config}). */
	static final String DATA_MAP_ROOT = "gensokyolegacy_config";

	/** The four datapack registries this layer can write. */
	static final Set<String> REGISTRY_DIRS = Set.of("dialog", "dialog_starter", "quest", "trade");

	/** Datapack folder for loot tables (1.20.1; singular in newer versions). */
	static final String LOOT_TABLE_ROOT = "loot_tables";

	private DataFiles() {
	}

	/**
	 * Writes one datapack-registry entry.
	 *
	 * <p>Entry ids are validated by the caller; a malformed path would fail the whole registry load,
	 * so the id rules are enforced in {@link ScriptJson#rl(String, String)} before this runs.
	 */
	static ResourceLocation registry(DataPackEventJS event, String dir, ResourceLocation id, JsonObject json) {
		if (!REGISTRY_DIRS.contains(dir)) {
			throw ScriptJson.fail("internal: unknown registry directory '" + dir + "'");
		}
		ResourceLocation file = new ResourceLocation(
				id.getNamespace(), REGISTRY_ROOT + "/" + dir + "/" + id.getPath());
		event.addJson(file, json);
		ScriptJson.debug("GLData: wrote datapack registry entry {} -> data/{}", id, file);
		return file;
	}

	/**
	 * Writes one l2library data-map entry. Every call gets its own file keyed by the map entry id, so
	 * two emitters never overwrite each other's map values; re-emitting the same key rewrites the same
	 * file, and {@code MAP_OVERWRITE} makes the last write win by key.
	 */
	static ResourceLocation dataMap(DataPackEventJS event, String mapName, ResourceLocation key, JsonObject value) {
		String path = DATA_MAP_ROOT + "/" + mapName + "/" + key.getNamespace() + "/" + key.getPath();
		JsonObject payload = new JsonObject();
		JsonObject values = new JsonObject();
		values.add(key.toString(), ScriptJson.copy(value));
		payload.add("values", values);
		ResourceLocation file = new ResourceLocation(DEFAULT_NAMESPACE, path);
		event.addJson(file, payload);
		ScriptJson.debug("GLData: wrote data map {} entry {} -> data/{}", mapName, key, file);
		return file;
	}

	/**
	 * Writes one loot table, e.g. a {@code party_gift} ladder. Loot tables are ordinary datapack
	 * resources, not registries or l2 data maps: the file id keeps the table's own namespace and the
	 * path is {@code loot_tables/<table path>.json}. GensokyoLegacy looks party gift tables up under
	 * the guest entity's namespace ({@code <entity ns>:party_gift/<entity path>}), so the caller must
	 * pass the table id in that namespace.
	 */
	static ResourceLocation lootTable(DataPackEventJS event, ResourceLocation tableId, JsonObject json) {
		String path = tableId.getPath();
		if (!path.startsWith("party_gift/")) {
			throw ScriptJson.fail("internal: unsupported loot table root '" + path + "'");
		}
		ResourceLocation file = new ResourceLocation(tableId.getNamespace(), LOOT_TABLE_ROOT + "/" + path);
		event.addJson(file, json);
		ScriptJson.debug("GLData: wrote loot table {} -> data/{}", tableId, file);
		return file;
	}
}
