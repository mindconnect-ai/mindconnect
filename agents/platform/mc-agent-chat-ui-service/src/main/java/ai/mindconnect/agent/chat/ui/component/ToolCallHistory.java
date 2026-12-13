package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.route.ChatFileRoutes;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;

/**
 * Turns persisted {@code TOOL_CALL} / {@code TOOL_RESULT} messages back into
 * the cards the chat showed while they were running, so reloading a
 * conversation looks like watching it happen.
 */
public final class ToolCallHistory {

    private final MessageListComponent.StoredCallReader callReader;
    private final ai.mindconnect.agent.SessionId sessionId;
    private final ObjectMapper json;

    public ToolCallHistory(ai.mindconnect.agent.SessionId sessionId,
                           MessageListComponent.StoredCallReader callReader, ObjectMapper json) {
        this.sessionId = sessionId;
        this.callReader = callReader;
        this.json = json;
    }

    public static String runningCallNodeId(ai.mindconnect.agent.loop.domain.TurnId turn, String callId) {
        return "task-call-" + (turn == null ? "" : turn.value() + "-") + callId;
    }

    public static ai.mindconnect.ui.model.UiList.Item cancelledNotice(ai.mindconnect.agent.loop.domain.TurnId turn) {
        String id = "turn-cancelled-" + turn.value();
        return ai.mindconnect.ui.model.UiList.Item.of(id, "Cancelled")
                .content(ai.mindconnect.ui.ext.markdown.UiMarkdown.of(id + "-md", "The turn was cancelled.")
                        .withCssClass("bot-message"));
    }

    public List<TaskCardComponent> buildHistoricTaskCards(List<ManagedMessage> sorted,
                                                           long fromSeq, long toSeq) {
        LinkedHashMap<String, List<TaskCardComponent>> byCallId = new LinkedHashMap<>();
        java.util.Map<String, String> argsByCallId = new java.util.HashMap<>();
        java.util.Map<String, String> nameByCallId = new java.util.HashMap<>();
        java.util.Map<String, String> toolByCallId = new java.util.HashMap<>();
        java.util.Map<String, ToolCall> calls = new java.util.LinkedHashMap<>();
        java.util.Map<String, TurnMessage> messageByCallId = new java.util.HashMap<>();

        java.util.Set<String> approvalTimedOut = new java.util.HashSet<>();
        for (ManagedMessage m : sorted) {
            if (m.message().interruptionTimedOut()) {
                m.message().callId().ifPresent(approvalTimedOut::add);
            }
        }

        for (ManagedMessage m : sorted) {
            if (m.sequence() <= fromSeq || m.sequence() >= toSeq) continue;
            if (m.message().type() != TurnMessage.Type.TOOL_CALL) continue;
            StoredThinking.of(m).ifPresent(thought ->
                    byCallId.put("think-" + m.id(), List.of(StoredThinking.card(m, thought))));
            try {
                for (ToolCall call : m.message().toolCalls()) {
                    String id = call.callId() == null ? "" : call.callId();
                    nameByCallId.put(id, call.toolName() == null ? "tool" : call.toolName());
                    if (call.tool() != null) toolByCallId.put(id, call.tool());
                    argsByCallId.put(id, json.writerWithDefaultPrettyPrinter()
                            .writeValueAsString(call.arguments()));
                    if (!id.isEmpty()) {
                        byCallId.putIfAbsent(id, List.of());
                        calls.put(id, call);
                        messageByCallId.put(id, m.message());
                    }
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

                boolean isSubAgent = isSubAgent(toolByCallId.getOrDefault(callId, toolName));
                boolean failed     = "true".equals(String.valueOf(m.message().metadata().get("failed")))
                        || result.startsWith("Error:");
                String key = callId.isEmpty() ? ("task-hist-" + m.id()) : callId;

                if (isSubAgent && !callId.isEmpty()) {
                    List<TaskCardComponent> subCards = callReader.cardsFor(
                            callId, argsByCallId.get(callId), result);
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
                            ? TaskCardComponent.failedToolHeader(displayName, duration, result,
                                    approvalTimedOut.contains(callId))
                            : TaskCardComponent.doneToolHeader(displayName, duration);
                }

                String body = TaskCardComponent.taskCardBody(argsByCallId.get(callId), result,
                        resultUrl(sessionId, m.id()));
                String nodeId = "task-hist-" + m.id();
                byCallId.put(key, List.of(TaskCardComponent.historic(nodeId, header, body)));
            } catch (Exception ignored) {}
        }

        calls.forEach((id, call) -> {
            if (!byCallId.get(id).isEmpty()) return;
            if (isSubAgent(call.tool())) {
                List<TaskCardComponent> subCards = callReader.cardsFor(id, argsByCallId.get(id), null);
                if (subCards != null && !subCards.isEmpty()) {
                    byCallId.put(id, subCards);
                }
            } else if (callReader.underWay(messageByCallId.get(id))) {
                byCallId.put(id, List.of(TaskCardComponent.runningTool(
                        runningCallNodeId(messageByCallId.get(id).turnId(), id), call.toolName(), call.arguments(), json)));
            }
        });

        return byCallId.values().stream().flatMap(List::stream).toList();
    }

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

    public static boolean isSubAgent(String tool) {
        return "run_agent".equals(tool) || "run_agents".equals(tool);
    }

    public static String resultUrl(SessionId sessionId, String messageId) {
        return sessionId == null || messageId == null ? null : ChatFileRoutes.TOOL_RESULT.url(sessionId.value(), messageId);
    }
}
