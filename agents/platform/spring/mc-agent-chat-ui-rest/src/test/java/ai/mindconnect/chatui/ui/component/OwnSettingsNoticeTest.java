package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.chatui.ChatFixture;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class OwnSettingsNoticeTest {

    private final ManagedAgent agent = ChatFixture.agent("Researcher", null, "Find things.", "gpt");

    @Test
    void aChatThatFollowedItsAgentIsToldOnceItRunsOnItsOwnSettings() {
        var notice = OwnSettingsNotice.of(Optional.of(new SessionAgent.Ref(agent.id())),
                Optional.of(new SessionAgent.Own(agent.definition(), agent.id())));

        assertThat(notice).hasValueSatisfying(toast -> {
            assertThat(toast.getMessage()).contains("own settings").contains("“Researcher”");
            assertThat(toast.getTitle()).isEqualTo(OwnSettingsNotice.TITLE);
        });
    }

    @Test
    void aChatThatAlreadyHadItsOwnSettingsIsNotToldAgain() {
        var own = Optional.<SessionAgent>of(new SessionAgent.Own(agent.definition(), agent.id()));

        assertThat(OwnSettingsNotice.of(own, own)).isEmpty();
    }

    @Test
    void aChatThatStillFollowsAnAgentIsNotTold() {
        var ref = Optional.<SessionAgent>of(new SessionAgent.Ref(agent.id()));

        assertThat(OwnSettingsNotice.of(ref, ref)).isEmpty();
        assertThat(OwnSettingsNotice.of(Optional.empty(), ref)).isEmpty();
    }
}
