package ai.mindconnect.agent.management.port.in;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.Facade;

/**
 * The {@link ManagementRuntime} that runs in the process and owns the installation. Its services act for
 * whoever is bound on the calling thread ({@link #scopeSupplier()}), or for its home scope where nobody
 * is; {@link #in} hands out a view that acts for one fixed scope on any thread. Closing it closes the
 * installation.
 */
@Facade
public interface LocalManagementRuntime extends ManagementRuntime {

    /**
     * Starts an installation that was installed and not started, in its own namespace: as
     * {@code SessionRuntime.start()}, each namespace's data migrated before it is used. Once; again does
     * nothing.
     */
    void start();

    /**
     * Who acts on the calling thread, and how a body is run as someone else
     * ({@link ScopeSupplier#runIn}, {@link ScopeSupplier#callIn}): the one supplier
     * the runtime and its plugins read. For whoever binds; a client that only asks who acts asks {@link #scope()}.
     */
    ScopeSupplier scopeSupplier();

    /**
     * This runtime acting for {@code scope} on whatever thread it is called: every service it hands out
     * binds the scope around each call. Closing the view closes nothing.
     *
     * @throws IllegalStateException if the runtime is fixed to another namespace
     */
    ManagementRuntime in(Scope scope);
}
