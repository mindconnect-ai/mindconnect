package ai.mindconnect.demo.loop.simple;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;
import ai.mindconnect.schema.Schema;

/**
 * {@link SimpleAgentLoopDemo} the long way: the LLM runtime assembled by hand, each turn
 * started with a {@link TurnContext} whose listener prints what the turn does while it does
 * it — the answer as it streams, every tool call and its result — and the outcome with its
 * cost at the end.
 *
 * <p>Makes paid calls to OpenAI; the key comes from {@link OpenAiKey}.
 */
public final class StreamingAgentLoopDemo {

    private StreamingAgentLoopDemo() {
    }

    public static void main(String[] args) {
        try (LlmRuntime llm = LlmRuntime.builder()
                .gatewayProvider(LlmStandardProviders.create())
                .configRepository(InMemoryLlmConfigRepository.of(
                        LlmConfig.openAi("openai-mini", "gpt-5.4-mini", OpenAiKey.find())))
                .build()) {
            AgentLoop loop = DefaultAgentLoop.of(LlmChatModelGateway.of(llm.chat(), "openai-mini"),
                    "You are a helpful assistant. Use the tools for anything you cannot know.",
                    ToolResolver.of(currentTime()));

            InMemoryTurnJournal conversation = new InMemoryTurnJournal();
            ask(loop, conversation, args.length > 0 ? String.join(" ", args)
                    : "What time is it in Tokyo and in New York?");
            ask(loop, conversation, "And in Berlin?");
        }
    }

    private static void ask(AgentLoop loop, InMemoryTurnJournal conversation, String question) {
        System.out.println("> " + question);
        TurnOutcome outcome = loop.start(TurnContext.of(conversation, StreamingAgentLoopDemo::print),
                TurnMessage.user(question));
        System.out.printf("%n[%s, %d tokens in, %d out]%n%n", outcome,
                outcome.usage().inputTokens(), outcome.usage().outputTokens());
    }

    private static Tool currentTime() {
        return Tool.of("current_time", "The current local time in a time zone.",
                Schema.object().prop("zone", Schema.string().description("IANA time zone, such as Europe/Paris"))
                        .require("zone"),
                arguments -> ZonedDateTime.now(ZoneId.of((String) arguments.get("zone")))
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
}
