package top.fractureray.nitorijs.api;

import dev.latvian.mods.kubejs.event.KubeEvent;
import dev.xkmc.gensokyolegacy.content.attachment.index.StructureKey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import org.jetbrains.annotations.Nullable;

/**
 * {@code GL.visit(event => {...})}: fired whenever GensokyoLegacy asks whether a character should
 * visit a structure today (the daily {@code VisitTable} schedule, not an entity spawn).
 *
 * <p>Only characters that already have a {@code structure_config.visitors} entry are eligible; this
 * event adjusts the schedule of an existing visitor, it does not register a new one. The event fires
 * from a pure, frequently-called query (the visitor module asks every tick, the spawner once a second),
 * so keep listeners cheap and do not assume it fires exactly once per day.
 *
 * <p>KubeJS 2101 port: the event class implements {@link KubeEvent} instead of extending
 * {@code EventJS}; the GL API and behaviour are unchanged from the 1.20.1 build.
 */
public class GLVisitEventJS implements KubeEvent {

	private final ServerLevel level;
	private final StructureKey structure;
	private final EntityType<?> guest;
	private final float defaultChance;
	private final int defaultMinStay;
	private final int defaultMaxStay;

	private boolean cancelled;
	private @Nullable Double chance;
	private @Nullable Integer stayMin;
	private @Nullable Integer stayMax;

	public GLVisitEventJS(ServerLevel level, StructureKey structure, EntityType<?> guest,
						  float defaultChance, int defaultMinStay, int defaultMaxStay) {
		this.level = level;
		this.structure = structure;
		this.guest = guest;
		this.defaultChance = defaultChance;
		this.defaultMinStay = defaultMinStay;
		this.defaultMaxStay = defaultMaxStay;
	}

	public ServerLevel getLevel() {
		return level;
	}

	public StructureKey getStructure() {
		return structure;
	}

	/** Structure registry id, e.g. {@code gensokyolegacy:marisa_house}. */
	public String getStructureId() {
		return structure.getStructure().location().toString();
	}

	public String getDimensionId() {
		return structure.dim().toString();
	}

	/** Position of the home structure instance that is evaluating the visit. */
	public BlockPos getPos() {
		return structure.pos();
	}

	public EntityType<?> getGuest() {
		return guest;
	}

	/** Entity type id of the visiting character, e.g. {@code gensokyolegacy:kawashiro_nitori}. */
	public String getGuestId() {
		return BuiltInRegistries.ENTITY_TYPE.getKey(guest).toString();
	}

	/** Current chance: the override if set, otherwise the datapack's value. */
	public double getChance() {
		return chance != null ? chance : defaultChance;
	}

	public double getDefaultChance() {
		return defaultChance;
	}

	public int getDefaultMinStay() {
		return defaultMinStay;
	}

	public int getDefaultMaxStay() {
		return defaultMaxStay;
	}

	public boolean hasChance() {
		return chance != null;
	}

	public boolean hasStay() {
		return stayMin != null;
	}

	public int getStayMin() {
		return stayMin != null ? stayMin : defaultMinStay;
	}

	public int getStayMax() {
		return stayMax != null ? stayMax : defaultMaxStay;
	}

	/** Override the daily visit probability; clamped to 0..1. */
	public void setChance(double value) {
		this.chance = Math.max(0.0D, Math.min(1.0D, value));
	}

	/**
	 * Override the visit length range, in ticks. The global visit multiplier is still applied by GL.
	 * {@code max} is raised to at least {@code min}.
	 */
	public void setStay(int min, int max) {
		this.stayMin = Math.max(1, min);
		this.stayMax = Math.max(this.stayMin, max);
	}

	/** Suppress today's visit for this character/structure pair. */
	public void cancelVisit() {
		this.cancelled = true;
	}

	public boolean isCancelled() {
		return cancelled;
	}

}
