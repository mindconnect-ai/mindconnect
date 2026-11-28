package ai.mindconnect.agent.loop.domain;

import java.util.Map;

/**
 * A tool call that waits for someone outside the loop: the tool asked
 * instead of answering ({@link ToolOutput.Interrupted}), and the answer it is
 * given becomes the call's result. The turn ends waiting for tools meanwhile,
 * so nothing holds a thread while a person thinks.
 *
 * @param kind    what is asked, so that a caller knows how to show it
 * @param details what whoever answers needs to know, such as the question
 */
public record Interruption(ToolCall call, String kind, Map<String, Object> details) {

    public Interruption {
        details = Map.copyOf(details);
    }
}
