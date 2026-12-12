package ai.mindconnect.agent.chat.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.chat.ChatFixture;

/** The hint over a chat whose stored agent changed since the chat began, and only over such a chat. */
class AgentChangedNoticeTest {

    private static final ManagedAgent CODER = ChatFixture.agent("coder", "", "You code.", "cfg");

    private static ManagedSession chat(boolean changedInSession, Optional<SessionAgent.Outdated> outdated) {
        ManagedSession plain = ChatFixture.session("ada", CODER, null, List.of());
        return new ManagedSession(plain.id(), plain.userId(), plain.parentId(),
                Optional.of(new SessionAgent(CODER.definition(), changedInSession, outdated)), plain.title(),
                plain.type(), plain.status(), plain.directories(), plain.createdAt(), plain.metadata());
    }

    private static String rendered(ManagedSession chat) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(AgentChangedNotice.of(chat).orElseThrow());
    }

    @Test
    void a_chat_whose_agent_is_as_it_began_shows_no_hint() {
        assertThat(AgentChangedNotice.of(chat(false, Optional.empty()))).isEmpty();
        assertThat(AgentChangedNotice.of(chat(true, Optional.empty()))).as("its own changes are no reason").isEmpty();
    }

    @Test
    void a_chat_whose_agent_changed_offers_a_new_session_with_its_history() throws Exception {
        String hint = rendered(chat(false, Optional.of(SessionAgent.Outdated.AGENT_CHANGED)));

        assertThat(hint).contains("The agent “coder” has changed since this session began",
                "Start a new session with this history", "/start-on-current-agent", "Dismiss")
                .doesNotContain("not carried over");
    }

    @Test
    void a_chat_that_changed_its_copy_is_told_its_changes_are_not_carried_over() throws Exception {
        assertThat(rendered(chat(true, Optional.of(SessionAgent.Outdated.AGENT_CHANGED)))).contains("not carried over");
    }

    @Test
    void a_chat_whose_agent_is_gone_says_so_and_offers_nothing_to_start() throws Exception {
        assertThat(rendered(chat(false, Optional.of(SessionAgent.Outdated.AGENT_DELETED))))
                .contains("was deleted after this session began", "Dismiss")
                .doesNotContain("/start-on-current-agent");
    }
}
