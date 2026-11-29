package ai.mindconnect.demo.session;

import java.util.List;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.TurnAdmission;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * Guards around an agent: an input guard looks at what the user sends before any model sees it and
 * refuses a rude message with a reason, before a turn exists; an output guard looks at the final answer
 * and adds the disclaimer the agent must always give. What a guard returns is what the session stores.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.GuardDemo}
 */
public final class GuardDemo {

    private GuardDemo() {
    }

    public static void main(String[] args) {
        AgentDefinition advisor = AgentDefinition.of("advisor", "Explains savings products.",
                "You explain savings products in one sentence.");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .inputGuard(input -> input.request().input().stream()
                        .anyMatch(part -> part instanceof ContentPart.Text text
                                && text.text().toLowerCase().matches(".*\\b(idiot|damn)\\b.*"))
                        ? new TurnAdmission.Refused("please keep it polite")
                        : new TurnAdmission.Admitted(input.request()))
                .outputGuard((context, answer) -> TurnMessage.assistant(answer.text() + " (This is not investment advice.)"))
                .build()) {
            Session session = runtime.openSession(advisor);

            for (String question : List.of("What is a fixed-term deposit?", "Explain it again, you idiot.")) {
                System.out.println("> " + question);
                try {
                    System.out.println(runtime.ask(session, question));
                } catch (IllegalArgumentException refused) {
                    System.out.println("refused: " + refused.getMessage());
                }
            }
        }
    }
}
