package ai.mindconnect.agent.admin;

import java.lang.reflect.Proxy;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.port.in.DefaultManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A management runtime over a plugin registry, for a test of a UI service that asks the runtime: each named
 * service is the registry's of its type, the access guard allows everything where the registry has none, the
 * scope supplier is the registry's or a local one, an existing session opens as a handle on this runtime, and
 * every view of it is itself. Opening new sessions is not offered.
 */
public final class RegistryRuntime {

    private static final AccessGuard ALLOWING = new AccessGuard() {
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

    private RegistryRuntime() {
    }

    /** As the access plugin answers for a session: its owner reads and writes it, nobody else, and nothing else. */
    public static AccessGuard ownerWrites() {
        return new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return false;
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return what instanceof AccessResource.Session session && user != null && user.equals(session.owner());
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
                throw new UnsupportedOperationException();
            }
        };
    }

    /** A runtime over an empty registry: it finds no service. */
    public static LocalManagementRuntime empty() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.start();
        return over(registry);
    }

    /** A runtime that finds {@code service} as its {@code type}, and nothing else. */
    public static <T> LocalManagementRuntime offering(Class<T> type, T service) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(type, () -> service);
        registry.start();
        return over(registry);
    }

    public static LocalManagementRuntime over(PluginRegistry registry) {
        ScopeSupplier local = ScopeSupplier.local();
        Object[] self = new Object[1];
        self[0] = Proxy.newProxyInstance(RegistryRuntime.class.getClassLoader(),
                new Class<?>[] {LocalManagementRuntime.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "get":
                            return registry.get((Class<?>) args[0]);
                        case "find":
                            return registry.find((Class<?>) args[0]);
                        case "scopeSupplier":
                            return registry.find(ScopeSupplier.class).orElse(local);
                        case "scope":
                            return registry.find(ScopeSupplier.class).orElse(local).get();
                        case "accessGuard":
                            return registry.find(AccessGuard.class).orElse(ALLOWING);
                        case "openExistingSession":
                            SessionId id = (SessionId) args[0];
                            return registry.get(SessionManagement.class).findSession(id)
                                    .map(session -> new DefaultManagedSessionHandle(
                                            (LocalManagementRuntime) self[0], id));
                        case "in":
                            return self[0];
                        case "close":
                            return null;
                        case "toString":
                            return "RegistryRuntime";
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "equals":
                            return proxy == args[0];
                        default:
                            if (method.getParameterCount() == 0 && !method.getReturnType().equals(Optional.class)) {
                                return registry.get(method.getReturnType());
                            }
                            throw new UnsupportedOperationException(method.getName());
                    }
                });
        return (LocalManagementRuntime) self[0];
    }
}
