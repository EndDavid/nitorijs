package top.fractureray.nitorijs.trade;

import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/**
 * The two GensokyoLegacy constants the runtime trade layer needs, looked up by id instead of through
 * {@code GLItems}/{@code GLTagGen}. Referencing those classes would drag Registrate and the whole item
 * registry table into NitoriJS's class loading; the ids below are stable and self-documenting.
 *
 * <p>1.21.1 removed the public {@code new ResourceLocation(ns, path)} constructor, hence
 * {@link ResourceLocation#fromNamespaceAndPath}.
 */
public final class GLRefs {

	public static final ResourceLocation COIN_ID = ResourceLocation.fromNamespaceAndPath("gensokyolegacy", "coin");
	public static final ResourceLocation COIN_STACK_ID = ResourceLocation.fromNamespaceAndPath("gensokyolegacy", "coin_stack");
	public static final TagKey<Item> CURRENCY = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("gensokyolegacy", "currency"));

	private GLRefs() {
	}

	public static Item coin() {
		return BuiltInRegistries.ITEM.get(COIN_ID);
	}

	public static boolean isCoin(Item item) {
		return item == coin();
	}

}
