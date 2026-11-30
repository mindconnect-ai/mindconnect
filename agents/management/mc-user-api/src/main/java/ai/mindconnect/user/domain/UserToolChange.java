package ai.mindconnect.user.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The five values of a {@link UserTool} a user may change. A change replaces
 * all five, so a null alias or description clears it; start from the stored
 * tool and set only what differs. Not stored.
 *
 * <pre>{@code
 * userTools.update(user, tool.id(), UserToolChange.of(tool).alias("orders").build());
 * }</pre>
 *
 * @param alias         the name it appears under; null or blank carries the tool's own name
 * @param description   what the model is told about it; null inherits
 * @param params        the parameters it fixes, by parameter name
 * @param enabled       false hides it; null and true both mean "offered"
 * @param needsApproval true asks before every call; false and null both say nothing
 */
public record UserToolChange(
        String alias,
        String description,
        Map<String, Object> params,
        Boolean enabled,
        Boolean needsApproval
) {

    public UserToolChange {
        params = params == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(params));
    }

    /** Starts from what {@code tool} holds now. */
    public static Builder of(UserTool tool) {
        return new Builder(tool);
    }

    /** Collects the values of a {@link UserToolChange}, starting from a stored tool. */
    public static final class Builder {

        private String alias;
        private String description;
        private Map<String, Object> params;
        private Boolean enabled;
        private Boolean needsApproval;

        private Builder(UserTool tool) {
            this.alias = tool.alias();
            this.description = tool.description();
            this.params = tool.params();
            this.enabled = tool.enabled();
            this.needsApproval = tool.needsApproval();
        }

        public Builder alias(String alias) {
            this.alias = alias;
            return this;
        }

        public Builder description(String description) {
            this.description = description;
            return this;
        }

        public Builder params(Map<String, Object> params) {
            this.params = params;
            return this;
        }

        public Builder enabled(Boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public Builder needsApproval(Boolean needsApproval) {
            this.needsApproval = needsApproval;
            return this;
        }

        public UserToolChange build() {
            return new UserToolChange(alias, description, params, enabled, needsApproval);
        }
    }
}
