package top.fractureray.nitorijs.net;

import dev.xkmc.gensokyolegacy.content.rpg.core.IngredientEntry;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeRecurrence;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;
import top.fractureray.nitorijs.trade.ClientOfferCache;
import top.fractureray.nitorijs.trade.ManagedOfferHolder;
import top.fractureray.nitorijs.trade.OfferId;
import top.fractureray.nitorijs.trade.ServerOfferCache;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Server → client definition sync for script-defined / modified offers.
 *
 * <p>The wire format is a hand-written DTO instead of {@code TradeOffer.CODEC}: item stacks travel as
 * vanilla {@code ItemStack.OPTIONAL_STREAM_CODEC} and ingredients as the list of candidate stacks
 * ({@link Ingredient#getItems()}); the client only needs them for display and for {@code canTrade}
 * colouring, never for settlement.
 *
 * <p>A packet replaces the whole client cache. The server sends it right before the open-screen
 * packet (see {@code TradeProviderMixin}), so the first rendered frame already has the definitions.
 */
public record SyncedOffersPacket(List<SyncedOffer> offers) implements CustomPacketPayload {

	public static final CustomPacketPayload.Type<SyncedOffersPacket> TYPE =
			new CustomPacketPayload.Type<>(NitoriJSNetwork.id("synced_offers"));

	public static final StreamCodec<RegistryFriendlyByteBuf, SyncedOffersPacket> STREAM_CODEC =
			StreamCodec.of((buf, packet) -> packet.encode(buf), SyncedOffersPacket::decode);

	public static SyncedOffersPacket from(ServerPlayer player) {
		List<SyncedOffer> list = new ArrayList<>();
		for (var entry : ServerOfferCache.of(player).entrySet()) {
			list.add(SyncedOffer.of(entry.getKey(), entry.getValue().value()));
		}
		return new SyncedOffersPacket(list);
	}

	@Override
	public @NotNull CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}

	private void encode(RegistryFriendlyByteBuf buf) {
		buf.writeVarInt(offers.size());
		for (var offer : offers) {
			offer.encode(buf);
		}
	}

	private static SyncedOffersPacket decode(RegistryFriendlyByteBuf buf) {
		int size = buf.readVarInt();
		List<SyncedOffer> list = new ArrayList<>(size);
		for (int i = 0; i < size; i++) {
			list.add(SyncedOffer.decode(buf));
		}
		return new SyncedOffersPacket(list);
	}

	/** Runs on the client main thread. */
	public static void handle(SyncedOffersPacket packet, IPayloadContext context) {
		context.enqueueWork(packet::applyClient);
	}

	private void applyClient() {
		Map<ResourceLocation, ManagedOfferHolder> map = new HashMap<>();
		for (var offer : offers) {
			TradeOffer value = offer.toOffer();
			map.put(offer.id(), new ManagedOfferHolder(OfferId.keyOf(offer.id()), value));
		}
		ClientOfferCache.replace(map);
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
				inputs.add(new SyncedInput(Arrays.asList(items), entry.count(), entry.text().orElse("")));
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

		void encode(RegistryFriendlyByteBuf buf) {
			buf.writeResourceLocation(id);
			buf.writeResourceLocation(character);
			ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, result);
			buf.writeVarInt(maxStock);
			buf.writeVarInt(restockTime);
			buf.writeVarInt(inputs.size());
			for (var input : inputs) {
				input.encode(buf);
			}
		}

		static SyncedOffer decode(RegistryFriendlyByteBuf buf) {
			ResourceLocation id = buf.readResourceLocation();
			ResourceLocation character = buf.readResourceLocation();
			ItemStack result = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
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

		void encode(RegistryFriendlyByteBuf buf) {
			buf.writeVarInt(stacks.size());
			for (var stack : stacks) {
				ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
			}
			buf.writeVarInt(count);
			buf.writeUtf(text);
		}

		static SyncedInput decode(RegistryFriendlyByteBuf buf) {
			int size = buf.readVarInt();
			List<ItemStack> stacks = new ArrayList<>(size);
			for (int i = 0; i < size; i++) {
				stacks.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
			}
			int count = buf.readVarInt();
			String text = buf.readUtf();
			return new SyncedInput(stacks, count, text);
		}

	}

}
