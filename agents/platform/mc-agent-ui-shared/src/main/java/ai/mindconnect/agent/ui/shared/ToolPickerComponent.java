package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;

/**
 * Chat composer's "+ → Tools" and an agent's "Choose tools": the picker of every tool with
 * Off/On/Search per tool and per group, each click its own request.
 */
public final class ToolPickerComponent {

    private ToolPickerComponent() {}

    public static final String BODY_ID = "chat-tools-body";

    private static final String NO_LABEL_THE_COLLAPSE_SUMMARY_IS_THE_HEADING = "";

    public enum ToolState {
        OFF,
        ON,
        SEARCH
    }

    public static UiNode node(Map<String, ? extends Collection<String>> toolNamesByGroup,
                              Map<String, ToolState> toolStatesByName, Map<String, String> subgroupByToolName,
                              BiFunction<String, ToolState, UiTrigger> toolClick,
                              BiFunction<String, ToolState, UiTrigger> groupClick) {
        return node(toolNamesByGroup, toolStatesByName, subgroupByToolName, toolClick, groupClick, ConnectionChipComponent.ForPicker.NONE);
    }

    public static UiNode node(Map<String, ? extends Collection<String>> toolNamesByGroup,
                              Map<String, ToolState> toolStatesByName, Map<String, String> subgroupByToolName,
                              BiFunction<String, ToolState, UiTrigger> toolClick,
                              BiFunction<String, ToolState, UiTrigger> groupClick,
                              ConnectionChipComponent.ForPicker connectionChipForPicker) {
        var body = UiStack.of(BODY_ID).gap(12);
        Map<String, UiNode> chipRowByGroup = connectionChipForPicker.chipsByGroup();

        var toolNamesShown = offered(toolNamesByGroup);
        long on = count(toolNamesShown, toolStatesByName, ToolState.ON);
        long searchable = count(toolNamesShown, toolStatesByName, ToolState.SEARCH);
        var groups = UiList.of("chat-tools-groups",
                "Tools · " + on + " on, " + searchable + " by search, " + toolNamesShown.size() + " available")
                .icon("wrench");

        new TreeMap<String, Collection<String>>(toolNamesByGroup).forEach((group, names) -> {
            var sorted = new TreeSet<>(names);
            long reachable = sorted.stream().filter(toolStatesByName::containsKey).count();
            String groupNodeId = "chat-tool-group-" + slug(group);
            var rows = UiList.of(groupNodeId + "-rows", NO_LABEL_THE_COLLAPSE_SUMMARY_IS_THE_HEADING);
            for (String name : sorted) {
                rows.item(row(group, name, subgroupByToolName.get(name),
                        toolStatesByName.getOrDefault(name, ToolState.OFF), toolClick));
            }
            String heading = displayGroup(group) + "  ·  " + reachable + " of " + sorted.size();
            var groupItem = UiList.Item.of(groupNodeId, "").content(rows);
            UiNode chipRow = chipRowByGroup.get(group);
            if (chipRow == null) {
                groupItem.collapsible(heading, reachable > 0, groupNodeId + "-sum");
            } else {
                groupItem.collapsible(UiStack.of(groupNodeId + "-heading").direction(UiStack.Direction.VERTICAL).gap(4)
                        .child(UiText.of(groupNodeId + "-sum", heading))
                        .child(chipRow)
                        .withCssClass("chat-conn-heading"), reachable > 0);
            }
            var distinctStatesInGroup = sorted.stream().map(name -> toolStatesByName.getOrDefault(name, ToolState.OFF))
                    .distinct().toList();
            segments(groupItem, "tool-group-" + slug(group), distinctStatesInGroup.size() == 1 ? distinctStatesInGroup.get(0) : null,
                    List.of(ToolState.values()), ToolPickerComponent::label,
                    state -> groupClick.apply(group, state));
            groups.item(groupItem);
        });
        body.child(groups);

        if (connectionChipForPicker.recheck() != null) {
            UiText connectionCheckAutoClickedByChatUiJs = UiText.of("chat-tools-conn-check", "").withCssClass("chat-autoload");
            connectionCheckAutoClickedByChatUiJs.setOnClick(connectionChipForPicker.recheck());
            body.child(connectionCheckAutoClickedByChatUiJs.hidden());
        }

        if (searchable > 0) {
            body.child(UiText.of("chat-tools-search-hint",
                            "Tool search is on: the agent finds the tools set to Search when it needs them.")
                    .withCssClass("chat-picker-hint"));
        }
        return body;
    }

    public static Map<String, ToolState> states(ManagedAgent agent) {
        var states = new LinkedHashMap<String, ToolState>();
        if (agent == null) return states;
        agent.definition().tools().forEach(t ->
                states.putIfAbsent(t.name(), t.deferred() ? ToolState.SEARCH : ToolState.ON));
        return states;
    }

    public static TreeMap<String, Set<String>> offeredByGroup(ToolRegistry toolRegistry, Set<String> toolsThePluginsOfferThemselves) {
        var toolNamesByGroup = new TreeMap<String, Set<String>>();
        toolRegistry.toolNamesByGroup().forEach((group, names) -> {
            var visible = new TreeSet<>(names);
            visible.removeAll(toolsThePluginsOfferThemselves);
            if (!visible.isEmpty()) toolNamesByGroup.put(group, visible);
        });
        return toolNamesByGroup;
    }

    public static Map<String, String> subgroups(ToolRegistry toolRegistry,
                                                Map<String, ? extends Collection<String>> toolNamesByGroup) {
        var subgroups = new HashMap<String, String>();
        toolNamesByGroup.values().forEach(names -> names.forEach(name -> {
            String subgroup = toolRegistry.subgroupOf(name);
            if (subgroup != null && !subgroup.isBlank()) subgroups.put(name, subgroup);
        }));
        return subgroups;
    }

    public static Set<String> offered(Map<String, ? extends Collection<String>> toolNamesByGroup) {
        var names = new TreeSet<String>();
        if (toolNamesByGroup != null) toolNamesByGroup.values().forEach(names::addAll);
        return names;
    }

    public static int onCount(ManagedAgent agent, Collection<String> offeredToolNames) {
        return (int) count(offeredToolNames, states(agent), ToolState.ON);
    }

    private static long count(Collection<String> offered, Map<String, ToolState> states, ToolState state) {
        return offered == null ? 0
                : offered.stream().distinct().filter(toolName -> states.get(toolName) == state).count();
    }

    private static UiList.Item row(String group, String name, String subgroup, ToolState state,
                                   BiFunction<String, ToolState, UiTrigger> click) {
        var item = UiList.Item.of("chat-tool-" + slug(name), name)
                .icon(groupIcon(group))
                .description(subgroup == null || subgroup.isBlank() ? null : "from " + subgroup);
        segments(item, "tool-" + slug(name), state, List.of(ToolState.values()),
                ToolPickerComponent::label, chosenState -> click.apply(name, chosenState));
        return item;
    }

    private static String label(ToolState state) {
        return switch (state) {
            case OFF -> "Off";
            case ON -> "On";
            case SEARCH -> "Search";
        };
    }

    public static <T extends Enum<T>> void segments(UiList.Item item, String idPrefix, T current,
                                             List<T> choices,
                                             java.util.function.Function<T, String> label,
                                             java.util.function.Function<T, UiTrigger> click) {
        for (T choice : choices) {
            String id = idPrefix + "-" + choice.name().toLowerCase(Locale.ROOT);
            item.action(choice == current
                    ? UiAction.primary(id, label.apply(choice))
                    : UiAction.secondary(id, label.apply(choice)).onClick(click.apply(choice)));
        }
    }

    public static String displayGroup(String group) {
        if (group == null || group.isBlank()) return "General";
        return Character.toUpperCase(group.charAt(0)) + group.substring(1);
    }

    public static String slug(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("\\W+", "-");
    }

    static String groupIcon(String group) {
        return switch (group == null ? "" : group) {
            case "files" -> "folder";
            case "web" -> "globe";
            case "documents" -> "file-text";
            case "knowledge" -> "library-big";
            case "agents" -> "bot";
            case "todo" -> "list-todo";
            case "attachments" -> "paperclip";
            case "code" -> "terminal";
            case "utilities" -> "settings-2";
            case "workflow", "workflows" -> "workflow";
            case "mcp" -> "plug";
            default -> "tool-case";
        };
    }
}
