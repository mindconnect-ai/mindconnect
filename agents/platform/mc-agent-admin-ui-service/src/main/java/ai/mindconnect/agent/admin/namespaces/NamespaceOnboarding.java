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
 * What happens the first time somebody arrives: the brand's namespace is
 * brought into being, and they land in a namespace this address serves.
 *
 * <p>There is no login event in this application — no success handler, no
 * event — so this runs on the first request that carries an authenticated
 * user, once per session (see {@code NamespaceOnboardingFilter}).
 *
 * <p><strong>Nobody is put into a namespace by signing in.</strong> Arriving
 * under a brand's host does not make anybody a member of it: an account this
 * installation has not listed anywhere is turned away with
 * {@link Outcome#NO_NAMESPACE}, and somebody has to invite them. A host is not
 * a permission — otherwise everyone with an account in the realm and the
 * address of the page would be inside.
 *
 * <p>What it does do:
 *
 * <ol>
 *   <li>The brand of the request's host names a namespace and its admins
 *       ({@code mindconnect.branding.switch.<brand>.namespace}) — that
 *       namespace is created when it does not exist yet, with those admins.
 *       An existing one is never changed from configuration.</li>
 *   <li>The namespace they land in: the brand's when they are in it and have
 *       not chosen anywhere yet, so that the first sign-in under a brand opens
 *       that brand's work rather than an empty namespace.</li>
 * </ol>
 *
 * <p>A namespace of their own is not created here but offered — see
 * {@link PersonalNamespace}: arriving under another address is no reason to
 * have another namespace.
 */
public class NamespaceOnboarding {

    private static final Logger log = LoggerFactory.getLogger(NamespaceOnboarding.class);

    /** What the request may do afterwards. */
    public enum Outcome {
        /** The user has somewhere to work; the request goes on. */
        ALLOWED,
        /** The user is in no namespace: nothing to show them but the way out. */
        NO_NAMESPACE
    }

    private final NamespaceService namespaceService;
    private final UserService userService;
    private final BrandingProperties branding;
    private final HostNamespaceResolver hostNamespaceResolver;

    /** @param hostNamespaceResolver which host stands for which namespace; {@code null} when no address binds anything */
    public NamespaceOnboarding(NamespaceService namespaceService, UserService userService, BrandingProperties branding,
                               HostNamespaceResolver hostNamespaceResolver) {
        this.namespaceService = Objects.requireNonNull(namespaceService, "namespaceService");
        this.userService = Objects.requireNonNull(userService, "userService");
        this.branding = Objects.requireNonNull(branding, "branding");
        this.hostNamespaceResolver = hostNamespaceResolver == null ? HostNamespaceResolver.none() : hostNamespaceResolver;
    }

    /**
     * Prepares what {@code user} needs to work under {@code host}, and answers
     * whether there is anything for them here.
     */
    public Outcome onboard(UserId user, String host) {
        Objects.requireNonNull(user, "user");
        Namespace brand = brandNamespace(host);
        List<NamespaceDefinition> mine = namespaceService.forUser(user);
        if (brand != null && !namespaceService.canAccess(user, brand)) {
            // This address is that namespace. Being in another one is no reason
            // to be let in here — the page would wear this brand's name and show
            // what is not its.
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
        land(user, brand, here);
        return Outcome.ALLOWED;
    }

    /**
     * The namespace of the brand this host wears, created when it is missing.
     * Null when the host wears no brand, or its brand brings no namespace.
     */
    private Namespace brandNamespace(String host) {
        Branding brand = branding.resolve(host);
        if (!brand.hasNamespace()) return null;
        Namespace id = new Namespace(brand.namespace());
        // A brand's namespace belongs to itself: everything else of this brand
        // carries the same id, and that is what makes them one family.
        NamespaceService.Created created =
                namespaceService.ensure(brand.namespace(), brand.title(), brand.namespaceAdmins(), id);
        if (created.fresh()) {
            log.info("Namespace '{}' created for the brand on host '{}', admins {}",
                    created.namespace().id().value(), host, brand.namespaceAdmins());
        }
        return created.namespace().id();
    }

    /**
     * Where they start. The brand's namespace when this address names one, and
     * otherwise their remembered choice — unless that one belongs to another
     * address, in which case it is no use here and the first namespace this
     * address does serve takes over. A usable choice they made before stays
     * theirs: this is a landing point, not a redirection on every sign-in.
     */
    private void land(UserId user, Namespace brand, List<NamespaceDefinition> here) {
        Namespace remembered = userService.activeNamespace(user).orElse(null);
        if (remembered != null && here.stream().anyMatch(ns -> ns.id().equals(remembered))) return;
        Namespace landing = brand != null ? brand : here.get(0).id();
        if (remembered == null || !landing.equals(remembered)) {
            userService.selectNamespace(user, landing);
        }
    }
}
