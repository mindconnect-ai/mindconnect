package ai.mindconnect.demo.session;

import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.loop.domain.TurnOutcome;

/**
 * The answer token by token: {@code submit} returns at once and takes a listener that hears the turn —
 * {@code delta} for each piece the model writes, {@code event} for each whole step, {@code ended} once with
 * the turn as it ended.
 * The demo prints each piece of text as it arrives and the tokens the turn cost at the end, and waits
 * for that end with a future of its own, completed in {@code ended}.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (a paid call):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.StreamingDemo}
 */
public final class StreamingDemo {

    private StreamingDemo() {
    }

    public static void main(String[] args) {
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Explains things.")
                .instructions("You explain things briefly.")
                .model("gpt-6-luna")
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(assistant));

            String question = "Name the eight planets of the solar system in order from the sun, one per line.";
            System.out.println("> " + question);
            CompletableFuture<Turn> over = new CompletableFuture<>();
            runtime.turnService().submit(TurnRequest.text(session.id(), question), new TurnListener() {
                @Override
                public void event(TurnEvent event) {
                    // The whole steps come here: a tool call, its result, the complete message.
                }

                @Override
                public void delta(TurnDelta delta) {
                    if (delta.kind() == TurnDelta.Kind.TEXT) {
                        System.out.print(delta.text());
                    }
                }

                @Override
                public void ended(Turn turn) {
                    over.complete(turn);
                }
            });
            Turn turn = over.join();
            Usage usage = turn.outcome().map(TurnOutcome::usage).orElse(Usage.ZERO);
            System.out.printf("%n[%s, %d tokens in, %d out]%n", turn.status(), usage.inputTokens(), usage.outputTokens());
        }
    }
}
