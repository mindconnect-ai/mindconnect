package ai.mindconnect.demo.session;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
import ai.mindconnect.llm.gateway.LlmGatewayBundle;

/**
 * An agent through the runtime's API alone: open a session for an agent, submit
 * a turn, follow the session's stream until the turn is done. Two turns in one
 * session, the second leaning on the first.
 *
 * <p>Makes paid calls to OpenAI; the key comes from {@code OPENAI_API_KEY} in the
 * environment or the repository's {@code mc.env}.
 */
public final class RuntimeApiDemo {

    private RuntimeApiDemo() {
    }

    public static void main(String[] args) {
        AgentDefinition assistant = new AgentDefinition("assistant", "Answers with the tools it has.",
                "You are a helpful assistant. Use the tools for anything you cannot know.",
                ModelSettings.ofModel(OpenAi.CONFIG), ToolBinding.allOf("current_time"), 10, Map.of());

        try (LlmGatewayBundle llm = OpenAi.llmGatewayBundle();
             LocalAgentRuntime runtime = new LocalAgentRuntime(llm.chatGateway(),
                     SessionToolResolver.of(ToolResolver.of(List.of(currentTime()))),
                     List.of(), List.of())) {

            Session session = runtime.sessionService().open(SessionSpec.of(assistant));
            TurnConsole.ask(runtime, session, "What time is it in Tokyo and in New York?");
            TurnConsole.ask(runtime, session, "And in Berlin?");
        }
    }

    private static Tool currentTime() {
        return Tool.of("current_time", "The current local time in a time zone.",
                Schema.object().prop("zone", Schema.string().description("IANA time zone, such as Europe/Paris"))
                        .require("zone"),
                arguments -> ZonedDateTime.now(ZoneId.of((String) arguments.get("zone")))
                        .format(DateTimeFormatter.RFC_1123_DATE_TIME));
    }
}
