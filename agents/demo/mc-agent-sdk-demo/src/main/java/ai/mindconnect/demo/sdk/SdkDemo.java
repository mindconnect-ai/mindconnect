package ai.mindconnect.demo.sdk;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.runtime.api.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.ModelSettings;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionSpec;
import ai.mindconnect.agent.runtime.api.domain.ToolBinding;
import ai.mindconnect.agent.runtime.api.domain.ToolDefinition;
import ai.mindconnect.agent.runtime.api.domain.ToolOutput;
import ai.mindconnect.agent.runtime.api.port.out.Tool;
import ai.mindconnect.agent.sdk.AgentRuntime;
import ai.mindconnect.common.util.McEnv;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;

/**
 * An agent through the SDK: {@code AgentRuntime.builder()} puts the engine and its
 * capabilities together from a model, the agents and the tools; the program then
 * opens a session, submits turns and follows the session's stream, as with the
 * runtime's API alone. Two turns in one session, the second leaning on the first.
 *
 * <p>Makes paid calls to OpenAI; the key comes from {@code OPENAI_API_KEY} in the
 * environment or the repository's {@code mc.env}.
 */
public final class SdkDemo {

    private SdkDemo() {
    }

    public static void main(String[] args) {
        AgentDefinition assistant = new AgentDefinition("assistant", "Answers with the tools it has.",
                "You are a helpful assistant. Use the tools for anything you cannot know.",
                ModelSettings.ofModel("openai-mini"), ToolBinding.allOf("current_time"), 10, Map.of());

        try (LlmRuntime llm = LlmRuntime.builder()
                     .gatewayProvider(LlmStandardProviders.create())
                     .configRepository(InMemoryLlmConfigRepository.of(
                             LlmConfig.openAi("openai-mini", "gpt-5.4-mini", McEnv.get("OPENAI_API_KEY", ""))))
                     .build();
             AgentRuntime runtime = AgentRuntime.builder()
                     .model(llm.chat())
                     .agent(assistant)
                     .tool(currentTime())
                     .build()) {

            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("demo"), assistant));
            SdkTurnConsole.ask(runtime, session, "What time is it in Tokyo and in New York?");
            SdkTurnConsole.ask(runtime, session, "And in Berlin?");
        }
    }

    private static Tool currentTime() {
        ToolDefinition definition = new ToolDefinition("current_time", "The current local time in a time zone.",
                Map.of("type", "object",
                        "properties", Map.of("zone", Map.of("type", "string",
                                "description", "IANA time zone, such as Europe/Paris")),
                        "required", List.of("zone")));
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return definition;
            }

            @Override
            public ToolOutput execute(ai.mindconnect.agent.runtime.api.domain.ToolCall call, Session session) {
                return ToolOutput.ok(ZonedDateTime.now(ZoneId.of((String) call.arguments().get("zone")))
                        .format(DateTimeFormatter.RFC_1123_DATE_TIME));
            }
        };
    }
}
