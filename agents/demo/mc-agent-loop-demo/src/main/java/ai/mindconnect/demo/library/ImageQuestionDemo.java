package ai.mindconnect.demo.library;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import javax.imageio.ImageIO;

import okhttp3.OkHttpClient;

import ai.mindconnect.agent.loop.adapter.function.FunctionToolExecutor;
import ai.mindconnect.agent.loop.adapter.llm.LlmChatProvider;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.agent.loop.service.DefaultAgentRound;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.StandardProviders;
import ai.mindconnect.llm.runtime.api.port.in.LlmChat;

/**
 * A question about a picture: the user message carries the image inline, next
 * to the text. Without an argument the demo draws a green triangle with a number
 * on it, so the answer can be checked; with a path it sends that file.
 *
 * <p>Makes a paid call to OpenAI; the key comes from {@link OpenAiKey}.
 */
public final class ImageQuestionDemo {

    private ImageQuestionDemo() {
    }

    public static void main(String[] args) throws IOException {
        ContentPart.Image image = args.length > 0 ? fromFile(Path.of(args[0])) : drawn();

        OkHttpClient http = new OkHttpClient();
        LlmChat chat = LlmRuntime.builder()
                .providers(new StandardProviders(http, new JsonMapperFactory(List.of()).create()).chat())
                .config(LlmConfig.openAi("openai-mini", "gpt-5.4-mini", OpenAiKey.find()))
                .build()
                .chat();
        FunctionToolExecutor noTools = new FunctionToolExecutor(List.of());
        AgentLoop loop = new DefaultAgentLoop(new DefaultAgentRound(
                new LlmChatProvider(chat, "openai-mini", "Answer briefly.", noTools.definitions()), noTools), 5);

        String question = "Describe the shape, its colour and any number written on it.";
        System.out.println("> " + question + " [image attached]");
        TurnContext turn = new TurnContext(UUID.randomUUID().toString(), "demo", new InMemoryTurnJournal(),
                event -> {
                    if (event instanceof TurnStreamEvent.TextDelta delta) System.out.print(delta.text());
                }, List::of, List.of());
        TurnOutcome outcome = loop.start(turn, TurnMessage.user(List.of(new ContentPart.Text(question), image)));
        System.out.printf("%n[%s, %d tokens in, %d out]%n", outcome,
                outcome.usage().inputTokens(), outcome.usage().outputTokens());

        http.dispatcher().executorService().shutdown();
        http.connectionPool().evictAll();
    }

    private static ContentPart.Image fromFile(Path file) throws IOException {
        String mediaType = Files.probeContentType(file);
        if (mediaType == null || !mediaType.startsWith("image/")) {
            throw new IllegalArgumentException(file + " is not an image");
        }
        return inline(Files.readAllBytes(file), mediaType);
    }

    /** A green triangle with a white "73" on it. */
    private static ContentPart.Image drawn() {
        int[] xs = {200, 60, 340};
        int[] ys = {30, 270, 270};
        BufferedImage picture = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = picture.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 400, 300);
        g.setColor(new Color(0, 150, 60));
        g.fillPolygon(xs, ys, 3);
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(3));
        g.drawPolygon(xs, ys, 3);
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 72));
        g.drawString("73", 160, 230);
        g.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        try {
            ImageIO.write(picture, "png", png);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return inline(png.toByteArray(), "image/png");
    }

    private static ContentPart.Image inline(byte[] bytes, String mediaType) {
        return ContentPart.Image.of(new ContentPart.MediaSource.Inline(
                Base64.getEncoder().encodeToString(bytes), mediaType));
    }
}
