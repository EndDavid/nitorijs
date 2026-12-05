package top.fractureray.nitorijs.trade;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side definitions pushed by the server for script-defined/modified offers. Replaced as a
 * whole on every sync packet; untouched registry offers never enter it.
 */
public final class ClientOfferCache {

	private static final Map<ResourceLocation, ManagedOfferHolder> BY_ID = new ConcurrentHashMap<>();

	private ClientOfferCache() {
	}

	@Nullable
	public static ManagedOfferHolder find(ResourceLocation id) {
		return BY_ID.get(id);
	}

	public static void replace(Map<ResourceLocation, ManagedOfferHolder> holders) {
		BY_ID.clear();
		BY_ID.putAll(holders);
	}

	public static void clearAll() {
		BY_ID.clear();
	}

}
