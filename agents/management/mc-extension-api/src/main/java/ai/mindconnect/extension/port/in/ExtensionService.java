package ai.mindconnect.extension.port.in;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.extension.domain.BrandActivation;
import ai.mindconnect.extension.domain.Extension;
import ai.mindconnect.extension.domain.ExtensionActivation;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.domain.ExtensionRegistry;
import ai.mindconnect.extension.domain.NamePattern;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What the host asks about extensions in the namespace at hand: which are
 * there, which are on, and what a switched-off one takes with it.
 *
 * <p>Five levels decide, in this order of precedence:
 * <ol>
 *   <li><b>the operator</b> — an extension named in
 *       {@code mindconnect.extensions.disabled} is off everywhere, and nobody
 *       below can switch it on;</li>
 *   <li><b>the brand</b>, when its decision is <em>locked</em> — holds in every
 *       namespace of the brand, whatever the namespace said;</li>
 *   <li><b>the namespace</b> — its own decision;</li>
 *   <li><b>the brand</b>, unlocked — what the brand's namespaces have unless
 *       they decided for themselves;</li>
 *   <li><b>the manifest</b> — {@code enabledByDefault}.</li>
 * </ol>
 * The namespace repository is the namespace's — routed above this service —
 * and the brand is looked up per call, so nothing here names either.
 *
 * <p>Switching is an admin's act; whether the caller is one is settled at the
 * door (the access interceptor of the admin UI), like for every other admin
 * screen. Deciding for a brand is done from the brand's own namespace.
 */
public interface ExtensionService {

    /** Where the state of an extension in this namespace comes from. */
    enum Origin {
        /** Off by {@code mindconnect.extensions.disabled}; nothing below can change it. */
        OPERATOR,
        /** The brand decided and locked it; the namespace cannot override. */
        BRAND_LOCKED,
        /** The namespace decided for itself. */
        NAMESPACE,
        /** The brand decided; the namespace could still override. */
        BRAND,
        /** Nobody decided; the manifest's default holds. */
        DEFAULT
    }

    /**
     * One extension as it stands in the namespace: the manifest, the
     * effective state and where it comes from, and the decisions on the
     * way there — the namespace's and the brand's, if any were taken.
     */
    record Status(Extension extension, boolean enabled, Origin origin,
                         Optional<ExtensionActivation> decision, Optional<BrandActivation> brandDecision,
                         Optional<String> brand) {

        public Status {
            Objects.requireNonNull(extension, "extension");
            origin = origin == null ? Origin.DEFAULT : origin;
            decision = decision == null ? Optional.empty() : decision;
            brandDecision = brandDecision == null ? Optional.empty() : brandDecision;
            brand = brand == null ? Optional.empty() : brand;
        }

        /** A status without brand or operator: the namespace decided, or the manifest holds. */
        public Status(Extension extension, boolean enabled, Optional<ExtensionActivation> decision) {
            this(extension, enabled, decision != null && decision.isPresent() ? Origin.NAMESPACE : Origin.DEFAULT,
                    decision, Optional.empty(), Optional.empty());
        }

        public ExtensionId id() {
            return extension.id();
        }

        public ExtensionManifest manifest() {
            return extension.manifest();
        }

        /** Whether this is what the manifest says rather than what anybody decided. */
        public boolean isDefault() {
            return origin == Origin.DEFAULT;
        }

        /** Whether an admin of this namespace can change the state here — not against the operator or a locked brand. */
        public boolean canDecideHere() {
            return origin != Origin.OPERATOR && origin != Origin.BRAND_LOCKED;
        }
    }

    /** {@link #hiddenToolPatterns()}, from statuses already listed. */
    static Set<String> hiddenToolPatterns(List<Status> statuses) {
        Set<String> patterns = new LinkedHashSet<>();
        for (Status status : statuses) {
            if (!status.enabled()) patterns.addAll(status.manifest().contributes().tools().names());
        }
        return patterns;
    }

    /** Whether a tool name matches any of the patterns — {@link #hiddenToolPatterns()} resolved once by the caller. */
    static boolean hidden(Set<String> patterns, String toolName) {
        if (toolName == null) return false;
        for (String pattern : patterns) {
            if (NamePattern.matches(pattern, toolName)) return true;
        }
        return false;
    }

    /** {@link #hiddenMenuEntries()}, from statuses already listed. */
    static Set<String> hiddenMenuEntries(List<Status> statuses) {
        Set<String> ids = new LinkedHashSet<>();
        for (Status status : statuses) {
            if (status.enabled()) continue;
            for (ExtensionManifest.Ui.MenuEntry entry : status.manifest().contributes().ui().menu()) {
                ids.add(entry.id());
            }
        }
        return ids;
    }

    ExtensionRegistry registry();

    /** The brand the current namespace belongs to, if it belongs to one. */
    Optional<String> currentBrand();

    /** Every extension found, with its state in the current namespace. */
    List<Status> list();

    Optional<Status> find(ExtensionId id);

    /** Switches the extension on for the current namespace. */
    void enable(ExtensionId id, UserId by);

    /** Switches the extension off for the current namespace. */
    void disable(ExtensionId id, UserId by);

    /** Forgets the namespace's decision: the extension is back to the brand's, or the manifest's. */
    void reset(ExtensionId id);

    /**
     * Decides for the whole brand the current namespace belongs to. {@code locked}
     * takes the namespaces' own say away.
     */
    void decideForBrand(ExtensionId id, boolean enabled, boolean locked, UserId by);

    /** Locks or unlocks the brand's decision; without a decision, the manifest's default is what gets locked. */
    void lockForBrand(ExtensionId id, boolean locked, UserId by);

    /** Forgets the brand's decision. */
    void resetBrand(ExtensionId id);

    /**
     * The extension whose manifest names a route covering the path, with its
     * state in the current namespace — for the host to refuse its routes,
     * screens and API alike, where the extension is off.
     */
    Optional<Status> routeOwner(String requestPath);

    /**
     * The same for a screen only: the owner of a route covering the path that
     * is not an API route ({@link ExtensionManifest.Ui.Route#isApi}) — what
     * the host wraps in the admin layout. An {@code /api/<id>/} route answers
     * its JSON as it is.
     */
    Optional<Status> pageOwner(String requestPath);

    /**
     * Whether a plain user of the current namespace may open the path: an
     * extension that is on here names a route for it, and the most specific
     * such route names {@code USER}. Every other path is left to the host's
     * own rules.
     */
    boolean opensToUsers(String requestPath);

    /**
     * The tool-name patterns ({@code acme_*}) of every extension that is off
     * in the current namespace — one pass over the stores, for callers that
     * have many names to check. A name no extension claims is nobody's to hide.
     */
    Set<String> hiddenToolPatterns();

    /**
     * The ids of every sidebar entry the manifests declare under
     * {@code contributes.ui.menu} for an extension that is off in the current
     * namespace.
     */
    Set<String> hiddenMenuEntries();
}
