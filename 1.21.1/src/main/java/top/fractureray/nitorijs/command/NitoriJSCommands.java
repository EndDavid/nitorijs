package top.fractureray.nitorijs.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.xkmc.gensokyolegacy.content.entity.youkai.YoukaiEntity;
import dev.xkmc.gensokyolegacy.content.rpg.core.ServerCharacterDialogManager;
import dev.xkmc.gensokyolegacy.content.rpg.trade.TradeOffer;
import dev.xkmc.gensokyolegacy.content.ui.trade.TradeProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.jetbrains.annotations.Nullable;
import top.fractureray.nitorijs.NitoriJS;

import java.util.ArrayList;
import java.util.List;

/**
 * Debug/admin commands. {@code /nitorijs selftest <player> [character]} spawns the character next to
 * the player, resolves its board through the normal pipeline (so the {@code GL.trade} event runs),
 * logs the result and opens the trade screen. It is the in-game smoke test for the runtime layer and
 * also useful when a pack author wants to check a scripted board without hunting down the NPC.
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

		List<Holder<TradeOffer>> offers = ServerCharacterDialogManager.get(level, type).getTradeOffers(player, youkai);
		List<String> ids = new ArrayList<>(offers.size());
		for (var holder : offers) {
			ids.add(holder.unwrapKey().map(key -> key.location().toString()).orElse("?"));
			var value = holder.value();
			NitoriJS.LOGGER.debug("[selftest] offer {} {}:{}x{} ingredients={}",
					ids.get(ids.size() - 1), value.kind(), value.result().getCount(),
					value.result().getItem(), value.ingredients().size());
		}
		NitoriJS.LOGGER.info("[selftest] player={} character={} offers={} ids={}",
				player.getGameProfile().getName(), characterId, offers.size(), ids);

		ctx.getSource().sendSuccess(() -> Component.literal(
				"NitoriJS selftest: " + characterId + " -> " + offers.size() + " offers " + ids), false);
		TradeProvider.open(player, youkai);
		return offers.size();
	}

	private static @Nullable Entity createEntity(EntityType<?> type, ServerLevel level) {
		// With EntityType<?> the return type is the capture of "? extends Entity", so it is
		// directly usable. The caller checks the YoukaiEntity supertype before using the result.
		return type.create(level);
	}

}
