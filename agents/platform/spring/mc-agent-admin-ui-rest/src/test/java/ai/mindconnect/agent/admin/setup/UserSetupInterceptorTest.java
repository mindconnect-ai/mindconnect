package ai.mindconnect.agent.admin.setup;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.connection.SetupCheck;
import ai.mindconnect.agent.api.service.connection.UserSetupService;
import ai.mindconnect.user.adapter.memory.InMemoryNotificationRepository;
import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.service.DefaultNotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Admin UI setup: the checks run once per signed-in browser session, and never make a session. */
class UserSetupInterceptorTest {

    private final List<UserId> checked = new ArrayList<>();
    private final UserSetupInterceptor interceptor = new UserSetupInterceptor(new UserSetupService(List.of(new SetupCheck() {
        @Override
        public String keyPrefix() {
            return "test.";
        }

        @Override
        public List<Notification.Draft> run(UserId user) {
            checked.add(user);
            return List.of();
        }
    }), () -> Optional.of(new DefaultNotificationService(new InMemoryNotificationRepository()))));

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void the_checks_run_once_per_session_of_a_signed_in_user() {
        signedIn("alice");
        MockHttpSession session = new MockHttpSession();

        call(session);
        call(session);

        assertThat(checked).containsExactly(UserId.of("alice"));
    }

    @Test
    void a_request_without_a_session_is_neither_checked_nor_given_a_session() {
        signedIn("alice");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/agents");

        interceptor.preHandle(request, new MockHttpServletResponse(), new Object());

        assertThat(checked).isEmpty();
        assertThat(request.getSession(false)).isNull();
    }

    @Test
    void a_session_without_a_signed_in_user_is_not_marked_checked() {
        MockHttpSession session = new MockHttpSession();

        call(session);

        assertThat(checked).isEmpty();
        assertThat(session.getAttribute(UserSetupInterceptor.CHECKED_SESSION_ATTRIBUTE)).isNull();
    }

    private void call(MockHttpSession session) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/admin/agents");
        request.setSession(session);
        assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), new Object())).isTrue();
    }

    private static void signedIn(String user) {
        Instant now = Instant.now();
        OidcIdToken token = OidcIdToken.withTokenValue("id").subject("sub-" + user)
                .claim(StandardClaimNames.PREFERRED_USERNAME, user).issuedAt(now).expiresAt(now.plusSeconds(60))
                .build();
        DefaultOidcUser principal = new DefaultOidcUser(AuthorityUtils.createAuthorityList("ROLE_USER"), token);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "n/a", principal.getAuthorities()));
    }
}
