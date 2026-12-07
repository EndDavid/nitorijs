package top.fractureray.nitorijs.net;

import net.fabricmc.fabric.api.networking.v1.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import top.fractureray.nitorijs.NitoriJS;
import top.fractureray.nitorijs.trade.ClientOfferCache;
import top.fractureray.nitorijs.trade.ManagedOfferHolder;
import top.fractureray.nitorijs.trade.OfferId;
import top.fractureray.nitorijs.trade.ServerOfferCache;
import dev.xkmc.gensokyolegacy.content.rpg.core.IngredientEntry;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeRecurrence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Server → client definition sync for script-defined / modified offers.
 *
 * <p>The wire format is a hand-written DTO instead of {@code TradeOffer.CODEC}: {@code Ingredient}
 * has no codec in 1.20.1 and {@code IngredientEntry.CODEC} is a {@code Codec.PASSTHROUGH} whose
 * behaviour under {@code NbtOps} is not verified in this workspace. Item stacks travel as their own
 * NBT, ingredients as the list of candidate stacks ({@link Ingredient#getItems()}); the client only
 * needs them for display and for {@code canTrade} colouring, never for settlement.
 *
 * <p>A packet replaces the whole client cache. The server sends it right before the open-screen
 * packet (see {@code TradeProviderMixin}), so the first rendered frame already has the definitions.
 *
 * <p>Fabric transport: this class is a typed {@link FabricPacket}; the channel id is {@link #TYPE}
 * and the client-side receiver is registered in
 * {@code top.fractureray.nitorijs.client.NitoriJSClient}.
 */
public class SyncedOffersPacket implements FabricPacket {

	public static final PacketType<SyncedOffersPacket> TYPE =
			PacketType.create(new ResourceLocation(NitoriJS.MOD_ID, "synced_offers"), SyncedOffersPacket::new);

	private final List<SyncedOffer> offers;

	private SyncedOffersPacket(List<SyncedOffer> offers) {
		this.offers = offers;
	}

	private SyncedOffersPacket(FriendlyByteBuf buf) {
		int size = buf.readVarInt();
		List<SyncedOffer> list = new ArrayList<>(size);
		for (int i = 0; i < size; i++) {
			list.add(SyncedOffer.decode(buf));
		}
		this.offers = list;
	}

	public static SyncedOffersPacket from(ServerPlayer player) {
		List<SyncedOffer> list = new ArrayList<>();
		for (var entry : ServerOfferCache.of(player).entrySet()) {
			list.add(SyncedOffer.of(entry.getKey(), entry.getValue().value()));
		}
		return new SyncedOffersPacket(list);
	}

	@Override
	public void write(FriendlyByteBuf buf) {
		buf.writeVarInt(offers.size());
		for (var offer : offers) {
			offer.encode(buf);
		}
	}

	@Override
	public PacketType<?> getType() {
		return TYPE;
	}

	/** Applies this packet to the client-side cache. Called from the client packet receiver. */
	public void applyClient() {
		Map<ResourceLocation, ManagedOfferHolder> map = new HashMap<>();
		for (var offer : offers) {
			TradeOffer value = offer.toOffer();
			map.put(offer.id(), new ManagedOfferHolder(OfferId.keyOf(offer.id()), value));
		}
		ClientOfferCache.replace(map);
		NitoriJS.LOGGER.info("NitoriJS: synced {} script-defined offers to client", map.size());
	}

	/** One managed offer on the wire. */
	private record SyncedOffer(ResourceLocation id, ResourceLocation character, ItemStack result,
							   int maxStock, int restockTime, List<SyncedInput> inputs) {

		static SyncedOffer of(ResourceLocation id, TradeOffer offer) {
			ResourceLocation character = BuiltInRegistries.ENTITY_TYPE.getKey(offer.character());
			List<SyncedInput> inputs = new ArrayList<>(offer.ingredients().size());
			for (var entry : offer.ingredients()) {
				ItemStack[] items = entry.ingredient().getItems();
				if (items.length == 0) {
					continue;
				}
				inputs.add(new SyncedInput(java.util.Arrays.asList(items), entry.count(), entry.text().orElse("")));
			}
			return new SyncedOffer(id, character, offer.result().copy(),
					offer.recurrence().maxStock(), offer.recurrence().restockTime(), inputs);
		}

		TradeOffer toOffer() {
			EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(character);
			List<IngredientEntry> entries = new ArrayList<>(inputs.size());
			for (var input : inputs) {
				if (input.stacks().isEmpty()) {
					continue;
				}
				Ingredient ingredient = Ingredient.of(input.stacks().toArray(ItemStack[]::new));
				if (ingredient == Ingredient.EMPTY) {
					continue;
				}
				entries.add(new IngredientEntry(ingredient, input.count(),
						input.text().isEmpty() ? Optional.empty() : Optional.of(input.text())));
			}
			return new TradeOffer(type, List.of(), result.copy(), new TradeRecurrence(maxStock, restockTime), entries);
		}

		void encode(FriendlyByteBuf buf) {
			buf.writeResourceLocation(id);
			buf.writeResourceLocation(character);
			buf.writeNbt(result.save(new CompoundTag()));
			buf.writeVarInt(maxStock);
			buf.writeVarInt(restockTime);
			buf.writeVarInt(inputs.size());
			for (var input : inputs) {
				input.encode(buf);
			}
		}

		static SyncedOffer decode(FriendlyByteBuf buf) {
			ResourceLocation id = buf.readResourceLocation();
			ResourceLocation character = buf.readResourceLocation();
			CompoundTag tag = buf.readNbt();
			ItemStack result = tag == null ? ItemStack.EMPTY : ItemStack.of(tag);
			int maxStock = buf.readVarInt();
			int restockTime = buf.readVarInt();
			int size = buf.readVarInt();
			List<SyncedInput> inputs = new ArrayList<>(size);
			for (int i = 0; i < size; i++) {
				inputs.add(SyncedInput.decode(buf));
			}
			return new SyncedOffer(id, character, result, maxStock, restockTime, inputs);
		}

	}

	/** One ingredient on the wire: the candidate stacks plus the required count. */
	private record SyncedInput(List<ItemStack> stacks, int count, String text) {

		void encode(FriendlyByteBuf buf) {
			buf.writeVarInt(stacks.size());
			for (var stack : stacks) {
				buf.writeNbt(stack.save(new CompoundTag()));
			}
			buf.writeVarInt(count);
			buf.writeUtf(text);
		}

		static SyncedInput decode(FriendlyByteBuf buf) {
			int size = buf.readVarInt();
			List<ItemStack> stacks = new ArrayList<>(size);
			for (int i = 0; i < size; i++) {
				CompoundTag tag = buf.readNbt();
				stacks.add(tag == null ? ItemStack.EMPTY : ItemStack.of(tag));
			}
			int count = buf.readVarInt();
			String text = buf.readUtf();
			return new SyncedInput(stacks, count, text);
		}

	}

}
