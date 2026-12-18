package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.agent.AgentEditingService;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.plugin.Plugin;

/**
 * The agent editing the runtime offers asks the access policy as the agent management does: the namespace's
 * manager and the system edit, a user reads but may not edit, an agent a user may not read does not exist for
 * them, and nobody edits nothing.
 */
class AgentEditingAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BEN = UserId.of("ben");

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private AgentEditingService editing;

    @BeforeEach
    void setUp() {
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data).without(SessionTitleGeneratorPlugin.class)
                .plugin(Plugin.of("secret-is-annas", registry -> registry.contribute(AccessRule.class,
                        (who, action, what) -> what instanceof AccessResource.Agent agent
                                && agent.name().equals("secret") && !who.isSystem() && !who.is(CAROL)
                                ? (who.is(ANNA) ? AccessVote.ALLOW : AccessVote.DENY) : AccessVote.ABSTAIN)))
                .build();
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        editing = runtime.get(AgentEditingService.class);
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void the_manager_and_the_system_edit_a_user_reads_but_may_not_edit() throws Exception {
        ManagedAgent created = as(Scope.of(ACME, CAROL), () -> editing.create(ManagedAgent.of(
                AgentDefinition.of("helper", "any"))));
        ManagedAgent changed = as(Scope.system(ACME), () -> editing.update(created.id(),
                agent -> agent.withDefinition(agent.definition().withDescription("Helps."))));
        assertThat(changed.definition().description()).isEqualTo("Helps.");
        assertThat(changed.definition().metadata()).doesNotContainKey(AgentDefinition.AGENT_ID);

        assertThat(as(Scope.of(ACME, ANNA), () -> editing.getAgent(created.id()))).isNotNull();
        assertThatThrownBy(() -> as(Scope.of(ACME, ANNA), () -> editing.update(created.id(), agent -> agent)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(Scope.of(ACME, ANNA), () -> editing.create(ManagedAgent.of(
                AgentDefinition.of("mine", "any"))))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(Scope.of(ACME), () -> editing.create(ManagedAgent.of(
                AgentDefinition.of("nobodys", "any"))))).isInstanceOfAny(AccessDeniedException.class,
                IllegalStateException.class);
    }

    @Test
    void an_agent_a_user_may_not_read_does_not_exist_for_them() throws Exception {
        ManagedAgent secret = as(Scope.of(ACME, CAROL), () -> editing.create(ManagedAgent.of(
                AgentDefinition.of("secret", "any"))));

        assertThat(as(Scope.of(ACME, ANNA), () -> editing.getAgent(secret.id()))).isNotNull();
        assertThat(as(Scope.of(ACME, BEN), () -> editing.getAgents())).isEmpty();
        assertThatThrownBy(() -> as(Scope.of(ACME, BEN), () -> editing.getAgent(secret.id())))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("NOT_FOUND"));
        assertThatThrownBy(() -> as(Scope.of(ACME, BEN), () -> editing.updateTools(secret.id(), tools -> tools)))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("NOT_FOUND"));
        assertThat(as(Scope.system(ACME), () -> editing.getAgent(secret.id()))).isNotNull();
    }

    private <T> T as(Scope scope, java.util.concurrent.Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(scope, body);
    }
}
