package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskSubmission;

/**
 * The groups of the caller's token travel in a task's payload as a list, and the task runs with the groups it
 * was submitted with; a payload from before, with the groups comma-joined among the attributes, runs with them
 * as they were written.
 */
class CallerBoundWorkerTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId SAM = UserId.of("sam");

    @Test
    void the_groups_travel_as_a_list_and_the_task_runs_with_them() {
        Scope requested = TokenGroupAttribute.carry(Scope.of(ACME, SAM).withAttribute("org", "acme-ltd"),
                List.of("support", "billing"));

        Map<String, Object> payload = CallerBoundWorker.caller(ScopeSupplier.withHome(requested));

        assertThat(payload.get(CallerBoundWorker.ATTRIBUTES)).isEqualTo(Map.of("org", "acme-ltd"));
        assertThat(payload.get(CallerBoundWorker.TOKEN_GROUPS)).isEqualTo(List.of("support", "billing"));
        Scope running = CallerBoundWorker.scopeOf(task(payload));
        assertThat(TokenGroupAttribute.groupsOf(running)).containsExactlyInAnyOrder("group:support", "group:billing");
        assertThat(running.attribute("org")).contains("acme-ltd");
        assertThat(CallerBoundWorker.callerOf(task(payload))).isEqualTo(payload);
    }

    @Test
    void groups_stored_the_old_way_comma_joined_among_the_attributes_are_read_as_they_were_written() {
        Map<String, Object> commaJoined = payload();
        commaJoined.put(CallerBoundWorker.ATTRIBUTES, Map.of(TokenGroupAttribute.KEY, "support,billing", "org", "acme-ltd"));
        Map<String, Object> unreadable = payload();
        unreadable.put(CallerBoundWorker.TOKEN_GROUPS, Map.of("names", "support"));

        Scope old = CallerBoundWorker.scopeOf(task(commaJoined));
        assertThat(TokenGroupAttribute.groupsOf(old)).containsExactlyInAnyOrder("group:support", "group:billing");
        assertThat(old.attribute("org")).contains("acme-ltd");
        assertThat(TokenGroupAttribute.groupsOf(CallerBoundWorker.scopeOf(task(unreadable))))
                .as("what is no list carries none").isEmpty();
    }

    @Test
    void a_task_the_system_submitted_runs_as_the_system() {
        Map<String, Object> payload = CallerBoundWorker.caller(ScopeSupplier.withHome(Scope.system(ACME)));

        assertThat(payload.get(CallerBoundWorker.SYSTEM)).isEqualTo(true);
        assertThat(CallerBoundWorker.scopeOf(task(payload))).isEqualTo(Scope.system(ACME));
        assertThat(CallerBoundWorker.callerOf(task(payload))).isEqualTo(payload);
        Map<String, Object> asText = new LinkedHashMap<>(payload);
        asText.put(CallerBoundWorker.SYSTEM, "true");
        assertThat(CallerBoundWorker.scopeOf(task(asText)).isSystem()).as("a store that keeps text").isTrue();
    }

    @Test
    void a_task_nobody_submitted_runs_as_nobody() {
        Map<String, Object> payload = CallerBoundWorker.caller(ScopeSupplier.withHome(Scope.of(ACME)));

        assertThat(payload.get(CallerBoundWorker.SYSTEM)).isEqualTo(false);
        Scope running = CallerBoundWorker.scopeOf(task(payload));
        assertThat(running.isSystem()).isFalse();
        assertThat(running.userIfAny()).isEmpty();
    }

    @Test
    void a_task_a_user_submitted_runs_as_that_user() {
        Map<String, Object> payload = CallerBoundWorker.caller(ScopeSupplier.withHome(Scope.of(ACME, SAM)));

        assertThat(payload.get(CallerBoundWorker.SYSTEM)).isEqualTo(false);
        assertThat(CallerBoundWorker.scopeOf(task(payload))).isEqualTo(Scope.of(ACME, SAM));
        Map<String, Object> marked = payload();
        marked.put(CallerBoundWorker.SYSTEM, true);
        assertThat(CallerBoundWorker.scopeOf(task(marked))).as("a user is never the system").isEqualTo(Scope.of(ACME, SAM));
    }

    @Test
    void a_task_stored_before_the_mark_without_a_user_was_the_systems() {
        Map<String, Object> old = new LinkedHashMap<>(Map.of(CallerBoundWorker.NAMESPACE, ACME.value()));

        assertThat(CallerBoundWorker.scopeOf(task(old))).isEqualTo(Scope.system(ACME));
        assertThat(CallerBoundWorker.callerOf(task(old)).get(CallerBoundWorker.SYSTEM)).isEqualTo(true);
        assertThat(CallerBoundWorker.scopeOf(task(payload()))).as("with a user").isEqualTo(Scope.of(ACME, SAM));
    }

    private static Map<String, Object> payload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(CallerBoundWorker.NAMESPACE, ACME.value());
        payload.put(CallerBoundWorker.USER, SAM.value());
        return payload;
    }

    private static TaskRecord task(Map<String, Object> payload) {
        return TaskRecord.queued("t1", TaskSubmission.of("turn", payload)).claimed("node");
    }
}
