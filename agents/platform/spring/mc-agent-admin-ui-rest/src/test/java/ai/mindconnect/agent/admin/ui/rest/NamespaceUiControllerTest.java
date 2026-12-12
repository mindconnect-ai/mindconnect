package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.service.NamespaceSeeding;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.user.service.DefaultUserService;
import ai.mindconnect.agent.admin.namespaces.PersonalNamespace;
import ai.mindconnect.agent.admin.service.NamespaceMembers;
import ai.mindconnect.agent.admin.ui.page.NamespacesPage;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.starter.namespace.NamespaceSelection;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.port.in.UserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The namespaces screen acts as the signed-in user: a switch is refused
 * outside their namespaces, a switch or a creation is remembered on the
 * session and on the user, and membership changes are the creator's.
 */
class NamespaceUiControllerTest {

    private static final Instant NOW = Instant.parse("2026-09-15T12:00:00Z");
    private static final Namespace ACME = new Namespace("acme");

    private final InMemoryUserRepository userStore = new InMemoryUserRepository();
    private final UserService users = new DefaultUserService(userStore);
    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT);
    private final PersonalNamespace personal = new PersonalNamespace(namespaces, users, user -> true);
    private final NamespaceUiController controller = new NamespaceUiController(namespaces, userStore, users,
            new NamespaceMembers(namespaces, users, ai.mindconnect.agent.admin.ui.service.TestAccess.runtime(namespaces), new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(NamespaceSeeding.class)), ScopeSupplier.fixed(Namespace.DEFAULT), ai.mindconnect.agent.starter.namespace.HostNamespaces.none(), personal);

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
    void aNonMemberAndAnUnknownIdAreBothRefused_soNobodyLearnsWhichNamespacesExist() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        MockHttpServletRequest request = new MockHttpServletRequest();

        ResponseEntity<Object> foreign = controller.switchTo(user("bob"), "acme", request);
        ResponseEntity<Object> unknown = controller.switchTo(user("bob"), "nope", request);

        assertThat(foreign.getStatusCode().value()).isEqualTo(200);
        assertThat(json(foreign.getBody())).contains("Not switched").contains("'acme' is not one of your namespaces");
        assertThat(json(unknown.getBody())).contains("Not switched").contains("'nope' is not one of your namespaces");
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
        assertThat(json(refused.getBody())).contains("lower-case").contains(NamespaceUiController.CREATE_DIALOG_ID);
        assertThat(json(controller.create(user("bob"), Map.of("id", "acme"), request).getBody())).contains("already exists");
    }

    @Test
    void onlyAnAdminRemovesOthers_andAMemberRemovesThemselves() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("carol"), NamespaceRole.USER);
        users.selectNamespace(UserId.of("carol"), ACME);

        assertThat(json(controller.remove(user("bob"), "acme", "carol"))).contains("Not removed").contains("Only an admin");
        assertThat(namespaces.canAccess(UserId.of("carol"), ACME)).isTrue();

        assertThat(json(controller.remove(user("alice"), "acme", "carol"))).contains("Removed");
        assertThat(namespaces.canAccess(UserId.of("carol"), ACME)).isFalse();
        assertThat(users.activeNamespace(UserId.of("carol"))).as("a removed member is back in the default namespace")
                .contains(Namespace.DEFAULT);

        assertThat(json(controller.remove(user("bob"), "acme", "bob"))).contains("Removed");
        assertThat(namespaces.canAccess(UserId.of("bob"), ACME)).isFalse();
        assertThat(json(controller.remove(user("alice"), "acme", "alice"))).contains("Not removed").contains("creator");
    }

    @Test
    void thePageListsTheUsersNamespacesWithTheCreatorsActionsOnly() throws Exception {
        namespaces.create("acme", "ACME", UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        namespaces.create("beta", null, UserId.of("carol"));

        String alices = json(controller.page(user("alice")));
        String bobs = json(controller.page(user("bob")));

        assertThat(alices).contains("ACME").doesNotContain("beta").contains("Delete namespace").doesNotContain("\"Leave\"");
        assertThat(bobs).contains("ACME").contains("\"Leave\"").doesNotContain("Delete namespace")
                .doesNotContain("namespace-acme-invite");
        assertThat(alices).as("a manager keeps the groups").contains("namespace-acme-groups");
        assertThat(bobs).doesNotContain("namespace-acme-groups");
    }

    @Test
    void onlyTheCreatorSetsANamespacesVariables_andAValueIsNeverShown() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);

        assertThat(json(controller.newVariable(user("bob"), "acme"))).contains("Only an admin");
        assertThat(json(controller.newVariable(user("alice"), "acme"))).contains("Add variable to");

        String added = json(controller.addVariable(user("alice"), "acme", Map.of("name", "OPENAI_API_KEY", "value", "sk-acme")));

        assertThat(added).contains("OPENAI_API_KEY").contains("Variable saved").doesNotContain("sk-acme");
        assertThat(namespaces.findNamespace(ACME)).get().extracting(NamespaceDefinition::environment)
                .isEqualTo(Map.of("OPENAI_API_KEY", "sk-acme"));
        assertThat(json(controller.addVariable(user("bob"), "acme", Map.of("name", "X", "value", "y")))).contains("Only an admin");
        assertThat(json(controller.page(user("alice")))).contains("OPENAI_API_KEY").doesNotContain("sk-acme");

        assertThat(json(controller.removeVariable(user("alice"), "acme", "OPENAI_API_KEY"))).contains("Variable removed");
        assertThat(namespaces.findNamespace(ACME)).get().extracting(NamespaceDefinition::environment).isEqualTo(Map.of());
        assertThat(json(controller.removeVariable(user("alice"), "acme", "OPENAI_API_KEY"))).contains("Nothing removed");
    }

    /** A brand's host, standing for the namespace "brand", as the Admin UI's branding answers it. */
    private static final ai.mindconnect.agent.starter.namespace.HostNamespaces BRAND_HOST =
            new ai.mindconnect.agent.starter.namespace.HostNamespaces() {
                @Override public java.util.Optional<Namespace> namespaceOf(String host) {
                    return "brand.example.test".equals(host) ? java.util.Optional.of(BRAND) : java.util.Optional.empty();
                }

                @Override public java.util.Set<Namespace> bound() {
                    return java.util.Set.of(BRAND);
                }
            };
    private static final Namespace BRAND = new Namespace("brand");

    private NamespaceUiController underBrand() {
        return new NamespaceUiController(namespaces, userStore, users,
                new NamespaceMembers(namespaces, users, ai.mindconnect.agent.admin.ui.service.TestAccess.runtime(namespaces), new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(NamespaceSeeding.class)),
                ScopeSupplier.fixed(BRAND), BRAND_HOST, personal);
    }

    private static MockHttpServletRequest atBrandHost(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setServerName("brand.example.test");
        return request;
    }

    /**
     * Created at a brand's address, a namespace is one of that brand's: otherwise the next request
     * drops the selection and works in the brand's namespace without a word.
     */
    @Test
    void a_namespace_created_at_a_brand_host_is_where_the_next_request_works() throws Exception {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        MockHttpServletRequest create = atBrandHost("POST", NamespacesPage.API);
        underBrand().create(user("alice"), Map.of("id", "team"), create);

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
    void a_namespace_this_address_does_not_serve_is_refused_rather_than_entered_and_the_page_says_why() throws Exception {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        namespaces.create("elsewhere", null, UserId.of("alice"));
        MockHttpServletRequest request = atBrandHost("POST", NamespacesPage.API + "/switch/elsewhere");

        ResponseEntity<Object> refused = underBrand().switchTo(user("alice"), "elsewhere", request);
        assertThat(refused.getStatusCode().value()).as("a patch the client applies").isEqualTo(200);
        assertThat(json(refused.getBody())).contains("Not switched")
                .contains("This address does not serve 'elsewhere'");
        assertThat(NamespaceSelection.selected(request)).isEmpty();
        assertThat(underBrand().switchTo(user("alice"), "brand", request).getStatusCode().value()).isEqualTo(303);
    }

    /** From another namespace the open default one is entered again from its own card, not only from the header. */
    @Test
    void the_open_default_namespace_offers_switch_to_unless_it_is_the_current_one() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        NamespaceUiController inAcme = new NamespaceUiController(namespaces, userStore, users,
                new NamespaceMembers(namespaces, users, ai.mindconnect.agent.admin.ui.service.TestAccess.runtime(namespaces), new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(NamespaceSeeding.class)),
                ScopeSupplier.fixed(ACME), ai.mindconnect.agent.starter.namespace.HostNamespaces.none(), personal);
        String switchToDefault = "switch-" + Namespace.DEFAULT.value();

        assertThat(json(inAcme.page(user("alice")))).contains(switchToDefault).doesNotContain("switch-acme");
        assertThat(json(controller.page(user("alice")))).contains("switch-acme").doesNotContain(switchToDefault);
    }

    /** Under a brand's address the page offers only what a switch there accepts. */
    @Test
    void at_a_brand_host_the_page_lists_no_namespace_of_another_brand() throws Exception {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        namespaces.create("team", "Team", UserId.of("alice"), BRAND);
        namespaces.create("elsewhere", "Elsewhere", UserId.of("alice"));

        String page;
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(atBrandHost("GET", NamespacesPage.API)));
        try {
            page = json(underBrand().page(user("alice")));
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }

        assertThat(page).contains("Brand").contains("Team").doesNotContain("Elsewhere");
    }

    /** Leaving the namespace one works in at a brand's address lands in the brand's, which the next request keeps. */
    @Test
    void leaving_the_current_namespace_at_a_brand_host_enters_the_brands_namespace() {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        namespaces.invite(BRAND, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        namespaces.create("team", "Team", UserId.of("alice"), BRAND);
        namespaces.invite(new Namespace("team"), UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        NamespaceUiController inTeam = new NamespaceUiController(namespaces, userStore, users,
                new NamespaceMembers(namespaces, users, ai.mindconnect.agent.admin.ui.service.TestAccess.runtime(namespaces), new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(NamespaceSeeding.class)),
                ScopeSupplier.fixed(new Namespace("team")), BRAND_HOST, personal);
        MockHttpServletRequest request = atBrandHost("POST", NamespacesPage.API + "/team/leave");

        assertThat(inTeam.leave(user("bob"), "team", request).getStatusCode().value()).isEqualTo(303);

        assertThat(NamespaceSelection.selected(request)).contains(BRAND);
        assertThat(users.activeNamespace(UserId.of("bob"))).contains(BRAND);
    }

    /** Listed in a namespace but with none of their own: the page offers it, and nothing exists before the click. */
    @Test
    void the_page_offers_a_namespace_of_ones_own_to_a_member_without_one_and_the_click_creates_and_enters_it()
            throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);

        assertThat(json(controller.page(user("bob")))).contains("Create a namespace of your own").contains("'bob'");
        assertThat(namespaces.findNamespace(new Namespace("bob"))).isEmpty();
        assertThat(json(controller.page(user("stranger")))).as("somebody in no namespace is offered nothing")
                .doesNotContain("Create a namespace of your own");

        MockHttpServletRequest request = new MockHttpServletRequest("POST", NamespacesPage.API + "/personal");
        ResponseEntity<Object> created = controller.createPersonal(user("bob"), request);

        assertThat(created.getStatusCode().value()).isEqualTo(303);
        assertThat(namespaces.findNamespace(new Namespace("bob"))).get().satisfies(ns -> {
            assertThat(ns.admins()).containsExactly(namespaces.address("bob"));
            assertThat(ns.brand()).isNull();
        });
        assertThat(NamespaceSelection.selected(request)).contains(new Namespace("bob"));
        assertThat(json(controller.page(user("bob")))).as("who has one is offered nothing")
                .doesNotContain("Create a namespace of your own");
        ResponseEntity<Object> again = controller.createPersonal(user("bob"), request);
        assertThat(again.getStatusCode().value()).isEqualTo(200);
        assertThat(json(again.getBody())).contains("Not created");
    }

    /** At a brand's address the offer and the click are the brand's: its id in front, and it belongs to the brand. */
    @Test
    void at_a_brand_host_the_namespace_of_ones_own_is_the_brands() throws Exception {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(atBrandHost("GET", NamespacesPage.API)));
        try {
            assertThat(json(underBrand().page(user("alice")))).contains("'brand_alice'");
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }

        underBrand().createPersonal(user("alice"), atBrandHost("POST", NamespacesPage.API + "/personal"));

        assertThat(namespaces.findNamespace(new Namespace("brand_alice"))).get()
                .satisfies(ns -> assertThat(ns.brand()).isEqualTo(BRAND));
        assertThat(namespaces.findNamespace(new Namespace("alice"))).isEmpty();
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

    @Test
    void somebodyTheInstallationDoesNotLetCreateSeesNoNewButton_andIsRefused() throws Exception {
        NamespaceUiController guarded = new NamespaceUiController(namespaces, userStore, users,
                new NamespaceMembers(namespaces, users, ai.mindconnect.agent.admin.ui.service.TestAccess.runtime(namespaces), new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(NamespaceSeeding.class)),
                ScopeSupplier.fixed(Namespace.DEFAULT), ai.mindconnect.agent.starter.namespace.HostNamespaces.none(),
                new PersonalNamespace(namespaces, users, user -> false));

        assertThat(json(guarded.page(user("alice")))).doesNotContain("namespace-create");
        assertThat(json(controller.page(user("alice")))).contains("namespace-create");
        assertThat(json(guarded.newNamespace(user("alice")))).contains("not open to you");
        ResponseEntity<Object> refused = guarded.create(user("alice"), Map.of("id", "acme"), new MockHttpServletRequest());
        assertThat(json(refused.getBody())).contains("not open to you");
        assertThat(namespaces.findNamespace(ACME)).isEmpty();
    }

    private static ai.mindconnect.agent.UserId user(String name) {
        return ai.mindconnect.agent.UserId.of(name);
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}
