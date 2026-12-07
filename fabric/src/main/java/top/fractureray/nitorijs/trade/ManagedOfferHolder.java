package top.fractureray.nitorijs.trade;

import com.mojang.datafixers.util.Either;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;

import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * A {@link Holder} for a script-defined / modified {@link TradeOffer} that is not in the datapack
 * registry, but still answers {@code unwrapKey()} with a synthetic key.
 *
 * <p>This is the load-bearing trick of the whole runtime layer: {@code TradeOffer#toIcon},
 * {@code TradeAttachment#getRemainingTrades/onTrade/onTradeAndSync} and the stock sync packet only
 * use {@code holder.unwrapKey().orElseThrow().location()} as an id, so a synthetic id makes stock,
 * icons and per-player accounting work unchanged. Nothing ever asks the registry for this holder.
 */
public final class ManagedOfferHolder implements Holder<TradeOffer> {

	private final ResourceKey<TradeOffer> key;
	private final TradeOffer value;

	public ManagedOfferHolder(ResourceKey<TradeOffer> key, TradeOffer value) {
		this.key = key;
		this.value = value;
	}

	public ResourceKey<TradeOffer> key() {
		return key;
	}

	@Override
	public TradeOffer value() {
		return value;
	}

	@Override
	public boolean isBound() {
		return true;
	}

	@Override
	public boolean is(ResourceLocation id) {
		return key.location().equals(id);
	}

	@Override
	public boolean is(ResourceKey<TradeOffer> other) {
		return key.equals(other);
	}

	@Override
	public boolean is(Predicate<ResourceKey<TradeOffer>> predicate) {
		return predicate.test(key);
	}

	@Override
	public boolean is(TagKey<TradeOffer> tag) {
		return false;
	}

	@Override
	public Stream<TagKey<TradeOffer>> tags() {
		return Stream.empty();
	}

	@Override
	public Either<ResourceKey<TradeOffer>, TradeOffer> unwrap() {
		return Either.left(key);
	}

	@Override
	public Optional<ResourceKey<TradeOffer>> unwrapKey() {
		return Optional.of(key);
	}

	@Override
	public Kind kind() {
		return Kind.REFERENCE;
	}

	@Override
	public boolean canSerializeIn(HolderOwner<TradeOffer> owner) {
		// We never encode managed holders with TradeOffer.HOLDER; the offer value is synced instead.
		return true;
	}

	@Override
	public String toString() {
		return "NitoriJS[" + key.location() + "]";
	}

}
