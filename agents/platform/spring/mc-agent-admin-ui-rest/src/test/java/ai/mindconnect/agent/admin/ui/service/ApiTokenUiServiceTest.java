package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.page.ProfilePage;
import ai.mindconnect.user.adapter.memory.InMemoryApiTokenRepository;
import ai.mindconnect.user.domain.ApiToken;
import ai.mindconnect.user.port.in.ApiTokenService;
import ai.mindconnect.user.service.DefaultApiTokenService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The profile issues a token's secret exactly once, never lists it, and lets a user revoke only their own tokens.
 * Without authentication the dialog says that a token protects nothing there.
 */
class ApiTokenUiServiceTest {

    private static final Instant NOW = Instant.parse("2026-09-11T12:00:00Z");
    private static final Pattern SECRET = Pattern.compile("mct_[A-Za-z0-9_-]{43}");

    private final ApiTokenService tokens = new DefaultApiTokenService(new InMemoryApiTokenRepository(),
            Clock.fixed(NOW, ZoneOffset.UTC));
    private final ApiTokenUiService service = service(true);

    private ApiTokenUiService service(boolean authEnabled) {
        return new ApiTokenUiService(tokens, Clock.fixed(NOW, ZoneOffset.UTC), () -> "https://mc.example.test",
                authEnabled);
    }

    @Test
    void aCreatedTokenIsShownOnceAndListedWithoutItsSecret() throws Exception {
        String created = json(service.create(UserId.of("alice"), Map.of("name", "laptop", "expiresIn", "30")));

        Matcher secret = SECRET.matcher(created);
        assertThat(secret.find()).as("the dialog shows the secret").isTrue();
        assertThat(created).contains("mc-copy-field").contains("https://mc.example.test/api/agents");
        assertThat(tokens.authenticate(secret.group())).map(ApiToken::userId).contains(UserId.of("alice"));

        List<ApiToken> listed = service.list(UserId.of("alice"));
        assertThat(listed).singleElement().satisfies(token -> {
            assertThat(token.name()).isEqualTo("laptop");
            assertThat(token.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(30)));
        });
        assertThat(created).as("the table drawn again lists the token, not its secret")
                .contains(ProfilePage.TOKENS_ID).contains(listed.get(0).hint());
    }

    @Test
    void withoutAuthenticationTheDialogSaysATokenProtectsNothing() throws Exception {
        assertThat(json(service(false).create(UserId.of("alice"), Map.of("name", "curl", "expiresIn", "30"))))
                .contains(ProfilePage.AUTH_OFF_NOTE);
        assertThat(json(service.create(UserId.of("alice"), Map.of("name", "curl", "expiresIn", "30"))))
                .doesNotContain(ProfilePage.AUTH_OFF_NOTE);
    }

    @Test
    void neverMeansNoExpiryAndAnUnknownChoiceTheDefault() {
        assertThat(service.expiry("never")).isNull();
        assertThat(service.expiry("365")).isEqualTo(NOW.plus(Duration.ofDays(365)));
        assertThat(service.expiry("soon")).isEqualTo(NOW.plus(Duration.ofDays(90)));
    }

    @Test
    void aTokenWithoutANameIsRefusedInTheDialog() throws Exception {
        String answer = json(service.create(UserId.of("alice"), Map.of("name", " ", "expiresIn", "never")));

        assertThat(answer).contains("A token needs a name").contains(ApiTokenUiService.CREATE_DIALOG_ID);
        assertThat(tokens.list(UserId.of("alice"))).isEmpty();
    }

    @Test
    void onlyTheOwnerCanRevokeAToken() throws Exception {
        String secret = tokens.issue(UserId.of("alice"), "ci", null).secret();
        String tokenId = tokens.list(UserId.of("alice")).get(0).id().value();

        assertThat(json(service.revoke(UserId.of("bob"), tokenId))).contains("Nothing revoked");
        assertThat(tokens.authenticate(secret)).isPresent();

        assertThat(json(service.revoke(UserId.of("alice"), tokenId))).contains("Token revoked");
        assertThat(tokens.authenticate(secret)).isEmpty();

        assertThat(json(service.revoke(UserId.of("alice"), "Not An Id"))).contains("Nothing revoked");
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}
