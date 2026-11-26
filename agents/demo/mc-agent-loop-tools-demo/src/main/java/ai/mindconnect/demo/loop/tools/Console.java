package ai.mindconnect.demo.loop.tools;

import ai.mindconnect.agent.loop.domain.TurnStreamEvent;

/** What the demo shows of a turn: the answer as it streams, and each tool call with its result in short. */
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

    private static String shortened(String text) {
        String line = text.replaceAll("\\s+", " ").strip();
        return line.length() <= 160 ? line : line.substring(0, 160) + " …";
    }
}
