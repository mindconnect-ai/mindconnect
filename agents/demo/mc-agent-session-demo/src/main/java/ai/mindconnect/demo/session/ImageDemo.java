package ai.mindconnect.demo.session;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.loop.domain.TurnOutcome;

/**
 * A question about a picture in a session: a {@code TurnRequest} takes the message as a list of parts, the
 * text and the image inline beside it ({@code ContentPart.Image.of(bytes, "image/png")}, or
 * {@code ContentPart.Image.of(path)} for a file), and {@code run} returns the turn with its answer. The
 * picture, {@code triangle.png} of the demo's resources, is a green triangle with "73" on it, so the
 * answer can be checked; the demo prints the tokens the turn cost.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (a paid call):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.ImageDemo}
 */
public final class ImageDemo {

    static final String QUESTION = "Which shape is this, which colour does it have and which number is written on it?";

    private ImageDemo() {
    }

    public static void main(String[] args) throws IOException {
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Looks at pictures.")
                .instructions("You answer in one sentence.")
                .model("gpt-6-luna")
                .build();
        ContentPart.Image triangle;
        try (InputStream png = ImageDemo.class.getResourceAsStream("/triangle.png")) {
            triangle = ContentPart.Image.of(png.readAllBytes(), "image/png");
        }

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(assistant));
            System.out.println("> " + QUESTION + " [image attached]");
            Turn turn = runtime.turnService().run(new TurnRequest(session.id(), List.of(ContentPart.text(QUESTION), triangle), Map.of()));
            Usage usage = turn.outcome().map(TurnOutcome::usage).orElse(Usage.ZERO);
            System.out.printf("%s%n[%s, %d tokens in, %d out]%n", turn.text(), turn.status(), usage.inputTokens(),
                    usage.outputTokens());
        }
    }
}
