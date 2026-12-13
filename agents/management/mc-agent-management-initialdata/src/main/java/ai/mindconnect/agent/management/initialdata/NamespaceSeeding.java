package ai.mindconnect.agent.management.initialdata;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.NamespaceFirstUse;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Supplier;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;

/**
 * Gives every namespace the bundled content it should have — the first time
 * the namespace is used after start, once per namespace and process.
 *
 * <p>The seam is the {@link ThreadBoundScopeSupplier}: every entry point binds the
 * namespace it works in there, so the first binding of a namespace runs the
 * {@link NamespaceSeeder} in it before the work that bound it; every later one
 * costs a set lookup.
 *
 * <p>A switch on the Extensions screen can make content due that was not:
 * {@link #extensionsChanged()} runs the seeder in the namespace at hand right
 * away and lets every other namespace run it again on its next use — a
 * brand's decision reaches all of the brand's namespaces that way.
 *
 * <p>The seeding runs as the installation, not as whoever's request got there
 * first: the namespace stays bound, the user is taken off for its duration.
 * A plain user's request is as good a first use as an admin's, and the write
 * guard lets work with nobody behind it through.
 *
 * <p>Only namespaces that exist are seeded: a queued task of a namespace that
 * was deleted meanwhile must not bring its agents back.
 */
public class NamespaceSeeding {

    private static final Logger log = LoggerFactory.getLogger(NamespaceSeeding.class);

    private final NamespaceSeeder seeder;
    private final Supplier<Optional<ScopeSupplier>> scope;
    private final Supplier<Optional<NamespaceService>> namespaces;
    private final NamespaceFirstUse firstUse = new NamespaceFirstUse("Seeding", this::seed);
    /**
     * Namespaces bound while they did not exist: a request that outlives a
     * delete binds the namespace once more. That is no first use — the
     * namespace created under the name next would otherwise count as seeded.
     */
    private final Set<Namespace> missing = ConcurrentHashMap.newKeySet();
    /** What the seeder did on this thread — for {@link #extensionsChanged()} to report. */
    private final ThreadLocal<NamespaceSeeder.Report> ranHere = new ThreadLocal<>();

    public NamespaceSeeding(NamespaceSeeder seeder, Supplier<Optional<ScopeSupplier>> scope,
                            Supplier<Optional<NamespaceService>> namespaces) {
        this.seeder = seeder;
        this.scope = scope;
        this.namespaces = namespaces;
    }

    /**
     * Hooks into the scope, so a namespace's first binding seeds it. Called once everything is built — a binding
     * before would find repositories half built.
     */
    public void seedOnFirstUse() {
        if (scope.get().orElse(null) instanceof ThreadBoundScopeSupplier bound) {
            // As the system: the user whose request entered the namespace first must not narrow what is seeded.
            bound.onBind(entered -> bound.runIn(Scope.of(entered.namespace()), () -> ensure(entered.namespace())));
        }
    }

    /**
     * Seeds {@code namespace} unless that happened already in this process. The
     * caller has it bound — the start-up loader for the start-up namespace, a
     * host with a fixed scope for its one namespace.
     */
    public void ensure(Namespace namespace) {
        try {
            firstUse.ensure(namespace);
            if (missing.remove(namespace)) {
                firstUse.forget(namespace);
            }
        } finally {
            ranHere.remove();
        }
    }

    /**
     * The namespace was deleted: one created under its name later is a new
     * namespace, and is seeded on its first use like any other.
     */
    public void deleted(Namespace namespace) {
        firstUse.forget(namespace);
    }

    /**
     * An extension was switched (on, off, back to default, for the namespace
     * or the brand): seeds the namespace at hand now, and every other one on its
     * next use.
     *
     * @return what the run in the namespace at hand installed; empty without a bound namespace
     */
    public Optional<NamespaceSeeder.Report> extensionsChanged() {
        ScopeSupplier current = scope.get().orElse(null);
        if (current == null) return Optional.empty();
        Namespace namespace;
        try {
            namespace = current.namespace();
        } catch (IllegalStateException unbound) {
            return Optional.empty();
        }
        firstUse.forgetAll();
        try {
            firstUse.ensure(namespace);
            return Optional.ofNullable(ranHere.get());
        } finally {
            ranHere.remove();
        }
    }

    private void seed(Namespace namespace) {
        NamespaceService service = namespaces.get().orElse(null);
        if (service != null && service.findNamespace(namespace).isEmpty()) {
            log.debug("Namespace '{}' does not exist (any more) — nothing to seed", namespace.value());
            missing.add(namespace);
            return;
        }
        ScopeSupplier current = scope.get().orElse(null);
        // As the system. Same namespace: no new entry, so this does not trigger the seeding again.
        ranHere.set(current instanceof ThreadBoundScopeSupplier bound
                ? bound.runIn(Scope.of(namespace), () -> seeder.installMissing(namespace))
                : current != null ? current.callAsSystem(() -> seeder.installMissing(namespace))
                : seeder.installMissing(namespace));
    }
}
