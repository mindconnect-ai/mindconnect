package ai.mindconnect.agent.chat.ui.page;

import ai.mindconnect.agent.chat.ChatFixture;
import ai.mindconnect.agent.chat.ui.component.MessageListComponent;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiText;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The badge about the agent's accounts sits right above the composer, and only when there is one. */
class ChatPageConnectionBadgeTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ai.mindconnect.agent.management.domain.ManagedAgent AGENT =
            ChatFixture.agent("coder", "", "", "cfg");

    private ChatPage page() {
        return new ChatPage(ChatFixture.session("u", AGENT, null, List.of()), AGENT, List.of(), null, false,
                MessageListComponent.StoredCallReader.NONE, new JsonMapperFactory(List.of()).create());
    }

    @Test
    void theBadgeComesBetweenTheMessagesAndTheComposer() throws Exception {
        String out = JSON.writeValueAsString(page().renderContent(UiList.of("questions", ""), UiList.of("waiting", ""),
                UiText.of("chat-connection-banner", "⚠ Microsoft account expired ·")));

        assertThat(out).contains("⚠ Microsoft account expired");
        assertThat(out.indexOf("\"id\":\"connections\"")).isPositive()
                .isGreaterThan(out.indexOf("\"id\":\"messages\""))
                .isLessThan(out.indexOf("\"id\":\"input\""));
    }

    @Test
    void withoutABadgeThereIsNoSectionForIt() throws Exception {
        assertThat(JSON.writeValueAsString(page().renderContent(UiList.of("questions", ""), UiList.of("waiting", ""), null)))
                .doesNotContain("\"id\":\"connections\"");
    }
}
