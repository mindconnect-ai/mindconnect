package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.schema.Schema;

/**
 * The groups of the caller's token travel with the scope into the turn, which runs on a worker thread where no
 * request and no security context is: a tool granted to the token's group is offered there, to that user — and
 * to nobody whose scope does not carry the group, nor to another user the turn's scope does not run for.
 */
@Timeout(60)
class TokenGroupTurnTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId SAM = UserId.of("sam@acme.example");
    private static final AgentDefinition DESK = AgentDefinition.of("desk", "any")
            .withDescription("Helps.").withInstructions("You answer at the support desk.")
            .withToolBindings(ToolBinding.of("x"));

    private static final Instant VALID = Instant.now().plusSeconds(3600);

    @TempDir
    Path data;

    @Test
    void a_tool_granted_to_the_tokens_group_is_offered_in_a_turn_on_a_worker_thread() {
        ScriptedModel desk = new ScriptedModel().answer("With the tool.").answer("Without it.");
        ScriptedModel model = new ScriptedModel().forAgent(DESK.instructions(), desk);
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .tool(Tool.of("x", "The support desk's tool.", Schema.object(), arguments -> "done")).build()) {
            runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
            runtime.namespaceService().invite(ACME, CAROL,
                    runtime.namespaceService().actor(SAM).address().orElseThrow(), NamespaceRole.USER);
            ScopedManagement carol = runtime.in(Scope.of(ACME, CAROL));
            carol.agentManagement().create(ManagedAgent.of(DESK));
            carol.accessManagement().setGrants(AccessResource.Tool.of("x"), Set.of(AccessGrant.group("support")),
                    AccessAction.USE);

            Scope fromTheRequest = TokenGroupAttribute.carry(Scope.of(ACME, SAM), List.of("support"), VALID);
            try (ManagedSessionHandle session = runtime.in(fromTheRequest).openSession(DESK.name())) {
                session.ask("Help me.");
            }
            try (ManagedSessionHandle session = runtime.in(Scope.of(ACME, SAM)).openSession(DESK.name())) {
                session.ask("Help me.");
            }
        }

        assertThat(desk.requests().get(0).toolNames()).as("the token's group").contains("x");
        assertThat(desk.requests().get(1).toolNames()).as("no token group in the scope").doesNotContain("x");
    }

    @Test
    void the_token_groups_count_for_the_scopes_user_alone() {
        Scope sams = TokenGroupAttribute.carry(Scope.of(ACME, SAM), List.of("support", "a,b", " "), VALID);

        assertThat(TokenGroupAttribute.groupsOf(sams)).containsExactly("group:support");
        assertThat(TokenGroupAttribute.groupsOf(TokenGroupAttribute.forUser(sams, SAM))).containsExactly("group:support");
        assertThat(TokenGroupAttribute.groupsOf(TokenGroupAttribute.forUser(sams, CAROL))).isEmpty();
        assertThat(TokenGroupAttribute.groupsOf(sams.withUser(null))).as("the system is in no group").isEmpty();
    }

    @Test
    void the_token_groups_count_until_the_token_expires_and_not_without_an_expiry() throws Exception {
        Scope expiring = TokenGroupAttribute.carry(Scope.of(ACME, SAM), List.of("support"), Instant.now().plusMillis(300));

        assertThat(TokenGroupAttribute.groupsOf(expiring)).containsExactly("group:support");
        Thread.sleep(400);
        assertThat(TokenGroupAttribute.groupsOf(expiring)).as("past the token's expiry").isEmpty();
        assertThat(TokenGroupAttribute.carry(Scope.of(ACME, SAM), List.of("support"), null).attributes())
                .as("no expiry known").isEmpty();
    }
}
