package ai.mindconnect.namespace.access.check;

import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.namespace.domain.AccessGrant;

/**
 * One write of a definition — an agent, a skill, an LLM config, a workflow, a vector store — as every
 * access-checked store does it, in one call: {@link AccessAction#MANAGE} is required on the definition as it is
 * stored, or as it is given where it is new, a rename under both names, before the write; after it the
 * {@link AccessGrantFollower} is told of a rename or a delete, so that the grants on the definition's name go
 * with it, and the change is reported to the audit ({@link AccessGrantFollower#onChanged}). A refused write throws
 * {@link AccessDeniedException} and writes nothing.
 */
final class DefinitionWrite {

    private final AccessGuard guard;
    private final AccessGrantFollower follower;

    DefinitionWrite(AccessGuard guard, AccessGrantFollower follower) {
        this.guard = Objects.requireNonNull(guard, "guard");
        this.follower = Objects.requireNonNull(follower, "follower");
    }

    /**
     * Saves {@code given}: one that is {@code stored} may be changed by who manages it as stored — and renamed by
     * who manages it under the new name too — a new one by who manages it as given.
     */
    <T> T save(Optional<? extends AccessResource> stored, AccessResource given, Supplier<T> write) {
        stored.ifPresent(this::manage);
        if (stored.isEmpty() || !Objects.equals(AccessGrant.nameOf(stored.get()), AccessGrant.nameOf(given))) {
            manage(given);
        }
        T saved = write.get();
        told(stored, given);
        return saved;
    }

    /** As {@link #save(Optional, AccessResource, Supplier)}, for a write that returns nothing. */
    void save(Optional<? extends AccessResource> stored, AccessResource given, Runnable write) {
        save(stored, given, () -> {
            write.run();
            return given;
        });
    }

    /**
     * Changes a stored definition into what {@code write} returns, which only the write knows; where none is
     * stored, the write itself refuses, as it does for everybody.
     */
    <T> T update(Optional<? extends AccessResource> stored, Supplier<T> write,
                 Function<? super T, ? extends AccessResource> resource) {
        stored.ifPresent(this::manage);
        T saved = write.get();
        told(stored, resource.apply(saved));
        return saved;
    }

    /** Copies a stored definition, which takes managing it; where none is stored, the write refuses. */
    <T> T copy(Optional<? extends AccessResource> source, Supplier<T> write,
               Function<? super T, ? extends AccessResource> resource) {
        source.ifPresent(this::manage);
        T copy = write.get();
        follower.onChanged(resource.apply(copy), "created as a copy of " + source.map(AccessGrant::nameOf).orElse("?"));
        return copy;
    }

    /** Deletes a stored definition; where none is stored, there is nothing to ask and nothing to tell. */
    void delete(Optional<? extends AccessResource> stored, Runnable write) {
        stored.ifPresent(this::manage);
        write.run();
        stored.ifPresent(this::deleted);
    }

    /**
     * Deletes {@code what} by its name, asking before the store is asked whether it holds one, so that the
     * answer tells nothing of what exists; told only where the write deleted one.
     */
    boolean delete(AccessResource what, BooleanSupplier write) {
        manage(what);
        boolean deleted = write.getAsBoolean();
        if (deleted) {
            deleted(what);
        }
        return deleted;
    }

    /** Writes what belongs to {@code owner}, such as an LLM config's prices, which takes managing the owner. */
    void part(AccessResource owner, String change, Runnable write) {
        manage(owner);
        write.run();
        follower.onChanged(owner, change);
    }

    /** @throws AccessDeniedException unless whoever the work runs for may manage {@code what} */
    void manage(AccessResource what) {
        guard.require(AccessAction.MANAGE, what);
    }

    private void told(Optional<? extends AccessResource> stored, AccessResource saved) {
        if (stored.isEmpty()) {
            follower.onChanged(saved, "created");
            return;
        }
        String before = AccessGrant.nameOf(stored.get());
        if (Objects.equals(before, AccessGrant.nameOf(saved))) {
            follower.onChanged(saved, "changed");
            return;
        }
        follower.onRenamed(stored.get(), saved);
        follower.onChanged(saved, "renamed from " + before);
    }

    private void deleted(AccessResource what) {
        follower.onDeleted(what);
        follower.onChanged(what, "deleted");
    }
}
