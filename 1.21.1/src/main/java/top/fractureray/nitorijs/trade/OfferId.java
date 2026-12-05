package top.fractureray.nitorijs.trade;

import dev.xkmc.gensokyolegacy.content.rpg.core.CodecRegistry;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * Synthetic offer ids for script-defined and script-modified offers.
 *
 * <p>Format: {@code nitorijs:dynamic/<player uuid>/<character path>/<script id>}. The id is the
 * stock key ({@code TradeAttachment.data} is a {@code ResourceLocation -> TradeData} map), so it must
 * stay stable across resolver runs for stock to persist. The player UUID is part of the id because
 * scripts may price an offer per player; it makes every managed id globally unique, which in turn
 * lets the registry-lookup hook resolve an id without knowing which player is asking.
 *
 * <p>Ids are always forced into the {@code nitorijs} namespace so a script can never shadow a real
 * registry entry accidentally.
 *
 * <p>1.21.1 note: the synthetic {@link ResourceKey} is built from {@code CodecRegistry.TRADE.key()}
 * (the actually registered {@code gensokyolegacy:trade} registry), <b>not</b> from
 * {@code CodecRegistry.Keys.TRADE} — that constant is wrong in GL 1.21.1 (it points at
 * {@code gensokyolegacy:trade_offer}, which no registry or datapack file uses).
 */
public final class OfferId {

	public static final String NAMESPACE = "nitorijs";
	public static final String PREFIX = "dynamic/";

	private OfferId() {
	}

	public static ResourceKey<TradeOffer> keyOf(ResourceLocation id) {
		return ResourceKey.create(CodecRegistry.TRADE.key(), id);
	}

	public static ResourceLocation of(UUID player, String characterPath, String scriptId) {
		return ResourceLocation.fromNamespaceAndPath(NAMESPACE,
				PREFIX + sanitize(player.toString()) + "/" + sanitize(characterPath) + "/" + sanitizeScript(scriptId));
	}

	public static String characterPath(ResourceLocation entityType) {
		return entityType.getPath();
	}

	/** Whether an id belongs to the given player's dynamic namespace (used to clean caches on logout). */
	public static boolean belongsTo(ResourceLocation id, UUID player) {
		return NAMESPACE.equals(id.getNamespace())
				&& id.getPath().startsWith(PREFIX + player + "/");
	}

	private static String sanitize(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = Character.toLowerCase(s.charAt(i));
			sb.append(Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '/' ? c : '_');
		}
		return sb.toString();
	}

	/**
	 * Script ids may already be namespaced (or contain arbitrary text); keep only the path part and
	 * normalise separators so the resulting id is a valid resource path.
	 */
	private static String sanitizeScript(String scriptId) {
		String s = scriptId;
		int colon = s.indexOf(':');
		if (colon >= 0) {
			s = s.substring(colon + 1);
		}
		s = sanitize(s);
		while (s.startsWith("/")) {
			s = s.substring(1);
		}
		if (s.isEmpty()) {
			s = "offer";
		}
		return s;
	}

}
