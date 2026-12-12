package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.service.NamespaceSeeding;
import ai.mindconnect.agent.starter.namespace.NamespaceSelection;
import org.springframework.mock.web.MockHttpServletRequest;
import ai.mindconnect.agent.admin.ui.component.EnvironmentVariables;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.user.service.DefaultApiTokenService;
import ai.mindconnect.user.service.DefaultUserService;
import ai.mindconnect.agent.admin.ui.page.NamespacesPage;
import ai.mindconnect.agent.admin.ui.page.ProfilePage;
import ai.mindconnect.agent.admin.service.NamespaceMembers;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.adapter.memory.InMemoryApiTokenRepository;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.domain.ApiToken;
import ai.mindconnect.user.port.in.ApiTokenService;
import ai.mindconnect.user.port.in.UserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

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
 * The profile page issues a token's secret exactly once, never lists it, and
 * lets a user revoke only their own tokens. Without authentication it says
 * that a token protects nothing there.
 */
class ProfileUiControllerTest {

    private static final Instant NOW = Instant.parse("2026-09-11T12:00:00Z");
    private static final Pattern SECRET = Pattern.compile("mct_[A-Za-z0-9_-]{43}");

    private final ApiTokenService tokens = new DefaultApiTokenService(new InMemoryApiTokenRepository(),
            Clock.fixed(NOW, ZoneOffset.UTC));
    private final UserService users = new DefaultUserService(new InMemoryUserRepository());
    private final NamespaceService namespaces =
            new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT, Clock.fixed(NOW, ZoneOffset.UTC),
                    java.util.List.of(),
                    // As the server wires it: a namespace lists addresses, the user store has them.
                    id -> users.findUser(id).map(ai.mindconnect.user.domain.User::email)
                            .flatMap(ai.mindconnect.namespace.domain.Email::parse),
                    "local");
    private final ProfileUiController controller = controller(true);

    private ProfileUiController controller(boolean authEnabled) {
        return new ProfileUiController(tokens, users, namespaces, new NamespaceMembers(namespaces, users, ai.mindconnect.agent.admin.ui.service.TestAccess.runtime(namespaces), new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(NamespaceSeeding.class)),
                ScopeSupplier.fixed(Namespace.DEFAULT), ai.mindconnect.agent.starter.namespace.HostNamespaces.none(), authEnabled).clock(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void aCreatedTokenIsShownOnceAndListedWithoutItsSecret() throws Exception {
        String created = json(controller.create(user("alice"), Map.of("name", "laptop", "expiresIn", "30")));

        Matcher secret = SECRET.matcher(created);
        assertThat(secret.find()).as("the dialog shows the secret").isTrue();
        assertThat(created).contains("mc-copy-field");
        assertThat(tokens.authenticate(secret.group())).map(ApiToken::userId).contains(UserId.of("alice"));

        List<ApiToken> listed = tokens.list(UserId.of("alice"));
        assertThat(listed).singleElement().satisfies(token -> {
            assertThat(token.name()).isEqualTo("laptop");
            assertThat(token.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(30)));
        });

        String page = json(controller.profile(user("alice"), principal("alice"), null, null));
        assertThat(page).contains("laptop").contains(listed.get(0).hint())
                .doesNotContain(secret.group()).doesNotContain(listed.get(0).tokenHash());
    }

    /** "Reconnect" in the chat lands on the Connections tab. */
    @Test
    void aSectionOpensItsTab() throws Exception {
        assertThat(json(controller.profile(user("alice"), principal("alice"), "connections", null)))
                .contains("\"initialSection\":\"profile-tab-connections\"");
        assertThat(json(controller.profile(user("alice"), principal("alice"), null, null)))
                .doesNotContain("\"initialSection\"");
    }

    /** What a sign-in at a provider came back with is shown once the browser is back. */
    @Test
    void theWordOfASignInIsShownAsAToast() throws Exception {
        assertThat(json(controller.profile(user("alice"), principal("alice"), "connections", "\"Work\" is reconnected.")))
                .contains("is reconnected.").contains("\"toasts\"");
    }

    @Test
    void withoutAuthenticationThePageAndTheDialogSayATokenProtectsNothing() throws Exception {
        ProfileUiController open = controller(false);

        assertThat(json(open.profile(user("alice"), principal("alice"), null, null))).contains(ProfilePage.AUTH_OFF_NOTE);
        assertThat(json(open.create(user("alice"), Map.of("name", "curl", "expiresIn", "30"))))
                .contains(ProfilePage.AUTH_OFF_NOTE);

        assertThat(json(controller.profile(user("alice"), principal("alice"), null, null))).doesNotContain(ProfilePage.AUTH_OFF_NOTE);
    }

    @Test
    void theTimeZoneIsShownSavedAndValidated() throws Exception {
        users.recordLogin(UserId.of("alice"), "sub", "iss", "Alice", null);
        ProfileUiController installationInTokyo = controller.timeZones(
                new ai.mindconnect.user.service.UserTimeZones(users, java.time.ZoneId.of("Asia/Tokyo")));

        String before = json(installationInTokyo.profile(user("alice"), principal("alice"), null, null));
        assertThat(before).contains(ProfilePage.TIME_ZONE_FORM_ID).contains("\"Asia/Tokyo\"")
                .contains("the installation's zone applies").contains("Europe/Zurich");

        String saved = json(installationInTokyo.saveTimeZone(user("alice"), Map.of("timeZone", "Europe/Zurich")));
        assertThat(saved).contains("Time zone saved").contains("Europe/Zurich");
        assertThat(users.timeZone(UserId.of("alice"))).contains("Europe/Zurich");
        assertThat(json(installationInTokyo.profile(user("alice"), principal("alice"), null, null))).contains("In Europe/Zurich it is");

        String refused = json(installationInTokyo.saveTimeZone(user("alice"), Map.of("timeZone", "Mars/Olympus_Mons")));
        assertThat(refused).contains("is not a time zone").doesNotContain("Time zone saved");
        assertThat(users.timeZone(UserId.of("alice"))).as("a refused value changes nothing").contains("Europe/Zurich");

        String empty = json(installationInTokyo.saveTimeZone(user("alice"), Map.of("timeZone", " ")));
        assertThat(empty).contains("Choose a time zone");
        assertThat(users.timeZone(UserId.of("alice"))).contains("Europe/Zurich");
    }

    @Test
    void neverMeansNoExpiryAndAnUnknownChoiceTheDefault() {
        assertThat(controller.expiry("never")).isNull();
        assertThat(controller.expiry("365")).isEqualTo(NOW.plus(Duration.ofDays(365)));
        assertThat(controller.expiry("soon")).isEqualTo(NOW.plus(Duration.ofDays(90)));
    }

    @Test
    void aTokenWithoutANameIsRefusedInTheDialog() throws Exception {
        String answer = json(controller.create(user("alice"), Map.of("name", " ", "expiresIn", "never")));

        assertThat(answer).contains("A token needs a name");
        assertThat(tokens.list(UserId.of("alice"))).isEmpty();
    }

    @Test
    void onlyTheOwnerCanRevokeAToken() throws Exception {
        String secret = tokens.issue(UserId.of("alice"), "ci", null).secret();
        String tokenId = tokens.list(UserId.of("alice")).get(0).id().value();

        String bobs = json(controller.revoke(user("bob"), tokenId));
        assertThat(bobs).contains("Nothing revoked");
        assertThat(tokens.authenticate(secret)).isPresent();

        String alices = json(controller.revoke(user("alice"), tokenId));
        assertThat(alices).contains("Token revoked");
        assertThat(tokens.authenticate(secret)).isEmpty();

        assertThat(json(controller.revoke(user("alice"), "Not An Id"))).contains("Nothing revoked");
    }

    @Test
    void theListShowsOnlyTheSignedInUsersTokens() throws Exception {
        tokens.issue(UserId.of("bob"), "bobs-token", null);

        assertThat(json(controller.profile(user("alice"), principal("alice"), null, null))).doesNotContain("bobs-token");
    }

    @Test
    void theProfileListsTheUsersNamespacesAndOpensTheInviteDialogOnlyForTheOnesTheyCreated() throws Exception {
        namespaces.create("acme", "ACME Corp", UserId.of("alice"));
        namespaces.create("beta", null, UserId.of("bob"));
        namespaces.invite(new Namespace("beta"), UserId.of("bob"), namespaces.address("alice"), NamespaceRole.USER);
        namespaces.create("gamma", null, UserId.of("bob"));

        String page = json(controller.profile(user("alice"), principal("alice"), null, null));

        assertThat(page).contains("ACME Corp").contains("\"beta\"").doesNotContain("gamma")
                .contains("Switch to").contains(NamespacesPage.API + "/switch/{id}");

        assertThat(json(controller.inviteDialog(user("alice"), "acme"))).contains("Invite into ACME Corp");
        assertThat(json(controller.inviteDialog(user("alice"), "beta"))).contains("Only an admin")
                .doesNotContain("Invite into");
        assertThat(json(controller.inviteDialog(user("alice"), Namespace.DEFAULT.value()))).contains("Nobody to invite");
    }

    @Test
    void anAdminInvitesByAddress_andSomebodyWhoNeverSignedInIsListedRightAway() throws Exception {
        users.recordLogin(UserId.of("bob"), "sub-bob", null, "Bob", null);
        namespaces.create("acme", null, UserId.of("alice"));

        String invited = json(controller.invite(user("alice"), "acme", Map.of("email", " Bob@Local ")));
        assertThat(invited).contains("Invited").contains("bob@local may now work in 'acme'");
        assertThat(namespaces.canAccess(UserId.of("bob"), new Namespace("acme"))).isTrue();

        String guest = json(controller.invite(user("alice"), "acme", Map.of("email", "carol@example.com")));
        assertThat(guest).as("nobody is looked up: an address is listed as it is").contains("Invited");
        users.recordLogin(UserId.of("c"), "sub-c", null, "Carol", "carol@example.com");
        assertThat(namespaces.canAccess(UserId.of("c"), new Namespace("acme")))
                .as("the first sign-in under that address finds the membership waiting").isTrue();

        String again = json(controller.invite(user("alice"), "acme", Map.of("email", "bob@local")));
        assertThat(again).contains("already in").contains("Invite into acme");
    }

    @Test
    void after_an_invite_a_closed_default_namespace_is_not_shown_as_everyones() throws Exception {
        NamespaceService closed = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT,
                Clock.fixed(NOW, ZoneOffset.UTC), java.util.List.of(),
                id -> java.util.Optional.of(ai.mindconnect.namespace.domain.Email.of(id.value() + "@local")), "local",
                java.util.List.of(ai.mindconnect.namespace.domain.Email.of("alice@local")));
        closed.create("acme", null, UserId.of("alice"));
        ProfileUiController inClosed = new ProfileUiController(tokens, users, closed, new NamespaceMembers(closed, users, ai.mindconnect.agent.admin.ui.service.TestAccess.runtime(closed), new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(NamespaceSeeding.class)),
                ScopeSupplier.fixed(Namespace.DEFAULT), ai.mindconnect.agent.starter.namespace.HostNamespaces.none(), true).clock(Clock.fixed(NOW, ZoneOffset.UTC));

        String invited = json(inClosed.invite(user("alice"), "acme", Map.of("email", "bob@local")));

        assertThat(invited).contains("Invited").doesNotContain("every signed-in user");
    }

    @Test
    void anAdminCanInviteAnotherAdmin() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));

        String invited = json(controller.invite(user("alice"), "acme",
                Map.of("email", "bob@local", "role", "ADMIN")));

        assertThat(invited).contains("Invited").contains("bob@local may now shape 'acme'");
        assertThat(namespaces.isAdmin(UserId.of("bob"), new Namespace("acme"))).isTrue();
    }

    @Test
    void aMemberWhoDidNotCreateTheNamespaceCannotInvite() throws Exception {
        users.recordLogin(UserId.of("carol"), "sub-carol", null, null, null);
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(new Namespace("acme"), UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);

        String refused = json(controller.invite(user("bob"), "acme", Map.of("email", "carol@local")));

        assertThat(refused).contains("Only an admin");
        assertThat(namespaces.canAccess(UserId.of("carol"), new Namespace("acme"))).isFalse();
    }

    @Test
    void somebodyWhoDoesNotShapeTheNamespaceLearnsNothingAboutWhoIsInIt() throws Exception {
        users.recordLogin(UserId.of("carol"), "sub-carol", null, null, null);
        namespaces.create("acme", null, UserId.of("alice"));

        namespaces.invite(new Namespace("acme"), UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);

        String listed = json(controller.invite(user("bob"), "acme", Map.of("email", "carol@local")));
        String stranger = json(controller.invite(user("bob"), "acme", Map.of("email", "nobody@example.com")));

        assertThat(listed).contains("Only an admin").doesNotContain("Invite into");
        assertThat(stranger).as("the answer is the same either way").contains("Only an admin");
    }

    @Test
    void aMemberLeavesAndTheCreatorDeletesWithEverythingInIt() throws Exception {
        namespaces.create("acme", "ACME", UserId.of("alice"));
        namespaces.invite(new Namespace("acme"), UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        users.selectNamespace(UserId.of("bob"), new Namespace("acme"));

        assertThat(json(controller.leave(user("alice"), "acme", new MockHttpServletRequest()))).contains("Not left").contains("creator");
        assertThat(json(controller.delete(user("bob"), "acme", new MockHttpServletRequest()))).contains("Not deleted").contains("Only the creator");

        assertThat(json(controller.leave(user("bob"), "acme", new MockHttpServletRequest()))).contains("Left");
        assertThat(namespaces.canAccess(UserId.of("bob"), new Namespace("acme"))).isFalse();
        assertThat(users.activeNamespace(UserId.of("bob"))).contains(Namespace.DEFAULT);

        assertThat(json(controller.delete(user("alice"), "acme", new MockHttpServletRequest()))).contains("Deleted");
        assertThat(namespaces.findNamespace(new Namespace("acme"))).isEmpty();
        assertThat(json(controller.delete(user("alice"), Namespace.DEFAULT.value(), new MockHttpServletRequest()))).contains("Not deleted");
    }

    @Test
    void leavingTheNamespaceYouAreInSendsYouToTheDefaultOne() {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(new Namespace("acme"), UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        users.selectNamespace(UserId.of("bob"), new Namespace("acme"));
        ProfileUiController inAcme = new ProfileUiController(tokens, users, namespaces, new NamespaceMembers(namespaces, users, ai.mindconnect.agent.admin.ui.service.TestAccess.runtime(namespaces), new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(NamespaceSeeding.class)),
                ScopeSupplier.fixed(new Namespace("acme")), ai.mindconnect.agent.starter.namespace.HostNamespaces.none(), true).clock(Clock.fixed(NOW, ZoneOffset.UTC));

        MockHttpServletRequest request = new MockHttpServletRequest();
        var answer = inAcme.leave(user("bob"), "acme", request);

        assertThat(answer.getStatusCode().value()).isEqualTo(303);
        assertThat(answer.getHeaders().getLocation()).isEqualTo(NamespaceUiController.AFTER_SWITCH);
        assertThat(users.activeNamespace(UserId.of("bob"))).contains(Namespace.DEFAULT);
        assertThat(NamespaceSelection.selected(request)).as("this browser session too, as on the namespaces screen")
                .contains(Namespace.DEFAULT);
    }

    /** The page had grown into one long scroll; each concern is a tab now, and a tab id never clashes with a table replaced in place. */
    @Test
    void theProfileIsSplitIntoTabs() throws Exception {
        String page = json(controller.profile(user("alice"), principal("alice"), null, null));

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

        String page = json(controller.profile(user("alice"), principal("alice"), null, null));

        assertThat(page).contains("\"" + EnvironmentVariables.namespaceTableId(new Namespace("acme")) + "\"")
                .contains("Variables of ACME Corp")
                .contains("OPENAI_API_KEY")
                .contains(NamespacesPage.API + "/acme/environment")
                .doesNotContain("Variables of Beta Team")
                .doesNotContain(EnvironmentVariables.namespaceTableId(Namespace.DEFAULT))
                .doesNotContain("sk-acme");

        assertThat(json(controller.profile(user("carol"), principal("carol"), null, null))).contains("You are not an admin of any namespace");
    }

    /** Deleting a namespace takes its variables off the tab too, not only its row off the table. */
    @Test
    void deletingANamespaceRedrawsTheVariablesTab() throws Exception {
        namespaces.create("acme", "ACME Corp", UserId.of("alice"));

        String answer = json(controller.delete(user("alice"), "acme", new MockHttpServletRequest()));

        assertThat(answer).contains("\"" + ProfilePage.NAMESPACE_ENVIRONMENT_ID + "\"")
                .doesNotContain("Variables of ACME Corp")
                .contains("You are not an admin of any namespace");
    }

    /** A closed default namespace is one its admins set variables for, before and after another one is deleted. */
    @Test
    void after_a_delete_a_closed_default_namespace_keeps_its_variables_tab() throws Exception {
        NamespaceService closed = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT,
                Clock.fixed(NOW, ZoneOffset.UTC), java.util.List.of(),
                id -> java.util.Optional.of(ai.mindconnect.namespace.domain.Email.of(id.value() + "@local")), "local",
                java.util.List.of(ai.mindconnect.namespace.domain.Email.of("alice@local")));
        closed.create("acme", null, UserId.of("alice"));
        ProfileUiController inClosed = new ProfileUiController(tokens, users, closed, new NamespaceMembers(closed, users, ai.mindconnect.agent.admin.ui.service.TestAccess.runtime(closed), new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(NamespaceSeeding.class)),
                ScopeSupplier.fixed(Namespace.DEFAULT), ai.mindconnect.agent.starter.namespace.HostNamespaces.none(), true).clock(Clock.fixed(NOW, ZoneOffset.UTC));
        String defaultTable = "\"" + EnvironmentVariables.namespaceTableId(Namespace.DEFAULT) + "\"";
        assertThat(json(inClosed.profile(user("alice"), principal("alice"), null, null))).contains(defaultTable);

        String answer = json(inClosed.delete(user("alice"), "acme", new MockHttpServletRequest()));

        assertThat(answer).contains("Deleted").contains(defaultTable);
    }

    @Test
    void aUserAddsAndRemovesTheirOwnVariables_andNeverSeesAValueAgain() throws Exception {
        assertThat(json(controller.newVariable())).contains("Add variable");

        String added = json(controller.addVariable(user("alice"), Map.of("name", " OPENAI_API_KEY ", "value", "sk-secret")));

        assertThat(added).contains("OPENAI_API_KEY").contains("Variable saved").doesNotContain("sk-secret");
        assertThat(users.environment(UserId.of("alice"))).containsEntry("OPENAI_API_KEY", "sk-secret");
        assertThat(json(controller.profile(user("alice"), principal("alice"), null, null))).contains("OPENAI_API_KEY").doesNotContain("sk-secret");

        assertThat(json(controller.addVariable(user("alice"), Map.of("name", "not a name", "value", "x"))))
                .contains("not a variable name");

        assertThat(json(controller.removeVariable(user("alice"), "OPENAI_API_KEY"))).contains("Variable removed");
        assertThat(users.environment(UserId.of("alice"))).isEmpty();
        assertThat(json(controller.removeVariable(user("alice"), "OPENAI_API_KEY"))).contains("Nothing removed");
    }

    private static UserId user(String name) {
        return UserId.of(name);
    }

    private static OidcUser principal(String name) {
        OidcIdToken idToken = OidcIdToken.withTokenValue("id").subject("sub-" + name)
                .claim(StandardClaimNames.PREFERRED_USERNAME, name)
                .issuedAt(NOW).expiresAt(NOW.plusSeconds(60)).build();
        return new DefaultOidcUser(AuthorityUtils.createAuthorityList("ROLE_USER"), idToken);
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}
