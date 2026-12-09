package ai.mindconnect.demo.directory;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.directory.builder.DirectorySessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.domain.TurnRequest;

/**
 * Three sessions answer at the same time, and one listener, handed to each as it is opened, hears
 * them all: each line is prefixed with the session it is from, so the turns are seen to interleave
 * — what each session's status becomes, what its turn does, and the answer when the turn has ended.
 * The home is a temporary directory, not {@code ~/.mindconnect}.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-directory-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.directory.ParallelSessionsDemo}
 */
public final class ParallelSessionsDemo {

    private ParallelSessionsDemo() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Answers questions.")
                .instructions("You answer in two sentences at most.")
                .model("gpt-6-luna")
                .build();
        List<String> questions = List.of("Why is the sky blue?", "What is a prime number?",
                "Who wrote Don Quixote?");
        CountDownLatch answered = new CountDownLatch(questions.size());
        SessionListener listener = new SessionListener() {
            @Override
            public void event(TurnEvent event) {
                switch (event.event()) {
                    case TurnStreamEvent.AskingLlm asking -> System.out.println(in(event.sessionId()) + "asks the model");
                    case TurnStreamEvent.ToolCallStarted call ->
                            System.out.println(in(event.sessionId()) + "calls " + call.toolName());
                    default -> { }
                }
            }

            @Override
            public void ended(Turn turn) {
                System.out.println(in(turn.sessionId()) + turn.status() + ": " + turn.text().strip().replace('\n', ' '));
                answered.countDown();
            }

            @Override
            public void session(SessionLifecycleEvent event) {
                if (event instanceof SessionLifecycleEvent.StatusChanged changed) {
                    System.out.println(in(changed.sessionId()) + "is " + changed.status());
                }
            }

            private String in(SessionId session) {
                return "[" + session.value().substring(0, 8) + "] ";
            }
        };

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .home(Files.createTempDirectory("home"))
                .build()) {
            // Queued without waiting: the three turns run side by side.
            questions.forEach(question -> {
                SessionId session = runtime.sessionService().open(SessionSpec.of(assistant)).id();
                runtime.sessionService().listen(session, listener);
                runtime.turnService().submit(TurnRequest.text(session, question), event -> { });
            });
            // Until the listener has heard each turn end.
            answered.await();
        }
    }
}
