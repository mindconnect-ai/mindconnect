package ai.mindconnect.demo.session;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import ai.mindconnect.agent.loop.adapter.annotation.MethodTool;
import ai.mindconnect.agent.loop.adapter.annotation.ToolMethod;
import ai.mindconnect.agent.loop.adapter.annotation.ToolParameter;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.api.domain.EventType;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * Talking to a turn while it runs: the turn looks up three vendors one at a time, and when the first
 * price comes back the listener says "leave vendor C out" into the turn with {@code steer}. The message
 * becomes part of the running turn — the session stream tells when the turn takes it up, between two
 * model calls — and the answer leaves C out. A message that should wait for its own turn is a
 * {@code followUp} ({@code FollowUpDemo}).
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SteeringDemo}
 */
public final class SteeringDemo {

    private SteeringDemo() {
    }

    /** What the model cannot know: the price of a vendor's office chair. */
    static final class PriceList {

        private final Map<String, Integer> prices = Map.of("A", 120, "B", 95, "C", 80);

        @ToolMethod("The price of a vendor's office chair, in euros.")
        int priceOf(@ToolParameter("the vendor: A, B or C") String vendor) {
            return prices.getOrDefault(vendor, -1);
        }
    }

    public static void main(String[] args) {
        AgentDefinition buyer = AgentDefinition.of("buyer", "Compares vendors.",
                "You compare vendors of office chairs. Look the vendors up one at a time, one tool call per "
                        + "answer, never several at once. Then name the cheapest vendor in one sentence.")
                .withTool("price_of");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .tool(MethodTool.of(new PriceList()::priceOf))
                .build()) {
            Session session = runtime.openSession(buyer);
            String task = "Look up vendors A, B and C and tell me which is the cheapest.";
            String correction = "Leave vendor C out, they went out of business.";

            // The moment the turn takes the message up is told on the session's stream.
            try (Subscription steering = runtime.sessionService().stream(session.id(), false, event ->
                    event.as(EventType.STEERED).ifPresent(steered ->
                            System.out.println("\n>> taken into the turn: " + steered.text())))) {
                System.out.println("> " + task);
                AtomicBoolean steered = new AtomicBoolean();
                runtime.start(session, task, event -> {
                    switch (event) {
                        case TurnStreamEvent.ToolCallStarted call ->
                                System.out.println("  " + call.toolName() + " " + call.arguments());
                        case TurnStreamEvent.ToolCallResult result -> {
                            System.out.println("  -> " + result.result());
                            // A session runs one turn at a time: the session names the turn to steer.
                            if (steered.compareAndSet(false, true)) {
                                runtime.steer(session, correction);
                            }
                        }
                        case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
                        default -> { }
                    }
                });
                System.out.println();
            }
        }
    }
}
