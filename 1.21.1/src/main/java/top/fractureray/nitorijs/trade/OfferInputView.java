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
