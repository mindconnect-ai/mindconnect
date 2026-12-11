package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.format.DateTimeFormatter;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The chat composer and the per-message actions, pinned to the routes their
 * URL strings produced.
 *
 * <p>One thing here the admin pages did not have: Delete-from-here carries two
 * query parameters that used to be concatenated by hand.
 *
 * <p>Send and Regenerate used to be SSE triggers. They are not any more — the
 * turn's output travels on the session's stream, which every client of the
 * session is already reading, so submitting is an ordinary request that
 * returns as soon as the turn is queued.
 *
 * <p>URLs and channel ids carry the bare id value, never {@code namespace/value}:
 * the expectations below spell the bare value out literally.
 */
class ChatActionUrlsTest {

    private static final String SESSION_VALUE = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    private static final SessionId SESSION = SessionId.of(SESSION_VALUE);
    private static final AgentId AGENT   = AgentId.of("11111111-2222-3333-4444-555555555555");

    private static String json(Object node) throws Exception {
        return new ObjectMapper().writeValueAsString(node);
    }

    @Test
    void theComposerKeepsItsRoutes() throws Exception {
        String out = json(new ChatFormComponent(SESSION, AGENT, false).render());

        // The "+" is a menu now, so the composer carries all four of its
        // routes rather than the attach dialog alone.
        assertThat(out).contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE + "/attach-dialog\"");
        assertThat(out).contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE
                + "/attach-dialog?kind=images\"");
        assertThat(out).contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE + "/tools-dialog\"");
        assertThat(out).contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE + "/subagents-dialog\"");
        assertThat(out).contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE + "/settings\"");
        assertThat(out).contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE + "/chat/stream\"");
    }

    @Test
    void theFolderButtonIsOnlyThereWhereUsersMayChooseADirectory() throws Exception {
        String dirsDialog = "\"url\":\"/chat/api/sessions/" + SESSION_VALUE + "/dirs-dialog\"";

        assertThat(json(new ChatFormComponent(SESSION, AGENT, false).render())).contains(dirsDialog);
        assertThat(json(new ChatFormComponent(SESSION, AGENT, false).withDirChoice(false).render()))
                .as("a shared server: every chat works in its own directory")
                .doesNotContain(dirsDialog)
                .contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE + "/chat/stream\"");
    }

    /**
     * Send is an ordinary request. Streaming it back to whoever pressed it is
     * exactly what stopped a second client from seeing anything: a stream that
     * belongs to one submission can only ever reach the submitter. The tokens
     * arrive on the session's stream instead, which every client of the
     * session already holds open.
     */
    @Test
    void sendIsNotAStream() throws Exception {
        String out = json(new ChatFormComponent(SESSION, AGENT, false).render());

        assertThat(out).doesNotContain("\"behavior\":\"STREAM\"");
    }

    /** While a turn runs the composer shows Stop, which cancels the session's stream. */
    @Test
    void stopCancelsTheSessionsStream() throws Exception {
        String out = json(new ChatFormComponent(SESSION, AGENT, true).render());

        assertThat(out).contains("\"url\":\"/chat/api/streams/msg-list-" + SESSION_VALUE + "\"");
        assertThat(out).contains("\"method\":\"DELETE\"");
    }

    @Test
    void aUserMessageCanBeRegeneratedAndDeletedFromHere() throws Exception {
        var message = new ai.mindconnect.agent.management.domain.ManagedMessage(UUID.randomUUID().toString(), 7,
                java.time.Instant.now(), ai.mindconnect.agent.loop.domain.TurnMessage.user(
                        java.util.List.of(new ai.mindconnect.agent.loop.domain.ContentPart.Text("hi"))), java.util.OptionalLong.empty(),
                java.util.OptionalInt.empty());
        var item = new MessageComponent(SESSION, null, message, true,
                DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())).item();

        String out = json(item);

        assertThat(out).contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE + "/messages/7/regenerate\"");
        assertThat(out).contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE
                + "/messages?fromSeq=7&toSeq=" + Integer.MAX_VALUE + "\"");
    }
}
