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
 * What an agent may reach for, as a picker of every tool there is: behind the
 * chat composer's "+ &rarr; Tools" and behind "Choose tools" on an agent's
 * Tools tab. It does not know which agent it edits; the caller hands in what
 * a click does.
 *
 * <p>Tool search is not a setting of its own: the agent has it exactly when
 * something is set to Search, and it finds exactly those. A group's switch
 * sets the tools the group holds now; one added later starts off.
 *
 * <p>No Apply: every click is its own request. A group opens when something
 * in it is on or searchable, so an agent's actual reach is visible without a
 * click.
 */
public final class ToolPickerComponent {

    private ToolPickerComponent() {}

    /**
     * Stable, so a toggle can REPLACE it in place. The {@code chat-} ids are
     * what {@code chat-ui.css} styles, on the admin's pages too.
     */
    public static final String BODY_ID = "chat-tools-body";

    public enum ToolState {
        /** Not bound: the agent cannot use it. */
        OFF,
        /** Bound and offered to the model from the first step on. */
        ON,
        /** Bound as deferred: in the context only once tool search found it. */
        SEARCH
    }

    /**
     * @param byGroup   every tool the agent may be given, by rubric
     * @param states    the tools the agent binds, and how; a missing name is off
     * @param subgroups tool name &rarr; the finer source it comes from (an MCP
     *                  server, a workflow), for the rows that have one
     * @param toolClick what choosing a state for one tool does: tool name, state &rarr; trigger
     * @param groupClick what choosing a state for a whole group does: group, state &rarr; trigger
     */
    public static UiNode node(Map<String, ? extends Collection<String>> byGroup,
                              Map<String, ToolState> states, Map<String, String> subgroups,
                              BiFunction<String, ToolState, UiTrigger> toolClick,
                              BiFunction<String, ToolState, UiTrigger> groupClick) {
        return node(byGroup, states, subgroups, toolClick, groupClick, ConnectionChipComponent.ForPicker.NONE);
    }

    /**
     * With the accounts the groups run on: a group's chips sit in its heading,
     * and the check — fired once the picker is on screen — brings them back
     * with each account tried out.
     */
    public static UiNode node(Map<String, ? extends Collection<String>> byGroup,
                              Map<String, ToolState> states, Map<String, String> subgroups,
                              BiFunction<String, ToolState, UiTrigger> toolClick,
                              BiFunction<String, ToolState, UiTrigger> groupClick,
                              ConnectionChipComponent.ForPicker forPicker) {
        var body = UiStack.of(BODY_ID).gap(12);
        Map<String, UiNode> chips = forPicker.chips();

        // Counted over the rows the picker shows, as onCount does.
        var shown = offered(byGroup);
        long on = count(shown, states, ToolState.ON);
        long searchable = count(shown, states, ToolState.SEARCH);
        var groups = UiList.of("chat-tools-groups",
                "Tools · " + on + " on, " + searchable + " by search, " + shown.size() + " available")
                .icon("wrench");

        new TreeMap<String, Collection<String>>(byGroup).forEach((group, names) -> {
            var sorted = new TreeSet<>(names);
            long reachable = sorted.stream().filter(states::containsKey).count();
            String gid = "chat-tool-group-" + slug(group);
            // Empty label: the collapse summary is the heading, and a label
            // would repeat the group name inside the open section.
            var rows = UiList.of(gid + "-rows", "");
            for (String name : sorted) {
                rows.item(row(group, name, subgroups.get(name),
                        states.getOrDefault(name, ToolState.OFF), toolClick));
            }
            String heading = displayGroup(group) + "  ·  " + reachable + " of " + sorted.size();
            var groupItem = UiList.Item.of(gid, "").content(rows);
            UiNode chipRow = chips.get(group);
            if (chipRow == null) {
                groupItem.collapsible(heading, reachable > 0, gid + "-sum");
            } else {
                // The chips go under the name: the group's switch sits on the name's line.
                groupItem.collapsible(UiStack.of(gid + "-heading").direction(UiStack.Direction.VERTICAL).gap(4)
                        .child(UiText.of(gid + "-sum", heading))
                        .child(chipRow)
                        .withCssClass("chat-conn-heading"), reachable > 0);
            }
            // The group's switch shows a state only when all its tools share it.
            var common = sorted.stream().map(n -> states.getOrDefault(n, ToolState.OFF))
                    .distinct().toList();
            segments(groupItem, "tool-group-" + slug(group), common.size() == 1 ? common.get(0) : null,
                    List.of(ToolState.values()), ToolPickerComponent::label,
                    s -> groupClick.apply(group, s));
            groups.item(groupItem);
        });
        body.child(groups);

        if (forPicker.check() != null) {
            // chat-ui.js clicks it once it is on screen: the picker opens at once, the checks follow.
            UiText checkNow = UiText.of("chat-tools-conn-check", "").withCssClass("chat-autoload");
            checkNow.setOnClick(forPicker.check());
            body.child(checkNow.hidden());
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

    /**
     * Every tool the registry hands out, by group, without the tools the
     * session's plugins offer by themselves ({@code derived}): a row for them
     * would be a switch that argues with the sub-agent picker or with Search.
     */
    public static TreeMap<String, Set<String>> offeredByGroup(ToolRegistry toolRegistry, Set<String> derived) {
        var byGroup = new TreeMap<String, Set<String>>();
        toolRegistry.toolNamesByGroup().forEach((group, names) -> {
            var visible = new TreeSet<>(names);
            visible.removeAll(derived);
            if (!visible.isEmpty()) byGroup.put(group, visible);
        });
        return byGroup;
    }

    /** Tool name &rarr; the finer source the registry names for it, for the offered tools that have one. */
    public static Map<String, String> subgroups(ToolRegistry toolRegistry,
                                                Map<String, ? extends Collection<String>> byGroup) {
        var subgroups = new HashMap<String, String>();
        byGroup.values().forEach(names -> names.forEach(name -> {
            String subgroup = toolRegistry.subgroupOf(name);
            if (subgroup != null && !subgroup.isBlank()) subgroups.put(name, subgroup);
        }));
        return subgroups;
    }

    public static Set<String> offered(Map<String, ? extends Collection<String>> byGroup) {
        var names = new TreeSet<String>();
        if (byGroup != null) byGroup.values().forEach(names::addAll);
        return names;
    }

    /**
     * The picker's "on" count and the "+" menu's Tools badge, in one place so
     * the two cannot differ. Counted over the rows the picker shows: a binding
     * the registry cannot resolve here has no row and never reaches the model.
     *
     * @param offered every tool name the registry can hand out
     */
    public static int onCount(ManagedAgent agent, Collection<String> offered) {
        return (int) count(offered, states(agent), ToolState.ON);
    }

    private static long count(Collection<String> offered, Map<String, ToolState> states, ToolState state) {
        return offered == null ? 0
                : offered.stream().distinct().filter(n -> states.get(n) == state).count();
    }

    private static UiList.Item row(String group, String name, String subgroup, ToolState state,
                                   BiFunction<String, ToolState, UiTrigger> click) {
        var item = UiList.Item.of("chat-tool-" + slug(name), name)
                .icon(groupIcon(group))
                .description(subgroup == null || subgroup.isBlank() ? null : "from " + subgroup);
        segments(item, "tool-" + slug(name), state, List.of(ToolState.values()),
                ToolPickerComponent::label, s -> click.apply(name, s));
        return item;
    }

    private static String label(ToolState state) {
        return switch (state) {
            case OFF -> "Off";
            case ON -> "On";
            case SEARCH -> "Search";
        };
    }

    /**
     * A segmented switch; the current choice has no trigger, and with
     * {@code current} {@code null} every choice is a click away. The ids carry
     * the choice, so the buttons stay apart when a redraw morphs them in place.
     */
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

    /** Groups are lowercase machine names ({@code files}, {@code web}); capitalize for display. */
    public static String displayGroup(String group) {
        if (group == null || group.isBlank()) return "General";
        return Character.toUpperCase(group.charAt(0)) + group.substring(1);
    }

    /** A node id has to survive being a DOM id — a tool name or a group need not. */
    public static String slug(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("\\W+", "-");
    }

    /** An unknown group gets the generic toolbox. */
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
