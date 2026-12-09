package ai.mindconnect.demo.session;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.BeforeOutcome;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.plugin.Plugin;

/**
 * A hook of one's own on {@code SessionHook.MODEL_CALL}, installed as a plugin without a class of its
 * own ({@code Plugin.before}): before every model call it adds "Answer in German." to the last user
 * message of the prompt — for the model only. The session stores what the
 * user wrote, as the printed messages show. An {@code InputGuard} (or a hook on {@code TURN_INPUT})
 * works the other way: what it rewrites is what the session stores ({@code GuardDemo}).
 *
 * <p>Run with {@code OPENAI_API_KEY} set (a paid call):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.ModelCallHookDemo}
 */
public final class ModelCallHookDemo {

    private ModelCallHookDemo() {
    }

    public static void main(String[] args) {
        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .plugin(Plugin.before(SessionHook.MODEL_CALL,
                        call -> BeforeOutcome.proceed(call.with(inGerman(call.prompt())))))
                .build()) {

            AgentDefinition assistant = AgentDefinition.builder()
                    .name("assistant")
                    .description("Answers questions.")
                    .instructions("Answer in one sentence.")
                    .model("gpt-6-luna")
                    .build();
            Session session = runtime.sessionService().open(SessionSpec.of(assistant));
            runtime.turnService().run(TurnRequest.text(session.id(), "What is the capital of France?"));
            System.out.println("Stored in the session:");
            for (TurnMessage message : runtime.sessionService().getMessages(session.id())) {
                System.out.println("  " + message.type() + ": " + message.text());
            }
        }
    }

    /** The prompt with "Answer in German." added to its last user message. */
    private static LlmPrompt inGerman(LlmPrompt prompt) {
        return prompt.withLastUserMessage(message -> message.withText(message.text() + "\nAnswer in German."));
    }
}
