package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.LocalManagementRuntimeBuilder;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * Three sessions of one user answer at the same time, and one subscription for the user hears them
 * all: each line is an event, prefixed with the session it happened in, so the turns are seen to
 * interleave. A session's answer is collected while it streams and printed as one line when its
 * turn ends. The home is a temporary directory, not {@code ~/.mindconnect}.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.ParallelSessionsDemo}
 */
public final class ParallelSessionsDemo {

    private ParallelSessionsDemo() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        AgentDefinition assistant = AgentDefinition.of("assistant", "Answers questions.",
                "You answer in two sentences at most.");
        List<String> questions = List.of("Why is the sky blue?", "What is a prime number?",
                "Who wrote Don Quixote?");
        CountDownLatch answered = new CountDownLatch(questions.size());
        // The text streamed so far, by session: printed whole when the turn ends.
        Map<String, StringBuilder> answers = new ConcurrentHashMap<>();

        try (ManagementRuntime installation = new LocalManagementRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .home(Files.createTempDirectory("home"))
                .build();
             // Every session of the user, also those opened after this line.
             Subscription events = installation.subscribe(SessionSpec.LOCAL_USER, event -> {
                 String session = "[" + event.sessionId().value().substring(0, 8) + "] ";
                 StringBuilder answer = answers.computeIfAbsent(session, key -> new StringBuilder());
                 switch (event.typed()) {
                     case TurnStreamEvent.AskingLlm asking -> System.out.println(session + "asks the model");
                     case TurnStreamEvent.ToolCallStarted call -> System.out.println(session + "calls " + call.toolName());
                     case TurnStreamEvent.TextDelta delta -> answer.append(delta.text());
                     case SessionStreamEvent.Done done -> {
                         System.out.println(session + "answers: " + answer.toString().strip().replace('\n', ' '));
                         System.out.println(session + "done: " + done.status());
                         answered.countDown();
                     }
                     case SessionStreamEvent.Error error -> {
                         System.out.println(session + "failed: " + error.message());
                         answered.countDown();
                     }
                     default -> { }
                 }
             })) {
            SessionRuntime runtime = installation.sessionRuntime();
            // Queued without waiting: the three turns run side by side.
            questions.forEach(question -> runtime.followUp(runtime.openSession(assistant), question));
            // Until the subscription has heard each turn end.
            answered.await();
        }
    }
}
