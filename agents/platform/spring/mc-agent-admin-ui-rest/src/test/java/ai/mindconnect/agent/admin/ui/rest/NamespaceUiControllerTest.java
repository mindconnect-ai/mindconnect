package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.service.NamespaceSeeding;
import ai.mindconnect.agent.admin.ui.service.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.service.NamespaceUiService;
import ai.mindconnect.agent.admin.ui.service.TestAccess;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.user.service.DefaultUserService;
import ai.mindconnect.agent.admin.namespaces.PersonalNamespace;
import ai.mindconnect.agent.admin.service.NamespaceMembers;
import ai.mindconnect.agent.admin.ui.page.NamespacesPage;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.starter.namespace.HostNamespaces;
import ai.mindconnect.agent.starter.namespace.NamespaceSelection;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.port.in.UserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the namespaces screen enters is this browser session's too: a switch, a creation, a namespace of one's own
 * and leaving the current namespace end in a redirect, a refusal in a patch or page the client shows, and the
 * session keeps nothing then.
 */
class NamespaceUiControllerTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final Namespace BRAND = new Namespace("brand");
    private static final String BRAND_HOST_NAME = "brand.example.test";

    /** A brand's host, standing for the namespace "brand", as the Admin UI's branding answers it. */
    private static final HostNamespaces BRAND_HOST = new HostNamespaces() {
        @Override public java.util.Optional<Namespace> namespaceOf(String host) {
            return BRAND_HOST_NAME.equals(host) ? java.util.Optional.of(BRAND) : java.util.Optional.empty();
        }

        @Override public java.util.Set<Namespace> bound() {
            return java.util.Set.of(BRAND);
        }
    };

    private final InMemoryUserRepository userStore = new InMemoryUserRepository();
    private final UserService users = new DefaultUserService(userStore);
    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT);
    private final PersonalNamespace personal = new PersonalNamespace(namespaces, users, user -> true);
    private final NamespaceUiController controller = controller(Namespace.DEFAULT, HostNamespaces.none(), null, personal);

    private NamespaceUiController controller(Namespace current, HostNamespaces hosts, String host,
                                             PersonalNamespace own) {
        NamespaceMembers members = new NamespaceMembers(namespaces, users, TestAccess.runtime(namespaces),
                new StaticListableBeanFactory().getBeanProvider(NamespaceSeeding.class));
        NamespaceUiService service = new NamespaceUiService(namespaces, userStore, users, members, own,
                new NamespaceOffer(namespaces, hosts, ScopeSupplier.fixed(current), () -> host));
        return new NamespaceUiController(service, namespaces, users, hosts, own);
    }

    private NamespaceUiController underBrand(Namespace current) {
        return controller(current, BRAND_HOST, BRAND_HOST_NAME, personal);
    }

    private static MockHttpServletRequest atBrandHost(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setServerName(BRAND_HOST_NAME);
        return request;
    }

    @Test
    void aMemberSwitchesAndTheChoiceIsRememberedOnSessionAndUser() {
        namespaces.create("acme", null, UserId.of("alice"));
        MockHttpServletRequest request = new MockHttpServletRequest();

        ResponseEntity<Object> answer = controller.switchTo(user("alice"), "acme", request);

        assertThat(answer.getStatusCode().value()).isEqualTo(303);
        assertThat(answer.getHeaders().getLocation()).isEqualTo(NamespaceUiController.AFTER_SWITCH);
        assertThat(NamespaceSelection.selected(request)).contains(ACME);
        assertThat(users.activeNamespace(UserId.of("alice"))).contains(ACME);
    }

    @Test
    void aRefusedSwitchIsAPatchTheClientAppliesAndTheSessionKeepsNothing() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        MockHttpServletRequest request = new MockHttpServletRequest();

        ResponseEntity<Object> foreign = controller.switchTo(user("bob"), "acme", request);

        assertThat(foreign.getStatusCode().value()).isEqualTo(200);
        assertThat(json(foreign.getBody())).contains("Not switched").contains("'acme' is not one of your namespaces");
        assertThat(NamespaceSelection.selected(request)).isEmpty();
        assertThat(users.activeNamespace(UserId.of("bob"))).isEmpty();
    }

    @Test
    void createMakesTheNamespaceAndEntersIt_aBadIdKeepsTheDialogOpen() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();

        ResponseEntity<Object> created = controller.create(user("alice"), Map.of("id", "acme", "displayName", "ACME"), request);

        assertThat(created.getStatusCode().value()).isEqualTo(303);
        assertThat(namespaces.findNamespace(ACME)).get().satisfies(ns -> {
            assertThat(ns.createdBy()).isEqualTo(ai.mindconnect.namespace.domain.Email.of("alice@local"));
            assertThat(ns.label()).isEqualTo("ACME");
        });
        assertThat(NamespaceSelection.selected(request)).contains(ACME);
        assertThat(users.activeNamespace(UserId.of("alice"))).contains(ACME);

        ResponseEntity<Object> refused = controller.create(user("alice"), Map.of("id", "Acme"), request);
        assertThat(refused.getStatusCode().value()).isEqualTo(200);
        assertThat(json(refused.getBody())).contains("lower-case").contains(NamespaceUiService.CREATE_DIALOG_ID);
        assertThat(json(controller.create(user("bob"), Map.of("id", "acme"), request).getBody())).contains("already exists");
    }

    /**
     * Created at a brand's address, a namespace is one of that brand's: otherwise the next request
     * drops the selection and works in the brand's namespace without a word.
     */
    @Test
    void a_namespace_created_at_a_brand_host_is_where_the_next_request_works() throws Exception {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        MockHttpServletRequest create = atBrandHost("POST", NamespacesPage.API);
        underBrand(BRAND).create(user("alice"), Map.of("id", "team"), create);

        var bound = ai.mindconnect.agent.scope.ThreadBoundScopeSupplier.strict();
        var filter = new ai.mindconnect.agent.starter.namespace.ScopeBindingFilter(bound, namespaces, users, BRAND_HOST, null);
        MockHttpServletRequest next = atBrandHost("GET", "/chat");
        next.setSession(create.getSession());
        java.util.concurrent.atomic.AtomicReference<Namespace> seen = new java.util.concurrent.atomic.AtomicReference<>();
        signIn("alice");
        try {
            filter.doFilter(next, new org.springframework.mock.web.MockHttpServletResponse(),
                    (request, response) -> seen.set(bound.get().namespace()));
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }

        assertThat(seen.get()).isEqualTo(new Namespace("team"));
    }

    @Test
    void a_namespace_this_address_does_not_serve_is_not_entered_into_the_session() throws Exception {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        namespaces.create("elsewhere", null, UserId.of("alice"));
        MockHttpServletRequest request = atBrandHost("POST", NamespacesPage.API + "/switch/elsewhere");

        ResponseEntity<Object> refused = underBrand(BRAND).switchTo(user("alice"), "elsewhere", request);
        assertThat(refused.getStatusCode().value()).as("a patch the client applies").isEqualTo(200);
        assertThat(json(refused.getBody())).contains("This address does not serve 'elsewhere'");
        assertThat(NamespaceSelection.selected(request)).isEmpty();
        assertThat(underBrand(BRAND).switchTo(user("alice"), "brand", request).getStatusCode().value()).isEqualTo(303);
        assertThat(NamespaceSelection.selected(request)).contains(BRAND);
    }

    /** Leaving the namespace one works in at a brand's address lands in the brand's, which the next request keeps. */
    @Test
    void leaving_the_current_namespace_at_a_brand_host_enters_the_brands_namespace() {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        namespaces.invite(BRAND, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        namespaces.create("team", "Team", UserId.of("alice"), BRAND);
        namespaces.invite(new Namespace("team"), UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        MockHttpServletRequest request = atBrandHost("POST", NamespacesPage.API + "/team/leave");

        assertThat(underBrand(new Namespace("team")).leave(user("bob"), "team", request).getStatusCode().value())
                .isEqualTo(303);

        assertThat(NamespaceSelection.selected(request)).contains(BRAND);
        assertThat(users.activeNamespace(UserId.of("bob"))).contains(BRAND);
    }

    @Test
    void leavingOrDeletingAnotherNamespaceAnswersThePage() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        MockHttpServletRequest request = new MockHttpServletRequest();

        ResponseEntity<Object> left = controller.leave(user("bob"), "acme", request);
        ResponseEntity<Object> deleted = controller.delete(user("alice"), "acme", request);

        assertThat(left.getStatusCode().value()).isEqualTo(200);
        assertThat(json(left.getBody())).contains("\"Left\"");
        assertThat(deleted.getStatusCode().value()).isEqualTo(200);
        assertThat(json(deleted.getBody())).contains("\"Deleted\"");
        assertThat(NamespaceSelection.selected(request)).isEmpty();
    }

    @Test
    void the_click_on_a_namespace_of_ones_own_creates_and_enters_it_and_a_second_click_shows_why_not()
            throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", NamespacesPage.API + "/personal");

        ResponseEntity<Object> created = controller.createPersonal(user("bob"), request);

        assertThat(created.getStatusCode().value()).isEqualTo(303);
        assertThat(NamespaceSelection.selected(request)).contains(new Namespace("bob"));
        ResponseEntity<Object> again = controller.createPersonal(user("bob"), request);
        assertThat(again.getStatusCode().value()).isEqualTo(200);
        assertThat(json(again.getBody())).contains("Not created");
    }

    @Test
    void somebodyTheInstallationDoesNotLetCreateIsRefused() throws Exception {
        NamespaceUiController guarded = controller(Namespace.DEFAULT, HostNamespaces.none(), null,
                new PersonalNamespace(namespaces, users, user -> false));

        ResponseEntity<Object> refused = guarded.create(user("alice"), Map.of("id", "acme"), new MockHttpServletRequest());
        assertThat(json(refused.getBody())).contains("not open to you");
        assertThat(namespaces.findNamespace(ACME)).isEmpty();
    }

    private static void signIn(String user) {
        var token = org.springframework.security.oauth2.core.oidc.OidcIdToken.withTokenValue("t")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).subject(user)
                .claim(org.springframework.security.oauth2.core.oidc.StandardClaimNames.PREFERRED_USERNAME, user).build();
        var principal = new org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser(
                java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER")), token);
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(
                        principal, null, principal.getAuthorities()));
    }

    private static UserId user(String name) {
        return UserId.of(name);
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}
