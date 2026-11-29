package ai.mindconnect.demo.loop.simple;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;

/**
 * An agent in a plain Java program: the loop asks the model, runs the tool the
 * model asks for and asks again until there is an answer. Two questions in one
 * conversation, the second one leaning on the first.
 *
 * <p>Makes paid calls to OpenAI; the key comes from {@link OpenAiKey}.
 */
public final class SimpleAgentLoopDemo {

    private SimpleAgentLoopDemo() {
    }

    public static void main(String[] args) {
        Tool currentTime = Tool.of("current_time", "The current local time in a time zone.",
                Schema.object().prop("zone", Schema.string().description("IANA time zone, such as Europe/Paris"))
                        .require("zone"),
                arguments -> ZonedDateTime.now(ZoneId.of((String) arguments.get("zone")))
                        .format(DateTimeFormatter.RFC_1123_DATE_TIME));

        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(OpenAiKey.find())
                        .build())
                .instructions("You are a helpful assistant. Use the tools for anything you cannot know.")
                .tool(currentTime)
                .build()) {
            InMemoryTurnJournal conversation = new InMemoryTurnJournal();

            System.out.println(loop.ask(conversation, "What time is it in Tokyo and in New York?"));
            System.out.println(loop.ask(conversation, "And in Berlin?"));
        }
    }
}
