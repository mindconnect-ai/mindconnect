package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.endpoint.UiSession;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.Session;

import java.util.function.Supplier;

/**
 * The Vert.x session behind {@link UiSession}. The context is asked for it only when a value is
 * read or kept: the session handler is lazy, so a call that keeps no state sets no cookie.
 */
record VertxUiSession(RoutingContext context) implements UiSession {

    @Override
    public <T> T get(String key, Supplier<T> create) {
        Session session = context.session();
        synchronized (session) {
            T value = session.get(key);
            if (value == null) {
                value = create.get();
                session.put(key, value);
            }
            return value;
        }
    }

    @Override
    public <T> T get(String key) {
        return context.session().get(key);
    }

    @Override
    public void remove(String key) {
        context.session().remove(key);
    }

    @Override
    public void put(String key, Object value) {
        Session session = context.session();
        if (value == null) session.remove(key);
        else session.put(key, value);
    }
}
