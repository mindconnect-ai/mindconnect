package ai.mindconnect.user.port.in;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.domain.ApiToken;
import ai.mindconnect.user.domain.ApiTokenId;

/** A token just issued, printed into a log line or an exception message, does not carry its secret. */
class IssuedTokenTextTest {

    @Test
    void the_secret_is_not_in_the_text_of_an_issued_token() {
        ApiToken token = new ApiToken(ApiTokenId.of("t1"), UserId.of("ada"), "laptop", "hash-value", "mc_ab…",
                Instant.parse("2026-12-01T10:00:00Z"), null, null);
        ApiTokenService.Issued issued = new ApiTokenService.Issued(token, "mc_secret-value");

        assertThat(issued.toString()).contains("laptop").doesNotContain("mc_secret-value");
    }
}
