package ai.mindconnect.agent.chat.ui.common;

import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;

/** Chat UI: the tools the chat offers to switch on, by group, and every tool the registry knows. */
public final class ChatToolCatalog {

    private final ToolRegistry toolRegistry;
    private final Supplier<Set<String>> offeredPluginTools;

    public ChatToolCatalog(ToolRegistry toolRegistry, Supplier<Set<String>> offeredPluginTools) {
        this.toolRegistry = toolRegistry;
        this.offeredPluginTools = offeredPluginTools;
    }

    public TreeMap<String, Set<String>> byGroup() {
        return ToolPickerComponent.offeredByGroup(toolRegistry, offeredPluginTools.get());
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
