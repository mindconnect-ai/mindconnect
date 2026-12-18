package ai.mindconnect.plugin;

/**
 * Where a contribution or a hook stands among the others of its kind: the lower number first, ties
 * in installation order, and {@link #DEFAULT} for one that does not implement this. A lambda gets
 * its order from {@link PluginRegistry#contribute(Class, Object, int)} and the hook methods that
 * take an {@code order}. What "first" means is the contributed type's business.
 *
 * <p>Services are not ordered: a later {@link PluginRegistry#provide provide} replaces an
 * earlier one.
 *
 * <p>The constants leave room on both sides: {@code FIRST - 1} still comes before {@link #FIRST}, and
 * {@code LAST + 1} after {@link #LAST}.
 */
public interface Ordered {

    /** Ahead of everything at the default: a company's agent resolver whose names nobody else may answer. */
    int FIRST = -1000;

    /** Where a contribution or hook stands that states no order. */
    int DEFAULT = 0;

    /** After everything at the default: what only fills in where nothing else answered. */
    int LAST = 1000;

    int order();
}
