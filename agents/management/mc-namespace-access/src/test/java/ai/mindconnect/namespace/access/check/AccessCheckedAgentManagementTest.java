package ai.mindconnect.namespace.access.check;

import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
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

import static ai.mindconnect.namespace.access.check.RuleGuard.MINE_MANAGER;
import static ai.mindconnect.namespace.access.check.RuleGuard.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The agent management the registry hands out: an agent that may not be read does not exist, shaping one is managing. */
class AccessCheckedAgentManagementTest {

    private static final Namespace TEST = new Namespace("test");
    private static final UserId BEN = UserId.of("ben");

    private final ScopeSupplier scope = ScopeSupplier.withHome(TEST);
    private final AgentManagement raw = new RepositoryAgentManagement(new InMemoryAgentRepository(scope));
    private final AgentManagement checked = new AccessCheckedAgentManagement(raw,
            new RuleGuard(scope), new RecordingAccessGuard());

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

    @Test
    void a_rename_needs_manage_on_the_stored_and_on_the_new_name() throws Exception {
        ManagedAgent payroll = raw.create(agent("payroll"));
        ManagedAgent mine = raw.create(agent("mine-a"));

        assertThatThrownBy(() -> as(MINE_MANAGER, () -> checked.update(payroll.id(), payroll.version(),
                stored -> renamed(stored, "mine-x")))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(MINE_MANAGER, () -> checked.update(mine.id(), mine.version(),
                stored -> renamed(stored, "payroll-2")))).isInstanceOf(AccessDeniedException.class);
        assertThat(raw.findAgentById(payroll.id())).get().extracting(found -> found.definition().name()).isEqualTo("payroll");
        assertThat(raw.findAgentById(mine.id())).get().extracting(found -> found.definition().name()).isEqualTo("mine-a");

        assertThat(as(MINE_MANAGER, () -> checked.update(mine.id(), mine.version(), stored -> renamed(stored, "mine-b")))
                .definition().name()).isEqualTo("mine-b");
    }

    @Test
    void a_rename_and_a_delete_tell_the_follower_the_agents_the_guard_let_manage() throws Exception {
        RuleGuard guard = new RuleGuard(scope);
        List<String> told = new ArrayList<>();
        AccessGrantFollower follower = new AccessGrantFollower() {
            @Override
            public void onRenamed(AccessResource from, AccessResource to) {
                told.add("renamed " + from + " " + guard.allows(AccessAction.MANAGE, from) + " to " + to + " "
                        + guard.allows(AccessAction.MANAGE, to));
            }

            @Override
            public void onDeleted(AccessResource what) {
                told.add("deleted " + what + " " + guard.allows(AccessAction.MANAGE, what));
            }
        };
        AgentManagement following = new AccessCheckedAgentManagement(raw, guard, follower);
        ManagedAgent mine = raw.create(agent("mine-a"));

        ManagedAgent renamed = as(MINE_MANAGER, () -> following.update(mine.id(), mine.version(),
                stored -> renamed(stored, "mine-b")));
        as(MINE_MANAGER, () -> {
            following.delete(renamed.id());
            return null;
        });

        assertThat(told).containsExactly(
                "renamed " + AccessResource.Agent.of("mine-a") + " true to " + AccessResource.Agent.of("mine-b") + " true",
                "deleted " + AccessResource.Agent.of("mine-b") + " true");
    }

    @Test
    void a_name_another_agent_has_is_refused_by_name_to_one_who_may_manage_that_name() {
        raw.create(agent("mine-hidden"));
        ManagedAgent mine = raw.create(agent("mine-a"));

        assertCode(() -> as(MINE_MANAGER, () -> checked.update(mine.id(), mine.version(),
                stored -> renamed(stored, "mine-hidden"))), "NAME_TAKEN");
    }

    @Test
    void changing_copying_and_deleting_an_agent_one_may_not_read_answers_as_for_one_that_does_not_exist() throws Exception {
        ManagedAgent secret = raw.create(agent(RuleGuard.SECRET));

        assertCode(() -> as(BEN, () -> checked.update(secret.id(), secret.version(), stored -> stored)), "NOT_FOUND");
        assertCode(() -> as(BEN, () -> checked.update(secret.id(), stored -> stored)), "NOT_FOUND");
        assertCode(() -> as(BEN, () -> checked.copy(secret.id())), "NOT_FOUND");
        assertCode(() -> as(BEN, () -> {
            checked.delete(secret.id());
            return null;
        }), "NOT_FOUND");
        assertThat(raw.findAgentById(secret.id())).as("not deleted, and nothing told").isPresent();
    }

    private static ManagedAgent renamed(ManagedAgent stored, String name) {
        return stored.withDefinition(stored.definition().withName(name));
    }
}
