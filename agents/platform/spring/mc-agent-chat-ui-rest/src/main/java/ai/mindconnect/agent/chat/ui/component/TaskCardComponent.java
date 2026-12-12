package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * One tool-call, thinking, reviewer or sub-agent card, rendered as a
 * collapsible {@code <details>} list item. Running, done and failed differ in
 * header and body; every card renders client-collapsed.
 *
 * <p><b>Sub-agent cards build a real tree:</b> the body holds a nested
 * {@link UiList} with a stable id ({@link #childListId(String)}) that the
 * sub-agent's own cards are appended into, so the DOM mirrors the call
 * hierarchy and patches resolve by id at any depth.
 */
public final class TaskCardComponent implements UiComponent {

    private final String nodeId;
    private final String headerLabel;
    private final UiNode body;
    private final boolean open;
    /** When set, the {@code <summary>} text is wrapped in a span with this id so it can be REPLACEd alone. */
    private final String summaryId;

    public TaskCardComponent(String nodeId, String headerLabel,
                             UiNode body, boolean open) {
        this(nodeId, headerLabel, body, open, null);
    }

    public TaskCardComponent(String nodeId, String headerLabel,
                             UiNode body, boolean open, String summaryId) {
        this.nodeId = nodeId;
        this.headerLabel = headerLabel;
        this.body = body;
        this.open = open;
        this.summaryId = summaryId;
    }

    public TaskCardComponent(String nodeId, String headerLabel,
                             String bodyMarkdown, boolean open) {
        this(nodeId, headerLabel,
                UiMarkdown.of(bodyId(nodeId), bodyMarkdown)
                        .<UiMarkdown>withCssClass("task-card-body"),
                open);
    }

    /** What a patch that grows the body alone REPLACEs. */
    public static String bodyId(String nodeId) {
        return nodeId + "-md";
    }

    /** The sub-agent card's summary span: the marker stays visible while collapsed. */
    public static String summaryId(String taskId) {
        return "subsummary-" + taskId;
    }

    @Override
    public String id() {
        return nodeId;
    }

    /**
     * Derived from the task id alone, so the streaming handler can APPEND a
     * child card without holding the card object.
     */
    public static String childListId(String subAgentTaskId) {
        return "subtasks-" + subAgentTaskId;
    }

    /**
     * A single-item {@link UiList} wrapper, which APPEND on the message list
     * takes directly. A card already on the page is updated with
     * {@link #updateInPlace()}, never by REPLACEing its {@code <li>} with this.
     */
    @Override
    public UiList render() {
        var wrapper = UiList.of("task-wrapper-" + nodeId, null);
        // Client-collapsed: the morpher leaves `open` alone, so a live update
        // cannot snap a card the user opened back shut.
        var item = UiList.Item.of(nodeId, "").content(body)
                .collapsibleClient(headerLabel, summaryNodeId());
        wrapper.item(item);
        return wrapper;
    }

    /** Every card has one, so a live update can swap the header alone. */
    public String summaryNodeId() {
        return summaryId != null ? summaryId : nodeId + "-summary";
    }

    /**
     * Summary and body, each REPLACEd on its own id. Not a REPLACE of the
     * {@code <li>}: morphing a list item into the wrapper list would put a
     * framed list inside the conversation, and the {@code <details>} keeps a
     * card the reader opened open.
     */
    public List<UiPatch.Operation> updateInPlace() {
        return List.of(
                UiPatch.Operation.replace(summaryNodeId(), UiText.of(summaryNodeId(), headerLabel)),
                UiPatch.Operation.replace(body.getId(), body));
    }

    /**
     * @param output           the result, or the error when the call failed
     * @param fullResultUrl    where the whole output is downloaded; {@code null}
     *                         when there is nowhere
     * @param approvalTimedOut whether the call failed because nobody answered its approval within
     *                         the time limit
     */
    public record ToolOutcome(String output, long durationMs, boolean failed, String fullResultUrl,
                              boolean approvalTimedOut) {
    }

    /**
     * @param taskId   the durable session id the card is keyed on
     * @param inputJson the {@code run_agent} call's arguments, or {@code null}
     *                  when not known
     */
    public record SubAgentCall(String nodeId, String agentName, String taskId, String inputJson) {
    }

    public static TaskCardComponent runningTool(String nodeId, String toolName, Object arguments, ObjectMapper json) {
        return new TaskCardComponent(nodeId,
                runningToolHeader(toolName),
                taskCardBody(prettyJson(arguments, json), null),
                true);
    }

    /**
     * @param inputJson the call's arguments as {@link #prettyJson} prints them
     */
    public static TaskCardComponent finishedTool(String nodeId, String toolName, String inputJson,
                                                 ToolOutcome outcome) {
        return new TaskCardComponent(nodeId,
                outcome.failed() ? failedToolHeader(toolName, outcome.durationMs(), outcome.output(),
                                outcome.approvalTimedOut())
                        : doneToolHeader(toolName, outcome.durationMs()),
                taskCardBody(inputJson, outcome.output(), outcome.fullResultUrl()),
                false);
    }

    /**
     * Reviewers run after the answer is on screen; without this card the chat
     * would sit on "thinking" with nothing to show for it.
     */
    public static TaskCardComponent runningReviewer(String nodeId, String reviewerName) {
        return new TaskCardComponent(nodeId,
                runningReviewerHeader(reviewerName),
                taskCardBody("Checking the answer before it is final.", null),
                true);
    }

    public static TaskCardComponent doneReviewer(String nodeId, String reviewerName,
                                                 String verdict, String detail) {
        return new TaskCardComponent(nodeId,
                reviewerVerdictHeader(reviewerName, verdict),
                taskCardBody("Checking the answer before it is final.", detail),
                false);
    }

    /**
     * A reasoning model's thoughts, as a collapsed card whose header moves
     * while the model thinks, so the reader sees something happen before the
     * first token. REPLACEd on {@link #bodyId} while the thought streams.
     */
    public static UiMarkdown thinkingBody(String nodeId, String text) {
        return UiMarkdown.of(bodyId(nodeId), text == null || text.isBlank() ? "…" : MarkdownText.safe(text))
                .<UiMarkdown>withCssClass("task-card-body thinking-card-body");
    }

    public static TaskCardComponent runningThinking(String nodeId, String textSoFar) {
        return new TaskCardComponent(nodeId, runningThinkingHeader(), thinkingBody(nodeId, textSoFar), false);
    }

    public static TaskCardComponent doneThinking(String nodeId, String text, long durationMs) {
        return new TaskCardComponent(nodeId, doneThinkingHeader(durationMs), thinkingBody(nodeId, text), false);
    }

    /** @param durationMs {@code null} when none was recorded */
    public static TaskCardComponent historicThinking(String nodeId, String text, Long durationMs) {
        String header = durationMs != null ? doneThinkingHeader(durationMs) : historicThinkingHeader();
        return new TaskCardComponent(nodeId, header, thinkingBody(nodeId, text), false);
    }

    // The same markers as a tool's, so the words line up with the tool names around them.

    private static String runningThinkingHeader() {
        return RUNNING_MARKER + "thinking…";
    }

    private static String doneThinkingHeader(long durationMs) {
        return DONE_MARKER + "thought for "
                + String.format(java.util.Locale.ROOT, "%.1f", durationMs / 1000.0) + " s";
    }

    private static String historicThinkingHeader() {
        return DONE_MARKER + "thought";
    }

    /** Append target for the sub-agent's final answer. */
    public static String stackId(String taskId) {
        return childListId(taskId) + "-stack";
    }

    /** Opens in a new tab, without SPA interception. */
    public static UiLink openSessionLink(String subSessionId) {
        return UiLink.external("open-sub-" + subSessionId,
                "/chat/sessions/" + subSessionId,
                "↗ Open sub-agent session");
    }

    /**
     * Built once and never REPLACEd wholesale while running: that would morph
     * the nested list back to empty and wipe the children appended live.
     * Later patches target the summary span ({@link #summaryId}) and the body
     * stack ({@link #stackId}).
     */
    public static TaskCardComponent runningSubAgent(SubAgentCall call) {
        var stack = UiStack.of(stackId(call.taskId()));
        stack.child(openSessionLink(call.taskId()));
        if (call.inputJson() != null && !call.inputJson().isBlank()) {
            stack.child(UiMarkdown.of(call.nodeId() + "-io",
                    taskCardBody(call.inputJson(), null)).<UiMarkdown>withCssClass("task-card-body"));
        }
        stack.child(subAgentChildList(call.taskId()));
        return new TaskCardComponent(call.nodeId(), runningSubAgentHeader(call.agentName()), stack, true,
                summaryId(call.taskId()));
    }

    public static UiList subAgentChildList(String taskId) {
        var children = UiList.of(childListId(taskId), null);
        children.withCssClass("sub-agent-children");
        return children;
    }

    public static UiText doneSubAgentSummary(String taskId, String agentName, long durationMs) {
        return UiText.of(summaryId(taskId), doneSubAgentHeader(agentName, durationMs));
    }

    public static UiMarkdown subAgentAnswer(String taskId, String text) {
        String md = (text == null || text.isBlank())
                ? "_Sub-agent finished (no text output)._"
                : MarkdownText.safe(text);
        return UiMarkdown.of("subanswer-" + taskId, md)
                .<UiMarkdown>withCssClass("sub-agent-answer bot-message");
    }

    public static TaskCardComponent historic(String nodeId, String header, String body) {
        return new TaskCardComponent(nodeId, header, body, false);
    }

    /**
     * Keyed on the sub-session id like the live card, so a reload mid-run
     * produces identical nodes and the run's further live patches still land.
     *
     * @param outcome the answer the sub-agent gave, or {@code null} while it
     *                is still running
     */
    public static TaskCardComponent historicSubAgent(SubAgentCall call, UiList childList, ToolOutcome outcome) {
        String taskId = call.taskId();
        var stack = UiStack.of(stackId(taskId));
        stack.child(openSessionLink(taskId));
        if (call.inputJson() != null && !call.inputJson().isBlank()) {
            stack.child(UiMarkdown.of(call.nodeId() + "-io",
                    taskCardBody(call.inputJson(), null)).<UiMarkdown>withCssClass("task-card-body"));
        }
        stack.child(childList);
        boolean running = outcome == null;
        String answer = running ? null : outcome.output();
        if (answer != null && !answer.isBlank()) {
            stack.child(UiMarkdown.of("subanswer-" + taskId, MarkdownText.safe(answer))
                    .<UiMarkdown>withCssClass("sub-agent-answer bot-message"));
        }
        // A sub-session's history keeps no duration of the run, so the stored card shows none.
        String header = running         ? runningSubAgentHeader(call.agentName())
                : outcome.failed()      ? failedSubAgentHeader(call.agentName())
                :                         historicSubAgentHeader(call.agentName());
        return new TaskCardComponent(call.nodeId(), header, stack, running, summaryId(taskId));
    }

    /** ⧖ takes the text colour and lines up with ✓, so a run of cards lines up. */
    static final String RUNNING_MARKER = "⧖ ";

    static final String DONE_MARKER = "✓ ";

    public static String runningToolHeader(String toolName) {
        return RUNNING_MARKER + toolName + " — running…";
    }

    public static String runningReviewerHeader(String reviewerName) {
        return RUNNING_MARKER + reviewerName + " — reviewing…";
    }

    /** The marks the reader already knows from tool cards. */
    public static String reviewerVerdictHeader(String reviewerName, String verdict) {
        String mark = switch (verdict) {
            case "PASSED" -> "✓";
            case "MODIFIED" -> "✎";
            case "BLOCKED" -> "✗";
            default -> "•";
        };
        return mark + " " + reviewerName + "  (" + verdict.toLowerCase(java.util.Locale.ROOT) + ")";
    }

    public static String doneToolHeader(String toolName, long durationMs) {
        return DONE_MARKER + toolName + "  (" + durationMs + " ms)";
    }

    public static String failedToolHeader(String toolName, long durationMs) {
        return "✗ " + toolName + "  (" + durationMs + " ms)";
    }

    /**
     * A call that was not approved never ran: no failure mark, no duration. It says who did not
     * approve it — the user, or nobody within the approval time limit.
     *
     * @param approvalTimedOut whether the call's approval was answered by the time limit, as its
     *                         stored question says ({@code TurnMessage.interruptionTimedOut()})
     */
    public static String failedToolHeader(String toolName, long durationMs, String output, boolean approvalTimedOut) {
        if (approvalTimedOut) {
            return "⊘ " + toolName + "  (approval timed out)";
        }
        return isRefusal(output) ? "⊘ " + toolName + "  (not approved)" : failedToolHeader(toolName, durationMs);
    }

    /**
     * Whether a failed call's output is the refusal of its approval — the user's own, or the automatic one
     * of the same call asked again in the turn. Read from the refusal's own wording, so the two cannot drift.
     */
    static boolean isRefusal(String output) {
        return output != null && output.startsWith(REFUSAL_START);
    }

    private static final String REFUSAL_START = refusalStart();

    private static String refusalStart() {
        String refusal = ai.mindconnect.agent.loop.domain.InterruptionAnswer.reject("refusal", "").refusal();
        int end = refusal.indexOf('.');
        return end > 0 ? refusal.substring(0, end) : refusal;
    }

    public static String runningSubAgentHeader(String agentName) {
        return RUNNING_MARKER + "↳ " + agentName + " — running…";
    }

    public static String doneSubAgentHeader(String agentName, long durationMs) {
        return "✓ ↳ " + agentName + "  (" + durationMs + " ms)";
    }

    public static String historicSubAgentHeader(String agentName) {
        return "✓ ↳ " + agentName;
    }

    public static String failedSubAgentHeader(String agentName) {
        return "✗ ↳ " + agentName;
    }

    public static String taskCardBody(String inputJsonOrText, String output) {
        return taskCardBody(inputJsonOrText, output, null);
    }

    /** A page that drew a whole long output would carry megabytes for a card nobody opens. */
    static final int SHOWN_OUTPUT_CHARS = 10_000;

    /**
     * @param fullOutputUrl where the whole output is downloaded; {@code null}
     *                      when there is nowhere, and the card only says that
     *                      it was shortened
     */
    public static String taskCardBody(String inputJsonOrText, String output, String fullOutputUrl) {
        StringBuilder md = new StringBuilder();
        if (inputJsonOrText != null && !inputJsonOrText.isBlank()) {
            md.append("**Input**\n\n").append(MarkdownText.fenced(inputJsonOrText)).append("\n\n");
        }
        if (output != null && output.length() > SHOWN_OUTPUT_CHARS) {
            md.append("**Output**\n\n").append(MarkdownText.fenced(output.substring(0, SHOWN_OUTPUT_CHARS)))
                    .append("\n\n… ").append(String.format(java.util.Locale.ROOT, "%,d",
                            output.length() - SHOWN_OUTPUT_CHARS)).append(" more characters.");
            if (fullOutputUrl != null) {
                md.append(" [Download the full result](").append(fullOutputUrl).append(")");
            }
            md.append("\n");
        } else if (output != null && !output.isBlank()) {
            md.append("**Output**\n\n").append(MarkdownText.fenced(output)).append("\n");
        }
        if (md.length() == 0) md.append("_(no input/output)_");
        return md.toString();
    }

    /** Falls back to toString on errors. */
    public static String prettyJson(Object value, ObjectMapper json) {
        if (value == null) return "";
        try {
            return json.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(value);
        } catch (Exception e) {
            return String.valueOf(value);
        }
    }
}
