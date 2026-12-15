package top.fractureray.nitorijs.mixin;

import dev.xkmc.gensokyolegacy.content.attachment.home.datamap.StructureConfig;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.fractureray.nitorijs.api.GLVisitEventJS;
import top.fractureray.nitorijs.api.VisitContext;

/**
 * Applies the per-call overrides from {@code GL.visit} to the nested visit schedule record.
 *
 * <p>Targeting the nested record by name keeps this separate from {@link VisitTableMixin}: the record
 * itself has no structure/level/guest context, so it reads the {@link VisitContext} that the
 * {@code remaining} mixin installs for one query.
 */
@Mixin(value = StructureConfig.CharacterVisit.class, remap = false)
public abstract class StructureConfigCharacterVisitMixin {

	@Inject(method = "roll", at = @At("HEAD"), cancellable = true, remap = false)
	private void nitorijs$roll(RandomSource rand, CallbackInfoReturnable<Boolean> cir) {
		GLVisitEventJS event = VisitContext.get();
		if (event != null && event.hasChance()) {
			cir.setReturnValue(rand.nextFloat() < event.getChance());
		}
	}

	@Inject(method = "rollStay", at = @At("HEAD"), cancellable = true, remap = false)
	private void nitorijs$rollStay(RandomSource rand, double multiplier,
								   CallbackInfoReturnable<Integer> cir) {
		GLVisitEventJS event = VisitContext.get();
		if (event == null || !event.hasStay()) {
			return;
		}
		int min = scale(event.getStayMin(), multiplier);
		int max = scale(event.getStayMax(), multiplier);
		cir.setReturnValue(min >= max ? min : min + rand.nextInt(max - min + 1));
	}

	private static int scale(int stay, double multiplier) {
		return Math.max(1, (int) Math.round(stay * Math.max(0, multiplier)));
	}

}
