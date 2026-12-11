package ai.mindconnect.agent.chat.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ChatFixture;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/**
 * What a sub-agent says into the lead's chat arrives there as a user message; the chat shows it
 * under the sub-agent's name and offers no "Regenerate" on it, as it would on the user's own.
 */
class SubAgentMessageTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ai.mindconnect.agent.management.domain.ManagedAgent LEAD =
            ChatFixture.agent("research-lead", "", "", "cfg");

    @Test
    void aBackgroundAnswerIsTheSubAgentsNotTheUsers() throws Exception {
        ManagedMessage question = stored(1, TurnMessage.user("Research Paris."));
        ManagedMessage report = stored(2, TurnMessage.user("[sub-agent session web-researcher-1]\n\nParis is the capital."));

        String page = render(question, report);

        assertThat(page).contains("↳ web-researcher-1").contains("Paris is the capital.")
                .doesNotContain("[sub-agent session")
                .contains("/messages/1/regenerate").doesNotContain("/messages/2/regenerate")
                .contains("fromSeq=2");
    }

    @Test
    void aSendToParentMessageIsTheSubSessionsToo() {
        assertThat(SubAgentMessage.of("[Message from sub-session 1f2e]\nHalf done."))
                .contains(new SubAgentMessage("1f2e", "Half done."));
    }

    @Test
    void theUsersOwnTextIsNoSubAgentMessage() {
        assertThat(SubAgentMessage.of("What did [sub-agent session x] say?")).isEmpty();
        assertThat(SubAgentMessage.of(null)).isEmpty();
    }

    private static String render(ManagedMessage... messages) throws Exception {
        return JSON.writeValueAsString(new MessageListComponent(new SessionId("s-1"), LEAD, List.of(messages), null,
                MessageListComponent.StoredCallReader.NONE, new JsonMapperFactory(List.of()).create()).render());
    }

    private static ManagedMessage stored(int sequence, TurnMessage message) {
        return ManagedMessage.of(new StoredMessage(message, sequence, Instant.now()));
    }
}
