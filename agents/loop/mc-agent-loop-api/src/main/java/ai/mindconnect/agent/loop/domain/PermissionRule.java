package ai.mindconnect.agent.loop.domain;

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

    /** Every call of the tool waits for a person to allow it. */
    public static PermissionRule ask(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.ASK);
    }

    /** The tool is not offered: the model does not learn it exists. */
    public static PermissionRule deny(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.DENY);
    }

    public boolean covers(String name) {
        return ANY.equals(toolName) || toolName.equals(name);
    }

    /**
     * What the rules say about a tool: the first rule that covers it decides,
     * so a narrower rule goes before a wider one; {@code unruled} when none
     * does.
     */
    public static PermissionEffect effectOf(List<PermissionRule> rule, String toolName, PermissionEffect unruled) {
        return rule.stream().filter(each -> each.covers(toolName)).map(PermissionRule::effect).findFirst()
                .orElse(unruled);
    }

    /**
     * What holds for a call of a tool — one decision for a bare loop, a session and an installation.
     * The first stated rule that covers the tool decides. Where none does, {@code unruled} decides if
     * it was chosen; if not, the tool runs, unless it says it changes things ({@code toolAsks}, asked
     * only then): then it asks. Last, an agent binding that says to ask ({@code bindingAsks}) makes a
     * tool that would run ask; it never lets a denied tool through.
     *
     * @param unruled what was chosen for every tool no rule covers; empty when nothing was
     */
    public static PermissionEffect effectOf(List<PermissionRule> rule, String toolName,
                                            Optional<PermissionEffect> unruled, boolean bindingAsks,
                                            BooleanSupplier toolAsks) {
        PermissionEffect effect = rule.stream().filter(each -> each.covers(toolName)).map(PermissionRule::effect)
                .findFirst()
                .or(() -> unruled)
                .orElseGet(() -> toolAsks.getAsBoolean() ? PermissionEffect.ASK : PermissionEffect.ALLOW);
        return effect == PermissionEffect.ALLOW && bindingAsks ? PermissionEffect.ASK : effect;
    }
}
