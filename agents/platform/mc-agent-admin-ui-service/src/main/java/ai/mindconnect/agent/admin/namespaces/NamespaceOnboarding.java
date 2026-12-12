package ai.mindconnect.agent.admin.namespaces;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.agent.admin.branding.Branding;
import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Objects;

/**
 * Admin UI namespaces: on a session's first request creates the brand's namespace if missing and
 * lands the user in a namespace this address serves.
 */
public class NamespaceOnboarding {

    private static final Logger log = LoggerFactory.getLogger(NamespaceOnboarding.class);

    public enum Outcome {
        ALLOWED,
        NO_NAMESPACE
    }

    private final NamespaceService namespaceService;
    private final UserService userService;
    private final BrandingProperties branding;
    private final HostNamespaceResolver hostNamespaceResolver;

    public NamespaceOnboarding(NamespaceService namespaceService, UserService userService, BrandingProperties branding,
                               HostNamespaceResolver hostNamespaceResolver) {
        this.namespaceService = Objects.requireNonNull(namespaceService, "namespaceService");
        this.userService = Objects.requireNonNull(userService, "userService");
        this.branding = Objects.requireNonNull(branding, "branding");
        this.hostNamespaceResolver = hostNamespaceResolver == null ? HostNamespaceResolver.none() : hostNamespaceResolver;
    }

    public Outcome onboard(UserId user, String host) {
        Objects.requireNonNull(user, "user");
        Namespace brand = brandNamespaceCreatedIfMissing(host);
        List<NamespaceDefinition> mine = namespaceService.forUser(user);
        if (brand != null && !namespaceService.canAccess(user, brand)) {
            log.info("{} is not in namespace '{}', which is what '{}' serves",
                    user.value(), brand.value(), host);
            return Outcome.NO_NAMESPACE;
        }
        if (mine.isEmpty()) {
            log.info("{} is in no namespace — nobody has invited them", user.value());
            return Outcome.NO_NAMESPACE;
        }
        List<NamespaceDefinition> here = namespaceService.forUser(user, brand);
        if (here.isEmpty()) {
            log.info("{} has no namespace that is reachable under '{}'", user.value(), host);
            return Outcome.NO_NAMESPACE;
        }
        landInStartingNamespace(user, brand, here);
        return Outcome.ALLOWED;
    }

    private Namespace brandNamespaceCreatedIfMissing(String host) {
        Branding brand = branding.resolve(host);
        if (!brand.hasNamespace()) return null;
        Namespace id = new Namespace(brand.namespace());
        NamespaceService.Created created =
                namespaceService.ensure(brand.namespace(), brand.title(), brand.namespaceAdmins(), id);
        if (created.fresh()) {
            log.info("Namespace '{}' created for the brand on host '{}', admins {}",
                    created.namespace().id().value(), host, brand.namespaceAdmins());
        }
        return created.namespace().id();
    }

    private void landInStartingNamespace(UserId user, Namespace brand, List<NamespaceDefinition> here) {
        Namespace remembered = userService.activeNamespace(user).orElse(null);
        if (remembered != null && here.stream().anyMatch(ns -> ns.id().equals(remembered))) return;
        Namespace landing = brand != null ? brand : here.get(0).id();
        if (remembered == null || !landing.equals(remembered)) {
            userService.selectNamespace(user, landing);
        }
    }
}
