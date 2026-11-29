package ai.mindconnect.demo.session;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * The answer token by token: {@code start} takes a listener that hears every event of the turn while it
 * runs; the demo prints each piece of text as it arrives, and the tokens the turn cost at the end.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (a paid call):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.StreamingDemo}
 */
public final class StreamingDemo {

    private StreamingDemo() {
    }

    public static void main(String[] args) {
        AgentDefinition assistant = AgentDefinition.of("assistant", "Explains things.", "You explain things briefly.");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .build()) {
            Session session = runtime.openSession(assistant);

            String question = "Name the eight planets of the solar system in order from the sun, one per line.";
            System.out.println("> " + question);
            Turn turn = runtime.start(session, question, event -> {
                if (event instanceof TurnStreamEvent.TextDelta delta) System.out.print(delta.text());
            });
            System.out.printf("%n[%s, %d tokens in, %d out]%n", turn.status(),
                    turn.outcome().usage().inputTokens(), turn.outcome().usage().outputTokens());
        }
    }
}
