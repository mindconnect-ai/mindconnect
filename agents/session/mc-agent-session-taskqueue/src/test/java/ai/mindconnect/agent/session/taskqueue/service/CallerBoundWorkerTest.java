package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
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
 * The groups of the caller's token travel in a task's payload as a list with the token's expiry, and the task
 * runs without them once the token has expired; a payload from before, with the groups comma-joined among the
 * attributes or without an expiry, runs without them too.
 */
class CallerBoundWorkerTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId SAM = UserId.of("sam");

    @Test
    void the_groups_travel_as_a_list_with_the_expiry_and_count_while_the_token_is_valid() {
        Instant expiry = Instant.now().plusSeconds(600);
        Scope requested = TokenGroupAttribute.carry(Scope.of(ACME, SAM).withAttribute("org", "acme-ltd"),
                List.of("support", "billing"), expiry);

        Map<String, Object> payload = CallerBoundWorker.caller(ScopeSupplier.fixed(requested));

        assertThat(payload.get(CallerBoundWorker.ATTRIBUTES)).isEqualTo(Map.of("org", "acme-ltd"));
        assertThat(payload.get(CallerBoundWorker.TOKEN_GROUPS))
                .isEqualTo(Map.of("names", List.of("support", "billing"), "expiresAt", expiry.toString()));
        Scope running = CallerBoundWorker.scopeOf(task(payload));
        assertThat(TokenGroupAttribute.groupsOf(running)).containsExactlyInAnyOrder("group:support", "group:billing");
        assertThat(running.attribute("org")).contains("acme-ltd");
        assertThat(CallerBoundWorker.callerOf(task(payload))).isEqualTo(payload);
    }

    @Test
    void a_task_that_runs_after_the_token_expired_runs_without_its_groups() {
        Map<String, Object> payload = payload();
        payload.put(CallerBoundWorker.TOKEN_GROUPS, Map.of("names", List.of("support"),
                "expiresAt", Instant.now().minusSeconds(1).toString()));

        Scope running = CallerBoundWorker.scopeOf(task(payload));

        assertThat(running.user()).isEqualTo(SAM);
        assertThat(TokenGroupAttribute.groupsOf(running)).isEmpty();
        assertThat(running.attributes()).isEmpty();
    }

    @Test
    void groups_stored_the_old_way_or_without_an_expiry_are_read_as_none() {
        Map<String, Object> commaJoined = payload();
        commaJoined.put(CallerBoundWorker.ATTRIBUTES, Map.of(TokenGroupAttribute.KEY, "support,billing", "org", "acme-ltd"));
        Map<String, Object> noExpiry = payload();
        noExpiry.put(CallerBoundWorker.TOKEN_GROUPS, Map.of("names", List.of("support")));
        Map<String, Object> unreadable = payload();
        unreadable.put(CallerBoundWorker.TOKEN_GROUPS, Map.of("names", "support", "expiresAt", "tomorrow"));

        Scope old = CallerBoundWorker.scopeOf(task(commaJoined));
        assertThat(TokenGroupAttribute.groupsOf(old)).isEmpty();
        assertThat(old.attributes()).isEqualTo(Map.of("org", "acme-ltd"));
        assertThat(TokenGroupAttribute.groupsOf(CallerBoundWorker.scopeOf(task(noExpiry)))).isEmpty();
        assertThat(TokenGroupAttribute.groupsOf(CallerBoundWorker.scopeOf(task(unreadable)))).isEmpty();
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
