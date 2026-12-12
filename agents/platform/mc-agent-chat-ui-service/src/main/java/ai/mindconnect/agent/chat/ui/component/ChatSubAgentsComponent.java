package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.chat.ui.route.SubAgentRoutes;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent.ToolState;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

import java.util.List;
import java.util.Set;

/**
 * The agents this chat can hand work to, as the picker behind the composer's
 * "+ &rarr; Sub-agents".
 */
public final class ChatSubAgentsComponent {

    private ChatSubAgentsComponent() {}

    public static final String BODY_ID = "chat-subagents-body";

    public static UiNode node(SessionId sessionId, List<ManagedAgent> agents, Set<String> selected) {
        var body = UiStack.of(BODY_ID).gap(12);

        if (agents.isEmpty()) {
            body.child(UiText.of("chat-subagents-empty",
                            "No other agents are registered yet. Agents are created in the admin UI.")
                    .withCssClass("chat-picker-empty"));
            return body;
        }

        long on = agents.stream().filter(a -> isOn(selected, a)).count();
        var list = UiList.of("chat-subagents-list",
                "Sub-agents · " + on + " of " + agents.size() + " on").icon("bot");
        for (ManagedAgent agent : agents) {
            String slug = ToolPickerComponent.slug(agent.definition().name());
            var item = UiList.Item.of("chat-subagent-" + slug, agent.definition().name())
                    .icon(ChatAgent.icon(agent))
                    .description(describe(agent))
                    .action(test(sessionId, agent));
            ToolPickerComponent.segments(item, "subagent-" + slug,
                    isOn(selected, agent) ? ToolState.ON : ToolState.OFF,
                    List.of(ToolState.OFF, ToolState.ON),
                    s -> s == ToolState.ON ? "On" : "Off",
                    s -> SubAgentRoutes.setSubAgent(sessionId.value(), agent.definition().name(), s == ToolState.ON));
            list.item(item);
        }
        body.child(list);

        body.child(UiText.of("chat-subagents-hint", on == 0
                        ? "This chat calls no other agent. Switching one on gives it run_agent and list_agents."
                        : "Each sub-agent runs in its own session and reports back to this chat.")
                .withCssClass("chat-picker-hint"));
        return body;
    }

    private static boolean isOn(Set<String> selected, ManagedAgent agent) {
        return selected.stream().anyMatch(agent.definition().name()::equalsIgnoreCase);
    }

    private static String describe(ManagedAgent agent) {
        String description = agent.definition().description();
        if (description != null && !description.isBlank()) {
            return description;
        }
        return ToolPickerComponent.displayGroup(ChatAgent.group(agent));
    }

    private static UiAction test(SessionId sessionId, ManagedAgent agent) {
        return UiAction.secondary("test-" + ToolPickerComponent.slug(agent.definition().name()), "Test")
                .icon("flash")
                .onClick(SubAgentRoutes.subAgentTestDialog(sessionId.value(), agent.definition().name()));
    }
}
