package ai.mindconnect.demo.session;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import javax.imageio.ImageIO;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * A question about a picture in a session: {@code start} takes the message as a list of parts, the
 * text and the image inline beside it ({@code ContentPart.Image.of(bytes, "image/png")}, or
 * {@code ContentPart.Image.of(path)} for a file), and streams the answer. The demo draws a green triangle with "73" on it, so the
 * answer can be checked, and prints the tokens the turn cost.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (a paid call):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.ImageDemo}
 */
public final class ImageDemo {

    static final String QUESTION = "Which shape is this, which colour does it have and which number is written on it?";

    private ImageDemo() {
    }

    public static void main(String[] args) throws IOException {
        AgentDefinition assistant = AgentDefinition.of("assistant", "Looks at pictures.", "You answer in one sentence.");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .build()) {
            Session session = runtime.openSession(assistant);
            System.out.println("> " + QUESTION + " [image attached]");
            Turn turn = askWithImage(runtime, session.id(), triangle());
            Usage usage = runtime.usage(session.id()).total();
            System.out.printf("%n[%s, %d tokens in, %d out]%n", turn.status(), usage.inputTokens(), usage.outputTokens());
        }
    }

    /** Asks {@link #QUESTION} with {@code image} beside it and waits for the turn, printing the answer as it streams. */
    static Turn askWithImage(SessionRuntime runtime, SessionId session, ContentPart.Image image) {
        return runtime.start(session, List.of(ContentPart.text(QUESTION), image), event -> {
            if (event.event() instanceof TurnStreamEvent.TextDelta delta) {
                System.out.print(delta.text());
            }
        });
    }

    /** A green triangle with a white "73" on it, as an inline PNG. */
    static ContentPart.Image triangle() throws IOException {
        BufferedImage picture = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = picture.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 400, 300);
        g.setColor(new Color(0, 150, 60));
        g.fillPolygon(new int[] {200, 60, 340}, new int[] {30, 270, 270}, 3);
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 72));
        g.drawString("73", 160, 230);
        g.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(picture, "png", png);
        return ContentPart.Image.of(png.toByteArray(), "image/png");
    }
}
