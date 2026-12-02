package ai.mindconnect.agent.loop.domain;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * One rule about one tool: whether it is offered and runs, waits for a
 * person, or is not there at all. The same rule for a bare loop and for a
 * session — where a session's rules come from is the session's business.
 *
 * @param toolName the tool's name, or {@link #ANY} for every tool
 */
public record PermissionRule(String toolName, PermissionEffect effect) {

    public static final String ANY = "*";

    /** The tool is offered and runs without asking. */
    public static PermissionRule allow(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.ALLOW);
    }

    /** Every call of the tool waits for a person to allow it, unless an approval for good is remembered. */
    public static PermissionRule ask(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.ASK);
    }

    /**
     * Every call of the tool waits for a person, also after they answered "allow always": no
     * remembered approval counts. Beats {@link #ask} and {@link #allow} for the same tool.
     */
    public static PermissionRule askEveryTime(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.ASK_EVERY_TIME);
    }

    /** The tool is not offered: the model does not learn it exists. */
    public static PermissionRule deny(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.DENY);
    }

    public boolean covers(String name) {
        return ANY.equals(toolName) || toolName.equals(name);
    }

    /**
     * What holds for a call of a tool — one decision for a bare loop, a session and an installation.
     * Of all rules that cover the tool the strongest holds, whatever their order and wherever they come
     * from: deny beats ask every time beats ask beats allow. So a rule cannot be loosened by another one:
     * {@code allow("*")} beside {@code deny("bash")} denies bash, and {@code ask("*")} is an ask for every
     * tool that beats every allow — to ask for every tool no rule covers, choose {@code unruled} ASK
     * instead. Where no rule covers the tool, {@code unruled} decides if it was chosen; if not, the tool
     * runs, unless it says it changes things ({@code toolAsks}, asked only then): then it asks.
     *
     * @param unruled what was chosen for every tool no rule covers; empty when nothing was
     */
    public static PermissionEffect effectOf(List<PermissionRule> rules, String toolName,
                                            Optional<PermissionEffect> unruled, BooleanSupplier toolAsks) {
        return effectOf(rules, toolName, toolName, unruled, toolAsks);
    }

    /**
     * As {@link #effectOf(List, String, Optional, BooleanSupplier)}, for a call under {@code name} of the
     * tool {@code toolName} — the name an agent's binding gives the tool, its alias, or the tool's own:
     * a rule is for the tool, not for a name, so a rule naming the tool covers each of its aliases, and
     * a rule naming an alias covers that alias alone.
     */
    public static PermissionEffect effectOf(List<PermissionRule> rules, String name, String toolName,
                                            Optional<PermissionEffect> unruled, BooleanSupplier toolAsks) {
        return rules.stream().filter(each -> each.covers(name) || each.covers(toolName)).map(PermissionRule::effect)
                .max(Comparator.naturalOrder())
                .or(() -> unruled)
                .orElseGet(() -> toolAsks.getAsBoolean() ? PermissionEffect.ASK : PermissionEffect.ALLOW);
    }
}
