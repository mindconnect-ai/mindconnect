package ai.mindconnect.agent.admin.ui.rest.web;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.credentials.port.in.ConnectionService;
import jakarta.servlet.DispatcherType;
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

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Admin UI setup: the checks run once per signed-in browser session, never make a session, and leave the error
 * page of a refused request alone.
 */
class UserSetupInterceptorTest {

    private final List<UserId> checked = new ArrayList<>();
    private final UserSetupInterceptor interceptor = new UserSetupInterceptor(
            RegistryRuntime.offering(ConnectionService.class, recordingWhoseNoticesAreUpdated()));

    /** The runtime's connections, keeping whose setup notices they were asked to bring up to date. */
    private ConnectionService recordingWhoseNoticesAreUpdated() {
        return (ConnectionService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {ConnectionService.class}, (proxy, method, args) -> {
                    if (method.getName().equals("updateSetupNotices")) {
                        checked.add((UserId) args[0]);
                        return 0;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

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

    @Test
    void the_error_page_of_a_refused_request_is_not_checked() {
        signedIn("alice");
        MockHttpSession session = new MockHttpSession();
        MockHttpServletRequest errorPage = new MockHttpServletRequest("GET", "/error");
        errorPage.setDispatcherType(DispatcherType.ERROR);
        errorPage.setSession(session);

        assertThat(interceptor.preHandle(errorPage, new MockHttpServletResponse(), new Object())).isTrue();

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
