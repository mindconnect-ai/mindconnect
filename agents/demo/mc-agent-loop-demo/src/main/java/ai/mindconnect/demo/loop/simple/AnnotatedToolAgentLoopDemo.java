package ai.mindconnect.demo.loop.simple;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import ai.mindconnect.agent.loop.adapter.annotation.MethodToolResolver;
import ai.mindconnect.agent.loop.adapter.annotation.ToolMethod;
import ai.mindconnect.agent.loop.adapter.annotation.ToolParameter;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * {@link SimpleAgentLoopDemo} with its tool written as an annotated method: the schema comes from the
 * method's signature, and {@link MethodToolResolver} hands the class's tools to the loop.
 *
 * <p>Makes paid calls to OpenAI; the key comes from {@link OpenAiKey}.
 */
public final class AnnotatedToolAgentLoopDemo {

    private AnnotatedToolAgentLoopDemo() {
    }

    /** The tools, as plain methods of a class of one's own. */
    static final class Clock {

        @ToolMethod(name = "current_time", description = "The current local time in a time zone.")
        String currentTime(@ToolParameter(name = "zone", description = "IANA time zone, such as Europe/Paris")
                           String zone) {
            return ZonedDateTime.now(ZoneId.of(zone)).format(DateTimeFormatter.RFC_1123_DATE_TIME);
        }
    }

    public static void main(String[] args) {
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(OpenAiKey.find())
                        .build())
                .instructions("You are a helpful assistant. Use the tools for anything you cannot know.")
                .toolResolver(MethodToolResolver.of(new Clock()))
                .build()) {
            InMemoryTurnJournal conversation = new InMemoryTurnJournal();

            System.out.println(loop.ask(conversation, "What time is it in Tokyo and in New York?"));
            System.out.println(loop.ask(conversation, "And in Berlin?"));
        }
    }
}
