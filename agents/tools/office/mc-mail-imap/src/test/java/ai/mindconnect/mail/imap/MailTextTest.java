package ai.mindconnect.mail.imap;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MailTextTest {

    @Test
    void text_that_fits_is_returned_untouched() {
        assertThat(MailText.truncate("short", 100)).isEqualTo("short");
        assertThat(MailText.truncate(null, 100)).isNull();
    }

    @Test
    void text_that_is_cut_says_so_and_says_how_to_get_the_rest() {
        String cut = MailText.truncate("abcdefghij", 4);

        assertThat(cut).startsWith("abcd").contains("cut after 4 characters of 10").contains("max_chars");
    }
}
