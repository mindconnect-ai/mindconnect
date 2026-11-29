package ai.mindconnect.demo.loop;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;

import javax.imageio.ImageIO;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * A question about a picture: the user message carries the image inline, next to the text. The demo
 * draws a green triangle with "73" on it, so the answer can be checked, and prints the answer as it
 * streams, with the tokens the turn cost.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (a paid call):
 * {@code mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.ImageQuestionDemo}
 */
public final class ImageQuestionDemo {

    private ImageQuestionDemo() {
    }

    public static void main(String[] args) throws IOException {
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .instructions("Answer in one sentence.")
                .build()) {

            String question = "Which shape is this, which colour does it have and which number is written on it?";
            System.out.println("> " + question + " [image attached]");
            TurnContext turn = TurnContext.of(new InMemoryTurnJournal(), event -> {
                if (event instanceof TurnStreamEvent.TextDelta delta) System.out.print(delta.text());
            });
            TurnOutcome outcome = loop.start(turn, TurnMessage.user(List.of(new ContentPart.Text(question), triangle())));
            System.out.printf("%n[%s, %d tokens in, %d out]%n", outcome,
                    outcome.usage().inputTokens(), outcome.usage().outputTokens());
        }
    }

    /** A green triangle with a white "73" on it, as an inline PNG. */
    private static ContentPart.Image triangle() throws IOException {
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
        return ContentPart.Image.of(new ContentPart.MediaSource.Inline(
                Base64.getEncoder().encodeToString(png.toByteArray()), "image/png"));
    }
}
