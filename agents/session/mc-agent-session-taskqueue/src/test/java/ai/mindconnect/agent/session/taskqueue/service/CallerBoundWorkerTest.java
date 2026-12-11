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

        Map<String, Object> payload = CallerBoundWorker.caller(ScopeSupplier.fixed(requested));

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
