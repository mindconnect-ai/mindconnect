package ai.mindconnect.mail.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MailMessageRefTest {

    @Test
    void aRowIdIsReadBackAsItsAccountAndMessageId_evenWhenTheIdHasAColon() {
        MailMessage.Ref ref = new MailMessage.Ref(new Location("work", "INBOX"), "<a:b@example.com>");

        assertThat(ref.rowId()).isEqualTo("work:<a:b@example.com>");
        assertThat(MailMessage.Ref.parseRowId(ref.rowId()))
                .isEqualTo(new MailMessage.Ref.RowId("work", "<a:b@example.com>"));
    }

    @Test
    void aTextWithoutAnAccountIsNoRowId() {
        assertThatThrownBy(() -> MailMessage.Ref.parseRowId("42")).hasMessageContaining("is not a row id");
        assertThatThrownBy(() -> MailMessage.Ref.parseRowId(":42")).hasMessageContaining("is not a row id");
    }
}
