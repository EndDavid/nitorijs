package top.fractureray.nitorijs.trade;

import dev.xkmc.gensokyolegacy.content.rpg.core.IngredientEntry;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.Optional;

/**
 * Mutable view of one ingredient of an offer ({@code inputs[i]} in scripts).
 */
public class OfferInputView {

	private Ingredient ingredient;
	private int count;
	private String text;

	public OfferInputView(Ingredient ingredient, int count, String text) {
		this.ingredient = ingredient;
		this.count = count;
		this.text = text == null || text.isEmpty() ? null : text;
	}

	public static OfferInputView fromEntry(IngredientEntry entry) {
		return new OfferInputView(entry.ingredient(), entry.count(), entry.text().orElse(null));
	}

	/** Representative stack for display; tags return their first matching item. */
	public ItemStack getItem() {
		ItemStack[] items = ingredient.getItems();
		return items.length == 0 ? ItemStack.EMPTY : items[0];
	}

	/**
	 * Whether this ingredient matches at least one existing item. A tag that is empty for the running
	 * loader (e.g. a Forge-namespace tag on Fabric) yields no candidate stacks: such an offer can never
	 * be fulfilled, and GensokyoLegacy's tooltip rendering ({@code IngredientEntry#getDesc}) crashes on
	 * it, so the resolver drops these offers instead of shipping them.
	 */
	public boolean resolves() {
		return ingredient.getItems().length > 0;
	}

	/** Human-readable spec for warnings: the explicit label, else the tag/item id from the ingredient. */
	public String describe() {
		if (text != null) {
			return text;
		}
		try {
			var json = ingredient.toJson();
			if (json.isJsonObject()) {
				var obj = json.getAsJsonObject();
				if (obj.has("tag")) {
					return "#" + obj.get("tag").getAsString();
				}
				if (obj.has("items")) {
					return obj.get("items").toString();
				}
			}
			return json.toString();
		} catch (Throwable t) {
			return ingredient.toString();
		}
	}

	public Ingredient getIngredient() {
		return ingredient;
	}

	public void setIngredient(Object value) {
		Ingredient parsed = TradeSpecParser.ingredient(value);
		if (parsed != Ingredient.EMPTY) {
			this.ingredient = parsed;
		}
	}

	public int getCount() {
		return count;
	}

	public void setCount(int count) {
		this.count = Math.max(1, count);
	}

	public String getText() {
		return text;
	}

	public void setText(String text) {
		this.text = text == null || text.isEmpty() ? null : text;
	}

	public IngredientEntry toEntry() {
		return new IngredientEntry(ingredient, count, Optional.ofNullable(text));
	}

}
