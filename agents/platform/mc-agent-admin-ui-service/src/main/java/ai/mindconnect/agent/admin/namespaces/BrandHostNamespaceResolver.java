package ai.mindconnect.agent.admin.namespaces;

import ai.mindconnect.agent.admin.branding.Branding;
import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Admin UI namespaces: answers which namespace a host stands for, from the brands that own a
 * namespace.
 */
public class BrandHostNamespaceResolver implements HostNamespaceResolver {

    private final BrandingProperties branding;

    public BrandHostNamespaceResolver(BrandingProperties branding) {
        this.branding = Objects.requireNonNull(branding, "branding");
    }

    @Override
    public Set<Namespace> bound() {
        Set<Namespace> all = new LinkedHashSet<>();
        for (var variant : branding.getSwitch().values()) {
            if (variant.getNamespace() == null) continue;
            branding.namespaceOf(variant).ifPresent(id -> all.add(new Namespace(id)));
        }
        return all;
    }

    @Override
    public Optional<Namespace> namespaceOf(String host) {
        if (host == null) return Optional.empty();
        Branding brand = branding.resolve(host);
        if (!brand.hasNamespace()) return Optional.empty();
        return Optional.of(new Namespace(brand.namespace()));
    }
}
