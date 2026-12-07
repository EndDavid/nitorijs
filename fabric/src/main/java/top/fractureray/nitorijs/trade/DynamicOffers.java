package top.fractureray.nitorijs.trade;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Id -> managed offer resolution that does not need to know which side or player is asking.
 *
 * <p>Managed ids embed the player UUID ({@link OfferId}), so a single global id map is unambiguous.
 * The hook is {@code DatapackRegMixin}: GensokyoLegacy resolves every trade offer id through
 * {@code DatapackReg#get(RegistryAccess, ResourceLocation)} (menu clicks, client price tags and
 * tooltips), so intercepting that one method replaces the previous per-callsite mixins into
 * {@code TradeMenu}/{@code TradeScreen} — those methods are vanilla overrides declared in a mod
 * class, which the Mixin annotation processor cannot map.
 */
public final class DynamicOffers {

	/** Set while a lookup for the offer being clicked runs; read by {@code GL.tradeComplete}. */
	private static final ThreadLocal<ResourceLocation> CURRENT_ID = new ThreadLocal<>();

	private DynamicOffers() {
	}

	@Nullable
	public static ManagedOfferHolder find(ResourceLocation id) {
		ManagedOfferHolder server = ServerOfferCache.findGlobal(id);
		if (server != null) {
			return server;
		}
		return ClientOfferCache.find(id);
	}

	public static void setCurrentId(ResourceLocation id) {
		CURRENT_ID.set(id);
	}

	@Nullable
	public static ResourceLocation currentId() {
		return CURRENT_ID.get();
	}

	public static void clearThreadLocals() {
		CURRENT_ID.remove();
	}

}
