package ai.mindconnect.calendar.caldav;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import org.junit.jupiter.api.Test;

/** An account printed into a log line or an exception message names the account, never its password. */
class CalDavAccountTest {

    @Test
    void the_password_is_not_in_the_text_of_an_account() {
        CalDavAccount account = new CalDavAccount(URI.create("https://caldav.example.com/dav/ada/"), "ada",
                "s3cret-app-password");

        assertThat(account.toString()).contains("ada").doesNotContain("s3cret-app-password");
    }
}
