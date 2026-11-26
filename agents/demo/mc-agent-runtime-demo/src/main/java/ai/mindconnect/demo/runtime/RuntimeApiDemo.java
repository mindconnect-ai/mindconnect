package ai.mindconnect.demo.runtime;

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
import ai.mindconnect.agent.runtime.api.port.out.ToolResolver;
import ai.mindconnect.llm.gateway.LlmRuntime;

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

        try (LlmRuntime llm = OpenAi.llmRuntime();
             LocalAgentRuntime runtime = new LocalAgentRuntime(llm.chat(), ToolResolver.of(List.of(currentTime())),
                     List.of(), List.of())) {

            Session session = runtime.sessionService().open(new SessionSpec(UserId.of("demo"), null, assistant, Map.of()));
            TurnConsole.ask(runtime, session, "What time is it in Tokyo and in New York?");
            TurnConsole.ask(runtime, session, "And in Berlin?");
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
