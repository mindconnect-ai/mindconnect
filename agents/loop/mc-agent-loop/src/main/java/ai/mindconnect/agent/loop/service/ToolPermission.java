package ai.mindconnect.agent.loop.service;

import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;

/**
 * Whether a tool on offer runs, asks or is not there: the one decision a bare loop, a session and an
 * installation make alike, when the tools are offered and again when one is called. Rules name a tool,
 * never the name a binding shows it under. From the strongest down: a rule that denies; a rule that
 * asks every time; the setting {@code unruled} {@link PermissionEffect#DENY} where no rule covers the
 * tool; a rule that asks, or the agent's binding that asks; a rule that allows; else {@code unruled},
 * and where nothing was chosen, what the tool says of itself. So a binding raises approval but never lets
 * a denied tool through, and no rule loosens another.
 */
public final class ToolPermission {

    /** What a call of a tool on offer does. */
    public enum Decision {

        /** It runs. */
        RUN,

        /** It waits for a person, unless they allowed the tool before for the session. */
        CONFIRM,

        /** It waits for a person at every call; an approval is not remembered. */
        ASK,

        /** It is not offered, and a call of it is refused. */
        DENY
    }

    private ToolPermission() {
    }

    /**
     * @param binding           how the agent offers the tool; {@code ToolBinding.of(name)} for a tool it has
     *                          no binding of
     * @param unruled           what was chosen for a tool no rule covers; empty when nothing was
     * @param toolChangesThings whether the tool says it changes things, asked only when it decides
     */
    public static Decision decide(List<PermissionRule> rules, Optional<PermissionEffect> unruled,
                                  ToolBinding binding, BooleanSupplier toolChangesThings) {
        List<PermissionEffect> effects = rules.stream().filter(rule -> rule.covers(binding.toolName()))
                .map(PermissionRule::effect).toList();
        if (effects.contains(PermissionEffect.DENY)) {
            return Decision.DENY;
        }
        if (effects.contains(PermissionEffect.ASK_EVERY_TIME)) {
            return Decision.ASK;
        }
        if (effects.isEmpty() && unruled.equals(Optional.of(PermissionEffect.DENY))) {
            return Decision.DENY;
        }
        if (effects.contains(PermissionEffect.ASK) || binding.needsApproval()) {
            return Decision.CONFIRM;
        }
        if (!effects.isEmpty()) {
            return Decision.RUN;
        }
        return switch (unruled.orElse(null)) {
            case ALLOW -> Decision.RUN;
            case ASK -> Decision.CONFIRM;
            case ASK_EVERY_TIME -> Decision.ASK;
            case DENY -> Decision.DENY;
            case null -> toolChangesThings.getAsBoolean() ? Decision.CONFIRM : Decision.RUN;
        };
    }
}
