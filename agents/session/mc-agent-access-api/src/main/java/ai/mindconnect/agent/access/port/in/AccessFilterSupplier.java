package ai.mindconnect.agent.access.port.in;

import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;

/**
 * Which resources of a kind the current scope may reach, for a store to put into its list query: the
 * policy's {@link AccessPolicy#filterFor} for the scope's principal. A store takes it as it takes the
 * {@code ScopeSupplier}; {@link #ALL} where no policy is installed.
 */
@FunctionalInterface
public interface AccessFilterSupplier {

    /** Every resource: for a runtime without an access policy. */
    AccessFilterSupplier ALL = (action, type) -> AccessFilter.all();

    AccessFilter filterFor(AccessAction action, Class<? extends AccessResource> type);

    /**
     * The one {@code installed} finds at each call, {@link #ALL} while there is none: for a store made before
     * the policy is, as a plugin's store is from the registry ({@code () -> registry.find(AccessFilterSupplier.class)}).
     */
    static AccessFilterSupplier installed(Supplier<Optional<AccessFilterSupplier>> installed) {
        return (action, type) -> installed.get().orElse(ALL).filterFor(action, type);
    }
}
