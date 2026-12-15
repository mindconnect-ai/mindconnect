package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.schema.Schema;

/**
 * Two tool calls of one model answer whose results come back in the other order: the model is sent each
 * result with the id of its own call, both in the turn and from the stored session after a restart.
 */
@Timeout(30)
class ParallelToolResultOrderTest {

    private static final AgentDefinition CLERK = AgentDefinition.of("clerk", "any")
            .withDescription("Counts.").withInstructions("Count.").withTools("in_stock");

    @TempDir
    Path data;

    @Test
    void each_result_reaches_the_model_with_the_id_of_its_call_whatever_order_they_finished_in() throws Exception {
        CountDownLatch deskDone = new CountDownLatch(1);
        List<String> finished = new java.util.concurrent.CopyOnWriteArrayList<>();
        Tool inStock = Tool.of("in_stock", "Pieces in stock.", Schema.object(), arguments -> {
            if ("chair".equals(arguments.get("item"))) {
                try {
                    // The chair waits for the desk, so its result comes second where calls run side by side.
                    deskDone.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                finished.add("chair");
                return "12";
            }
            finished.add("desk");
            deskDone.countDown();
            return "3";
        });
        ScriptedModel clerk = new ScriptedModel()
                .answer(TurnMessage.toolCalls(List.of(
                        ToolCall.of("call-chair", "in_stock", Map.of("item", "chair")),
                        ToolCall.of("call-desk", "in_stock", Map.of("item", "desk")))))
                .answer("12 chairs and 3 desks.")
                .answer("Still 12 chairs and 3 desks.");
        // The clerk's turns alone: a session title is asked of the model too.
        ScriptedModel model = new ScriptedModel().alwaysAnswer("Stock").forAgent("Count.", clerk);

        String sessionId;
        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .agent(CLERK).tool(inStock).build();
             SessionHandle session = runtime.openSession(SessionSpec.of(CLERK))) {
            sessionId = session.sessionId().value();
            assertThat(session.ask("How many chairs and desks?")).isEqualTo("12 chairs and 3 desks.");
        }
        assertThat(finished).as("the calls ran side by side and the second finished first")
                .containsExactly("desk", "chair");
        assertResultsByCall(clerk.requests().get(1).messages());

        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .agent(CLERK).tool(inStock).build();
             SessionHandle session = runtime.openExistingSession(
                     ai.mindconnect.agent.SessionId.of(sessionId)).orElseThrow()) {
            session.ask("And now?");
        }
        assertResultsByCall(clerk.requests().get(2).messages());
    }

    private static void assertResultsByCall(List<TurnMessage> sent) {
        Map<String, String> textByCall = new java.util.HashMap<>();
        sent.stream().filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .forEach(message -> textByCall.put(message.callId().orElseThrow(), message.text()));
        assertThat(textByCall).containsExactlyInAnyOrderEntriesOf(Map.of("call-chair", "12", "call-desk", "3"));
    }
}
