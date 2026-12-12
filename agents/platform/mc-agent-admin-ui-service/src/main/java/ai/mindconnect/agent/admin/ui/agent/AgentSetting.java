package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;

import java.util.List;
import java.util.Locale;

/**
 * Agent screens: the agent settings kept in metadata (group, icon, skills mode, tools), read and
 * written in one place.
 */
final class AgentSetting {

    public static final String DEFAULT_GROUP = "general";

    public static final String REVIEWER_GROUP = "reviewer";

    public static final String DEFAULT_ICON = "bot";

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

    public static String machineName(String typed) {
        if (typed == null) return null;
        String name = typed.trim().toLowerCase(Locale.ROOT);
        return name.isEmpty() ? null : name;
    }

    public static String skillsMode(AgentDefinition definition) {
        return definition.skills().map(picked -> picked.isEmpty() ? NONE : SPECIFIC).orElse(ALL);
    }

    public static List<ToolBinding> tools(ManagedAgent agent) {
        return agent.definition().tools().stream().map(ToolBindingId::entry).toList();
    }
}
