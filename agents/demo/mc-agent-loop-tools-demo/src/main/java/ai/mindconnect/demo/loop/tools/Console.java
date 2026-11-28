package ai.mindconnect.demo.loop.tools;

import java.util.function.Function;

import ai.mindconnect.agent.capabilities.service.AskUserTool;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;

/**
 * What the demo shows of a turn — the answer as it streams, and each tool call with its result in short —
 * and how it answers what a turn waits for.
 */
final class Console {

    private Console() {
    }

    static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call ->
                    System.out.println("  calls " + call.toolName() + " " + call.arguments());
            case TurnStreamEvent.ToolCallResult result ->
                    System.out.println("  " + result.toolName() + " -> " + shortened(result.result()));
            case TurnStreamEvent.ToolCallFailed failed ->
                    System.out.println("  " + failed.toolName() + " failed: " + shortened(failed.error()));
            default -> { }
        }
    }

    /** Answers what a turn waits for at the console: every approval is given, a question gets {@code userAnswer}. */
    static Function<Interruption, InterruptionAnswer> answering(String userAnswer) {
        return waiting -> {
            if (Interruption.TOOL_APPROVAL.equals(waiting.kind())) {
                System.out.println("  allow " + waiting.call().toolName() + " " + waiting.call().arguments() + "? yes");
                return InterruptionAnswer.approve(waiting.id());
            }
            System.out.println("  ? " + waiting.details().get(AskUserTool.QUESTION) + " " + userAnswer);
            return InterruptionAnswer.text(waiting.id(), userAnswer);
        };
    }

    private static String shortened(String text) {
        String line = text.replaceAll("\\s+", " ").strip();
        return line.length() <= 160 ? line : line.substring(0, 160) + " …";
    }
}
