package ai.mindconnect.agent.access.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.Principal;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;

/** Where a principal's groups come from: the namespace roles, the installation's admins, and all of them together. */
class GroupProviderTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId CAROL = UserId.of("carol");

    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT);

    @Test
    void a_namespace_admin_is_in_the_group_admin_there_and_a_user_is_not() {
        namespaces.create(ACME.value(), "Acme", CAROL);
        NamespaceGroupProvider provider = new NamespaceGroupProvider(() -> Optional.of(namespaces), false);

        assertThat(provider.groupsOf(CAROL, ACME)).containsExactly(Principal.NAMESPACE_ADMIN);
        assertThat(provider.groupsOf(ANNA, ACME)).isEmpty();
        assertThat(provider.groupsOf(CAROL, new Namespace("globex"))).isEmpty();
    }

    @Test
    void the_open_default_namespace_makes_nobody_admin_of_the_others_data_unless_the_installation_says_so() {
        assertThat(namespaces.isAdmin(ANNA, Namespace.DEFAULT)).as("admin of the shared configuration").isTrue();

        assertThat(new NamespaceGroupProvider(() -> Optional.of(namespaces), false).groupsOf(ANNA, Namespace.DEFAULT))
                .isEmpty();
        assertThat(new NamespaceGroupProvider(() -> Optional.of(namespaces), true).groupsOf(ANNA, Namespace.DEFAULT))
                .containsExactly(Principal.NAMESPACE_ADMIN);
    }

    @Test
    void without_a_namespace_service_there_are_no_admins() {
        assertThat(new NamespaceGroupProvider(Optional::empty, true).groupsOf(CAROL, ACME)).isEmpty();
    }

    @Test
    void the_installation_admins_are_listed_by_user_id_or_address_and_are_so_in_every_namespace() {
        InstallationAdminGroupProvider provider = new InstallationAdminGroupProvider(" ida , " + namespaces.actor(CAROL).email(),
                () -> Optional.of(namespaces));

        assertThat(provider.groupsOf(UserId.of("ida"), ACME)).containsExactly(Principal.INSTALLATION_ADMIN);
        assertThat(provider.groupsOf(CAROL, new Namespace("globex"))).containsExactly(Principal.INSTALLATION_ADMIN);
        assertThat(provider.groupsOf(ANNA, ACME)).isEmpty();
        assertThat(new InstallationAdminGroupProvider("", () -> Optional.of(namespaces)).groupsOf(CAROL, ACME)).isEmpty();
    }

    @Test
    void a_principal_is_in_every_group_any_provider_names_and_the_system_in_none() {
        GroupPrincipalResolver resolver = new GroupPrincipalResolver(List.of(
                (user, namespace) -> Set.of("support"), (user, namespace) -> Set.of("support", "billing")));

        assertThat(resolver.principalOf(Scope.of(ACME, ANNA)).groups()).containsExactlyInAnyOrder("support", "billing");
        assertThat(resolver.principalOf(Scope.of(ACME)).groups()).isEmpty();
        assertThat(resolver.principalOf(Scope.of(ACME)).isSystem()).isTrue();
    }
}
