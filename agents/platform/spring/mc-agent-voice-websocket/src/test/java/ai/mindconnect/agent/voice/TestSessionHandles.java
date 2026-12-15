package ai.mindconnect.agent.voice;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.builder.RuntimeSessionHandle;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The session handles a voice test's conversation and turn work on: the runtime's own handle over the turn
 * service the test puts in its registry, and a management runtime that opens it in any scope. Only what a
 * session handle offers is answered; anything else is a mistake of the test.
 */
final class TestSessionHandles {

    private static final RuntimeSessionHandle.Owner NOBODY_HOLDS = new RuntimeSessionHandle.Owner() {
        @Override
        public void hold(SessionHandle handle) {
        }

        @Override
        public void letGo(SessionHandle handle) {
        }

        @Override
        public boolean isClosed() {
            return false;
        }
    };

    private TestSessionHandles() {
    }

    /** The session {@code sessionId} over the registry's turn service, and its session service where it has one. */
    static SessionHandle handle(PluginRegistry registry, SessionId sessionId) {
        SessionService sessions = registry.find(SessionService.class).orElseGet(TestSessionHandles::noSessionAbove);
        return new RuntimeSessionHandle(sessions, registry.get(TurnService.class), sessionId, spec -> {
            throw new UnsupportedOperationException("fork");
        }, NOBODY_HOLDS);
    }

    /**
     * A management runtime that opens every session as {@link #handle}, in whatever scope it is asked in. It finds
     * sessions in the registry's session management, or finds every session where the registry has none; its guard is
     * the registry's, or one that lets everybody talk in every session.
     */
    static ManagementRuntime runtime(PluginRegistry registry) {
        return only(ManagementRuntime.class, (method, args) -> switch (method.getName()) {
            case "openExistingSession" -> Optional.of(managed(handle(registry, (SessionId) args[0])));
            case "sessionManagement" -> registry.find(SessionManagement.class).orElseGet(TestSessionHandles::everySession);
            case "accessGuard" -> registry.find(AccessGuard.class).orElse(EVERYBODY_TALKS);
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private static final AccessGuard EVERYBODY_TALKS = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return true;
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return true;
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
        }
    };

    /** A session management that finds a chat under every id. */
    private static SessionManagement everySession() {
        return only(SessionManagement.class, (method, args) -> switch (method.getName()) {
            case "findSession" -> Optional.of(new ManagedSession((SessionId) args[0], null, Optional.empty(),
                    Optional.empty(), Optional.empty(), ManagedSession.CHAT, SessionStatus.IDLE,
                    SessionDirectories.NONE, Instant.EPOCH, Map.of()));
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private static ManagedSessionHandle managed(SessionHandle handle) {
        return only(ManagedSessionHandle.class, (method, args) -> {
            if (!method.getDeclaringClass().isInstance(handle)) {
                throw new UnsupportedOperationException(method.getName());
            }
            try {
                return method.invoke(handle, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    /** A session service that knows no session: every turn the tests tell is one of the conversation's own session. */
    private static SessionService noSessionAbove() {
        return only(SessionService.class, (method, args) -> switch (method.getName()) {
            case "findSession" -> Optional.empty();
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private interface Answer {
        Object answer(Method method, Object[] args) throws Throwable;
    }

    private static <T> T only(Class<T> type, Answer answer) {
        return type.cast(Proxy.newProxyInstance(TestSessionHandles.class.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> type.getSimpleName() + " of the test";
                        };
                    }
                    return answer.answer(method, args);
                }));
    }
}
