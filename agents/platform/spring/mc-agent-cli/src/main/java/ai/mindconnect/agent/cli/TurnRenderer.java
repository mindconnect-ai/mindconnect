package ai.mindconnect.agent.cli;

import java.util.Optional;

import ai.mindconnect.agent.session.view.TurnEventView;

/**
 * Shows a turn on the console as it goes: the answer's text as the model writes it, what the turn
 * does now — asking the model, thinking, the tools that run — as the console's status, and finished
 * tool calls, sub-agents, answers and what the user said into the turn as lines of their own. A line
 * enters the conversation once it is whole, since its markdown is only then known; until then it
 * shows as a draft under the conversation.
 */
final class TurnRenderer {

    private static final String GREY = "\033[90m";
    private static final String BOLD = "\033[1m";
    private static final String RESET = "\033[0m";

    private final CliConsole console;
    private final MarkdownRenderer markdown;
    private final ToolCallLine toolCallLine = new ToolCallLine();
    /** The text of the line being written, not yet shown. */
    private final StringBuilder text = new StringBuilder();
    private int toolCalls;
    /** Whether the model call under way has written text: its answer is then on the screen already. */
    private boolean textOfThisCall;

    TurnRenderer(CliConsole console) {
        this.console = console;
        this.markdown = console.markdown();
    }

    synchronized void show(TurnEventView view) {
        switch (view) {
            case TurnEventView.TextDelta delta -> {
                console.status("");
                write(delta.text());
                textOfThisCall = textOfThisCall || !delta.text().isEmpty();
            }
            case TurnEventView.AskingLlm asking -> {
                endText();
                textOfThisCall = false;
                console.status("⏳ asking llm…");
            }
            // The model's reasoning: a status while it lasts, its text is not shown.
            case TurnEventView.Thinking thinking -> {
                endText();
                console.status("⏳ thinking…");
            }
            case TurnEventView.ToolCallStarted started -> {
                endText();
                console.status(toolCallLine.started(started));
            }
            case TurnEventView.ToolCallResult result -> {
                toolCalls++;
                endText();
                console.println(ToolCallReport.succeeded(
                        toolCallLine.label(result.callId(), result.toolName()), result.result()));
                console.status(toolCallLine.ended(result.callId(), "✓ " + result.toolName()));
            }
            case TurnEventView.ToolCallFailed failed -> {
                toolCalls++;
                endText();
                console.println(ToolCallReport.failed(
                        toolCallLine.label(failed.callId(), failed.toolName()), failed.error()));
                console.status(toolCallLine.ended(failed.callId(), "✗ " + failed.toolName() + ": " + failed.error()));
            }
            // Not shown: the REPL has no per-turn footer; /memory shows the counts.
            case TurnEventView.TurnUsage usage -> { }
            // A model that does not stream sends no deltas: its answer is shown from the turn's end.
            case TurnEventView.Done done -> {
                if (!textOfThisCall) {
                    write(done.text());
                }
                finish();
            }
            case TurnEventView.Failed failed -> finish();
            case TurnEventView.Cancelled cancelled -> finish();
            case TurnEventView.SubAgentStarted started -> line(GREY + "  ↳ sub-agent " + started.agentName() + RESET);
            case TurnEventView.SubAgentEvent event -> subAgentLine(event).ifPresent(this::line);
            case TurnEventView.SubAgentDone done -> line(GREY + "  ↳ done: " + done.agentName() + RESET);
            // Asked at the prompt once the turn stands still.
            case TurnEventView.InterruptionRequested asked -> console.status("");
            // Answered here or elsewhere, or timed out.
            case TurnEventView.InterruptionResolved resolved ->
                    line(GREY + "  " + resolved.kind() + ": " + resolved.resolution() + RESET);
            // A message of the user's that entered the running turn: shown as what the user said.
            case TurnEventView.Steered steered -> line(BOLD + "> " + steered.text() + RESET);
            // The REPL knows no plugin's events.
            case TurnEventView.PluginEvent told -> { }
        }
    }

    /** Shows the rest of the text and clears the status: the turn shows nothing more. */
    synchronized void finish() {
        endText();
        console.status("");
    }

    /** How many tool calls of the turn itself came back, failed ones included. */
    synchronized int toolCalls() {
        return toolCalls;
    }

    private void line(String line) {
        finish();
        console.println(line);
    }

    /** Shows the line being written as it is: the model's text stops here, for a step or for good. */
    private void endText() {
        if (!text.isEmpty()) {
            markdown.line(text.toString()).ifPresent(console::println);
            text.setLength(0);
            console.draft("");
        }
    }

    /** Adds the model's text and shows each line that is whole now. */
    private void write(String piece) {
        text.append(piece);
        for (int end = text.indexOf("\n"); end >= 0; end = text.indexOf("\n")) {
            markdown.line(text.substring(0, end)).ifPresent(console::println);
            text.delete(0, end + 1);
        }
        console.draft(markdown.draft(text.toString()));
    }

    /**
     * A sub-agent's step as a line, indented per level of nesting. Its text is not shown: its answer
     * reaches the turn above as a tool result, so the user sees it once.
     */
    private static Optional<String> subAgentLine(TurnEventView.SubAgentEvent wrapper) {
        TurnEventView inner = wrapper.inner();
        int depth = 1;
        while (inner instanceof TurnEventView.SubAgentEvent next) {
            inner = next.inner();
            depth++;
        }
        String indent = GREY + "  ".repeat(depth) + "↳ ";
        Optional<String> step = switch (inner) {
            case TurnEventView.AskingLlm asking -> Optional.of("⏳ asking llm…");
            case TurnEventView.ToolCallStarted started -> Optional.of("⚙ " + ToolCallLine.label(started) + "…");
            case TurnEventView.ToolCallResult result -> Optional.of("✓ " + result.toolName());
            case TurnEventView.ToolCallFailed failed -> Optional.of("✗ " + failed.toolName() + ": " + failed.error());
            case TurnEventView.SubAgentStarted started -> Optional.of("sub-agent " + started.agentName());
            case TurnEventView.SubAgentDone done -> Optional.of("done: " + done.agentName());
            default -> Optional.empty();
        };
        return step.map(shown -> indent + shown + RESET);
    }
}
