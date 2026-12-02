package ai.mindconnect.adminui.ui.view;

import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What the agent pages show and set of a managed agent beyond its plain
 * fields, in one place so that no page reads metadata by a key it spelled itself.
 */
public final class AgentSetting {

    /** The rubric of an agent that names none. */
    public static final String DEFAULT_GROUP = "general";

    /** The rubric whose agents the Response Reviewers picker offers. */
    public static final String REVIEWER_GROUP = "reviewer";

    /** The symbol of an agent that names none. */
    public static final String DEFAULT_ICON = "bot";

    /** The skills modes of the form: every skill, none, or the ones ticked. */
    public static final String ALL = "ALL";
    public static final String NONE = "NONE";
    public static final String SPECIFIC = "SPECIFIC";

    private AgentSetting() {
    }

    public static String group(ManagedAgent agent) {
        return agent.group().filter(group -> !group.isBlank()).orElse(DEFAULT_GROUP);
    }

    public static String icon(ManagedAgent agent) {
        return agent.icon().filter(icon -> !icon.isBlank()).orElse(DEFAULT_ICON);
    }

    /**
     * Trimmed, lower-cased, blank read as absent: typed by hand, "Assistants"
     * would otherwise open a second rubric under the same heading.
     */
    public static String machineName(String typed) {
        if (typed == null) return null;
        String name = typed.trim().toLowerCase(Locale.ROOT);
        return name.isEmpty() ? null : name;
    }

    /** {@link #ALL} without an entry, {@link #NONE} for an empty one, else {@link #SPECIFIC}. */
    public static String skillsMode(AgentDefinition definition) {
        return definition.skills().map(picked -> picked.isEmpty() ? NONE : SPECIFIC).orElse(ALL);
    }

    /** The agent's tools as the tool pages edit them. */
    public static List<ToolBinding> tools(ManagedAgent agent) {
        return agent.definition().tools().stream().map(ToolBindingId::entry).toList();
    }

    /**
     * The agent with these tools, without a bare binding of one the session's plugins offer by themselves
     * ({@code derived}): the name alone adds nothing to what the plugin offers, while a binding that gives
     * such a tool a description, an alias, parameters or an approval is the user's shaping and stays.
     */
    public static ManagedAgent withTools(ManagedAgent agent, List<ToolBinding> tools, Set<String> derived) {
        return agent.withDefinition(agent.definition().withToolBindings(
                tools.stream().filter(tool -> !derived.contains(tool.name()) || shaped(tool))
                        .map(ToolBindingId::entry).toList()));
    }

    private static boolean shaped(ToolBinding tool) {
        return tool.description().filter(description -> !description.isBlank()).isPresent()
                || !tool.overrides().isEmpty() || tool.needsApproval() || tool.deferred()
                || tool.maxResultChars().isPresent();
    }
}
