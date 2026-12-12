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
 *
 * <p>Cards come out in the order the calls were made, not the order their
 * results landed: every TOOL_CALL message reserves its slots first and the
 * result pass fills a slot in place.
 */
public final class ToolCallHistory {

    private final MessageListComponent.StoredCallReader callReader;
    /** Whose messages these are: a long result is downloaded from that session. */
    private final ai.mindconnect.agent.SessionId sessionId;
    private final ObjectMapper json;

    public ToolCallHistory(ai.mindconnect.agent.SessionId sessionId,
                           MessageListComponent.StoredCallReader callReader, ObjectMapper json) {
        this.sessionId = sessionId;
        this.callReader = callReader;
        this.json = json;
    }

    /**
     * The node of a call's card while it runs, the same whether the live stream drew it or a page
     * rendered mid-turn: the stream's result then lands on either. The turn keeps it apart from a
     * call of an earlier turn that was given the same id.
     */
    public static String runningCallNodeId(ai.mindconnect.agent.loop.domain.TurnId turn, String callId) {
        return "task-call-" + (turn == null ? "" : turn.value() + "-") + callId;
    }

    /**
     * What the list says under all a cancelled turn left, the same whether the turn's end drew it or
     * a page rendered later. A cancel is the user's own choice, so it reads as a plain note, never
     * as an error.
     */
    public static ai.mindconnect.ui.model.UiList.Item cancelledNotice(ai.mindconnect.agent.loop.domain.TurnId turn) {
        String id = "turn-cancelled-" + turn.value();
        return ai.mindconnect.ui.model.UiList.Item.of(id, "Cancelled")
                .content(ai.mindconnect.ui.ext.markdown.UiMarkdown.of(id + "-md", "The turn was cancelled.")
                        .withCssClass("bot-message"));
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
        // The tool each call stood for, as the call carries it: a sub-agent tool may have been called under an alias.
        java.util.Map<String, String> toolByCallId = new java.util.HashMap<>();
        // Every call with an id, in the order made, and the message that carries it.
        java.util.Map<String, ToolCall> calls = new java.util.LinkedHashMap<>();
        java.util.Map<String, TurnMessage> messageByCallId = new java.util.HashMap<>();

        // The calls whose approval nobody answered in time, as their stored questions say.
        java.util.Set<String> approvalTimedOut = new java.util.HashSet<>();
        for (ManagedMessage m : sorted) {
            if (m.message().interruptionTimedOut()) {
                m.message().callId().ifPresent(approvalTimedOut::add);
            }
        }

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
                // The flag is what the runtime records; results without it carry the prefix.
                boolean failed     = "true".equals(String.valueOf(m.message().metadata().get("failed")))
                        || result.startsWith("Error:");
                String key = callId.isEmpty() ? ("task-hist-" + m.id()) : callId;

                // Prefer the nested tree of child sessions; a flat card only when none resolve.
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

        // The calls without a result: the TOOL_CALL is stored before the call runs, so a page drawn
        // mid-turn shows those of the turn under way running, as the live stream does; a call an
        // ended turn left without one runs no more. A sub-agent's shows its session's tree.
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

    /** Whether a call of this tool runs a sub-agent, whose card is the sub-agent's, not the call's. */
    public static boolean isSubAgent(String tool) {
        return "run_agent".equals(tool) || "run_agents".equals(tool);
    }

    public static String resultUrl(SessionId sessionId, String messageId) {
        return sessionId == null || messageId == null ? null : ChatFileRoutes.TOOL_RESULT.url(sessionId.value(), messageId);
    }
}
