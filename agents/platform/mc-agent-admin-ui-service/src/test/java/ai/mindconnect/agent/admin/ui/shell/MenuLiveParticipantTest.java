package ai.mindconnect.agent.admin.ui.shell;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.ui.shared.LivePage;
import ai.mindconnect.agent.ui.shared.LiveRequest;
import ai.mindconnect.agent.ui.shared.LiveSubscription;
import ai.mindconnect.agent.ui.shared.MenuContribution;
import ai.mindconnect.agent.ui.shared.MenuRequest;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * A contribution only says that its entry changed; the participant draws the entry again, by the menu that drew
 * the page, and sends it as one patch that replaces it, however many reports came close together.
 */
@Timeout(20)
class MenuLiveParticipantTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final Namespace ACME = new Namespace("acme");

    /** The chats of a user as a contribution: a group whose rows are what the test says they are right now. */
    private static final class Chats implements MenuContribution {
        final List<String> titles = new CopyOnWriteArrayList<>(List.of("a talk"));
        final List<Runnable> watchers = new CopyOnWriteArrayList<>();
        final List<Scope> drawnIn = new CopyOnWriteArrayList<>();
        private final ScopeSupplier scope;

        Chats(ScopeSupplier scope) {
            this.scope = scope;
        }

        @Override
        public String id() {
            return "nav-chat";
        }

        @Override
        public List<UiMenuItem> items(MenuRequest request) {
            drawnIn.add(scope.get());
            List<UiMenuItem> rows = new ArrayList<>();
            for (int i = 0; i < titles.size(); i++) {
                rows.add(UiMenuItem.link("chat-" + i, titles.get(i), "/chat/sessions/" + i));
            }
            return List.of(UiMenuItem.group("nav-chat", "Chat", rows.toArray(UiMenuItem[]::new)).open(true));
        }

        @Override
        public LiveSubscription watch(MenuRequest request, Runnable changed) {
            watchers.add(changed);
            return () -> watchers.remove(changed);
        }

        void changed() {
            watchers.forEach(Runnable::run);
        }
    }

    private static final class RecordingPage implements LivePage {
        final BlockingQueue<UiPatch> patches = new LinkedBlockingQueue<>();

        @Override
        public void patch(UiPatch patch) {
            patches.add(patch);
        }

        @Override
        public void send(String channel, Object value) {
            throw new AssertionError("the menu sends patches only");
        }

        @Override
        public void end(RuntimeException failure) {
            throw new AssertionError(failure);
        }
    }

    private final ScopeSupplier scope = ScopeSupplier.strict();
    private final Chats chats = new Chats(scope);
    private final MenuLiveParticipant participant = new MenuLiveParticipant(
            request -> new AdminMenu(false, false, false, "0.9.1", chats.items(request)),
            request -> new MenuRequest(Optional.of(request.user()), false),
            () -> List.of(chats), scope, Duration.ofMillis(100));

    @AfterEach
    void close() {
        participant.close();
    }

    private static JsonNode json(UiPatch patch) {
        return new ObjectMapper().valueToTree(patch);
    }

    @Test
    void reports_close_together_become_one_patch_that_replaces_the_entry_as_the_menu_draws_it() throws Exception {
        RecordingPage page = new RecordingPage();
        participant.attach(new LiveRequest(ALICE, Scope.of(ACME, ALICE)), page);

        chats.titles.add("another talk");
        chats.changed();
        chats.titles.set(0, "a renamed talk");
        chats.changed();
        chats.changed();

        JsonNode patch = json(page.patches.poll(5, TimeUnit.SECONDS));
        assertThat(patch.path("patches")).hasSize(1);
        JsonNode replaced = patch.path("patches").get(0);
        assertThat(replaced.path("op").asText()).isEqualToIgnoringCase("replace");
        assertThat(replaced.path("targetId").asText()).isEqualTo("nav-chat");
        assertThat(replaced.path("node").path("id").asText()).isEqualTo("nav-chat");
        assertThat(replaced.path("node").path("children")).extracting(row -> row.path("label").asText())
                .containsExactly("a renamed talk", "another talk");
        assertThat(page.patches.poll(400, TimeUnit.MILLISECONDS)).as("three reports, one patch").isNull();
        assertThat(chats.drawnIn).as("drawn off the request's thread, in the scope the page was opened in")
                .containsOnly(Scope.of(ACME, ALICE));
    }

    @Test
    void a_later_report_is_a_patch_of_its_own_and_a_page_that_closed_gets_none() throws Exception {
        RecordingPage page = new RecordingPage();
        LiveSubscription attached = participant.attach(new LiveRequest(ALICE, Scope.of(ACME, ALICE)), page);

        chats.changed();
        assertThat(page.patches.poll(5, TimeUnit.SECONDS)).isNotNull();
        chats.titles.add("another talk");
        chats.changed();
        assertThat(json(page.patches.poll(5, TimeUnit.SECONDS)).path("patches").get(0).path("node").path("children"))
                .hasSize(2);

        attached.close();
        assertThat(chats.watchers).as("the contribution is let go with the page").isEmpty();
        chats.changed();
        assertThat(page.patches.poll(400, TimeUnit.MILLISECONDS)).isNull();
    }
}
