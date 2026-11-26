package ai.mindconnect.demo.library;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import okhttp3.OkHttpClient;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.adapter.function.FunctionTool;
import ai.mindconnect.agent.loop.adapter.function.FunctionToolExecutor;
import ai.mindconnect.agent.loop.adapter.llm.LlmChatProvider;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.agent.loop.service.DefaultAgentRound;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.StandardProviders;
import ai.mindconnect.llm.runtime.api.port.in.LlmChat;

/**
 * An agent in a plain Java program: the loop asks the model, runs the tool the
 * model asks for and asks again until there is an answer. Two questions in one
 * conversation, the second one leaning on the first.
 *
 * <p>Makes paid calls to OpenAI. The key comes from {@code OPENAI_API_KEY} in the
 * environment, or else from the repository's {@code mc.env}.
 */
public final class LibraryAgentDemo {

    private LibraryAgentDemo() {
    }

    public static void main(String[] args) {
        OkHttpClient http = new OkHttpClient();
        LlmChat chat = LlmRuntime.builder()
                .providers(new StandardProviders(http, new JsonMapperFactory(List.of()).create()).chat())
                .config(LlmConfig.openAi("openai-mini", "gpt-5.4-mini", openAiKey()))
                .build()
                .chat();

        FunctionToolExecutor tools = new FunctionToolExecutor(List.of(currentTime()));
        LlmChatProvider model = new LlmChatProvider(chat, "openai-mini",
                "You are a helpful assistant. Use the tools for anything you cannot know.", tools.definitions());
        AgentLoop loop = new DefaultAgentLoop(new DefaultAgentRound(model, tools), 10);

        InMemoryTurnJournal conversation = new InMemoryTurnJournal();
        ask(loop, conversation, args.length > 0 ? String.join(" ", args)
                : "What time is it in Tokyo and in New York?");
        ask(loop, conversation, "And in Berlin?");

        http.dispatcher().executorService().shutdown();
        http.connectionPool().evictAll();
    }

    private static void ask(AgentLoop loop, InMemoryTurnJournal conversation, String question) {
        System.out.println("> " + question);
        TurnContext turn = new TurnContext(UUID.randomUUID().toString(), "demo", conversation,
                LibraryAgentDemo::print, List::of, List.of());
        TurnOutcome outcome = loop.start(turn, TurnMessage.user(List.of(new ContentPart.Text(question))));
        System.out.printf("%n[%s, %d tokens in, %d out]%n%n", outcome,
                outcome.usage().inputTokens(), outcome.usage().outputTokens());
    }

    private static FunctionTool currentTime() {
        ToolDefinition definition = new ToolDefinition("current_time", "The current local time in a time zone.",
                Map.of("type", "object",
                        "properties", Map.of("zone", Map.of("type", "string",
                                "description", "IANA time zone, such as Europe/Paris")),
                        "required", List.of("zone")));
        return new FunctionTool(definition, arguments -> ZonedDateTime.now(ZoneId.of((String) arguments.get("zone")))
                .format(DateTimeFormatter.RFC_1123_DATE_TIME));
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call ->
                    System.out.println("  calls " + call.toolName() + " " + call.arguments());
            case TurnStreamEvent.ToolCallResult result ->
                    System.out.println("  " + result.toolName() + " -> " + result.result());
            default -> { }
        }
    }

    /** The key from the environment, or else from {@code mc.env} in a directory above this one. */
    private static String openAiKey() {
        String key = System.getenv("OPENAI_API_KEY");
        if (key != null && !key.isBlank()) return key;
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            Optional<String> fromFile = keyIn(dir.resolve("mc.env"));
            if (fromFile.isPresent()) return fromFile.get();
        }
        System.err.println("Put OPENAI_API_KEY into mc.env or the environment to run this demo.");
        System.exit(1);
        return null;
    }

    private static Optional<String> keyIn(Path file) {
        if (!Files.isRegularFile(file)) return Optional.empty();
        try {
            return Files.readAllLines(file).stream()
                    .map(String::strip)
                    .filter(line -> line.startsWith("OPENAI_API_KEY="))
                    .map(line -> line.substring("OPENAI_API_KEY=".length()).replaceAll("^\"|\"$", ""))
                    .filter(value -> !value.isBlank())
                    .findFirst();
        } catch (IOException e) {
            return Optional.empty();
        }
    }
}
