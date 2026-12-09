package ai.mindconnect.demo.session;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.BeforeOutcome;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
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
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .plugin(Plugin.before(SessionHook.MODEL_CALL,
                        call -> BeforeOutcome.proceed(call.with(inGerman(call.prompt())))))
                .build()) {

            AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
                    .withDescription("Answers questions.")
                    .withInstructions("Answer in one sentence.");
            try (SessionHandle session = runtime.openSession(SessionSpec.of(assistant))) {
                session.run(SessionTurnRequest.text("What is the capital of France?"));
                System.out.println("Stored in the session:");
                for (TurnMessage message : session.getMessages()) {
                    System.out.println("  " + message.type() + ": " + message.text());
                }
            }
        }
    }

    /** The prompt with "Answer in German." added to its last user message. */
    private static LlmPrompt inGerman(LlmPrompt prompt) {
        return prompt.withLastUserMessage(message -> message.withText(message.text() + "\nAnswer in German."));
    }
}
