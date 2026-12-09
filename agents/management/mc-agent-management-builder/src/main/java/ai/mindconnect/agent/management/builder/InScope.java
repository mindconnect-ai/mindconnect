package ai.mindconnect.agent.management.builder;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;

/**
 * A service that does every call in one scope, whichever thread calls: each call — a default method
 * of the interface too — is passed on to the service in that scope, as the scope supplier binds it. A
 * supplier fixed to one scope binds nothing and the call runs as it is. {@code equals} and
 * {@code hashCode} are the wrapper's own, by identity; {@code toString} names the scope and the service.
 */
final class InScope {

    private InScope() {
    }

    static <T> T of(Class<T> type, T service, ScopeSupplier scopeSupplier, Scope scope) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> {
                    // Object's methods are the wrapper's own: it is itself, not the service it wraps.
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "equals" -> proxy == args[0];
                            case "hashCode" -> System.identityHashCode(proxy);
                            default -> "InScope(" + scope + ", " + service + ")";
                        };
                    }
                    try {
                        return scopeSupplier.callIn(scope, () -> method.invoke(service, args));
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                }));
    }
}
