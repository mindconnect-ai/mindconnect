package ai.mindconnect.user.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The five values of a {@link UserTool} a user may change. A change replaces
 * all five, so an empty alias or description clears it; start from the stored
 * tool and set only what differs. Not stored.
 *
 * <pre>{@code
 * userTools.update(user, tool.id(), UserToolChange.of(tool).withAlias("orders"));
 * }</pre>
 *
 * @param alias         the name it appears under; empty or blank carries the tool's own name
 * @param description   what the model is told about it; empty inherits
 * @param params        the parameters it fixes, by parameter name
 * @param enabled       false hides it; empty and true both mean "offered"
 * @param needsApproval true asks before every call; false and empty both say nothing
 */
public record UserToolChange(
        Optional<String> alias,
        Optional<String> description,
        Map<String, Object> params,
        Optional<Boolean> enabled,
        Optional<Boolean> needsApproval
) {

    public UserToolChange {
        params = params == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(params));
    }

    /** The change that keeps what {@code tool} holds now; set what differs with the {@code with…} methods. */
    public static UserToolChange of(UserTool tool) {
        return new UserToolChange(Optional.ofNullable(tool.alias()), Optional.ofNullable(tool.description()),
                tool.params(), Optional.ofNullable(tool.enabled()), Optional.ofNullable(tool.needsApproval()));
    }

    public UserToolChange withAlias(String alias) {
        return new UserToolChange(Optional.ofNullable(alias), description, params, enabled, needsApproval);
    }

    public UserToolChange withDescription(String description) {
        return new UserToolChange(alias, Optional.ofNullable(description), params, enabled, needsApproval);
    }

    public UserToolChange withParams(Map<String, Object> params) {
        return new UserToolChange(alias, description, params, enabled, needsApproval);
    }

    public UserToolChange withEnabled(Boolean enabled) {
        return new UserToolChange(alias, description, params, Optional.ofNullable(enabled), needsApproval);
    }

    public UserToolChange withNeedsApproval(Boolean needsApproval) {
        return new UserToolChange(alias, description, params, enabled, Optional.ofNullable(needsApproval));
    }
}
