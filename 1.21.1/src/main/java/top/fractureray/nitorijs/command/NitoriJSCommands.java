package top.fractureray.nitorijs.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.xkmc.gensokyolegacy.content.entity.youkai.YoukaiEntity;
import dev.xkmc.gensokyolegacy.content.rpg.core.CodecRegistry;
import dev.xkmc.gensokyolegacy.content.rpg.core.IngredientEntry;
import dev.xkmc.gensokyolegacy.content.rpg.core.ServerCharacterDialogManager;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeAttachment;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import dev.xkmc.gensokyolegacy.content.ui.trade.TradeMenu;
import dev.xkmc.gensokyolegacy.content.ui.trade.TradeProvider;
import dev.xkmc.gensokyolegacy.init.registrate.GLMeta;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.jetbrains.annotations.Nullable;
import top.fractureray.nitorijs.NitoriJS;
import top.fractureray.nitorijs.trade.ManagedOfferHolder;
import top.fractureray.nitorijs.trade.TradeSpecParser;

import java.util.ArrayList;
import java.util.List;

/**
 * Debug/admin commands. {@code /nitorijs selftest <player> [character]} spawns the character next to
 * the player, resolves its board through the normal pipeline (so the {@code GL.trade} event runs),
 * runs the runtime assertions below and finally opens the trade screen. It is the in-game smoke test
 * for the runtime layer and also useful when a pack author wants to check a scripted board without
 * hunting down the NPC.
 *
 * <p>Every step logs a {@code [selftest]} line with {@code PASS}/{@code FAIL}/{@code SKIP}; the
 * {@code SUMMARY} line at the end is what to grep for.
 */
public final class NitoriJSCommands {

	private static final ResourceLocation DEFAULT_CHARACTER =
			ResourceLocation.fromNamespaceAndPath("gensokyolegacy", "kawashiro_nitori");

	private NitoriJSCommands() {
	}

	public static void register(RegisterCommandsEvent event) {
		CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
		dispatcher.register(Commands.literal("nitorijs")
				.requires(source -> source.hasPermission(2))
				.then(Commands.literal("selftest")
						.then(Commands.argument("player", EntityArgument.player())
								.executes(ctx -> selftest(ctx, DEFAULT_CHARACTER))
								.then(Commands.argument("character", ResourceLocationArgument.id())
										.executes(ctx -> selftest(ctx, ResourceLocationArgument.getId(ctx, "character")))))));
	}

	private static int selftest(CommandContext<CommandSourceStack> ctx, ResourceLocation characterId) throws CommandSyntaxException {
		ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
		ServerLevel level = player.serverLevel();
		EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(characterId);
		if (type == null) {
			ctx.getSource().sendFailure(Component.literal("Unknown entity type: " + characterId));
			return 0;
		}
		Entity spawned = createEntity(type, level);
		if (!(spawned instanceof YoukaiEntity youkai)) {
			ctx.getSource().sendFailure(Component.literal(characterId + " is not a YoukaiEntity"));
			return 0;
		}
		youkai.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), 0);
		level.addFreshEntity(youkai);

		// ---------------------------------------------------------------- supply: GL.trade + resolver
		List<Holder<TradeOffer>> offers = ServerCharacterDialogManager.get(level, type).getTradeOffers(player, youkai);
		List<String> ids = new ArrayList<>(offers.size());
		int dynamic = 0;
		for (var holder : offers) {
			ids.add(holder.unwrapKey().map(key -> key.location().toString()).orElse("?"));
			if (holder instanceof ManagedOfferHolder) {
				dynamic++;
			}
			var value = holder.value();
			NitoriJS.LOGGER.debug("[selftest] offer {} {}:{}x{} ingredients={} {}",
					ids.get(ids.size() - 1), value.kind(), value.result().getCount(),
					value.result().getItem(), value.ingredients().size(), describeIngredients(value));
		}
		NitoriJS.LOGGER.info("[selftest] player={} character={} offers={} dynamic={} ids={}",
				player.getGameProfile().getName(), characterId, offers.size(), dynamic, ids);

		// --------------------- (A0) empty ingredients: an offer with no items can never be traded
		int emptyIngredients = 0;
		for (var holder : offers) {
			for (IngredientEntry entry : holder.value().ingredients()) {
				if (TradeSpecParser.hasNoItems(entry.ingredient())) {
					emptyIngredients++;
					NitoriJS.LOGGER.warn("[selftest] emptyIngredient FAIL offer={} ingredient={}",
							holder.unwrapKey().map(k -> k.location()).orElse(null), entry.text().orElse("?"));
				}
			}
		}
		NitoriJS.LOGGER.info("[selftest] emptyIngredients={} {}", emptyIngredients, emptyIngredients == 0 ? "PASS" : "FAIL");

		// ------------------------------------------------- (A) DatapackRegMixin: id -> synthetic holder
		int resolved = 0;
		int resolveFailed = 0;
		for (var holder : offers) {
			if (!(holder instanceof ManagedOfferHolder managed)) {
				continue;
			}
			ResourceLocation id = managed.key().location();
			Holder<TradeOffer> lookedUp = CodecRegistry.TRADE.get(level.registryAccess(), id);
			if (lookedUp == managed) {
				resolved++;
			} else {
				resolveFailed++;
				NitoriJS.LOGGER.warn("[selftest] datapackResolve FAIL {} -> {}", id,
						lookedUp == null ? "null" : lookedUp.getClass().getName());
			}
		}
		NitoriJS.LOGGER.info("[selftest] datapackResolve dynamic={} resolved={} failed={} {}",
				dynamic, resolved, resolveFailed, resolveFailed == 0 ? "PASS" : "FAIL");

		// --------------------------------------------------- (B) static datapack registry (GLData path)
		var tradeRegistry = level.registryAccess().registry(CodecRegistry.TRADE.key());
		int registrySize = tradeRegistry.map(Registry::size).orElse(-1);
		List<String> ourStatic = tradeRegistry
				.map(reg -> reg.keySet().stream()
						.filter(id -> NitoriJS.MOD_ID.equals(id.getNamespace()))
						.map(ResourceLocation::toString)
						.sorted()
						.toList())
				.orElse(List.of());
		NitoriJS.LOGGER.info("[selftest] tradeRegistry size={} nitorijsEntries={} {}",
				registrySize, ourStatic, ourStatic.isEmpty() ? "SKIP(no static scripts)" : "PASS");

		// --------------------------- (B2) data maps: NeoForge data_maps path written by the scripts
		boolean dataMaps = dataMapTest(level, type);

		// ----------------------------------- (C) settlement: TradeOfferMixin + GL.tradeComplete + stock
		ManagedOfferHolder target = settlementTest(level, player, youkai, offers);
		boolean settlement = target != null;

		// ------------------------------------------- (D) TradeProviderMixin + client definition sync
		NitoriJS.LOGGER.info("[selftest] opening trade screen (TradeProvider.open)");
		TradeProvider.open(player, youkai);

		// ------------------------- (E) full click path: TradeMenu#clickMenuButton + stock + client sync
		boolean click = target != null && clickTest(level, player, offers, target);

		String summary = "offers=" + offers.size()
				+ " dynamic=" + dynamic
				+ " datapackResolve=" + resolved + "/" + dynamic + (resolveFailed == 0 ? " PASS" : " FAIL")
				+ " registry=" + registrySize
				+ " staticEntries=" + ourStatic.size()
				+ " dataMaps=" + (dataMaps ? "PASS" : "SKIP")
				+ " emptyIngredients=" + emptyIngredients
				+ " settlement=" + (settlement ? "PASS" : "SKIP")
				+ " click=" + (click ? "PASS" : "SKIP");
		NitoriJS.LOGGER.info("[selftest] SUMMARY {}", summary);
		ctx.getSource().sendSuccess(() -> Component.literal("NitoriJS selftest: " + summary), false);
		return offers.size();
	}

	/**
	 * Drives one managed offer through the same code path a real click uses: resolve the id through
	 * {@code CodecRegistry.TRADE.get} (which must return the synthetic holder), grant the inputs, run
	 * {@code TradeOffer#doTrade} and report whether the inventory changed.
	 */
	private static @Nullable ManagedOfferHolder settlementTest(ServerLevel level, ServerPlayer player, YoukaiEntity youkai, List<Holder<TradeOffer>> offers) {
		TradeAttachment attachment = GLMeta.TRADE.type().getOrCreate(player);
		ManagedOfferHolder target = null;
		int outOfStock = 0;
		for (var holder : offers) {
			if (!(holder instanceof ManagedOfferHolder managed) || managed.value().ingredients().isEmpty()) {
				continue;
			}
			// Repeated selftest runs consume stock; pick an offer that is still in stock so the
			// click test below exercises the real TradeMenu path instead of failing on 0/0.
			if (attachment.getRemainingTrades(player, managed) <= 0) {
				outOfStock++;
				continue;
			}
			target = managed;
			break;
		}
		if (target == null) {
			NitoriJS.LOGGER.info("[selftest] settlement SKIP (no in-stock managed offer with inputs; {} out of stock)", outOfStock);
			return null;
		}
		TradeOffer offer = target.value();
		grantIngredients(player, offer);
		ResourceLocation id = target.key().location();
		Holder<TradeOffer> lookedUp = CodecRegistry.TRADE.get(level.registryAccess(), id);
		if (lookedUp != target) {
			NitoriJS.LOGGER.warn("[selftest] settlement FAIL: id {} did not resolve to the synthetic holder", id);
			return null;
		}
		int before = countItems(player);
		boolean canTrade = offer.canTrade(player);
		if (!canTrade) {
			NitoriJS.LOGGER.info("[selftest] settlement SKIP: canTrade=false for {}", id);
			return null;
		}
		try {
			offer.doTrade(player);
		} catch (Throwable t) {
			NitoriJS.LOGGER.error("[selftest] settlement FAIL: doTrade threw", t);
			return null;
		}
		int after = countItems(player);
		boolean pass = before != after;
		NitoriJS.LOGGER.info("[selftest] settlement id={} canTrade={} inventory {} -> {} {}",
				id, canTrade, before, after, pass ? "PASS" : "FAIL");
		return pass ? target : null;
	}

	/**
	 * Verifies that the NeoForge {@code data_maps} files written by the scripts were actually loaded:
	 * {@code gift_data} for {@code minecraft:cookie} (written by the gift test script) and
	 * {@code default_dialog} for the character (written by the dialog test script). A {@code FAIL} here
	 * can also mean "no script writes these maps" if the test scripts are disabled.
	 */
	private static boolean dataMapTest(ServerLevel level, EntityType<?> type) {
		boolean gift = false;
		var cookieKey = BuiltInRegistries.ITEM.getResourceKey(Items.COOKIE).orElse(null);
		if (cookieKey != null) {
			var cookie = BuiltInRegistries.ITEM.getHolder(cookieKey).orElse(null);
			gift = cookie != null && GLMeta.GIFT_DATA.get(level.registryAccess(), cookie) != null;
		}
		NitoriJS.LOGGER.info("[selftest] dataMap gift_data(minecraft:cookie)={} {}", gift, gift ? "PASS" : "FAIL");

		boolean dialog = false;
		var typeKey = BuiltInRegistries.ENTITY_TYPE.getResourceKey(type).orElse(null);
		if (typeKey != null) {
			var typeHolder = BuiltInRegistries.ENTITY_TYPE.getHolder(typeKey).orElse(null);
			dialog = typeHolder != null && GLMeta.DIALOG_DATA.get(level.registryAccess(), typeHolder) != null;
		}
		NitoriJS.LOGGER.info("[selftest] dataMap default_dialog({})={} {}", type, dialog, dialog ? "PASS" : "FAIL");
		return gift && dialog;
	}

	/**
	 * Exercises the exact code path the trade screen uses when the player clicks an offer icon:
	 * {@code TradeMenu#clickMenuButton} → {@code DatapackReg#get} → stock check → {@code doTrade} →
	 * result handed out → {@code TradeAttachment#onTradeAndSync}. Requires the menu opened by (D).
	 */
	private static boolean clickTest(ServerLevel level, ServerPlayer player, List<Holder<TradeOffer>> offers, ManagedOfferHolder target) {
		if (!(player.containerMenu instanceof TradeMenu menu)) {
			NitoriJS.LOGGER.info("[selftest] click SKIP: containerMenu is not a TradeMenu");
			return false;
		}
		int index = offers.indexOf(target);
		if (index < 0 || index >= 15) {
			NitoriJS.LOGGER.info("[selftest] click SKIP: offer index {} outside page 0", index);
			return false;
		}
		TradeOffer offer = target.value();
		grantIngredients(player, offer);
		TradeAttachment attachment = GLMeta.TRADE.type().getOrCreate(player);
		int stockBefore = attachment.getRemainingTrades(player, target);
		int before = countItems(player);
		boolean clicked = false;
		try {
			clicked = menu.clickMenuButton(player, index);
		} catch (Throwable t) {
			NitoriJS.LOGGER.error("[selftest] click FAIL: clickMenuButton threw", t);
			return false;
		}
		int after = countItems(player);
		int stockAfter = attachment.getRemainingTrades(player, target);
		boolean pass = clicked && before != after && stockAfter == stockBefore - 1;
		NitoriJS.LOGGER.info("[selftest] click id={} slot={} returned={} inventory {} -> {} stock {} -> {} {}",
				target.key().location(), index, clicked, before, after, stockBefore, stockAfter,
				pass ? "PASS" : "FAIL");
		return pass;
	}

	/** One-line description of an offer's inputs for the debug log, e.g. {@code [铁锭x4, 铜币x2]}. */
	private static String describeIngredients(TradeOffer offer) {
		if (offer.ingredients().isEmpty()) {
			return "[]";
		}
		var builder = new StringBuilder("[");
		for (IngredientEntry entry : offer.ingredients()) {
			if (builder.length() > 1) {
				builder.append(", ");
			}
			ItemStack[] items = entry.ingredient().getItems();
			builder.append(items.length == 0 ? "<none>" : items[0].getHoverName().getString())
					.append('x').append(entry.count());
		}
		return builder.append(']').toString();
	}

	private static void grantIngredients(ServerPlayer player, TradeOffer offer) {
		for (IngredientEntry entry : offer.ingredients()) {
			ItemStack[] items = entry.ingredient().getItems();
			if (items.length == 0) {
				continue;
			}
			player.getInventory().add(items[0].copyWithCount(Math.max(1, entry.count())));
		}
	}

	private static int countItems(ServerPlayer player) {
		int sum = 0;
		for (ItemStack stack : player.getInventory().items) {
			sum += stack.getCount();
		}
		return sum;
	}

	private static @Nullable Entity createEntity(EntityType<?> type, ServerLevel level) {
		// With EntityType<?> the return type is the capture of "? extends Entity", so it is
		// directly usable. The caller checks the YoukaiEntity supertype before using the result.
		return type.create(level);
	}

}
