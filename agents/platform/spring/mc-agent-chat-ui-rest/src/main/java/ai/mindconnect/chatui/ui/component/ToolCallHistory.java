package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.tool.AliasTool;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;

/**
 * Turns persisted {@code TOOL_CALL} / {@code TOOL_RESULT} messages back into
 * the cards the chat showed while they were running, so reloading a
 * conversation looks like watching it happen.
 *
 * <p>Cards come out in the order the calls were made, not the order their
 * results landed: every TOOL_CALL message reserves its slots first and the
 * result pass fills a slot in place.
 */
public final class ToolCallHistory {

    private final MessageListComponent.SubAgentTreeProvider subAgentTree;
    /** Whose messages these are: a long result is downloaded from that session. */
    private final ai.mindconnect.agent.SessionId sessionId;
    private final ObjectMapper json;
    /** Whose calls these are, null when unknown: its bindings may show a sub-agent tool under an alias. */
    private final ManagedAgent agent;

    public ToolCallHistory(ai.mindconnect.agent.SessionId sessionId,
                           MessageListComponent.SubAgentTreeProvider subAgentTree, ObjectMapper json,
                           ManagedAgent agent) {
        this.sessionId = sessionId;
        this.subAgentTree = subAgentTree;
        this.json = json;
        this.agent = agent;
    }

    /**
     * One task card per call between {@code fromSeq} and {@code toSeq}, both
     * exclusive. A TOOL_RESULT without its call renders as an output-only card.
     */
    public List<TaskCardComponent> buildHistoricTaskCards(List<ManagedMessage> sorted,
                                                           long fromSeq, long toSeq) {
        // Insertion order is render order; a slot reserved here keeps its
        // place when a later pass fills it (LinkedHashMap.put on a known key).
        LinkedHashMap<String, List<TaskCardComponent>> byCallId = new LinkedHashMap<>();
        java.util.Map<String, String> argsByCallId = new java.util.HashMap<>();
        java.util.Map<String, String> nameByCallId = new java.util.HashMap<>();

        // Reserve the slots: the thought that led to the calls, then one per call.
        for (ManagedMessage m : sorted) {
            if (m.sequence() <= fromSeq || m.sequence() >= toSeq) continue;
            if (m.message().type() != TurnMessage.Type.TOOL_CALL) continue;
            Thoughts.of(m).ifPresent(thought ->
                    byCallId.put("think-" + m.id(), List.of(Thoughts.card(m, thought))));
            try {
                for (ToolCall call : m.message().toolCalls()) {
                    String id = call.callId() == null ? "" : call.callId();
                    nameByCallId.put(id, call.toolName() == null ? "tool" : call.toolName());
                    argsByCallId.put(id, json.writerWithDefaultPrettyPrinter()
                            .writeValueAsString(call.arguments()));
                    if (!id.isEmpty()) byCallId.putIfAbsent(id, List.of());
                }
            } catch (Exception ignored) {}
        }

        for (ManagedMessage m : sorted) {
            if (m.sequence() <= fromSeq || m.sequence() >= toSeq) continue;
            if (m.message().type() != TurnMessage.Type.TOOL_RESULT) continue;
            try {
                String callId   = m.message().callId().orElse("");
                String toolName = m.message().toolName().filter(name -> !name.isEmpty())
                        .orElseGet(() -> nameByCallId.getOrDefault(callId, "tool"));
                String result   = m.message().text();
                long   duration = m.durationMillis().orElse(0L);

                boolean isSubAgent = isSubAgent(toolName);
                // The flag is what the runtime records; results without it carry the prefix.
                boolean failed     = "true".equals(String.valueOf(m.message().metadata().get("failed")))
                        || result.startsWith("Error:");
                String key = callId.isEmpty() ? ("task-hist-" + m.id()) : callId;

                // Prefer the nested tree of child sessions; a flat card only when none resolve.
                if (isSubAgent && !callId.isEmpty()) {
                    List<TaskCardComponent> subCards = subAgentTree.cardsFor(
                            callId, false, argsByCallId.get(callId), result);
                    if (subCards != null && !subCards.isEmpty()) {
                        byCallId.put(key, subCards);
                        continue;
                    }
                }

                String header;
                String displayName;
                if (isSubAgent) {
                    displayName = extractSubAgentName(argsByCallId.get(callId)).orElse("sub-agent");
                    header = failed ? TaskCardComponent.failedSubAgentHeader(displayName)
                            : m.durationMillis().isPresent() ? TaskCardComponent.doneSubAgentHeader(displayName, duration)
                            : TaskCardComponent.historicSubAgentHeader(displayName);
                } else {
                    displayName = toolName;
                    header = failed
                            ? TaskCardComponent.failedToolHeader(displayName, duration, result)
                            : TaskCardComponent.doneToolHeader(displayName, duration);
                }

                String body = TaskCardComponent.taskCardBody(argsByCallId.get(callId), result,
                        ai.mindconnect.chatui.ui.controller.ToolResultDownloadController.url(sessionId, m.id()));
                String nodeId = "task-hist-" + m.id();
                byCallId.put(key, List.of(TaskCardComponent.historic(nodeId, header, body)));
            } catch (Exception ignored) {}
        }

        // Sub-agents still running on a reload mid-turn: the TOOL_CALL is
        // persisted before dispatch, so the call id is known without a result.
        for (ManagedMessage m : sorted) {
            if (m.sequence() <= fromSeq || m.sequence() >= toSeq) continue;
            if (m.message().type() != TurnMessage.Type.TOOL_CALL) continue;
            try {
                for (ToolCall call : m.message().toolCalls()) {
                    String id   = call.callId() == null ? "" : call.callId();
                    String name = call.toolName();
                    boolean isSubAgent = isSubAgent(name);
                    if (!isSubAgent || id.isEmpty() || !byCallId.getOrDefault(id, List.of()).isEmpty()) continue;
                    List<TaskCardComponent> subCards = subAgentTree.cardsFor(
                            id, true, argsByCallId.get(id), null);
                    if (subCards != null && !subCards.isEmpty()) {
                        byCallId.put(id, subCards);
                    }
                }
            } catch (Exception ignored) {}
        }

        return byCallId.values().stream().flatMap(List::stream).toList();
    }

    /** The agent a run_agent call names, or the agents of a run_agents call's tasks, in their order. */
    private java.util.Optional<String> extractSubAgentName(String argsJson) {
        if (argsJson == null) return java.util.Optional.empty();
        try {
            JsonNode node = json.readTree(argsJson);
            List<String> names = new java.util.ArrayList<>();
            names.add(node.path("name").asText(""));
            node.path("tasks").forEach(task -> names.add(task.path("name").asText("")));
            names.removeIf(String::isBlank);
            return names.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of(String.join(", ", names));
        } catch (Exception e) {
            return java.util.Optional.empty();
        }
    }

    private boolean isSubAgent(String toolName) {
        String tool = agent == null ? toolName : AliasTool.registryName(agent.definition(), toolName);
        return "run_agent".equals(tool) || "run_agents".equals(tool);
    }
}
