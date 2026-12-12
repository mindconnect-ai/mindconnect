package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.common.TestAccess;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The groups of a namespace on the namespaces screen are its managers' to set, also while the request works
 * in another namespace: the screen lists every namespace of the caller.
 */
class NamespaceGroupUiServiceTest {

    private static final Namespace ACME = new Namespace("acme");

    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT);
    /** The request works in the default namespace, the screen changes acme. */
    private final NamespaceGroupUiService service = new NamespaceGroupUiService(
                TestAccess.accessService(namespaces, () -> Scope.of(Namespace.DEFAULT)), namespaces);

    @BeforeEach
    void setUp() {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
    }

    @Test
    void aManagerMakesAGroupByAddresses_editsItsMembers_andDeletesIt() throws Exception {
        assertThat(json(service.newGroup(user("alice"), "acme"))).contains("New group in acme");

        String saved = json(service.save(user("alice"), "acme",
                Map.of("name", "support", "members", "bob, carol@example.org\ndave")));

        assertThat(saved).contains("Group saved").contains("namespace-acme-groups").contains("carol@example.org");
        assertThat(groups()).containsEntry("support",
                Set.of(Email.of("bob@local"), Email.of("carol@example.org"), Email.of("dave@local")));

        assertThat(json(service.edit(user("alice"), "acme", "support"))).contains("Members of support")
                .contains("dave@local");
        service.save(user("alice"), "acme", Map.of("name", "support", "members", "bob"));
        assertThat(groups()).containsEntry("support", Set.of(Email.of("bob@local")));

        assertThat(json(service.delete(user("alice"), "acme", "support"))).contains("Group deleted");
        assertThat(groups()).isEmpty();
    }

    @Test
    void aUserOfTheNamespaceIsRefused_andNothingChanges() throws Exception {
        service.save(user("alice"), "acme", Map.of("name", "support", "members", "bob"));

        assertThat(json(service.newGroup(user("bob"), "acme"))).contains("Only a manager of 'acme'");
        assertThat(json(service.edit(user("bob"), "acme", "support"))).contains("Only a manager of 'acme'");
        assertThat(json(service.save(user("bob"), "acme", Map.of("name", "support", "members", "bob, mallory"))))
                .contains("Only a manager of 'acme'");
        assertThat(json(service.delete(user("bob"), "acme", "support"))).contains("Only a manager of 'acme'");

        assertThat(groups()).containsEntry("support", Set.of(Email.of("bob@local")));
    }

    @Test
    void aMalformedAddressKeepsTheDialogOpenWithTheReason() throws Exception {
        String refused = json(service.save(user("alice"), "acme", Map.of("name", "support", "members", "a@b@c")));

        assertThat(refused).contains(NamespaceGroupUiService.DIALOG_ID).doesNotContain("Group saved");
        assertThat(groups()).isEmpty();
    }

    private Map<String, Set<Email>> groups() {
        return namespaces.findNamespace(ACME).orElseThrow().groups();
    }

    private static UserId user(String name) {
        return UserId.of(name);
    }

    private static String json(Object value) throws Exception {
        return new ObjectMapper().writeValueAsString(value);
    }
}
