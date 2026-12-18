package ai.mindconnect.demo.session;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * Talking to a turn while it runs: the turn looks up three vendors one at a time, and when the first
 * lookup starts the program says "leave vendor C out" into the session's running turn with
 * {@code session.steer}. The message
 * becomes part of the running turn — taken up once the lookup underway is done, before the model is
 * asked again; the listener hears the moment — and the answer leaves C out. A message that should wait
 * for its own turn is a further {@code run} ({@code FollowUpDemo}).
 *
 * <p>The listener hears events on a thread of its own, so what is steered lands at the next moment the
 * turn looks: here the lookup takes a second, as a remote price list would, and the message is in
 * before the model reads A's price. Prints the lookups, {@code >> taken into the turn: Leave vendor C
 * out, …} after the first, and an answer that names B.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SteeringDemo}
 */
public final class SteeringDemo {

    private SteeringDemo() {
    }

    /**
     * What the model cannot know: the price of a vendor's office chair.
     */
    static final class PriceList {

        private final Map<String, Integer> prices = Map.of("A", 120, "B", 95, "C", 80);

        @ToolMethod(name = "price_of", description = "The price of a vendor's office chair, in euros.")
        int priceOf(@ToolParameter("the vendor: A, B or C") String vendor) throws InterruptedException {
            Thread.sleep(1000);
            return prices.getOrDefault(vendor, -1);
        }
    }

    static final AgentDefinition BUYER = AgentDefinition.of("buyer", "gpt-6-luna")
        .withDescription("Compares vendors.")
        .withInstructions("You compare vendors of office chairs. Look the vendors up one at a time, one tool call per "
            + "answer, never several at once. What the user says while you work changes the task. "
            + "Then name the cheapest vendor in one sentence.")
        .withTools("price_of");

    public static void main(String[] args) {
        try (SessionRuntime runtime = new SessionRuntimeBuilder()
            .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
            .tool(MethodTool.of(new PriceList()::priceOf))
            .build()) {
            run(runtime);
        }
    }

    /**
     * The demo on a runtime given to it: {@link #main} gives it one on a real model, the test one on a scripted
     * model. A turn that ends before its first lookup — failed, say — ends the demo with its failure.
     */
    static Turn run(SessionRuntime runtime) {
        try (SessionHandle session = runtime.openSession(SessionSpec.of(BUYER))) {
            String task = "Look up vendors A, B and C and tell me which is the cheapest.";
            String correction = "Leave vendor C out, they went out of business.";

            System.out.println("> " + task);
            CompletableFuture<Void> firstLookup = new CompletableFuture<>();
            CompletableFuture<Turn> over = new CompletableFuture<>();
            session.submit(SessionTurnRequest.text(task), new TurnListener() {
                @Override
                public void onEvent(TurnEvent event) {
                    switch (event.event()) {
                        case TurnStreamEvent.ToolCallStarted call -> {
                            System.out.println("  " + call.toolName() + " " + call.arguments());
                            firstLookup.complete(null);
                        }
                        case TurnStreamEvent.ToolCallResult result -> System.out.println("  -> " + result.result());
                        // The moment the turn takes the message up, between two model calls.
                        case SessionStreamEvent.Steered taken ->
                            System.out.println(">> taken into the turn: " + taken.text());
                        default -> {
                        }
                    }
                }

                @Override
                public void onDelta(TurnDelta delta) {
                    if (delta.kind() == TurnDelta.Kind.TEXT) {
                        System.out.print(delta.text());
                    }
                }

                @Override
                public void onEnded(Turn turn) {
                    over.complete(turn);
                }
            });
            // The message goes into the turn of the session that has not ended, while the first lookup is underway.
            CompletableFuture.anyOf(firstLookup, over).join();
            if (!firstLookup.isDone()) {
                return over.join().answered();
            }
            session.steer(correction);
            Turn turn = over.join();
            System.out.println();
            return turn.answered();
        }
    }
}
