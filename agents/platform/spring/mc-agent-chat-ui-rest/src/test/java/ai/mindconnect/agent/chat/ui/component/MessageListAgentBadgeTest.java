package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ChatFixture;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import ai.mindconnect.jackson.JsonMapperFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A chat that changed anything of its copy of the agent says so in the header,
 * whatever was changed: the agent's name alone would claim the agent's settings.
 */
class MessageListAgentBadgeTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ai.mindconnect.agent.management.domain.ManagedAgent AGENT =
            ChatFixture.agent("coder", "", "", "cfg");

    @Test
    void aChatThatChangedItsAgentSaysSoInTheHeader() throws Exception {
        String own = JSON.writeValueAsString(new MessageListComponent(new SessionId("s-1"), AGENT, List.of(), null, MessageListComponent.StoredCallReader.NONE, new JsonMapperFactory(List.of()).create())
                .withChangedInSession(true).render());
        String following = JSON.writeValueAsString(
                new MessageListComponent(new SessionId("s-1"), AGENT, List.of(), null, MessageListComponent.StoredCallReader.NONE, new JsonMapperFactory(List.of()).create()).render());

        assertThat(own).contains("changed in this chat");
        assertThat(following).doesNotContain("changed in this chat");
    }
}
