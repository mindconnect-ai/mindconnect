package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.namespace.PersonalNamespace;
import ai.mindconnect.agent.admin.namespace.NamespaceMemberService;
import ai.mindconnect.agent.admin.ui.common.TestAccess;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.service.DefaultUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The namespaces screen acts as the signed-in user: a switch is refused outside their namespaces and the
 * address's, membership changes and variables are refused by the namespace service, and the page offers only
 * what the user may do.
 */
class NamespaceUiServiceTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final Namespace BRAND = new Namespace("brand");
    private static final String BRAND_HOST_NAME = "brand.example.test";

    /** A brand's host, standing for the namespace "brand", as the Admin UI's branding answers it. */
    static final HostNamespaceResolver BRAND_HOST = new HostNamespaceResolver() {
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
    private final PersonalNamespace personal = new PersonalNamespace(namespaces, users, user -> true);
    private final NamespaceUiService service = service(Namespace.DEFAULT, HostNamespaceResolver.none(), null, personal);

    private NamespaceUiService service(Namespace current, HostNamespaceResolver hosts, String host, PersonalNamespace own) {
        NamespaceMemberService members = TestAccess.members(namespaces, users);
        return new NamespaceUiService(namespaces, userStore, users, members, own,
                new NamespaceOffer(namespaces, hosts, ScopeSupplier.withHome(current), () -> host));
    }

    private NamespaceUiService underBrand(Namespace current) {
        return service(current, BRAND_HOST, BRAND_HOST_NAME, personal);
    }

    @Test
    void aMemberSwitchesAndTheChoiceIsRememberedOnTheUser() {
        namespaces.create("acme", null, UserId.of("alice"));

        UiResponse landing = service.switchTo(UserId.of("alice"), "acme");

        assertThat(navigated(landing)).isTrue();
        assertThat(users.activeNamespace(UserId.of("alice"))).contains(ACME);
    }

    @Test
    void aNonMemberAndAnUnknownIdAreBothRefused_soNobodyLearnsWhichNamespacesExist() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));

        UiResponse foreign = service.switchTo(UserId.of("bob"), "acme");
        UiResponse unknown = service.switchTo(UserId.of("bob"), "nope");
        UiResponse malformed = service.switchTo(UserId.of("bob"), "Not An Id");

        assertThat(navigated(foreign)).isFalse();
        assertThat(json(shown(foreign))).contains("Not switched").contains("'acme' is not one of your namespaces");
        assertThat(json(shown(unknown))).contains("Not switched").contains("'nope' is not one of your namespaces");
        assertThat(json(shown(malformed))).contains("Not switched");
        assertThat(users.activeNamespace(UserId.of("bob"))).isEmpty();
    }

    @Test
    void a_namespace_this_address_does_not_serve_is_refused_rather_than_entered_and_the_answer_says_why()
            throws Exception {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        namespaces.create("elsewhere", null, UserId.of("alice"));

        UiResponse refused = underBrand(BRAND).switchTo(UserId.of("alice"), "elsewhere");

        assertThat(navigated(refused)).isFalse();
        assertThat(json(shown(refused))).contains("Not switched").contains("This address does not serve 'elsewhere'");
        assertThat(navigated(underBrand(BRAND).switchTo(UserId.of("alice"), "brand"))).isTrue();
    }

    @Test
    void onlyAnAdminRemovesOthers_andAMemberRemovesThemselves() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("carol"), NamespaceRole.USER);
        users.selectNamespace(UserId.of("carol"), ACME);

        assertThat(json(service.remove(user("bob"), "acme", "carol"))).contains("Not removed").contains("Only an admin");
        assertThat(namespaces.canAccess(UserId.of("carol"), ACME)).isTrue();

        assertThat(json(service.remove(user("alice"), "acme", "carol"))).contains("Removed");
        assertThat(namespaces.canAccess(UserId.of("carol"), ACME)).isFalse();
        assertThat(users.activeNamespace(UserId.of("carol"))).as("a removed member is back in the default namespace")
                .contains(Namespace.DEFAULT);

        assertThat(json(service.remove(user("bob"), "acme", "bob"))).contains("Removed");
        assertThat(namespaces.canAccess(UserId.of("bob"), ACME)).isFalse();
        assertThat(json(service.remove(user("alice"), "acme", "alice"))).contains("Not removed").contains("creator");
    }

    @Test
    void onlyAnAdminInvitesPromotesAndDemotes() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);

        assertThat(json(service.invite(user("bob"), "acme", Map.of("email", "carol@local")))).contains("Not invited")
                .contains("Only an admin");
        assertThat(json(service.promote(user("bob"), "acme", "bob@local"))).contains("Not promoted");
        assertThat(namespaces.isAdmin(UserId.of("bob"), ACME)).isFalse();

        assertThat(json(service.invite(user("alice"), "acme", Map.of("email", "carol@local"))))
                .contains("carol@local may now work in 'acme'");
        assertThat(json(service.promote(user("alice"), "acme", "bob@local"))).contains("shapes 'acme' now");
        assertThat(namespaces.isAdmin(UserId.of("bob"), ACME)).isTrue();
        assertThat(json(service.demote(user("alice"), "acme", "bob@local"))).contains("uses 'acme' now");
        assertThat(namespaces.isAdmin(UserId.of("bob"), ACME)).isFalse();
    }

    @Test
    void thePageAnsweringAnInviteAlreadyListsTheInvitee() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));

        String answered = json(service.invite(user("alice"), "acme", Map.of("email", "carol@local")));

        assertThat(answered).contains("carol@local may now work in 'acme'").contains("carol@local — not signed in yet");
    }

    @Test
    void thePageListsTheUsersNamespacesWithTheCreatorsActionsOnly() throws Exception {
        namespaces.create("acme", "ACME", UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        namespaces.create("beta", null, UserId.of("carol"));

        String alices = json(service.page(user("alice")));
        String bobs = json(service.page(user("bob")));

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

        assertThat(json(service.newVariable(user("bob"), "acme"))).contains("Only an admin");
        assertThat(json(service.newVariable(user("alice"), "acme"))).contains("Add variable to");

        String added = json(service.addVariable(user("alice"), "acme", Map.of("name", "OPENAI_API_KEY", "value", "sk-acme")));

        assertThat(added).contains("OPENAI_API_KEY").contains("Variable saved").doesNotContain("sk-acme");
        assertThat(namespaces.findNamespace(ACME)).get().extracting(NamespaceDefinition::environment)
                .isEqualTo(Map.of("OPENAI_API_KEY", "sk-acme"));
        assertThat(json(service.addVariable(user("bob"), "acme", Map.of("name", "X", "value", "y")))).contains("Only an admin");
        assertThat(json(service.removeVariable(user("bob"), "acme", "OPENAI_API_KEY"))).contains("Not removed");
        assertThat(json(service.page(user("alice")))).contains("OPENAI_API_KEY").doesNotContain("sk-acme");

        assertThat(json(service.removeVariable(user("alice"), "acme", "OPENAI_API_KEY"))).contains("Variable removed");
        assertThat(namespaces.findNamespace(ACME)).get().extracting(NamespaceDefinition::environment).isEqualTo(Map.of());
        assertThat(json(service.removeVariable(user("alice"), "acme", "OPENAI_API_KEY"))).contains("Nothing removed");
    }

    /** From another namespace the open default one is entered again from its own card, not only from the header. */
    @Test
    void the_open_default_namespace_offers_switch_to_unless_it_is_the_current_one() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        NamespaceUiService inAcme = service(ACME, HostNamespaceResolver.none(), null, personal);
        String switchToDefault = "switch-" + Namespace.DEFAULT.value();

        assertThat(json(inAcme.page(user("alice")))).contains(switchToDefault).doesNotContain("switch-acme");
        assertThat(json(service.page(user("alice")))).contains("switch-acme").doesNotContain(switchToDefault);
    }

    /** Under a brand's address the page offers only what a switch there accepts. */
    @Test
    void at_a_brand_host_the_page_lists_no_namespace_of_another_brand() throws Exception {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        namespaces.create("team", "Team", UserId.of("alice"), BRAND);
        namespaces.create("elsewhere", "Elsewhere", UserId.of("alice"));

        assertThat(json(underBrand(BRAND).page(user("alice")))).contains("Brand").contains("Team")
                .doesNotContain("Elsewhere");
    }

    /** Leaving the namespace one works in at a brand's address lands in the brand's, which the user keeps. */
    @Test
    void leaving_the_current_namespace_at_a_brand_host_enters_the_brands_namespace() {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        namespaces.invite(BRAND, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        namespaces.create("team", "Team", UserId.of("alice"), BRAND);
        namespaces.invite(new Namespace("team"), UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);

        UiResponse landing = underBrand(new Namespace("team")).leave(user("bob"), "team");

        assertThat(navigated(landing)).isTrue();
        assertThat(users.activeNamespace(UserId.of("bob"))).contains(BRAND);
    }

    @Test
    void leavingOrDeletingAnotherNamespaceStaysOnThePage_aRefusalSaysWhy() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);

        assertThat(json(shown(service.leave(user("alice"), "acme")))).contains("Not left").contains("creator");
        assertThat(json(shown(service.delete(user("bob"), "acme")))).contains("Not deleted")
                .contains("Only the creator");

        UiResponse left = service.leave(user("bob"), "acme");
        assertThat(navigated(left)).isFalse();
        assertThat(json(shown(left))).contains("You are no longer a member of 'acme'.");

        UiResponse deleted = service.delete(user("alice"), "acme");
        assertThat(navigated(deleted)).isFalse();
        assertThat(json(shown(deleted))).contains("Namespace 'acme' and everything in it are gone.");
        assertThat(namespaces.findNamespace(ACME)).isEmpty();
    }

    /** Listed in a namespace but with none of their own: the page offers it, and nothing exists before the click. */
    @Test
    void the_page_offers_a_namespace_of_ones_own_to_a_member_without_one_and_the_click_creates_and_enters_it()
            throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);

        assertThat(json(service.page(user("bob")))).contains("Create a namespace of your own").contains("'bob'");
        assertThat(namespaces.findNamespace(new Namespace("bob"))).isEmpty();
        assertThat(json(service.page(user("stranger")))).as("somebody in no namespace is offered nothing")
                .doesNotContain("Create a namespace of your own");

        UiResponse created = service.createPersonal(user("bob"));

        assertThat(navigated(created)).isTrue();
        assertThat(namespaces.findNamespace(new Namespace("bob"))).get().satisfies(ns -> {
            assertThat(ns.admins()).containsExactly(namespaces.address("bob"));
            assertThat(ns.brand()).isNull();
        });
        assertThat(users.activeNamespace(UserId.of("bob"))).contains(new Namespace("bob"));
        assertThat(json(service.page(user("bob")))).as("who has one is offered nothing")
                .doesNotContain("Create a namespace of your own");
        UiResponse again = service.createPersonal(user("bob"));
        assertThat(navigated(again)).isFalse();
        assertThat(json(shown(again))).contains("Not created");
    }

    /** At a brand's address the offer and the click are the brand's: its id in front, and it belongs to the brand. */
    @Test
    void at_a_brand_host_the_namespace_of_ones_own_is_the_brands() throws Exception {
        namespaces.create("brand", "Brand", UserId.of("alice"), BRAND);
        assertThat(json(underBrand(BRAND).page(user("alice")))).contains("'brand_alice'");

        underBrand(BRAND).createPersonal(user("alice"));

        assertThat(namespaces.findNamespace(new Namespace("brand_alice"))).get()
                .satisfies(ns -> assertThat(ns.brand()).isEqualTo(BRAND));
        assertThat(namespaces.findNamespace(new Namespace("alice"))).isEmpty();
    }

    @Test
    void somebodyTheInstallationDoesNotLetCreateSeesNoNewButton_andIsToldWhy() throws Exception {
        NamespaceUiService guarded = service(Namespace.DEFAULT, HostNamespaceResolver.none(), null,
                new PersonalNamespace(namespaces, users, user -> false));

        assertThat(json(guarded.page(user("alice")))).doesNotContain("namespace-create");
        assertThat(json(service.page(user("alice")))).contains("namespace-create");
        assertThat(json(guarded.newNamespace(user("alice")))).contains("not open to you");
        assertThat(json(service.newNamespace(user("alice")))).contains(NamespaceUiService.CREATE_DIALOG_ID);
    }

    private static UserId user(String name) {
        return UserId.of(name);
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }

    private static boolean navigated(UiResponse answer) {
        return answer instanceof UiResponse.Navigate;
    }

    private static Object shown(UiResponse answer) {
        return switch (answer) {
            case UiResponse.Page page -> page.page();
            case UiResponse.Patch patch -> patch.patch();
            default -> answer;
        };
    }
}
