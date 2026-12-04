package ai.mindconnect.adminui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.port.in.SessionService;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * A session service that knows a few sessions and what they used together with their child
 * sessions: the usage is counted by the runtime, the screens only ask. Everything else the port
 * offers fails, so a test notices when more is asked than it set up.
 */
public final class SessionServiceStub {

    private final Map<SessionId, SessionUsage> withChildren = new HashMap<>();

    /** A session that used {@code withChildren} together with the sessions under it. */
    public SessionServiceStub session(SessionId id, SessionUsage withChildren) {
        this.withChildren.put(id, withChildren);
        return this;
    }

    public SessionService service() {
        return (SessionService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SessionService.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "findSession" -> withChildren.containsKey((SessionId) args[0])
                            ? Optional.of(new Session((SessionId) args[0], UserId.of("u"), Optional.empty(), null,
                                    Map.of(), Instant.EPOCH))
                            : Optional.empty();
                    case "getUsageIncludingChildSessions" -> withChildren.get((SessionId) args[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
