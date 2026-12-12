package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.namespaces.PersonalNamespace;
import ai.mindconnect.agent.admin.ui.common.TestAccess;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceUiService;
import ai.mindconnect.agent.admin.ui.route.NamespaceRoutes;
import ai.mindconnect.agent.api.service.NamespaceMemberService;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.agent.starter.namespace.NamespaceSelection;
import ai.mindconnect.agent.starter.namespace.ScopeBindingFilter;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.service.DefaultUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** Namespaces screen, web side: entering a namespace forgets the session's choice, so the next request works there. */
class NamespaceSwitchTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final Namespace BRAND = new Namespace("brand");
    private static final String BRAND_HOST_NAME = "brand.example.test";

    private static final HostNamespaceResolver BRAND_HOST = new HostNamespaceResolver() {
        @Override
        public Optional<Namespace> namespaceOf(String host) {
            return BRAND_HOST_NAME.equals(host) ? Optional.of(BRAND) : Optional.empty();
        }

        @Override
        public Set<Namespace> bound() {
            return Set.of(BRAND);
        }
    };

    private final InMemoryUserRepository userStore = new InMemoryUserRepository();
    private final UserService users = new DefaultUserService(userStore);
    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT);

    private NamespaceUiService service(Namespace current, HostNamespaceResolver hosts, String host,
                                       PersonalNamespace personal) {
        NamespaceMemberService members = new NamespaceMemberService(namespaces, users, TestAccess.runtime(namespaces),
                Optional::empty);
        return new NamespaceUiService(namespaces, userStore, users, members, personal,
                new NamespaceOffer(namespaces, hosts, ScopeSupplier.fixed(current), () -> host));
    }

    private NamespaceUiService underBrand(Namespace current) {
        return service(current, BRAND_HOST, BRAND_HOST_NAME, new PersonalNamespace(namespaces, users, user -> true));
    }

    @Test
    void a_switch_navigates_to_the_agents_and_forgets_the_sessions_choice_a_refusal_keeps_it() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        NamespaceUiService service = service(Namespace.DEFAULT, HostNamespaceResolver.none(), null,
                new PersonalNamespace(namespaces, users, user -> true));
        UiSession session = UiSession.inMemory();
        session.get(NamespaceSelection.SESSION_KEY, Namespace.DEFAULT::value);

        UiResponse refused = NamespaceUiServiceConfig.forgetSessionNamespace(request(session),
                call -> service.switchTo(UserId.of("bob"), "acme"));
        assertThat(refused).isInstanceOf(UiResponse.Patch.class);
        assertThat((String) session.get(NamespaceSelection.SESSION_KEY, () -> "forgotten"))
                .isEqualTo(Namespace.DEFAULT.value());

        UiResponse entered = NamespaceUiServiceConfig.forgetSessionNamespace(request(session),
                call -> service.switchTo(UserId.of("alice"), "acme"));
        assertThat(entered).isEqualTo(UiResponse.navigate(NamespaceUiService.AFTER_SWITCH));
        assertThat((String) session.get(NamespaceSelection.SESSION_KEY, () -> "forgotten")).isEqualTo("forgotten");
        assertThat(users.activeNamespace(UserId.of("alice"))).contains(ACME);
    }

    @Test
    void a_namespace_created_at_a_brand_host_is_where_the_next_request_works() throws Exception {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);

        UiResponse created = underBrand(BRAND).create(UserId.of("alice"), Map.of("id", "team"));

        assertThat(created).isInstanceOf(UiResponse.Navigate.class);
        assertThat(nextRequestWorksIn("alice")).isEqualTo(new Namespace("team"));
    }

    @Test
    void leaving_the_current_namespace_at_a_brand_host_lands_the_next_request_in_the_brands_namespace()
            throws Exception {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        namespaces.invite(BRAND, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        namespaces.create("team", "Team", UserId.of("alice"), BRAND);
        namespaces.invite(new Namespace("team"), UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);

        UiResponse left = underBrand(new Namespace("team")).leave(UserId.of("bob"), "team");

        assertThat(left).isInstanceOf(UiResponse.Navigate.class);
        assertThat(nextRequestWorksIn("bob")).isEqualTo(BRAND);
    }

    @Test
    void somebody_the_installation_does_not_let_create_is_refused_in_the_dialog() throws Exception {
        NamespaceUiService guarded = service(Namespace.DEFAULT, HostNamespaceResolver.none(), null,
                new PersonalNamespace(namespaces, users, user -> false));

        UiResponse refused = guarded.create(UserId.of("alice"), Map.of("id", "acme"));

        assertThat(refused).isInstanceOf(UiResponse.Patch.class);
        assertThat(new ObjectMapper().findAndRegisterModules().writeValueAsString(((UiResponse.Patch) refused).patch()))
                .contains("not open to you").contains(NamespaceUiService.CREATE_DIALOG_ID);
        assertThat(namespaces.findNamespace(ACME)).isEmpty();
    }

    private Namespace nextRequestWorksIn(String user) throws Exception {
        ThreadBoundScopeSupplier bound = ThreadBoundScopeSupplier.strict();
        ScopeBindingFilter filter = new ScopeBindingFilter(bound, namespaces, users, BRAND_HOST, null);
        MockHttpServletRequest next = new MockHttpServletRequest("GET", "/chat");
        next.setServerName(BRAND_HOST_NAME);
        AtomicReference<Namespace> seen = new AtomicReference<>();
        signIn(user);
        try {
            filter.doFilter(next, new MockHttpServletResponse(),
                    (request, response) -> seen.set(bound.get().namespace()));
        } finally {
            SecurityContextHolder.clearContext();
        }
        return seen.get();
    }

    private static UiRequest request(UiSession session) {
        return UiRequest.of(NamespaceRoutes.SWITCH_TO).path("id", "acme").session(session).build();
    }

    private static void signIn(String user) {
        var token = OidcIdToken.withTokenValue("t").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60))
                .subject(user).claim(StandardClaimNames.PREFERRED_USERNAME, user).build();
        var principal = new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_USER")), token);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
    }
}
