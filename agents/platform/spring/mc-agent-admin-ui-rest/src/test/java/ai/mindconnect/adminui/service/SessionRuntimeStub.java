package ai.mindconnect.adminui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * A session runtime that knows a few sessions and what they used, on their own and with their
 * child sessions: the usage is counted by the runtime, the screens only ask. Everything else
 * the port offers fails, so a test notices when more is asked than it set up.
 */
public final class SessionRuntimeStub {

    private final Map<SessionId, SessionUsage> own = new HashMap<>();
    private final Map<SessionId, SessionUsage> withChildren = new HashMap<>();

    /** A session that used {@code own} itself and {@code withChildren} together with the sessions under it. */
    public SessionRuntimeStub session(SessionId id, SessionUsage own, SessionUsage withChildren) {
        this.own.put(id, own);
        this.withChildren.put(id, withChildren);
        return this;
    }

    public SessionRuntime runtime() {
        SessionService service = (SessionService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SessionService.class}, (proxy, method, args) -> {
                    if (method.getName().equals("find")) {
                        SessionId id = (SessionId) args[0];
                        return own.containsKey(id)
                                ? Optional.of(new Session(id, UserId.of("u"), Optional.empty(), null, Map.of(), Instant.EPOCH))
                                : Optional.empty();
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        return (SessionRuntime) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SessionRuntime.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "sessionService" -> service;
                    case "usage" -> own.get((SessionId) args[0]);
                    case "usageIncludingChildSessions" -> withChildren.get((SessionId) args[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
