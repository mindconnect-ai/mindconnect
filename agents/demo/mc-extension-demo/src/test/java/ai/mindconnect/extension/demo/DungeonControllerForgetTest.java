package ai.mindconnect.extension.demo;

import java.nio.file.Path;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Forgetting an adventure is for its player only: an id that belongs to
 * somebody else is no adventure of the user who asks, and stays.
 */
class DungeonControllerForgetTest {

    @TempDir
    Path data;

    @Test
    void only_the_player_can_forget_an_adventure() {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(NOBODY).dataDirectory(data)
                .plugin(new DemoPlugin()).build()) {
            DemoStore<Adventure> store = runtime.get(AdventureStore.class).store();
            Adventure alices = Adventure.start(Scenario.SEED.get(0), "s-1", "alice");
            store.save(alices);
            DungeonController controller = new DungeonController(runtime);

            // What the host's filter does for a request: bind the signed-in user to the thread.
            runtime.scopeSupplier().runIn(as("bob"), () -> controller.forget(alices.id()));
            assertThat(store.find(alices.id())).as("somebody else's adventure stays").isPresent();

            runtime.scopeSupplier().runIn(as("alice"), () -> controller.forget(alices.id()));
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

    private static Scope as(String user) {
        return Scope.of(Namespace.DEFAULT, UserId.of(user));
    }
}
