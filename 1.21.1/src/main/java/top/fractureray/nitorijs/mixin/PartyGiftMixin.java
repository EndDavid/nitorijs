package top.fractureray.nitorijs.mixin;

import dev.xkmc.gensokyolegacy.content.attachment.party.core.PartyGift;
import dev.xkmc.gensokyolegacy.content.entity.behavior.module.PartyModule;
import dev.xkmc.gensokyolegacy.content.entity.youkai.YoukaiEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Drops every stack a party gift table produces, not only the first.
 *
 * <p>GL's {@code PartyGift.give} rolls the guest's table and drops a single stack. NitoriJS's
 * {@code bundle} party-gift tiers write one loot pool per listed item under the same appeal band, so
 * the table yields several stacks for one visit; this replacement keeps the official single-stack
 * behaviour for normal tables (their appeal bands partition, so exactly one pool matches) and drops
 * the whole bundle for bundle tables.
 *
 * <p>The target is a GL-owned class, so the mixin does not go through Minecraft mappings. On 1.21.1
 * GL looks tables up by {@code ResourceKey<LootTable>} ({@code PartyGift.keyOf}/{@code DEFAULT_TABLE})
 * through {@code server.reloadableRegistries().getLootTable(key)}, which returns
 * {@code LootTable.EMPTY} for a missing table; there is no {@code getLootData()} any more.
 */
@Mixin(value = PartyGift.class, remap = false)
public abstract class PartyGiftMixin {

	@Inject(method = "give", at = @At("HEAD"), cancellable = true, remap = false)
	private static void nitorijs$giveBundle(ServerLevel level, YoukaiEntity guest, PartyModule party,
											CallbackInfoReturnable<Boolean> cir) {
		if (party.gifted()) {
			cir.setReturnValue(false);
			return;
		}
		BlockPos table = party.table();
		if (table == null) {
			cir.setReturnValue(false);
			return;
		}
		var server = level.getServer();
		if (server == null) {
			cir.setReturnValue(false);
			return;
		}
		var registries = server.reloadableRegistries();
		LootTable loot = registries.getLootTable(PartyGift.keyOf(guest.getType()));
		if (loot == LootTable.EMPTY) {
			loot = registries.getLootTable(PartyGift.DEFAULT_TABLE);
		}
		if (loot == LootTable.EMPTY) {
			cir.setReturnValue(false);
			return;
		}
		LootParams params = new LootParams.Builder(level)
				.withParameter(LootContextParams.THIS_ENTITY, guest)
				.withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(table.above()))
				.create(LootContextParamSets.ADVANCEMENT_REWARD);
		List<ItemStack> stacks = new ArrayList<>();
		loot.getRandomItems(params, stacks::add);
		if (stacks.isEmpty()) {
			cir.setReturnValue(false);
			return;
		}
		party.markGifted();
		for (ItemStack stack : stacks) {
			Block.popResource(level, table.above(), stack);
		}
		cir.setReturnValue(true);
	}

}
