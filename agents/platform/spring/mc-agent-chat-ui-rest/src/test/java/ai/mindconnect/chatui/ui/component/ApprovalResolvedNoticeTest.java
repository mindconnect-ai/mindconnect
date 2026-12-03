package ai.mindconnect.chatui.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.SessionId;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/**
 * An approval that nobody answered in time leaves a note where its card stood, so the chat says
 * why the agent went on without the tool.
 */
class ApprovalResolvedNoticeTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void anApprovalThatTimedOutIsAppendedAsAPlainNote() throws Exception {
        String notice = JSON.writeValueAsString(
                MessageListComponent.appendApprovalTimedOutNotice(new SessionId("s-1"), "b1"));

        assertThat(notice).contains("approval-timed-out-b1")
                .contains("Nobody answered the approval in time, so the tool call was rejected.");
    }

    @Test
    void aResolvedApprovalTakesItsCardAwayInBothShapes() throws Exception {
        String removed = JSON.writeValueAsString(MessageListComponent.removeApprovalCard("b1"));

        assertThat(removed).contains("approval-wrapper-approval-b1").contains("\"approval-b1\"");
    }
}
