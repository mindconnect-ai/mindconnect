package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The composer's thumbnails: the images the next message takes along, each with the route that removes it. */
class ChatImagePreviewComponentTest {

    private static final String SESSION_VALUE = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    private static final SessionId SESSION = SessionId.of(SESSION_VALUE);

    private static SessionAttachment file(String id, String name, String mediaType) {
        return new SessionAttachment(Optional.ofNullable(id), name, Optional.of(mediaType), 1, Optional.empty(), false);
    }

    private static ManagedMessage user(String key, String... names) {
        TurnMessage message = TurnMessage.user("look").with(key, List.of(names));
        return new ManagedMessage(UUID.randomUUID().toString(), 1, Instant.now(), message, OptionalLong.empty());
    }

    @Test
    void an_image_no_message_announced_is_pending() {
        SessionAttachment sent = file("file-1", "sent.png", "image/png");
        SessionAttachment fresh = file("file-2", "fresh.png", "image/png");

        assertThat(ChatImagePreviewComponent.pending(List.of(sent, fresh),
                List.of(user(AttachmentPlugin.ANNOUNCED, "sent.png")))).containsExactly(fresh);
    }

    @Test
    void a_document_and_an_image_that_is_only_named_are_not_shown() {
        assertThat(ChatImagePreviewComponent.pending(List.of(file("file-1", "report.pdf", "application/pdf"),
                file(null, "named.png", "image/png")), List.of())).isEmpty();
    }

    @Test
    void an_image_attached_again_after_its_removal_was_announced_is_pending_again() {
        SessionAttachment again = file("file-3", "again.png", "image/png");

        assertThat(ChatImagePreviewComponent.pending(List.of(again),
                List.of(user(AttachmentPlugin.ANNOUNCED, "again.png"), user(AttachmentPlugin.DETACHED, "again.png"))))
                .containsExactly(again);
    }

    @Test
    void a_thumbnail_shows_the_stored_image_and_removes_it_by_name() throws Exception {
        String out = new ObjectMapper().writeValueAsString(ChatImagePreviewComponent.strip(SESSION,
                List.of(file("file-2", "my shot.png", "image/png"))));

        assertThat(out).contains("chat-image-previews-" + SESSION_VALUE);
        assertThat(out).contains("](/chat/sessions/" + SESSION_VALUE + "/chat-files/file-2/content)");
        assertThat(out).contains("\"url\":\"/chat/sessions/" + SESSION_VALUE + "/chat-files?name=my%20shot.png\"");
        assertThat(out).contains("\"method\":\"DELETE\"");
        assertThat(out).contains("Remove my shot.png");
    }
}
