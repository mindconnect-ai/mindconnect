package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.admin.ui.common.TestAccess;
import ai.mindconnect.agent.admin.ui.rest.AdminUiServiceConfig;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The access dialog of a tool or a vector store, and the picker the "Access" select asks for again: a
 * manager of the namespace restricts and opens a definition, anybody else is refused.
 */
class AccessUiServiceTest {

    private static final Namespace ACME = new Namespace("acme");

    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT);
    private UserId caller = UserId.of("alice");
    private final AccessUiService service = new AccessUiService(
            TestAccess.definitionAccess(namespaces, () -> Scope.of(ACME, caller)));

    @BeforeEach
    void setUp() {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        namespaces.changeAccess(ACME, ns -> ns.withGroup("support", Set.of(Email.of("bob@local"))));
    }

    @Test
    void aManagerRestrictsAToolToAPerson_andOpensItAgain() throws Exception {
        String dialog = json(service.dialog("tools", "web_search"));
        assertThat(dialog).contains("Access to web_search").contains("group:support").contains("user:bob@local");

        String saved = json(service.save("tools", "web_search",
                Map.of("access", "SELECTED", "accessWho", List.of("user:bob@local"))));

        assertThat(saved).contains("Access saved");
        assertThat(grants()).singleElement().satisfies(grant -> {
            assertThat(grant.kind()).isEqualTo(AccessGrant.Kind.TOOL);
            assertThat(grant.name()).isEqualTo("web_search");
            assertThat(grant.grantees()).containsExactly("user:bob@local");
        });

        service.save("tools", "web_search", Map.of("access", "EVERYONE", "accessWho", List.of("user:bob@local")));
        assertThat(grants()).isEmpty();
    }

    @Test
    void theMcpServersScreenOpensThisDialog_andItsGrantIsOnTheServer() throws Exception {
        assertThat(AdminUiServiceConfig.mcpServerAccessDialog().path()).isEqualTo("/admin/access/mcp-servers");

        service.save("mcp-servers", "GitHub Tools", Map.of("access", "SELECTED", "accessWho", List.of("group:support")));

        assertThat(grants()).singleElement().satisfies(grant -> {
            assertThat(grant.kind()).isEqualTo(AccessGrant.Kind.MCP_SERVER);
            assertThat(grant.name()).isEqualTo("GitHub Tools");
        });
    }

    @Test
    void theWorkflowScreensOpenThisDialog_andTheGrantsAreOnTheWorkflowAndTheLlmConfig() throws Exception {
        assertThat(AdminUiServiceConfig.workflowAccessDialog().path()).isEqualTo("/admin/access/workflows");

        service.save("workflows", "payroll", Map.of("access", "SELECTED", "accessWho", List.of("group:support")));
        service.save("llm-configs", "opus", Map.of("access", "SELECTED", "accessWho", List.of("group:support")));

        assertThat(grants()).extracting(grant -> grant.kind() + " " + grant.name())
                .containsExactlyInAnyOrder("WORKFLOW payroll", "LLM_CONFIG opus");
        assertThat(json(service.dialog("llm-configs", "opus"))).contains("Access to opus");
    }

    @Test
    void aGrantOnAPatternIsShownAsANote_notAsTheSelection() throws Exception {
        namespaces.changeAccess(ACME, ns -> ns.withGrant(AccessGrant.of(AccessGrant.Kind.VECTOR_STORE, "bank_*",
                Set.of("group:support"))));

        String dialog = json(service.dialog("vector-stores", "bank_docs"));

        assertThat(dialog).contains("Also restricted by").contains("bank_* → group:support")
                .contains("\"value\":\"EVERYONE\"");
    }

    @Test
    void aStoredGrantOfAnotherActionIsANoteThatSaysEveryoneTakesItAway_notPartOfThePicker() throws Exception {
        namespaces.changeAccess(ACME, ns -> ns.withGrant(new AccessGrant(AccessGrant.Kind.SKILL, "release",
                Set.of("user:bob@local"), AccessAction.MANAGE)));

        String dialog = json(service.dialog("skills", "release"));

        assertThat(dialog).contains("Also granted").contains("MANAGE → user:bob@local")
                .contains("takes them away too").contains("\"value\":\"EVERYONE\"");
    }

    @Test
    void theOpenDefaultNamespaceHasNoAccessField_asEveryoneManagesIt() throws Exception {
        AccessUiService inTheOpen = new AccessUiService(TestAccess.definitionAccess(namespaces,
                () -> Scope.of(Namespace.DEFAULT, caller)));

        assertThat(json(inTheOpen.dialog("tools", "web_search"))).doesNotContain("accessWho")
                .contains("Open to everyone");
    }

    @Test
    void thePickerShowsForSelectedOnly() throws Exception {
        assertThat(json(service.whoField(Map.of("access", "SELECTED")))).doesNotContain("sui-hidden");
        assertThat(json(service.whoField(Map.of("access", "EVERYONE")))).contains("sui-hidden");
    }

    @Test
    void aUserOfTheNamespaceIsRefused() throws Exception {
        caller = UserId.of("bob");

        assertThat(json(service.dialog("skills", "release"))).contains("Only a manager").doesNotContain("accessWho");
        assertThat(json(service.save("skills", "release", Map.of("access", "SELECTED", "accessWho",
                List.of("user:bob@local"))))).contains("Only a manager");
        assertThat(json(service.whoField(Map.of("access", "SELECTED")))).contains("Only a manager");
        assertThat(grants()).isEmpty();
    }

    private List<AccessGrant> grants() {
        return namespaces.findNamespace(ACME).orElseThrow().grants();
    }

    private static String json(Object value) throws Exception {
        return new ObjectMapper().writeValueAsString(value);
    }
}
