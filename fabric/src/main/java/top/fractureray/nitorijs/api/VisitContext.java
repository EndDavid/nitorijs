package top.fractureray.nitorijs.api;

/**
 * One-thread bridge between {@code VisitTable#remaining} (which has the full structure/guest context)
 * and the nested {@code StructureConfig.CharacterVisit} methods that perform the actual chance and
 * stay draws.
 *
 * <p>The value is installed only for the duration of one {@code remaining} call, because GL's visit
 * schedule is a pure function and must not leak state into an unrelated guest.
 */
public final class VisitContext {

	private static final ThreadLocal<GLVisitEventJS> CURRENT = new ThreadLocal<>();

	private VisitContext() {
	}

	public static void set(GLVisitEventJS event) {
		CURRENT.set(event);
	}

	public static GLVisitEventJS get() {
		return CURRENT.get();
	}

	public static void clear() {
		CURRENT.remove();
	}

}
