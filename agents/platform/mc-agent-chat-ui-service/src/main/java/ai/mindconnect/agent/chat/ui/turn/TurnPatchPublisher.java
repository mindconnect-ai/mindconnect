package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.stream.StreamBus;
import ai.mindconnect.agent.chat.ui.component.TaskCardComponent;
import ai.mindconnect.agent.chat.ui.component.ToolCallHistory;
import ai.mindconnect.agent.chat.ui.component.ChatConversationComponent;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Chat UI: one turn of a chat drawn on the session's stream while it runs, from its beginning through every
 * wait for an answer to its end, with the open cards, the reply so far and the catch-up frames a late page needs.
 */
final class TurnPatchPublisher implements TurnListener {

    private static final Logger log = LoggerFactory.getLogger(TurnPatchPublisher.class);
    private static final AtomicLong LIVE_NODE_SEQ = new AtomicLong(System.currentTimeMillis());

    private final ChatStreamPublisher streamPublisher;
    private final ChatStreamBusRegistry streamBusRegistry;
    private final ObjectMapper objectMapper;
    private final ManagedSessionHandle chatHandle;
    private final SessionId chat;
    private final TurnId turn;
    private final String channelId;
    private final StreamBus bus;
    private final RunningTurnStreamRegistry.Handle handle;
    private final ChatConversationComponent view;
    private final String turnKey = liveNodeKey();
    private final String typingId;
    private final String pendingId;
    private final StringBuilder reply = new StringBuilder();
    private final Map<String, LiveThinking> thinkings = new HashMap<>();
    private final LinkedHashMap<String, LiveTask> tasks = new LinkedHashMap<>();
    private final Map<UUID, SessionId> taskToSession = new HashMap<>();
    private final List<TaskCardComponent> reviewerVerdicts = new ArrayList<>();
    private boolean replying;
    private boolean waiting;
    private boolean heardStretch = true;

    TurnPatchPublisher(ChatStreamPublisher streamPublisher, ChatStreamBusRegistry streamBusRegistry,
                       ObjectMapper objectMapper, ManagedSessionHandle chatHandle,
                TurnId turn, RunningTurnStreamRegistry.Handle handle, ChatConversationComponent view) {
        this.streamPublisher = streamPublisher;
        this.streamBusRegistry = streamBusRegistry;
        this.objectMapper = objectMapper;
        this.chatHandle = chatHandle;
        this.chat = chatHandle.sessionId();
        this.turn = turn;
        this.handle = handle;
        this.view = view;
        this.channelId = handle.channelId();
        this.typingId = "bot-typing-" + chat.value() + "-" + turnKey;
        this.pendingId = "bot-pending-" + chat.value() + "-" + turnKey;
        this.bus = streamBusRegistry.bus(channelId);
    }

    static String liveNodeKey() {
        return Long.toString(LIVE_NODE_SEQ.incrementAndGet(), 36);
    }

    private List<LiveTask> openCalls(List<TurnMessage> written) {
        Set<String> answered = new HashSet<>();
        written.stream().filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .forEach(message -> message.callId().ifPresent(answered::add));
        List<LiveTask> open = new ArrayList<>();
        for (TurnMessage message : written) {
            for (ToolCall call : message.toolCalls()) {
                if (answered.contains(call.callId()) || ToolCallHistory.isSubAgent(call.tool())) continue;
                open.add(new LiveTask(ToolCallHistory.runningCallNodeId(turn, call.callId()), call.callId(),
                        call.toolName(), call.arguments(), null));
            }
        }
        return open;
    }

    static UUID taskOf(SessionId subSession) {
        return UUID.nameUUIDFromBytes(subSession.value().getBytes(StandardCharsets.UTF_8));
    }

    void begin() {
        publish(view.streamStart(typingId));
        publish(streamPublisher.waitingList(chatHandle));
        streamBusRegistry.rememberBubble(channelId, streamPublisher.json(view.streamTyping(typingId)));
    }

    void join(List<TurnMessage> written) {
        heardStretch = false;
        openCalls(written).forEach(call -> tasks.put(toolKey(null, call.callId), call));
        publish(view.headerOnly());
        begin();
    }

    @Override
    public void onEvent(TurnEvent event) {
        boolean own = event.sessionId().equals(chat);
        switch (event.event()) {
            case SessionStreamEvent.Resumed resumed -> resumed();
            case SessionStreamEvent.SubAgentStarted started when !own ->
                    subAgentStarted(event.sessionId(), started.agentName());
            case SessionStreamEvent.Other other when own -> review(event);
            case SessionStreamEvent.Other other -> { }
            case StreamEvent told when own -> ownEvent(told);
            case StreamEvent told -> subAgentEvent(event.sessionId(), told);
        }
    }

    @Override
    public void onDelta(TurnDelta delta) {
        if (delta.sessionId().equals(chat)) {
            ownDelta(delta);
        } else {
            subAgentDelta(delta.sessionId(), delta);
        }
    }

    private void ownDelta(TurnDelta delta) {
        LiveThinking thinking = thinkingFor(null);
        switch (delta.kind()) {
            case THINKING -> {
                if (heardStretch) {
                    onThinking(thinking, delta.text());
                }
            }
            case TEXT -> {
                closeThinking(thinking, true);
                if (!heardStretch) {
                    return;
                }
                reply.append(delta.text());
                if (!replying) {
                    streamBusRegistry.rememberBubble(channelId, publish(view.streamFirstToken(pendingId, typingId)));
                    replying = true;
                }
                streamBusRegistry.rememberText(channelId, publish(view.streamToken(pendingId, reply.toString())));
            }
        }
    }

    private void ownEvent(StreamEvent event) {
        closeThinking(thinkingFor(null), false);
        if (event instanceof SessionStreamEvent.Steered) {
            publish(streamPublisher.waitingList(chatHandle));
        }
        if (event instanceof TurnStreamEvent.MessageWritten written) {
            heardStretch = true;
            TurnMessage message = written.message();
            if (message.type() == TurnMessage.Type.USER) {
                publish(ChatStreamPublisher.userSaid(view, chat, message));
            } else if (message.type() == TurnMessage.Type.TOOL_CALL) {
                streamBusRegistry.forgetCardsStartingWith(channelId, "task-think-" + chat.value() + "-");
            }
            drawToolMessage(message, null);
        }
    }

    @Override
    public void onWaiting(Turn stood) {
        waiting = true;
        if (!replying) {
            publish(view.streamWaiting(typingId));
            streamBusRegistry.rememberBubble(channelId, null);
        }
    }

    private void resumed() {
        if (!waiting) return;
        waiting = false;
        if (!replying) {
            streamBusRegistry.rememberBubble(channelId, publish(view.streamTyping(typingId)));
        }
    }

    private void subAgentStarted(SessionId subSession, String agentName) {
        UUID taskId = taskOf(subSession);
        if (tasks.containsKey("sub-" + taskId)) {
            return;
        }
        log.info("sub-agent started: {}", agentName);
        UUID caller = streamPublisher.callerOf(subSession);
        startSubAgentCard(tasks.containsKey("sub-" + caller) ? caller : null, subSession, agentName);
    }

    private void subAgentEvent(SessionId subSession, StreamEvent event) {
        closeThinking(thinkingFor(null), false);
        UUID taskId = taskOf(subSession);
        LiveTask card = tasks.get("sub-" + taskId);
        if (card == null) {
            return;
        }
        closeThinking(thinkingFor(scopeOf(taskId)), false);
        switch (event) {
            case TurnStreamEvent.MessageWritten written -> drawToolMessage(written.message(), taskId);
            case SessionStreamEvent.SubAgentDone ended -> {
                log.info("sub-agent done: {}", card.name);
                finishSubAgentCard(taskId, ended.error() != null ? "Error: " + ended.error()
                        : ended.text() == null ? "" : ended.text());
            }
            default -> { }
        }
    }

    private void subAgentDelta(SessionId subSession, TurnDelta delta) {
        closeThinking(thinkingFor(null), false);
        UUID taskId = taskOf(subSession);
        if (!tasks.containsKey("sub-" + taskId)) {
            return;
        }
        LiveThinking thinking = thinkingFor(scopeOf(taskId));
        if (delta.kind() == TurnDelta.Kind.THINKING) {
            onThinking(thinking, delta.text());
        } else {
            closeThinking(thinking, false);
        }
    }

    private void review(TurnEvent notice) {
        String nodePrefix = "task-reviewer-" + chat.value() + "-" + turnKey + "-";
        notice.as(ResponseReviewPlugin.REVIEW_STARTED).ifPresent(started -> publish(appendCard(null,
                TaskCardComponent.runningReviewer(nodePrefix + started.reviewer(), started.reviewer()))));
        notice.as(ResponseReviewPlugin.REVIEW_FINISHED).ifPresent(finished -> {
            var verdict = TaskCardComponent.doneReviewer(nodePrefix + finished.reviewer(), finished.reviewer(),
                    finished.verdict().name(), null);
            publish(view.streamTaskUpdate(verdict));
            reviewerVerdicts.add(verdict);
        });
    }

    @Override
    public void onEnded(Turn ended) {
        streamPublisher.release(handle);
        try {
            for (LiveThinking open : thinkings.values()) closeThinking(open, false);
            publish(streamPublisher.waitingList(chatHandle));
            switch (ended.status()) {
                case CANCELLED -> {
                    log.info("Chat turn {} cancelled in session {}", turn.value(), chat.value());
                    publish(streamPublisher.callsClosed(chatHandle, turn) ? streamPublisher.storedConversation(chatHandle, turn).streamDone(typingId)
                            : view.streamCancelled(typingId, ToolCallHistory.cancelledNotice(turn)));
                }
                case FAILED -> {
                    String failure = ended.failure().map(TurnFailure::message).orElse("The turn failed");
                    log.debug("Chat turn {} failed in session {}: {}", turn.value(), chat.value(), failure);
                    publish(view.streamError(failure, typingId));
                    bus.publish("error", failure);
                }
                default -> {
                    ChatConversationComponent done = streamPublisher.storedConversation(chatHandle, turn);
                    publish(done.streamDone(typingId));
                    reviewerVerdicts.forEach(verdict -> publish(done.streamTaskStart(verdict)));
                }
            }
        } catch (RuntimeException e) {
            log.error("Drawing the end of turn {} failed", turn.value(), e);
        } finally {
            bus.publish("done", "");
            streamBusRegistry.turnEnded(channelId);
        }
    }

    private void drawToolMessage(TurnMessage message, UUID parentTaskId) {
        switch (message.type()) {
            case TOOL_CALL -> message.toolCalls().stream()
                    .filter(call -> !ToolCallHistory.isSubAgent(call.tool()))
                    .forEach(call -> startToolCard(parentTaskId, message.turnId(), call));
            case TOOL_RESULT -> finishToolCard(parentTaskId, message);
            case INTERRUPTION -> {
                LiveTask asking = tasks.get(toolKey(scopeOf(parentTaskId), message.callId().orElse("")));
                if (asking != null && message.interruptionTimedOut()) {
                    asking.approvalTimedOut = true;
                }
            }
            default -> { }
        }
    }

    private void startToolCard(UUID parentTaskId, TurnId callTurn, ToolCall call) {
        log.info("tool started: {}", call.toolName());
        String scope = scopeOf(parentTaskId);
        String node = ToolCallHistory.runningCallNodeId(callTurn, call.callId());
        tasks.put(toolKey(scope, call.callId()),
                new LiveTask(node, call.callId(), call.toolName(), call.arguments(), parentTaskId));
        publish(appendCard(scope, TaskCardComponent.runningTool(node, call.toolName(), call.arguments(),
                objectMapper)));
    }

    private void finishToolCard(UUID parentTaskId, TurnMessage result) {
        LiveTask lt = tasks.get(toolKey(scopeOf(parentTaskId), result.callId().orElse("")));
        if (lt == null || lt.done) return;
        lt.done = true;
        boolean failed = Boolean.TRUE.equals(result.metadata().get("failed"));
        log.info("tool {}: {}", failed ? "failed" : "done", lt.name);
        SessionId keptIn = parentTaskId == null ? chat : taskToSession.get(parentTaskId);
        long durationMs = result.duration().map(Duration::toMillis).orElse(0L);
        publish(view.streamTaskUpdate(TaskCardComponent.finishedTool(lt.nodeId, lt.name,
                TaskCardComponent.prettyJson(lt.input, objectMapper), new TaskCardComponent.ToolOutcome(
                        result.text(), durationMs, failed, ToolCallHistory.resultUrl(keptIn, result.id()),
                        lt.approvalTimedOut))));
    }

    private static String toolKey(String scope, String callId) {
        return "tool-" + (scope == null ? "top" : scope) + "-" + callId;
    }

    private void startSubAgentCard(UUID parentTaskId, SessionId subSession, String agentName) {
        UUID taskId = taskOf(subSession);
        String cardKey = subSession.value();
        taskToSession.put(taskId, subSession);
        String scope = scopeOf(parentTaskId);
        String node = "task-sub-" + cardKey;
        tasks.put("sub-" + taskId, new LiveTask(node, null, agentName, null, parentTaskId));
        publish(appendCard(scope, TaskCardComponent.runningSubAgent(
                new TaskCardComponent.SubAgentCall(node, agentName, cardKey, ""))));
    }

    private void finishSubAgentCard(UUID taskId, String text) {
        LiveTask lt = tasks.get("sub-" + taskId);
        if (lt == null) return;
        lt.done = true;
        SessionId subSession = taskToSession.get(taskId);
        String tid = subSession != null ? subSession.value() : taskId.toString();
        var summary = TaskCardComponent.doneSubAgentSummary(tid, lt.name, System.currentTimeMillis() - lt.startedAt);
        publish(view.streamSubAgentDone(summary, TaskCardComponent.stackId(tid),
                TaskCardComponent.subAgentAnswer(tid, text)));
    }

    private String scopeOf(UUID parentTaskId) {
        if (parentTaskId == null) return null;
        SessionId sid = taskToSession.get(parentTaskId);
        return sid != null ? sid.value() : parentTaskId.toString();
    }

    private UiPatch appendCard(String scope, TaskCardComponent card) {
        if (scope == null) {
            return view.streamTaskStart(card);
        }
        return view.streamTaskStartInto(TaskCardComponent.childListId(scope), card);
    }

    private LiveThinking thinkingFor(String scope) {
        String key = scope == null ? chat.value() : scope;
        return thinkings.computeIfAbsent(key, k -> new LiveThinking(k, scope));
    }

    private void onThinking(LiveThinking thinking, String text) {
        if (!thinking.open()) {
            thinking.start();
            thinking.append(text);
            streamBusRegistry.rememberCard(channelId, thinking.nodeId(), publish(appendCard(thinking.scope(),
                    TaskCardComponent.runningThinking(thinking.nodeId(), thinking.text()))));
            return;
        }
        if (thinking.append(text)) {
            publish(view.streamThinking(thinking.nodeId(), thinking.text()));
            streamBusRegistry.rememberCard(channelId, thinking.nodeId(), streamPublisher.json(appendCard(thinking.scope(),
                    TaskCardComponent.runningThinking(thinking.nodeId(), thinking.text()))));
        }
    }

    private void closeThinking(LiveThinking thinking, boolean keepForJoiners) {
        if (!thinking.open()) return;
        String nodeId = thinking.nodeId();
        TaskCardComponent done = thinking.close();
        publish(view.streamTaskUpdate(done));
        if (keepForJoiners) {
            streamBusRegistry.rememberCard(channelId, nodeId, streamPublisher.json(appendCard(thinking.scope(), done)));
        } else {
            streamBusRegistry.forgetCard(channelId, nodeId);
        }
    }

    private String publish(UiPatch patch) {
        return streamPublisher.publish(bus, patch);
    }
}
