package ai.mindconnect.demo.sdk;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.llm.LlmModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionSpec;
import ai.mindconnect.agent.sdk.AgentRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.schema.Schema;

/**
 * An agent through the SDK: {@code AgentRuntime.builder()} puts the engine and its
 * capabilities together from a model and the tools; the program opens a session and
 * asks in it. Two questions in one session, the second leaning on the first.
 *
 * <p>Makes paid calls to OpenAI; the key comes from {@code OPENAI_API_KEY} in the
 * environment or the repository's {@code mc.env}.
 */
public final class SdkDemo {

    private SdkDemo() {
    }

    public static void main(String[] args) {
        Tool currentTime = Tool.of("current_time", "The current local time in a time zone.",
                Schema.object().prop("zone", Schema.string().description("IANA time zone, such as Europe/Paris"))
                        .require("zone"),
                arguments -> ZonedDateTime.now(ZoneId.of((String) arguments.get("zone")))
                        .format(DateTimeFormatter.RFC_1123_DATE_TIME));
        AgentDefinition assistant = AgentDefinition.of("assistant", "Answers with the tools it has.",
                "You are a helpful assistant. Use the tools for anything you cannot know.").withTool("current_time");

        try (LlmModel model = LlmModel.of(LlmConfig.openAi("gpt-5.4-mini", OpenAi.key()));
             AgentRuntime runtime = AgentRuntime.builder().model(model).tool(currentTime).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("demo"), assistant));

            System.out.println(runtime.ask(session, "What time is it in Tokyo and in New York?"));
            System.out.println(runtime.ask(session, "And in Berlin?"));
        }
    }
}
