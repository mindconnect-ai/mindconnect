package ai.mindconnect.plugin;

/**
 * Where a contribution or a hook stands among the others of its kind: the lower number first. One
 * that does not implement this stands at {@link #DEFAULT}; of two at the same number the one
 * installed first stays first, so nothing moves where nobody states an order. A lambda cannot
 * implement it — {@link PluginRegistry#contribute(Class, Object, int)} and the hook methods that take
 * an {@code order} give it one. What "first" means is the contributed type's business and said
 * there: the first rule source asked, the first resolver that knows a name, the first hook to run.
 *
 * <p>Services are not ordered: a later {@link PluginRegistry#provide provide} replaces an
 * earlier one.
 *
 * <p>The constants leave room on both sides: {@code FIRST - 1} still comes before {@link #FIRST}, and
 * {@code LAST + 1} after {@link #LAST}.
 */
public interface Ordered {

    /** Ahead of everything at the default: a company's rules a developer's settings cannot loosen. */
    int FIRST = -1000;

    /** Where a contribution or hook stands that states no order. */
    int DEFAULT = 0;

    /** After everything at the default: what only fills in where nothing else answered. */
    int LAST = 1000;

    int order();
}
