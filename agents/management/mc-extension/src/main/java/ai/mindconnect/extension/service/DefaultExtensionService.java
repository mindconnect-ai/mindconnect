package ai.mindconnect.extension.service;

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

/** The {@link ExtensionService} of this module. */
public class DefaultExtensionService implements ExtensionService {

    private final ExtensionRegistry registry;
    private final ExtensionActivationRepository activations;
    private final BrandActivationRepository brands;
    private final Supplier<Optional<String>> currentBrand;
    private final Set<String> disabledByOperator;

    /** A host without brands and without an operator's list. */
    public DefaultExtensionService(ExtensionRegistry registry, ExtensionActivationRepository activations) {
        this(registry, activations, BrandActivationRepository.none(), Optional::empty, Set.of());
    }

    /**
     * @param registry           the manifests found at start
     * @param activations        the namespace's decisions, routed by the current scope
     * @param brands             the brands' decisions, installation-wide
     * @param currentBrand       the brand the current namespace belongs to, if any — asked per call
     * @param disabledByOperator extension ids the operator switched off everywhere
     */
    public DefaultExtensionService(ExtensionRegistry registry, ExtensionActivationRepository activations,
                            BrandActivationRepository brands, Supplier<Optional<String>> currentBrand,
                            Set<String> disabledByOperator) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.activations = Objects.requireNonNull(activations, "activations");
        this.brands = Objects.requireNonNull(brands, "brands");
        this.currentBrand = Objects.requireNonNull(currentBrand, "currentBrand");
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
        Optional<ExtensionActivation> decision = activations.find(id);
        Optional<BrandActivation> brandDecision = brand.flatMap(b -> brands.find(b, id));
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
        activations.delete(id);
    }

    private void decide(ExtensionId id, boolean enabled, UserId by) {
        Status status = find(id).orElseThrow(() -> new IllegalArgumentException("No such extension: " + id));
        if (!status.canDecideHere()) {
            throw new IllegalStateException(status.origin() == Origin.OPERATOR
                    ? "'" + status.manifest().name() + "' is switched off by the operator (mindconnect.extensions.disabled)"
                    : "'" + status.manifest().name() + "' is decided and locked for the brand " + status.brand().orElse(""));
        }
        activations.save(ExtensionActivation.of(id, enabled, by));
    }

    @Override
    public void decideForBrand(ExtensionId id, boolean enabled, boolean locked, UserId by) {
        require(id);
        brands.save(BrandActivation.of(requireBrand(), id, enabled, locked, by));
    }

    @Override
    public void lockForBrand(ExtensionId id, boolean locked, UserId by) {
        Extension extension = require(id);
        String brand = requireBrand();
        BrandActivation current = brands.find(brand, id)
                .orElseGet(() -> BrandActivation.of(brand, id, extension.manifest().isEnabledByDefault(), false, by));
        brands.save(current.withLocked(locked, by));
    }

    @Override
    public void resetBrand(ExtensionId id) {
        require(id);
        brands.delete(requireBrand(), id);
    }

    private String requireBrand() {
        return currentBrand.get()
                .orElseThrow(() -> new IllegalStateException("This namespace belongs to no brand"));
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
        return ExtensionService.hiddenToolPatterns(list());
    }

    /** Whether a tool of that name belongs to an extension that is off in the current namespace. */
    public boolean hidesTool(String toolName) {
        return ExtensionService.hidden(hiddenToolPatterns(), toolName);
    }

    @Override
    public Set<String> hiddenMenuEntries() {
        return ExtensionService.hiddenMenuEntries(list());
    }

    /** Whether a sidebar entry of that id belongs to an extension that is off in the current namespace. */
    public boolean hidesMenuEntry(String entryId) {
        return entryId != null && hiddenMenuEntries().contains(entryId);
    }

    /** See {@link NamePattern}. */
    static boolean matches(String pattern, String name) {
        return NamePattern.matches(pattern, name);
    }
}
