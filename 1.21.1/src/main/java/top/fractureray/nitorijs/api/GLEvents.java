package top.fractureray.nitorijs.api;

import dev.latvian.mods.kubejs.event.EventGroup;
import dev.latvian.mods.kubejs.event.EventGroupRegistry;
import dev.latvian.mods.kubejs.event.EventHandler;

/**
 * The script-facing KubeJS event group {@code GL}.
 *
 * <p>Scripts see it as a global named {@code GL} because KubeJS binds every {@link EventGroup} that
 * was registered through {@code KubeJSPlugin#registerEvents(EventGroupRegistry)} by its name
 * (KubeJS 2101 {@code ScriptType} iterates {@code EventGroups.ALL}).
 *
 * <p>Only server events for now: the trade board is server-authoritative and client scripts must
 * never be able to change prices.
 */
public final class GLEvents {

	public static final EventGroup GROUP = EventGroup.of("GL");

	/** Fired while a character's offer board is built; the event gets a mutable offer list. */
	public static final EventHandler TRADE = GROUP.server("trade", () -> GLTradeEventJS.class);

	/** Fired after a trade was settled successfully. Cannot be cancelled. */
	public static final EventHandler TRADE_COMPLETE = GROUP.server("tradeComplete", () -> GLTradeCompleteEventJS.class);

	/** Fired while GL decides whether a character visits a structure today. */
	public static final EventHandler VISIT = GROUP.server("visit", () -> GLVisitEventJS.class);

	private GLEvents() {
	}

	public static void register(EventGroupRegistry registry) {
		registry.register(GROUP);
	}

}
