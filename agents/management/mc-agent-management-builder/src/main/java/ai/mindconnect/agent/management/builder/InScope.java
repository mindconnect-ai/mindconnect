package ai.mindconnect.agent.management.builder;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;

/**
 * A service that does every call in one scope, whichever thread calls: each call — a default method
 * of the interface too — is passed on to the service in that scope, as the scope supplier binds it. A
 * supplier fixed to one scope binds nothing and the call runs as it is.
 */
final class InScope {

    private InScope() {
    }

    static <T> T of(Class<T> type, T service, ScopeSupplier scopeSupplier, Scope scope) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> {
                    try {
                        return scopeSupplier.callIn(scope, () -> method.invoke(service, args));
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                }));
    }
}
