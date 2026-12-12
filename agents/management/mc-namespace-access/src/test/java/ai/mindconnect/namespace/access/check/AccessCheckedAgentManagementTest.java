package ai.mindconnect.namespace.access.check;

import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import java.util.Optional;
import java.util.concurrent.Callable;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.DomainException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import static ai.mindconnect.namespace.access.check.RuleGuard.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The agent management the registry hands out: an agent that may not be read does not exist, shaping one is managing. */
class AccessCheckedAgentManagementTest {

    private static final Namespace TEST = new Namespace("test");
    private static final UserId BEN = UserId.of("ben");

    private final ScopeSupplier scope = ScopeSupplier.fixed(TEST);
    private final AgentManagement raw = new RepositoryAgentManagement(new InMemoryAgentRepository(scope));
    private final AgentManagement checked = new AccessCheckedAgentManagement(raw,
            () -> Optional.<AccessGuard>of(new RuleGuard(scope)));

    private static ManagedAgent agent(String name) {
        return ManagedAgent.of(AgentDefinition.of(name, "any").withDescription("An agent.").withInstructions("Work."));
    }

    private <T> T as(UserId user, Callable<T> body) throws Exception {
        return scope.callIn(Scope.of(TEST, user), body);
    }

    @Test
    void an_agent_a_user_may_not_read_does_not_exist_for_them() throws Exception {
        ManagedAgent secret = raw.create(agent(RuleGuard.SECRET));
        raw.create(agent("helper"));

        assertThat(as(BEN, checked::getAgents)).extracting(found -> found.definition().name()).containsExactly("helper");
        assertThat(as(BEN, () -> checked.findAgentById(secret.id()))).isEmpty();
        assertThat(as(BEN, () -> checked.findAgentByName(RuleGuard.SECRET))).isEmpty();
        assertThat(as(OWNER, () -> checked.findAgentByName(RuleGuard.SECRET))).isPresent();
    }

    @Test
    void creating_changing_copying_and_deleting_an_agent_is_the_managers() throws Exception {
        ManagedAgent helper = raw.create(agent("helper"));

        assertThatThrownBy(() -> as(BEN, () -> checked.create(agent("other")))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> checked.update(helper.id(), helper.version(), stored -> stored)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> checked.copy(helper.id()))).isInstanceOf(AccessDeniedException.class);
        assertThat(as(OWNER, () -> checked.copy(helper.id()))).isNotNull();
        assertThat(checked.create(agent("by-the-system"))).as("the system shapes every agent").isNotNull();
    }

    @Test
    void a_missing_agent_is_not_found() {
        AgentId missing = AgentId.of("missing");

        assertCode(() -> checked.update(missing, 1, stored -> stored), "NOT_FOUND");
        assertCode(() -> checked.update(missing, stored -> stored), "NOT_FOUND");
        assertCode(() -> checked.copy(missing), "NOT_FOUND");
    }

    @Test
    void a_name_another_agent_has_is_taken() {
        checked.create(agent("helper"));
        ManagedAgent writer = checked.create(agent("writer"));

        assertCode(() -> checked.create(agent("helper")), "NAME_TAKEN");
        assertCode(() -> checked.update(writer.id(), stored -> stored.withDefinition(
                stored.definition().withName("helper"))), "NAME_TAKEN");
    }

    @Test
    void a_name_an_unreadable_agent_has_is_taken_without_telling_of_that_agent() throws Exception {
        ManagedAgent secret = raw.create(agent(RuleGuard.SECRET));
        ManagedAgent helper = raw.create(agent("helper"));

        assertThatThrownBy(() -> as(RuleGuard.MANAGER, () -> checked.create(agent(RuleGuard.SECRET))))
                .isInstanceOfSatisfying(DomainException.class, e -> {
                    assertThat(e.code()).isEqualTo("NAME_TAKEN");
                    assertThat(e.getMessage()).doesNotContain(secret.id().value());
                });
        assertThatThrownBy(() -> as(RuleGuard.MANAGER, () -> checked.update(helper.id(), stored -> stored
                .withDefinition(stored.definition().withName(RuleGuard.SECRET)))))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.getMessage())
                        .doesNotContain(secret.id().value()));
    }

    @Test
    void a_change_without_a_version_is_made_to_the_agent_as_stored_and_is_the_managers() throws Exception {
        ManagedAgent helper = raw.create(agent("helper"));
        raw.update(helper.id(), helper.version(), stored -> stored.withDefinition(
                stored.definition().withDescription("Helps more.")));

        ManagedAgent changed = as(OWNER, () -> checked.update(helper.id(), stored -> stored.withDefinition(
                stored.definition().withInstructions("Work harder."))));

        assertThat(changed.version()).isEqualTo(3);
        assertThat(changed.definition().description()).isEqualTo("Helps more.");
        assertThatThrownBy(() -> as(BEN, () -> checked.update(helper.id(), stored -> stored)))
                .isInstanceOf(AccessDeniedException.class);
    }

    private static void assertCode(ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
