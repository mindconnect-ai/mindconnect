package ai.mindconnect.demo.session;


import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * Queuing the next question while a turn runs: {@code submit} returns at once with the turn's id,
 * and the {@code run} that follows stands in line as a turn of its own until the first is over, then
 * returns its own turn.
 *
 * <p>A further {@code run} is a new turn after the running one: that turn never reads the message, and the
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
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Compares vendors.")
                .instructions("You compare vendors of office chairs. Vendor A sells at 120 euros, vendor B at 95, vendor C at 80.")
                .model("gpt-6-luna")
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(assistant));
            String compare = "Compare the three vendors by price, one line each.";
            String cheapest = "Which of them is the cheapest? One sentence.";

            // Each answer printed whole once its turn is over: the two turns' tokens would interleave.
            TurnId comparison = runtime.turnService().submit(TurnRequest.text(session.id(), compare), event -> { });
            // Asked while the first turn runs: it waits in line behind it, so both are over when it returns.
            Turn answer = runtime.turnService().run(TurnRequest.text(session.id(), cheapest));

            System.out.println("> " + compare);
            System.out.println(runtime.turnService().findTurn(comparison).orElseThrow().text());
            System.out.println("> " + cheapest);
            System.out.println(answer.text());
        }
    }
}
