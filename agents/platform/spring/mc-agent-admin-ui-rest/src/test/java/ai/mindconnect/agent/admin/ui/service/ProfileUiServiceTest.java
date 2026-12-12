package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.setup.ToolConnections;
import ai.mindconnect.agent.admin.setup.UserTools;
import ai.mindconnect.agent.admin.ui.component.EnvironmentVariables;
import ai.mindconnect.agent.admin.ui.page.NamespacesPage;
import ai.mindconnect.agent.admin.ui.page.ProfilePage;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaces;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.user.adapter.memory.InMemoryApiTokenRepository;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.in.ApiTokenService;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.in.UserToolService;
import ai.mindconnect.user.service.DefaultApiTokenService;
import ai.mindconnect.user.service.DefaultUserService;
import ai.mindconnect.user.service.UserTimeZones;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The profile page lists the signed-in user's own tokens, namespaces and variables — never a token's secret or a
 * variable's value — opens the tab it is asked for, and saves the user's time zone and variables.
 */
class ProfileUiServiceTest {

    private static final Instant NOW = Instant.parse("2026-09-11T12:00:00Z");

    private final ApiTokenService tokens = new DefaultApiTokenService(new InMemoryApiTokenRepository(),
            Clock.fixed(NOW, ZoneOffset.UTC));
    private final UserService users = new DefaultUserService(new InMemoryUserRepository());
    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT, Clock.fixed(NOW, ZoneOffset.UTC), List.of(),
            // As the server wires it: a namespace lists addresses, the user store has them.
            id -> users.findUser(id).map(User::email).flatMap(Email::parse), "local");
    private final ProfileUiService service = service(true, UserTimeZone.system());

    private ProfileUiService service(boolean authEnabled, UserTimeZone userTimeZone) {
        StaticListableBeanFactory none = new StaticListableBeanFactory();
        ToolConnections connections = new ToolConnections(none.getBeanProvider(ToolRegistry.class),
                none.getBeanProvider(ConnectionService.class), null);
        UserTools userTools = new UserTools(none.getBeanProvider(ToolRegistry.class),
                none.getBeanProvider(UserToolService.class), connections,
                none.getBeanProvider(ai.mindconnect.agent.tool.port.out.ToolRepository.class));
        return new ProfileUiService(users,
                new NamespaceOffer(namespaces, HostNamespaces.none(), ScopeSupplier.fixed(Namespace.DEFAULT), () -> null),
                new ApiTokenUiService(tokens, Clock.fixed(NOW, ZoneOffset.UTC), () -> "https://mc.example.test",
                        authEnabled),
                new ConnectionUiService(connections), new UserToolUiService(userTools),
                new UserMemoryUiService(Optional::empty, Optional::empty), userTimeZone);
    }

    /** The page as {@code user} sees it, signed in without a name or address from the sign-in. */
    private String page(String user) throws Exception {
        return json(service.page(UserId.of(user), null, null, null, null));
    }

    @Test
    void thePageListsTheUsersOwnTokensWithoutTheirSecrets() throws Exception {
        String secret = tokens.issue(UserId.of("alice"), "laptop", null).secret();
        tokens.issue(UserId.of("bob"), "bobs-token", null);

        String page = page("alice");

        assertThat(page).contains("laptop").contains(tokens.list(UserId.of("alice")).get(0).hint())
                .doesNotContain(secret).doesNotContain(tokens.list(UserId.of("alice")).get(0).tokenHash())
                .doesNotContain("bobs-token");
    }

    /** "Reconnect" in the chat lands on the Connections tab. */
    @Test
    void aSectionOpensItsTab() throws Exception {
        assertThat(json(service.page(UserId.of("alice"), null, null, "connections", null)))
                .contains("\"initialSection\":\"profile-tab-connections\"");
        assertThat(page("alice")).doesNotContain("\"initialSection\"");
    }

    /** What a sign-in at a provider came back with is shown once the browser is back. */
    @Test
    void theWordOfASignInIsShownAsAToast() throws Exception {
        assertThat(json(service.page(UserId.of("alice"), null, null, "connections", "\"Work\" is reconnected.")))
                .contains("is reconnected.").contains("\"toasts\"");
    }

    @Test
    void withoutAuthenticationThePageSaysATokenProtectsNothing() throws Exception {
        assertThat(json(service(false, UserTimeZone.system()).page(UserId.of("alice"), null, null, null, null)))
                .contains(ProfilePage.AUTH_OFF_NOTE);
        assertThat(page("alice")).doesNotContain(ProfilePage.AUTH_OFF_NOTE);
    }

    @Test
    void theTimeZoneIsShownSavedAndValidated() throws Exception {
        users.recordLogin(UserId.of("alice"), "sub", "iss", "Alice", null);
        ProfileUiService installationInTokyo = service(true, new UserTimeZones(users, ZoneId.of("Asia/Tokyo")));

        String before = json(installationInTokyo.page(UserId.of("alice"), null, null, null, null));
        assertThat(before).contains(ProfilePage.TIME_ZONE_FORM_ID).contains("\"Asia/Tokyo\"")
                .contains("the installation's zone applies").contains("Europe/Zurich");

        String saved = json(installationInTokyo.saveTimeZone(UserId.of("alice"), Map.of("timeZone", "Europe/Zurich")));
        assertThat(saved).contains("Time zone saved").contains("Europe/Zurich");
        assertThat(users.timeZone(UserId.of("alice"))).contains("Europe/Zurich");
        assertThat(json(installationInTokyo.page(UserId.of("alice"), null, null, null, null)))
                .contains("In Europe/Zurich it is");

        String refused = json(installationInTokyo.saveTimeZone(UserId.of("alice"), Map.of("timeZone", "Mars/Olympus_Mons")));
        assertThat(refused).contains("is not a time zone").doesNotContain("Time zone saved");
        assertThat(users.timeZone(UserId.of("alice"))).as("a refused value changes nothing").contains("Europe/Zurich");

        String empty = json(installationInTokyo.saveTimeZone(UserId.of("alice"), Map.of("timeZone", " ")));
        assertThat(empty).contains("Choose a time zone");
        assertThat(users.timeZone(UserId.of("alice"))).contains("Europe/Zurich");
    }

    @Test
    void theProfileListsTheUsersNamespacesWithTheSwitch() throws Exception {
        namespaces.create("acme", "ACME Corp", UserId.of("alice"));
        namespaces.create("beta", null, UserId.of("bob"));
        namespaces.invite(new Namespace("beta"), UserId.of("bob"), namespaces.address("alice"), NamespaceRole.USER);
        namespaces.create("gamma", null, UserId.of("bob"));

        assertThat(page("alice")).contains("ACME Corp").contains("\"beta\"").doesNotContain("gamma")
                .contains("Switch to").contains(NamespacesPage.API + "/switch/{id}");
    }

    /** The page had grown into one long scroll; each concern is a tab now, and a tab id never clashes with a table replaced in place. */
    @Test
    void theProfileIsSplitIntoTabs() throws Exception {
        String page = page("alice");

        assertThat(page).contains("\"profile-tab-account\"", "\"profile-tab-namespaces\"", "\"profile-tab-variables\"",
                "\"profile-tab-namespace-variables\"", "\"profile-tab-tokens\"");
        assertThat(page).contains("\"" + ProfilePage.NAMESPACES_ID + "\"", "\"" + ProfilePage.ENVIRONMENT_ID + "\"",
                "\"" + ProfilePage.TOKENS_ID + "\"", "\"" + ProfilePage.NAMESPACE_ENVIRONMENT_ID + "\"");
    }

    /**
     * A namespace's variables are its creator's to set, so the tab lists the namespaces the user
     * created — with the namespaces screen's own table and endpoints — and neither one they only
     * joined nor the open default namespace. No value ever reaches the page.
     */
    @Test
    void theNamespaceVariablesTabShowsTheNamespacesTheUserShapes() throws Exception {
        namespaces.create("acme", "ACME Corp", UserId.of("alice"));
        namespaces.putVariable(new Namespace("acme"), UserId.of("alice"), "OPENAI_API_KEY", "sk-acme");
        namespaces.create("beta", "Beta Team", UserId.of("bob"));
        namespaces.invite(new Namespace("beta"), UserId.of("bob"), namespaces.address("alice"), NamespaceRole.USER);

        String page = page("alice");

        assertThat(page).contains("\"" + EnvironmentVariables.namespaceTableId(new Namespace("acme")) + "\"")
                .contains("Variables of ACME Corp")
                .contains("OPENAI_API_KEY")
                .contains(NamespacesPage.API + "/acme/environment")
                .doesNotContain("Variables of Beta Team")
                .doesNotContain(EnvironmentVariables.namespaceTableId(Namespace.DEFAULT))
                .doesNotContain("sk-acme");

        assertThat(page("carol")).contains("You are not an admin of any namespace");
    }

    @Test
    void aUserAddsAndRemovesTheirOwnVariables_andNeverSeesAValueAgain() throws Exception {
        assertThat(json(service.newVariable())).contains("Add variable");

        String added = json(service.addVariable(UserId.of("alice"), Map.of("name", " OPENAI_API_KEY ", "value", "sk-secret")));

        assertThat(added).contains("OPENAI_API_KEY").contains("Variable saved").doesNotContain("sk-secret");
        assertThat(users.environment(UserId.of("alice"))).containsEntry("OPENAI_API_KEY", "sk-secret");
        assertThat(page("alice")).contains("OPENAI_API_KEY").doesNotContain("sk-secret");

        assertThat(json(service.addVariable(UserId.of("alice"), Map.of("name", "not a name", "value", "x"))))
                .contains("not a variable name");

        assertThat(json(service.removeVariable(UserId.of("alice"), "OPENAI_API_KEY"))).contains("Variable removed");
        assertThat(users.environment(UserId.of("alice"))).isEmpty();
        assertThat(json(service.removeVariable(UserId.of("alice"), "OPENAI_API_KEY"))).contains("Nothing removed");
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}
