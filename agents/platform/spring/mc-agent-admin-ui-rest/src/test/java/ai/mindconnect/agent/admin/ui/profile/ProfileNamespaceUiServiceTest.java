package ai.mindconnect.agent.admin.ui.profile;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.namespace.NamespaceMemberService;
import ai.mindconnect.agent.admin.ui.common.TestAccess;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.agent.admin.namespace.PersonalNamespace;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceUiService;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.service.DefaultUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The profile's namespaces tab invites only into a namespace the user shapes, says nothing about who is in one they
 * do not, and leaving or deleting draws the tab again — or, out of the namespace the user works in, enters the
 * default one.
 */
class ProfileNamespaceUiServiceTest {

    private static final Instant NOW = Instant.parse("2026-09-11T12:00:00Z");
    private static final Namespace ACME = new Namespace("acme");

    private final InMemoryUserRepository userStore = new InMemoryUserRepository();
    private final UserService users = new DefaultUserService(userStore);
    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT, Clock.fixed(NOW, ZoneOffset.UTC), List.of(),
            // As the server wires it: a namespace lists addresses, the user store has them.
            id -> users.findUser(id).map(User::email).flatMap(Email::parse), "local");
    private final ProfileNamespaceUiService service = service(namespaces, Namespace.DEFAULT);

    private ProfileNamespaceUiService service(NamespaceService namespaceService, Namespace current) {
        NamespaceMemberService members = new NamespaceMemberService(namespaceService, users, TestAccess.runtime(namespaceService),
                Optional::empty);
        NamespaceOffer offer = new NamespaceOffer(namespaceService, HostNamespaceResolver.none(),
                ScopeSupplier.withHome(current), () -> null);
        return new ProfileNamespaceUiService(namespaceService, offer, new NamespaceUiService(namespaceService, userStore,
                users, members, new PersonalNamespace(namespaceService, users, user -> true), offer));
    }

    /** A default namespace that names its admin, and so is closed to everybody else. */
    private NamespaceService closed() {
        return new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT,
                Clock.fixed(NOW, ZoneOffset.UTC), List.of(), id -> Optional.of(Email.of(id.value() + "@local")), "local",
                List.of(Email.of("alice@local")));
    }

    @Test
    void theInviteDialogOpensOnlyForANamespaceTheUserShapes() throws Exception {
        namespaces.create("acme", "ACME Corp", UserId.of("alice"));
        namespaces.create("beta", null, UserId.of("bob"));
        namespaces.invite(new Namespace("beta"), UserId.of("bob"), namespaces.address("alice"), NamespaceRole.USER);

        assertThat(json(service.inviteDialog(UserId.of("alice"), "acme"))).contains("Invite into ACME Corp");
        assertThat(json(service.inviteDialog(UserId.of("alice"), "beta"))).contains("Only an admin")
                .doesNotContain("Invite into");
        assertThat(json(service.inviteDialog(UserId.of("alice"), Namespace.DEFAULT.value()))).contains("Nobody to invite");
    }

    @Test
    void anAdminInvitesByAddress_andSomebodyWhoNeverSignedInIsListedRightAway() throws Exception {
        users.recordLogin(UserId.of("bob"), "sub-bob", null, "Bob", null);
        namespaces.create("acme", null, UserId.of("alice"));

        String invited = json(service.invite(UserId.of("alice"), "acme", Map.of("email", " Bob@Local ")));
        assertThat(invited).contains("Invited").contains("bob@local may now work in 'acme'");
        assertThat(namespaces.canAccess(UserId.of("bob"), ACME)).isTrue();

        String guest = json(service.invite(UserId.of("alice"), "acme", Map.of("email", "carol@example.com")));
        assertThat(guest).as("nobody is looked up: an address is listed as it is").contains("Invited");
        users.recordLogin(UserId.of("c"), "sub-c", null, "Carol", "carol@example.com");
        assertThat(namespaces.canAccess(UserId.of("c"), ACME))
                .as("the first sign-in under that address finds the membership waiting").isTrue();

        String again = json(service.invite(UserId.of("alice"), "acme", Map.of("email", "bob@local")));
        assertThat(again).contains("already in").contains("Invite into acme");
    }

    @Test
    void after_an_invite_a_closed_default_namespace_is_not_shown_as_everyones() throws Exception {
        NamespaceService closed = closed();
        closed.create("acme", null, UserId.of("alice"));

        String invited = json(service(closed, Namespace.DEFAULT).invite(UserId.of("alice"), "acme",
                Map.of("email", "bob@local")));

        assertThat(invited).contains("Invited").doesNotContain("every signed-in user");
    }

    @Test
    void anAdminCanInviteAnotherAdmin() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));

        String invited = json(service.invite(UserId.of("alice"), "acme", Map.of("email", "bob@local", "role", "ADMIN")));

        assertThat(invited).contains("Invited").contains("bob@local may now shape 'acme'");
        assertThat(namespaces.isAdmin(UserId.of("bob"), ACME)).isTrue();
    }

    @Test
    void somebodyWhoDoesNotShapeTheNamespaceCannotInviteAndLearnsNothingAboutWhoIsInIt() throws Exception {
        users.recordLogin(UserId.of("carol"), "sub-carol", null, null, null);
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);

        String listed = json(service.invite(UserId.of("bob"), "acme", Map.of("email", "carol@local")));
        String stranger = json(service.invite(UserId.of("bob"), "acme", Map.of("email", "nobody@example.com")));

        assertThat(listed).contains("Only an admin").doesNotContain("Invite into");
        assertThat(stranger).as("the answer is the same either way").contains("Only an admin");
        assertThat(namespaces.canAccess(UserId.of("carol"), ACME)).isFalse();
    }

    @Test
    void aMemberLeavesAndTheCreatorDeletesWithEverythingInIt() throws Exception {
        namespaces.create("acme", "ACME", UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        users.selectNamespace(UserId.of("bob"), ACME);

        assertThat(json(shown(service.leave(UserId.of("alice"), "acme")))).contains("Not left").contains("creator");
        assertThat(json(shown(service.delete(UserId.of("bob"), "acme")))).contains("Not deleted")
                .contains("Only the creator");

        assertThat(json(shown(service.leave(UserId.of("bob"), "acme")))).contains("Left");
        assertThat(namespaces.canAccess(UserId.of("bob"), ACME)).isFalse();
        assertThat(users.activeNamespace(UserId.of("bob"))).contains(Namespace.DEFAULT);

        assertThat(json(shown(service.delete(UserId.of("alice"), "acme")))).contains("Deleted");
        assertThat(namespaces.findNamespace(ACME)).isEmpty();
        assertThat(json(shown(service.delete(UserId.of("alice"), Namespace.DEFAULT.value())))).contains("Not deleted");
    }

    @Test
    void leavingTheNamespaceYouAreInEntersTheDefaultOne() {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        users.selectNamespace(UserId.of("bob"), ACME);

        UiResponse landing = service(namespaces, ACME).leave(UserId.of("bob"), "acme");

        assertThat(navigated(landing)).isTrue();
        assertThat(users.activeNamespace(UserId.of("bob"))).contains(Namespace.DEFAULT);
    }

    /** Deleting a namespace takes its variables off the tab too, not only its row off the table. */
    @Test
    void deletingANamespaceRedrawsTheVariablesTab() throws Exception {
        namespaces.create("acme", "ACME Corp", UserId.of("alice"));

        String answer = json(shown(service.delete(UserId.of("alice"), "acme")));

        assertThat(answer).contains("\"" + ProfilePage.NAMESPACE_ENVIRONMENT_ID + "\"")
                .doesNotContain("Variables of ACME Corp")
                .contains("You are not an admin of any namespace");
    }

    /** A closed default namespace is one its admins set variables for, before and after another one is deleted. */
    @Test
    void after_a_delete_a_closed_default_namespace_keeps_its_variables_tab() throws Exception {
        NamespaceService closed = closed();
        closed.create("acme", null, UserId.of("alice"));

        String answer = json(shown(service(closed, Namespace.DEFAULT).delete(UserId.of("alice"), "acme")));

        assertThat(answer).contains("Deleted")
                .contains("\"" + ai.mindconnect.agent.admin.ui.common.EnvironmentVariableComponent.namespaceTableId(
                        Namespace.DEFAULT) + "\"");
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
