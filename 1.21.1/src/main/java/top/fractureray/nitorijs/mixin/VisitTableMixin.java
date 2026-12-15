package top.fractureray.nitorijs.mixin;

import dev.latvian.mods.kubejs.script.ScriptType;
import dev.xkmc.gensokyolegacy.content.attachment.home.datamap.StructureConfig;
import dev.xkmc.gensokyolegacy.content.attachment.index.StructureKey;
import dev.xkmc.gensokyolegacy.content.entity.behavior.visit.VisitTable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.fractureray.nitorijs.NitoriJS;
import top.fractureray.nitorijs.api.GLEvents;
import top.fractureray.nitorijs.api.GLVisitEventJS;
import top.fractureray.nitorijs.api.VisitContext;

/**
 * Lets {@code GL.visit} override the daily visit schedule.
 *
 * <p>The GL query is {@code VisitTable#remaining}: it looks up the structure's visitor entry, rolls
 * the daily chance and stay length, and returns the ticks left in the window. The event is posted
 * here because this is the only place with all of {@code level}, structure instance and guest type;
 * the actual draws happen in nested {@code StructureConfig.CharacterVisit} methods, which read the
 * per-call {@link VisitContext} installed below.
 *
 * <p>Only guests that already exist in {@code structure_config.visitors} reach the event; adding a
 * new visitor still needs a full structure_config override.
 *
 * <p>NeoForge 1.21.1: the GL API is unchanged from 1.20.1; KubeJS 2101's
 * {@code EventHandler#post(ScriptTypeHolder, KubeEvent)} accepts {@code ScriptType.SERVER} directly.
 */
@Mixin(value = VisitTable.class, remap = false)
public abstract class VisitTableMixin {

	@Inject(method = "remaining", at = @At("HEAD"), cancellable = true, remap = false)
	private static void nitorijs$visitRemaining(ServerLevel sl, StructureKey host, EntityType<?> guest,
												CallbackInfoReturnable<Integer> cir) {
		VisitContext.clear();
		if (!GLEvents.VISIT.hasListeners()) {
			return;
		}
		try {
			StructureConfig.CharacterVisit visit = StructureConfig.visitOf(sl.registryAccess(), host, guest);
			if (visit == null) {
				return;
			}
			GLVisitEventJS event = new GLVisitEventJS(sl, host, guest,
					visit.chance(), visit.minStay(), visit.maxStay());
			GLEvents.VISIT.post(ScriptType.SERVER, event);
			if (event.isCancelled()) {
				cir.setReturnValue(0);
				return;
			}
			if (event.hasChance() || event.hasStay()) {
				VisitContext.set(event);
			}
		} catch (Throwable t) {
			VisitContext.clear();
			NitoriJS.LOGGER.error("NitoriJS: GL.visit listener failed", t);
		}
	}

	@Inject(method = "remaining", at = @At("RETURN"), remap = false)
	private static void nitorijs$visitReturn(ServerLevel sl, StructureKey host, EntityType<?> guest,
											 CallbackInfoReturnable<Integer> cir) {
		VisitContext.clear();
	}

}
