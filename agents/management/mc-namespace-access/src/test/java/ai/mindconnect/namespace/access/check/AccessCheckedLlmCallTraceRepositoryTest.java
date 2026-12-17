package ai.mindconnect.namespace.access.check;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.plugin.llmtrace.LlmCallTracePlugin;
import ai.mindconnect.agent.plugin.llmtrace.adapter.memory.InMemoryLlmCallTraceRepository;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceContext;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import org.junit.jupiter.api.Test;

import static ai.mindconnect.namespace.access.check.RuleGuard.OVERSEER;
import static ai.mindconnect.namespace.access.check.RuleGuard.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The model calls of a session are read as the session is: another user does not find them, its owner and the
 * system do, and deleting them needs what deleting the session needs.
 */
class AccessCheckedLlmCallTraceRepositoryTest {

    private static final Namespace TEST = new Namespace("test");
    private static final UserId BEN = UserId.of("ben");
    private static final TurnId TURN = TurnId.of("turn-1");

    private final ScopeSupplier scope = ScopeSupplier.withHome(TEST);
    private final SessionRepository sessions = new InMemorySessionRepository(scope);
    private final LlmCallTraceRepository raw = new InMemoryLlmCallTraceRepository(0, scope);
    private final LlmCallTraceRepository checked = new AccessCheckedLlmCallTraceRepository(raw,
            new SessionGuard(new RuleGuard(scope), sessions::findById));

    private SessionId adasSessionWithACall() {
        SessionId id = SessionId.random();
        sessions.insert(new Session(id, OWNER, Optional.empty(), AgentDefinition.of("helper", "any"), Map.of(),
                Instant.parse("2026-11-01T00:00:00Z")));
        raw.save(trace("call-1", id));
        return id;
    }

    private static LlmCallTrace trace(String id, SessionId session) {
        return new LlmCallTrace(TraceId.of(id), new TraceContext(session, TURN, null, 0, "helper"),
                Instant.parse("2026-11-01T00:00:01Z"), 1200, "default", "any", 100, 20, 0, 0, "STOP", "{}",
                List.of(), null, null, null);
    }

    private <T> T as(UserId user, Callable<T> body) throws Exception {
        return scope.callIn(Scope.of(TEST, user), body);
    }

    @Test
    void another_user_finds_no_call_of_a_session_they_may_not_read_and_deletes_none() throws Exception {
        SessionId adas = adasSessionWithACall();

        assertThatThrownBy(() -> as(BEN, () -> checked.findBySession(adas))).isInstanceOf(NotFoundException.class)
                .isNotInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> checked.findHeadersBySession(adas)))
                .isInstanceOf(NotFoundException.class);
        assertThat(as(BEN, () -> checked.findById(TraceId.of("call-1")))).isEmpty();
        assertThat(as(BEN, () -> checked.findByTurn(TURN))).isEmpty();
        assertThat(as(BEN, () -> checked.findDescendants(TURN))).isEmpty();
        assertThatThrownBy(() -> as(BEN, () -> {
            checked.deleteBySession(adas);
            return null;
        })).isInstanceOf(NotFoundException.class);
        assertThat(raw.findBySession(adas)).as("nothing deleted").hasSize(1);
    }

    @Test
    void the_owner_and_the_system_read_and_delete_the_calls() throws Exception {
        SessionId adas = adasSessionWithACall();

        assertThat(as(OWNER, () -> checked.findBySession(adas))).hasSize(1);
        assertThat(as(OWNER, () -> checked.findById(TraceId.of("call-1")))).isPresent();
        assertThat(as(OWNER, () -> checked.findByTurn(TURN))).hasSize(1);
        assertThat(checked.findHeadersBySession(adas)).as("the system").hasSize(1);
        checked.deleteBySession(adas);
        assertThat(raw.findBySession(adas)).isEmpty();
    }

    @Test
    void the_overseer_reads_and_deletes_the_calls_and_anyone_writes_a_call() throws Exception {
        SessionId adas = adasSessionWithACall();

        as(BEN, () -> {
            checked.save(trace("call-2", adas));
            return null;
        });
        assertThat(as(OVERSEER, () -> checked.findBySession(adas))).hasSize(2);
        as(OVERSEER, () -> {
            checked.deleteBySession(adas);
            return null;
        });
        assertThat(raw.findBySession(adas)).isEmpty();
    }

    private DefaultPluginRegistry registry(AccessGuard guard) {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.provide(SessionRepository.class, () -> sessions);
        registry.provide(LlmCallTraceRepository.class, () -> raw);
        registry.add(new LlmCallTracePlugin());
        if (guard != null) {
            registry.provide(AccessGuard.class, () -> guard);
            AccessCheck.install(registry);
        }
        return registry;
    }

    @Test
    void the_registry_hands_out_the_checked_calls_with_access_and_the_plain_ones_without() throws Exception {
        DefaultPluginRegistry withAccess = registry(new RuleGuard(scope));
        SessionId adas = adasSessionWithACall();

        assertThat(withAccess.get(LlmCallTraceRepository.class)).isInstanceOf(AccessCheckedLlmCallTraceRepository.class);
        assertThat(registry(null).get(LlmCallTraceRepository.class))
                .isNotInstanceOf(AccessCheckedLlmCallTraceRepository.class);
        assertThat(as(BEN, () -> withAccess.get(LlmCallTraceRepository.class).findById(TraceId.of("call-1"))))
                .isEmpty();
        assertThat(as(BEN, () -> registry(null).get(LlmCallTraceRepository.class).findById(TraceId.of("call-1"))))
                .as("no access plugin, no check").isPresent();
    }
}
