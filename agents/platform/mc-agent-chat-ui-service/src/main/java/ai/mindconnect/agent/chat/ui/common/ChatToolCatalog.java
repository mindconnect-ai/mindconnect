package ai.mindconnect.agent.chat.ui.common;

import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent;
import ai.mindconnect.plugin.PluginRegistry;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Chat UI: the tools the chat offers to switch on, by group, and every tool the registry knows. */
public final class ChatToolCatalog {

    private final ToolRegistry toolRegistry;
    private final PluginRegistry registry;

    public ChatToolCatalog(ToolRegistry toolRegistry, PluginRegistry registry) {
        this.toolRegistry = toolRegistry;
        this.registry = registry;
    }

    public TreeMap<String, Set<String>> byGroup() {
        return ToolPickerComponent.offeredByGroup(toolRegistry, PluginTool.offeredNames(registry));
    }

    public Set<String> names() {
        return ToolPickerComponent.offered(byGroup());
    }

    public Map<String, String> subgroups(Map<String, Set<String>> byGroup) {
        return ToolPickerComponent.subgroups(toolRegistry, byGroup);
    }

    public List<String> registered() {
        var names = new TreeSet<String>();
        toolRegistry.toolNamesByGroup().values().forEach(names::addAll);
        return List.copyOf(names);
    }
}
