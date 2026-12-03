package ai.mindconnect.demo.directory;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.directory.builder.DirectorySessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.domain.TurnRequest;

/**
 * Three sessions of one user answer at the same time, and one subscription for the user hears them
 * all: each line is an event, prefixed with the session it happened in, so the turns are seen to
 * interleave. A session's answer is collected while it streams and printed as one line when its
 * turn ends. The home is a temporary directory, not {@code ~/.mindconnect}.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-directory-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.directory.ParallelSessionsDemo}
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

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .home(Files.createTempDirectory("home"))
                .build();
             // Every session of the user, also those opened after this line.
             Subscription subscription = runtime.subscribe(SessionSpec.LOCAL_USER, event -> {
                 String session = "[" + event.sessionId().value().substring(0, 8) + "] ";
                 StringBuilder answer = answers.computeIfAbsent(session, key -> new StringBuilder());
                 switch (event.event()) {
                     case TurnStreamEvent.AskingLlm asking -> System.out.println(session + "asks the model");
                     case TurnStreamEvent.ToolCallStarted call -> System.out.println(session + "calls " + call.toolName());
                     case TurnStreamEvent.TextDelta delta -> answer.append(delta.text());
                     case SessionStreamEvent.Done done -> {
                         System.out.println(session + "answers: " + answer.toString().strip().replace('\n', ' '));
                         System.out.println(session + "done: " + done.status());
                         answered.countDown();
                     }
                     case SessionStreamEvent.BrokenOff brokenOff -> {
                         System.out.println(session + "broke off: " + brokenOff.message());
                         answered.countDown();
                     }
                     default -> { }
                 }
             })) {
            // Queued without waiting: the three turns run side by side.
            questions.forEach(question -> runtime.runAsync(
                    TurnRequest.text(runtime.open(SessionSpec.of(assistant)).id(), question), event -> { }));
            // Until the subscription has heard each turn end.
            answered.await();
        }
    }
}
