package ai.mindconnect.extension.demo;

import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import org.junit.jupiter.api.Test;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Forgetting an adventure is for its player only: an id that belongs to
 * somebody else is no adventure of the caller's, and stays.
 */
class DungeonControllerForgetTest {

    @Test
    void only_the_player_can_forget_an_adventure() throws Exception {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(NOBODY).plugin(new DemoPlugin())
                .registry(registry).build()) {
            DemoStore<Adventure> store = registry.get(AdventureStore.class).store();
            Adventure alices = Adventure.start(Scenario.SEED.get(0), "s-1", "alice");
            store.save(alices);

            new DungeonController(registry, as("bob")).forget(alices.id());
            assertThat(store.find(alices.id())).as("somebody else's adventure stays").isPresent();

            new DungeonController(registry, as("alice")).forget(alices.id());
            assertThat(store.find(alices.id())).as("the player's own is forgotten").isEmpty();
        }
    }

    /** A runtime needs a model to be built; nothing here asks it. */
    private static final ModelGateway NOBODY = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            throw new UnsupportedOperationException("No model is asked in this test");
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    private static ScopeSupplier as(String user) {
        return ScopeSupplier.withHome(Scope.of(Namespace.DEFAULT, UserId.of(user)));
    }
}
