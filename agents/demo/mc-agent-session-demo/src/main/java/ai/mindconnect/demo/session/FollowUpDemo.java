package ai.mindconnect.demo.session;

import ai.mindconnect.agent.session.api.port.in.SessionEventListener;
import ai.mindconnect.agent.session.api.domain.EventType;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.WaitingMessage;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * Queuing the next question while a turn runs: {@code followUp} returns at once, and the second
 * {@code followUp} waits in line as a turn of its own until the first is over; {@code attach} follows
 * each turn to its end.
 *
 * <p>{@code followUp} is a new turn after the running one: that turn never reads the message, and the
 * answer to it comes on its own. {@code steer} is a message into the running turn: the turn reads it
 * before its next model call and its one answer takes it into account ({@code SteeringDemo}).
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.FollowUpDemo}
 */
public final class FollowUpDemo {

    private FollowUpDemo() {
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
            String cheapest = "Which of them is the cheapest? One sentence.";

            Turn comparison = runtime.followUp(session, compare);
            Turn answer = runtime.followUp(session, cheapest);
            System.out.println("queued while the first turn runs: " + runtime.turnService().waitingMessages(session.id())
                    .stream().map(WaitingMessage::text).toList());

            SessionEventListener printed = event ->
                    event.as(EventType.TEXT_DELTA).ifPresent(delta -> System.out.print(delta.text()));
            System.out.println("> " + compare);
            runtime.attach(comparison, printed);
            System.out.println("\n> " + cheapest);
            runtime.attach(answer, printed);
            System.out.println();
        }
    }
}
