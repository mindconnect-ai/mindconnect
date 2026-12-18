package ai.mindconnect.extension.service;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.extension.domain.BrandActivation;
import ai.mindconnect.extension.domain.Extension;
import ai.mindconnect.extension.domain.ExtensionActivation;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.domain.ExtensionRegistry;
import ai.mindconnect.extension.domain.NamePattern;
import ai.mindconnect.extension.port.out.BrandActivationRepository;
import ai.mindconnect.extension.port.out.ExtensionActivationRepository;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/** Decides an extension's state in the current namespace from the operator's list, the brand, the namespace and the manifest. */
public class DefaultExtensionService implements ExtensionService {

    /** Why a decision for a brand is refused outside the brand's own namespace. */
    public static final String NOT_IN_BRAND_NAMESPACE = "Deciding for a brand is done from the brand's own namespace.";

    private final ExtensionRegistry registry;
    private final ExtensionActivationRepository extensionActivationRepository;
    private final BrandActivationRepository brandActivationRepository;
    private final Supplier<Optional<String>> currentBrand;
    private final Supplier<Namespace> currentNamespace;
    private final Set<String> disabledByOperator;

    /** A host without brands and without an operator's list. */
    @TestOnly
    public DefaultExtensionService(ExtensionRegistry registry, ExtensionActivationRepository extensionActivationRepository) {
        this(registry, extensionActivationRepository, BrandActivationRepository.none(), Optional::empty,
                () -> Namespace.DEFAULT, Set.of());
    }

    /**
     * @param registry           the manifests found at start
     * @param extensionActivationRepository        the namespace's decisions, routed by the current scope
     * @param brandActivationRepository             the brands' decisions, installation-wide
     * @param currentBrand       the brand the current namespace belongs to, if any — asked per call
     * @param currentNamespace   the namespace at hand — asked per call, as the brand is
     * @param disabledByOperator extension ids the operator switched off everywhere
     */
    public DefaultExtensionService(ExtensionRegistry registry, ExtensionActivationRepository extensionActivationRepository,
                            BrandActivationRepository brandActivationRepository, Supplier<Optional<String>> currentBrand,
                            Supplier<Namespace> currentNamespace, Set<String> disabledByOperator) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.extensionActivationRepository = Objects.requireNonNull(extensionActivationRepository, "extensionActivationRepository");
        this.brandActivationRepository = Objects.requireNonNull(brandActivationRepository, "brandActivationRepository");
        this.currentBrand = Objects.requireNonNull(currentBrand, "currentBrand");
        this.currentNamespace = Objects.requireNonNull(currentNamespace, "currentNamespace");
        this.disabledByOperator = disabledByOperator == null ? Set.of() : Set.copyOf(disabledByOperator);
    }

    @Override
    public ExtensionRegistry registry() {
        return registry;
    }

    @Override
    public Optional<String> currentBrand() {
        return currentBrand.get();
    }

    @Override
    public boolean inBrandNamespace() {
        return brandOfThisNamespace().isPresent();
    }

    @Override
    public List<Status> list() {
        Optional<String> brand = currentBrand.get();
        List<Status> statuses = new ArrayList<>();
        for (Extension extension : registry.all()) {
            statuses.add(status(extension, brand));
        }
        return statuses;
    }

    @Override
    public Optional<Status> find(ExtensionId id) {
        return registry.find(id).map(extension -> status(extension, currentBrand.get()));
    }

    private Status status(Extension extension, Optional<String> brand) {
        ExtensionId id = extension.id();
        Optional<ExtensionActivation> decision = extensionActivationRepository.findById(id);
        Optional<BrandActivation> brandDecision = brand.flatMap(b -> brandActivationRepository.findById(b, id));
        boolean enabled;
        Origin origin;
        if (disabledByOperator.contains(id.value())) {
            enabled = false;
            origin = Origin.OPERATOR;
        } else if (brandDecision.isPresent() && brandDecision.get().locked()) {
            enabled = brandDecision.get().enabled();
            origin = Origin.BRAND_LOCKED;
        } else if (decision.isPresent()) {
            enabled = decision.get().enabled();
            origin = Origin.NAMESPACE;
        } else if (brandDecision.isPresent()) {
            enabled = brandDecision.get().enabled();
            origin = Origin.BRAND;
        } else {
            enabled = extension.manifest().isEnabledByDefault();
            origin = Origin.DEFAULT;
        }
        return new Status(extension, enabled, origin, decision, brandDecision, brand);
    }

    /** Whether the extension is on in the current namespace; an unknown id is off. */
    @TestOnly
    public boolean isEnabled(ExtensionId id) {
        return find(id).map(Status::enabled).orElse(false);
    }

    @Override
    public void enable(ExtensionId id, UserId by) {
        decide(id, true, by);
    }

    @Override
    public void disable(ExtensionId id, UserId by) {
        decide(id, false, by);
    }

    @Override
    public void reset(ExtensionId id) {
        require(id);
        extensionActivationRepository.deleteById(id);
    }

    private void decide(ExtensionId id, boolean enabled, UserId by) {
        Status status = find(id).orElseThrow(() -> new IllegalArgumentException("No such extension: " + id));
        if (!status.canDecideHere()) {
            throw new IllegalStateException(status.origin() == Origin.OPERATOR
                    ? "'" + status.manifest().name() + "' is switched off by the operator (mindconnect.extensions.disabled)"
                    : "'" + status.manifest().name() + "' is decided and locked for the brand " + status.brand().orElse(""));
        }
        extensionActivationRepository.save(ExtensionActivation.of(id, enabled, by));
    }

    @Override
    public void decideForBrand(ExtensionId id, boolean enabled, boolean locked, UserId by) {
        String brand = requireBrand();
        require(id);
        brandActivationRepository.save(BrandActivation.of(brand, id, enabled, locked, by));
    }

    @Override
    public void lockForBrand(ExtensionId id, boolean locked, UserId by) {
        String brand = requireBrand();
        Extension extension = require(id);
        BrandActivation current = brandActivationRepository.findById(brand, id)
                .orElseGet(() -> BrandActivation.of(brand, id, extension.manifest().isEnabledByDefault(), false, by));
        brandActivationRepository.save(current.withLocked(locked, by));
    }

    @Override
    public void resetBrand(ExtensionId id) {
        String brand = requireBrand();
        require(id);
        brandActivationRepository.deleteById(brand, id);
    }

    /** The brand, where the namespace at hand is its own: the one whose id is the brand. */
    private Optional<String> brandOfThisNamespace() {
        return currentBrand.get().filter(brand -> brand.equals(currentNamespace.get().value()));
    }

    /** The brand to decide for; refused outside the brand's own namespace, and in a namespace of no brand. */
    private String requireBrand() {
        return brandOfThisNamespace().orElseThrow(() -> new IllegalStateException(NOT_IN_BRAND_NAMESPACE));
    }

    private Extension require(ExtensionId id) {
        return registry.find(id)
                .orElseThrow(() -> new IllegalArgumentException("No such extension: " + id));
    }

    @Override
    public Optional<Status> routeOwner(String requestPath) {
        return registry.routeOwner(requestPath).map(extension -> status(extension, currentBrand.get()));
    }

    @Override
    public Optional<Status> pageOwner(String requestPath) {
        return registry.pageOwner(requestPath).map(extension -> status(extension, currentBrand.get()));
    }

    @Override
    public boolean opensToUsers(String requestPath) {
        return routeOwner(requestPath)
                .filter(Status::enabled)
                .flatMap(status -> status.manifest().contributes().ui().routeFor(requestPath))
                .map(ExtensionManifest.Ui.Route::forUsers)
                .orElse(false);
    }

    @Override
    public Set<String> hiddenToolPatterns() {
        Set<String> patterns = new LinkedHashSet<>();
        for (Status status : list()) {
            if (!status.enabled()) patterns.addAll(status.manifest().contributes().tools().names());
        }
        return patterns;
    }

    /** Whether a tool of that name belongs to an extension that is off in the current namespace. */
    @TestOnly
    public boolean hidesTool(String toolName) {
        return NamePattern.matchesAny(hiddenToolPatterns(), toolName);
    }

    @Override
    public Set<String> hiddenMenuEntries() {
        return ExtensionService.hiddenMenuEntries(list());
    }

    /** Whether a sidebar entry of that id belongs to an extension that is off in the current namespace. */
    @TestOnly
    public boolean hidesMenuEntry(String entryId) {
        return entryId != null && hiddenMenuEntries().contains(entryId);
    }
}
