package ai.mindconnect.demo.session;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * Talking to a turn while it runs: {@code followUp} starts a turn without waiting, {@code steer} says
 * something into it while the model is at work — read before the turn ends — and a second
 * {@code followUp} waits in line until the first turn is over. {@code attach} waits for each turn's end.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SteeringDemo}
 */
public final class SteeringDemo {

    private SteeringDemo() {
    }

    public static void main(String[] args) {
        AgentDefinition assistant = AgentDefinition.of("assistant", "Compares vendors.",
                "You compare vendors of office chairs. Vendor A sells at 120 euros, vendor B at 95, vendor C at 80.");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .build()) {

            Session session = runtime.openSession(assistant);
            String compare = "Compare the three vendors by price, one line each.";
            String correction = "Leave vendor C out, they went out of business.";
            String cheapest = "Which of the remaining vendors is the cheapest? One sentence.";

            Turn comparison = runtime.followUp(session, compare);
            boolean steered = runtime.steer(comparison, correction);
            Turn summary = runtime.followUp(session, cheapest);

            System.out.println("> " + compare + "\n> " + (steered ? correction : "(too late to steer)"));
            System.out.println(runtime.attach(comparison, event -> { }).outcome().text());
            System.out.println("> " + cheapest);
            System.out.println(runtime.attach(summary, event -> { }).outcome().text());
        }
    }
}
