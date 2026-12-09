package ai.mindconnect.demo.session;

import java.util.List;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.TurnAdmission;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * Guards around an agent: an input guard looks at what the user sends before any model sees it and
 * refuses a rude message with a reason, before a turn exists; an output guard looks at the final answer
 * and adds the disclaimer the agent must always give, keeping the answer's id and metadata. What a guard
 * returns is what the session stores; a refusal reaches the caller as a {@link TurnRefusedException}.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.GuardDemo}
 */
public final class GuardDemo {

    private GuardDemo() {
    }

    public static void main(String[] args) {
        AgentDefinition advisor = AgentDefinition.builder()
                .name("advisor")
                .description("Explains savings products.")
                .instructions("You explain savings products in one sentence.")
                .model("gpt-6-luna")
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .inputGuard(input -> input.request().text().toLowerCase().matches(".*\\b(idiot|damn)\\b.*")
                        ? TurnAdmission.refuse("please keep it polite")
                        : TurnAdmission.admit(input.request()))
                .outputGuard((context, answer) -> answer.withText(answer.text() + " (This is not investment advice.)"))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(advisor));

            for (String question : List.of("What is a fixed-term deposit?", "Explain it again, you idiot.")) {
                System.out.println("> " + question);
                try {
                    System.out.println(runtime.turnService().ask(session.id(), question));
                } catch (TurnRefusedException refused) {
                    System.out.println("refused: " + refused.reason());
                }
            }
        }
    }
}
