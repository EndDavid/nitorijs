package top.fractureray.nitorijs.trade;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import dev.latvian.mods.kubejs.util.JsonIO;
import dev.xkmc.gensokyolegacy.content.rpg.core.CodecRegistry;
import dev.xkmc.gensokyolegacy.content.rpg.core.IngredientEntry;
import dev.xkmc.gensokyolegacy.content.rpg.quest.QuestCondition;
import dev.xkmc.gensokyolegacy.content.rpg.trade.OfferKind;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeRecurrence;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Mutable view of one offer on the board ({@code event.offers[i]} in scripts).
 *
 * <p>Original registry offers start unmodified and are returned unchanged (the original holder is
 * kept) unless a setter was called; script-added offers are always rebuilt into a
 * {@link ManagedOfferHolder}. Mutating a field marks the view modified, which is what the client
 * sync packet uses to decide what to send.
 */
public class TradeOfferView {

	private final String id;
	private final String rawScriptId;
	private final EntityType<?> character;
	private final TradeOfferList owner;
	private final Holder<TradeOffer> original;

	private List<QuestCondition<?>> conditions = List.of();
	private ItemStack output = ItemStack.EMPTY;
	private final List<ItemStack> extraOutputs = new ArrayList<>();
	private List<OfferInputView> inputs = new ArrayList<>();
	private int stock = 1;
	private int restockTime;
	private boolean modified;
	private boolean removed;

	private TradeOfferView(String id, String rawScriptId, EntityType<?> character, TradeOfferList owner, Holder<TradeOffer> original) {
		this.id = id;
		this.rawScriptId = rawScriptId;
		this.character = character;
		this.owner = owner;
		this.original = original;
	}

	public static TradeOfferView fromOriginal(Holder<TradeOffer> holder, TradeOfferList owner) {
		TradeOffer offer = holder.value();
		var view = new TradeOfferView(
				holder.unwrapKey().orElseThrow().location().toString(), null,
				offer.character(), owner, holder);
		view.conditions = offer.conditions();
		view.output = offer.result().copy();
		for (var entry : offer.ingredients()) {
			view.inputs.add(OfferInputView.fromEntry(entry));
		}
		view.stock = offer.recurrence().maxStock();
		view.restockTime = offer.recurrence().restockTime();
		return view;
	}

	public static TradeOfferView fromScript(ServerPlayer player, EntityType<?> character, Map<?, ?> spec, TradeOfferList owner) {
		String characterPath = OfferId.characterPath(BuiltInRegistries.ENTITY_TYPE.getKey(character));
		List<ItemStack> outputs = parseOutputs(spec);
		ItemStack output = outputs.isEmpty() ? ItemStack.EMPTY : outputs.get(0);
		int coin = TradeSpecParser.intValue(spec.get("coin"), 0);
		String rawId = spec.containsKey("id") ? String.valueOf(spec.get("id")) : autoId(outputs, coin);
		var view = new TradeOfferView(OfferId.of(player.getUUID(), characterPath, rawId).toString(), rawId,
				character, owner, null);
		view.output = output;
		for (int i = 1; i < outputs.size(); i++) {
			view.extraOutputs.add(outputs.get(i));
		}
		view.modified = true;

		Object inputsValue = spec.get("inputs");
		if (inputsValue instanceof Iterable<?> iterable) {
			for (var value : iterable) {
				var input = TradeSpecParser.input(value);
				if (input != null) {
					view.inputs.add(input);
				}
			}
		} else if (inputsValue != null) {
			var input = TradeSpecParser.input(inputsValue);
			if (input != null) {
				view.inputs.add(input);
			}
		}
		if (coin > 0) {
			view.addCoinInput(coin);
		}

		Object conditionsValue = spec.get("conditions");
		JsonElement conditionsJson = conditionsValue == null ? null : JsonIO.of(conditionsValue);
		if (conditionsJson != null && !conditionsJson.isJsonNull()) {
			try {
				var ops = RegistryOps.create(JsonOps.INSTANCE, player.serverLevel().registryAccess());
				var result = CodecRegistry.CONDITION.codec().listOf().parse(ops, conditionsJson);
				result.result().ifPresent(list -> view.conditions = List.copyOf(list));
				result.error().ifPresent(err -> top.fractureray.nitorijs.NitoriJS.LOGGER.warn(
						"NitoriJS: bad trade condition list for '{}': {}", view.id, err.message()));
			} catch (Throwable t) {
				top.fractureray.nitorijs.NitoriJS.LOGGER.warn("NitoriJS: could not parse trade conditions for '{}'", view.id, t);
			}
		}

		view.stock = Math.max(0, TradeSpecParser.intValue(spec.get("stock"), 1));
		// GL semantics: restockTime 0 would refill instantly; a script offer that omits it is meant to
		// stay sold out, so the default is "never". Explicit 0 keeps GL's instant-refill behaviour.
		view.restockTime = Math.max(0, TradeSpecParser.intValue(spec.get("restockTime"), Integer.MAX_VALUE));
		return view;
	}

	/**
	 * Reads {@code outputs: [...]} (preferred for multi-output) or the legacy single {@code output}.
	 * The first non-empty stack is GL's visible/charged result; the rest are paid out after settlement.
	 */
	private static List<ItemStack> parseOutputs(Map<?, ?> spec) {
		Object outputsValue = spec.get("outputs");
		if (outputsValue != null) {
			if (spec.get("output") != null) {
				throw new IllegalArgumentException("NitoriJS: script offer needs 'output' or 'outputs', not both");
			}
			List<ItemStack> ans = new ArrayList<>();
			if (outputsValue instanceof Iterable<?> iterable) {
				for (var value : iterable) {
					ItemStack stack = TradeSpecParser.stack(value);
					if (!stack.isEmpty()) {
						ans.add(stack);
					}
				}
			} else {
				ItemStack stack = TradeSpecParser.stack(outputsValue);
				if (!stack.isEmpty()) {
					ans.add(stack);
				}
			}
			return ans;
		}
		ItemStack single = TradeSpecParser.stack(spec.get("output"));
		return single.isEmpty() ? List.of() : List.of(single);
	}

	private static String autoId(List<ItemStack> outputs, int coin) {
		// ItemStack has no content hashCode in 1.20.1 (identity), but its saved tag does; hash every
		// output's id/count/tag plus the coin amount so different bundles get different ids.
		StringBuilder sb = new StringBuilder();
		for (ItemStack output : outputs) {
			String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(output.getItem()).toString();
			String tag = output.save(new net.minecraft.nbt.CompoundTag()).toString();
			sb.append(itemId).append('|').append(output.getCount()).append('|').append(tag).append(';');
		}
		sb.append('|').append(coin);
		return "auto_" + Integer.toHexString(sb.toString().hashCode());
	}

	private void addCoinInput(int coin) {
		var coinEntry = new IngredientEntry(Ingredient.of(GLRefs.coin()), coin, java.util.Optional.empty());
		this.inputs.add(OfferInputView.fromEntry(coinEntry));
	}

	public String getId() {
		return id;
	}

	/** The id the script wrote (or null for a registry offer); used to derive the managed holder id. */
	public String getRawScriptId() {
		return rawScriptId;
	}

	public String getCharacterId() {
		return BuiltInRegistries.ENTITY_TYPE.getKey(character).toString();
	}

	/** {@code 'TRADE'} / {@code 'BUYING'} / {@code 'PROCESSING'}. Recomputed from the current sides. */
	public String getKind() {
		return kind().name();
	}

	private OfferKind kind() {
		if (isCurrency(output)) {
			return OfferKind.BUYING;
		}
		for (var input : inputs) {
			for (var stack : input.getIngredient().getItems()) {
				if (isCurrency(stack)) {
					return OfferKind.TRADE;
				}
			}
		}
		return OfferKind.PROCESSING;
	}

	private static boolean isCurrency(ItemStack stack) {
		return !stack.isEmpty() && stack.is(GLRefs.CURRENCY);
	}

	private static boolean isCoin(ItemStack stack) {
		return !stack.isEmpty() && stack.is(GLRefs.coin());
	}

	/** Whether the rebuilt offer can be used at all: a result is mandatory and every kind needs inputs. */
	public boolean isValid() {
		return !output.isEmpty() && !inputs.isEmpty();
	}

	/**
	 * The first input ingredient that matches no existing item (an empty tag), or {@code null} when
	 * every input resolves. Such an offer can never be completed, and GL's trade tooltip crashes when
	 * it tries to name the ingredient, so the resolver drops the whole offer and logs this label.
	 * (Fabric-only guard: Forge tags such as {@code #forge:ingots/iron} are empty on Fabric unless
	 * translated; see {@link TradeSpecParser#tag(String)}.)
	 */
	public String getUnresolvableInput() {
		for (var input : inputs) {
			if (!input.resolves()) {
				return input.describe();
			}
		}
		return null;
	}

	public ItemStack getOutput() {
		return output;
	}

	/** All output stacks; index 0 is the GL-visible result, the rest are paid out after settlement. */
	public List<ItemStack> getOutputs() {
		List<ItemStack> ans = new ArrayList<>(extraOutputs.size() + 1);
		if (!output.isEmpty()) {
			ans.add(output.copy());
		}
		for (ItemStack stack : extraOutputs) {
			ans.add(stack.copy());
		}
		return ans;
	}

	/** Extra outputs beyond the GL-visible first stack. Empty for registry/legacy single-output offers. */
	public List<ItemStack> getExtraOutputs() {
		return List.copyOf(extraOutputs);
	}

	/**
	 * Keeps only the GL-visible first output. PROCESSING offers are displayed as one result in the
	 * shop grid, so extra outputs cannot be represented there even though TradeOffer has room for them.
	 */
	public void keepFirstOutputOnly() {
		if (!extraOutputs.isEmpty()) {
			extraOutputs.clear();
			modified = true;
		}
	}

	public void setOutputs(Object value) {
		List<ItemStack> parsed = new ArrayList<>();
		if (value instanceof Iterable<?> iterable) {
			for (var element : iterable) {
				ItemStack stack = TradeSpecParser.stack(element);
				if (!stack.isEmpty()) {
					parsed.add(stack);
				}
			}
		} else {
			ItemStack stack = TradeSpecParser.stack(value);
			if (!stack.isEmpty()) {
				parsed.add(stack);
			}
		}
		if (parsed.isEmpty()) {
			return;
		}
		this.output = parsed.get(0);
		this.extraOutputs.clear();
		for (int i = 1; i < parsed.size(); i++) {
			this.extraOutputs.add(parsed.get(i));
		}
		this.modified = true;
	}

	public void setOutput(Object value) {
		ItemStack stack = TradeSpecParser.stack(value);
		if (!stack.isEmpty()) {
			this.output = stack;
			this.modified = true;
		}
	}

	public List<OfferInputView> getInputs() {
		return inputs;
	}

	public void setInputs(Object value) {
		List<OfferInputView> next = new ArrayList<>();
		if (value instanceof Iterable<?> iterable) {
			for (var element : iterable) {
				var input = TradeSpecParser.input(element);
				if (input != null) {
					next.add(input);
				}
			}
		} else if (value != null) {
			var input = TradeSpecParser.input(value);
			if (input != null) {
				next.add(input);
			}
		}
		this.inputs = next;
		this.modified = true;
	}

	public void addInput(Object value) {
		var input = TradeSpecParser.input(value);
		if (input != null) {
			this.inputs.add(input);
			this.modified = true;
		}
	}

	/**
	 * Coin price convenience view. For a BUYING offer (the player sells) this is the coin count of the
	 * result; otherwise it is rewritten into a coin ingredient, so setting it on a PROCESSING offer
	 * turns it into a TRADE offer.
	 */
	public int getCoin() {
		if (output.is(GLRefs.coin())) {
			return output.getCount();
		}
		int sum = 0;
		for (var input : inputs) {
			for (var stack : input.getIngredient().getItems()) {
				if (isCoin(stack)) {
					sum += input.getCount();
					break;
				}
			}
		}
		return sum;
	}

	public void setCoin(int coin) {
		if (output.is(GLRefs.coin())) {
			// A BUYING offer with 0 coins is an empty result: GL would render a blank slot.
			this.output = output.copyWithCount(Math.max(1, coin));
			this.modified = true;
			return;
		}
		List<OfferInputView> next = new ArrayList<>();
		for (var input : inputs) {
			boolean coinEntry = false;
			for (var stack : input.getIngredient().getItems()) {
				if (isCoin(stack)) {
					coinEntry = true;
					break;
				}
			}
			if (!coinEntry) {
				next.add(input);
			}
		}
		this.inputs = next;
		if (coin > 0) {
			addCoinInput(coin);
		}
		this.modified = true;
	}

	public int getStock() {
		return stock;
	}

	public void setStock(int stock) {
		this.stock = Math.max(0, stock);
		this.modified = true;
	}

	public int getRestockTime() {
		return restockTime;
	}

	public void setRestockTime(int restockTime) {
		this.restockTime = Math.max(0, restockTime);
		this.modified = true;
	}

	public boolean isModified() {
		return modified || original == null;
	}

	public boolean isRemoved() {
		return removed;
	}

	public void remove() {
		this.removed = true;
		if (owner != null) {
			owner.remove(this);
		}
	}

	public Holder<TradeOffer> getOriginal() {
		return original;
	}

	public List<QuestCondition<?>> getConditions() {
		return conditions;
	}

	public TradeOffer toOffer() {
		List<IngredientEntry> entries = new ArrayList<>(inputs.size());
		for (var input : inputs) {
			entries.add(input.toEntry());
		}
		return new TradeOffer(character, List.copyOf(conditions), output.copy(),
				new TradeRecurrence(stock, restockTime), List.copyOf(entries));
	}

}
