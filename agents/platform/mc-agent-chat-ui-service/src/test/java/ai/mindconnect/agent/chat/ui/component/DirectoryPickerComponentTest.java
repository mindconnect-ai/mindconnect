package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.chat.ChatFixture;
import ai.mindconnect.agent.management.domain.WorkingDirectoryListing;
import ai.mindconnect.agent.SessionId;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The chooser: one path field, folders to step into, one button that takes
 * the field's path — each a URL on the chat controller, the field's value
 * travelling as the form.
 */
class DirectoryPickerComponentTest {

    private static final SessionId SESSION = SessionId.of("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final String BASE = "/chat/sessions/" + SESSION + "/directories";

    private static String json(Object node) throws Exception {
        return new ObjectMapper().writeValueAsString(node);
    }

    private static ManagedSession session() {
        return ChatFixture.session("u", null, "/srv/users/u/app", List.of("/srv/users/u/lib"));
    }

    @Test
    void theFieldShowsTheListedDirectory_andUseOpenAndAddSubmitIt() throws Exception {
        var listing = new WorkingDirectoryListing("/srv/users/u", "/srv/users/u/app", "/srv/users/u",
                List.of("/srv/users/u/app/src", "/srv/users/u/app/my docs"), false);

        String out = json(DirectoryPickerComponent.form(SESSION, session(), Optional.empty(), listing));

        assertThat(out).as("the field is not called path: a GET action in the form would carry it beside its own path parameter")
                .contains("\"id\":\"dir\"").doesNotContain("\"id\":\"path\"").contains("\"value\":\"/srv/users/u/app\"");
        assertThat(out).as("use, open and add post the form, so the field's path travels with them")
                .contains("\"url\":\"" + BASE + "/use\"")
                .contains("\"url\":\"" + BASE + "/go\"")
                .contains("\"url\":\"" + BASE + "/add\"")
                .contains("\"payload\":\"" + DirectoryPickerComponent.ID + "\"");
        assertThat(out).as("folders are steps, by their own name; up leads to the parent")
                .contains("\"label\":\"my docs\"")
                .contains("\"url\":\"" + BASE + "?path=%2Fsrv%2Fusers%2Fu%2Fapp%2Fmy%20docs\"")
                .contains("\"label\":\"Up\"")
                .contains("\"url\":\"" + BASE + "?path=%2Fsrv%2Fusers%2Fu\"");
        assertThat(out).contains("Folders in app").contains("Anything under /srv/users/u goes.")
                .as("the add button names the folder shown").contains("\"label\":\"Add app\"");
        assertThat(out).as("a new folder: named in its own field, created by a form action")
                .contains("\"id\":\"newFolder\"")
                .contains("\"url\":\"" + BASE + "/create\"")
                .contains("Name of a folder to create in app");
    }

    @Test
    void additionalDirectoriesAreListedWithARemoveEach() throws Exception {
        var listing = new WorkingDirectoryListing("/srv/users/u", "/srv/users/u", null, List.of(), false);

        String out = json(DirectoryPickerComponent.form(SESSION, session(), Optional.empty(), listing));

        assertThat(out).contains("\"label\":\"/srv/users/u/lib\"")
                .contains("\"url\":\"" + BASE + "/remove?path=%2Fsrv%2Fusers%2Fu%2Flib\"")
                .contains("No folders inside")
                .doesNotContain("\"label\":\"Up\"");
    }

    /**
     * The chat's own folder stays an additional directory once the chat works elsewhere — its uploads
     * live there, and the management keeps it whatever is saved — so it is shown without a Remove
     * that could not remove it.
     */
    @Test
    void theChatsOwnFolderIsListedWithoutARemove() throws Exception {
        var listing = new WorkingDirectoryListing("/srv/users/u", "/srv/users/u", null, List.of(), false);
        String own = "/srv/users/u/sessions/" + SESSION.value();

        String out = json(DirectoryPickerComponent.form(SESSION,
                ChatFixture.session("u", null, "/srv/users/u/app", List.of("/srv/users/u/lib", own)),
                Optional.of(own), listing));

        assertThat(out).contains(own + " — Session dir, kept for the chat's uploads")
                .doesNotContain("remove?path=" + java.net.URLEncoder.encode(own, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"url\":\"" + BASE + "/remove?path=%2Fsrv%2Fusers%2Fu%2Flib\"");
    }

    @Test
    void aTruncatedListingSaysSo_andNoAdditionalDirectoriesSaysSoToo() throws Exception {
        var listing = new WorkingDirectoryListing(null, "/home/u", "/home", List.of("/home/u/a"), true);

        String out = json(DirectoryPickerComponent.form(SESSION,
                ChatFixture.session("u", null, null, List.of()), Optional.empty(), listing));

        assertThat(out).contains("Only the first " + WorkingDirectoryListing.MAX_ENTRIES + " folders are shown")
                .contains("None yet. Step into a folder above")
                .contains("\"label\":\"Add u\"")
                .doesNotContain("Anything under");
    }
}
