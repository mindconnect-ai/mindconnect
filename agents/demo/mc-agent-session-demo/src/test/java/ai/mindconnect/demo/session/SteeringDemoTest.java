package ai.mindconnect.demo.session;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.port.in.SessionRuntime;

/** {@link SteeringDemo} ends when its turn fails before the first lookup, instead of waiting for it for good. */
@Timeout(30)
class SteeringDemoTest {

    @Test
    void a_turn_that_fails_before_the_first_lookup_ends_the_demo_with_its_failure() {
        ScriptedModel model = new ScriptedModel().fail(TurnFailure.Kind.RATE_LIMITED, "slow down");

        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model)
                .tool(MethodTool.of(new SteeringDemo.PriceList()::priceOf)).build()) {
            assertThatThrownBy(() -> SteeringDemo.run(runtime)).isInstanceOf(TurnFailedException.class)
                    .hasMessageContaining("slow down");
        }
    }
}
