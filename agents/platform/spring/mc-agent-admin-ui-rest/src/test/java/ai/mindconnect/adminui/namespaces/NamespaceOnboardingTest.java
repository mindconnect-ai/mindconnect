package ai.mindconnect.adminui.namespaces;

import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.user.service.DefaultUserService;
import ai.mindconnect.adminui.branding.BrandingNamespace;
import ai.mindconnect.adminui.branding.BrandingProperties;
import ai.mindconnect.adminui.branding.BrandingVariant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.in.UserService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The first request of a session, with an installation that lists its people:
 * the brand's namespace comes into being, whoever is listed gets one of their
 * own and lands in the brand's, and whoever is listed nowhere is turned away.
 */
class NamespaceOnboardingTest {

    private static final Instant NOW = Instant.parse("2026-09-17T12:00:00Z");
    private static final Namespace ERNI = new Namespace("erni");
    private static final Email DAVID = Email.of("david@erni.example");
    private static final String HOST = "erni.mindconnect.ai";

    private final InMemoryNamespaceRepository store = new InMemoryNamespaceRepository();
    private final UserService users = new DefaultUserService(new InMemoryUserRepository(), Clock.fixed(NOW, ZoneOffset.UTC));

    /** An installation that named the admins of its default namespace: nobody is in it by default. */
    private final NamespaceService namespaces = new DefaultNamespaceService(store, Namespace.DEFAULT,
            Clock.fixed(NOW, ZoneOffset.UTC), List.of(),
            id -> users.find(id).map(User::email).flatMap(Email::parse),
            "erni.example", List.of(Email.of("chief@erni.example")));

    /** What the Admin UI answers on this installation: the brand erni owns the namespace erni. */
    private final ai.mindconnect.agent.starter.namespace.HostNamespaces hosts =
            new ai.mindconnect.adminui.namespaces.BrandHostNamespaces(branding());

    private final NamespaceOnboarding onboarding = new NamespaceOnboarding(namespaces, users, branding(), hosts);

    private static BrandingProperties branding() {
        BrandingProperties properties = new BrandingProperties();
        BrandingVariant erni = new BrandingVariant();
        erni.setUrlPattern(HOST);
        erni.setTitle("ERNI AI");
        BrandingNamespace namespace = new BrandingNamespace();
        namespace.setAdmins(List.of("david@erni.example"));
        erni.setNamespace(namespace);
        LinkedHashMap<String, BrandingVariant> variants = new LinkedHashMap<>();
        variants.put("erni", erni);
        properties.setSwitch(variants);
        return properties;
    }

    private UserId signIn(String name, String email) {
        UserId id = UserId.of(name);
        users.recordLogin(id, "sub-" + name, "https://auth.example", name, email);
        return id;
    }

    @Test
    void theBrandsNamespaceComesIntoBeingWithTheAdminsFromTheConfiguration() {
        UserId david = signIn("david", "david@erni.example");

        assertThat(onboarding.onboard(david, HOST)).isEqualTo(NamespaceOnboarding.Outcome.ALLOWED);

        assertThat(store.findById(ERNI)).get().satisfies(ns -> {
            assertThat(ns.label()).as("the brand's title names it").isEqualTo("ERNI AI");
            assertThat(ns.admins()).containsExactly(DAVID);
            assertThat(ns.createdBy()).isEqualTo(DAVID);
            assertThat(ns.users()).isEmpty();
        });
        assertThat(namespaces.role(david, ERNI)).contains(NamespaceRole.ADMIN);
    }

    @Test
    void underTheBrandsAddressItsNamespaceIsWhereTheyWork_whateverTheyChoseElsewhere() {
        UserId david = signIn("david", "david@erni.example");

        onboarding.onboard(david, HOST);

        assertThat(users.activeNamespace(david)).contains(ERNI);

        // He went to another address and worked in his own namespace; coming
        // back here puts him back into this address's namespace.
        users.selectNamespace(david, new Namespace("david"));
        onboarding.onboard(david, HOST);
        assertThat(users.activeNamespace(david)).contains(ERNI);
    }

    @Test
    void whoeverIsListedGetsANamespaceOfTheirOwn() {
        UserId david = signIn("david", "david@erni.example");

        onboarding.onboard(david, HOST);

        assertThat(store.findById(new Namespace("erni_david"))).get().satisfies(ns -> {
            assertThat(ns.admins()).as("their own to shape").containsExactly(DAVID);
            assertThat(ns.label()).isEqualTo("david");
            assertThat(ns.brand()).as("and it belongs to the brand they made it under").isEqualTo(ERNI);
        });
        assertThat(namespaces.forUser(david)).extracting(NamespaceDefinition::id)
                .containsExactlyInAnyOrder(ERNI, new Namespace("erni_david"));
    }

    @Test
    void anAccountThisInstallationListsNowhereIsTurnedAway_andGetsNothingOfItsOwn() {
        UserId stranger = signIn("stranger", "stranger@example.com");

        assertThat(onboarding.onboard(stranger, HOST)).isEqualTo(NamespaceOnboarding.Outcome.NO_NAMESPACE);

        assertThat(store.findById(new Namespace("stranger")))
                .as("a namespace of their own would be a membership nobody granted").isEmpty();
        assertThat(namespaces.forUser(stranger)).isEmpty();
        assertThat(users.activeNamespace(stranger)).isEmpty();
        assertThat(store.findById(ERNI)).as("the brand's namespace is created for the host, not for them")
                .isPresent();
    }

    @Test
    void somebodyInvitedIntoTheBrandIsLetIn_evenBeforeTheirFirstSignIn() {
        UserId david = signIn("david", "david@erni.example");
        onboarding.onboard(david, HOST);
        namespaces.invite(ERNI, david, Email.of("guest@example.com"), NamespaceRole.USER);

        UserId guest = signIn("guest", "guest@example.com");
        assertThat(onboarding.onboard(guest, HOST)).isEqualTo(NamespaceOnboarding.Outcome.ALLOWED);

        assertThat(namespaces.role(guest, ERNI)).contains(NamespaceRole.USER);
        assertThat(users.activeNamespace(guest)).contains(ERNI);
        assertThat(store.findById(new Namespace("erni_guest"))).as("and a place of their own, in this brand")
                .isPresent();
    }

    @Test
    void aNamespaceThatIsAlreadyThereIsNeverChangedFromConfiguration() {
        store.save(NamespaceDefinition.create(ERNI, "Someone else's ERNI",
                List.of(Email.of("chief@erni.example")), NOW, null));
        UserId david = signIn("david", "david@erni.example");

        assertThat(onboarding.onboard(david, HOST))
                .as("david is in no namespace: the configuration does not put him into an existing one")
                .isEqualTo(NamespaceOnboarding.Outcome.NO_NAMESPACE);
        assertThat(store.findById(ERNI)).get().satisfies(ns -> {
            assertThat(ns.label()).isEqualTo("Someone else's ERNI");
            assertThat(ns.admins()).containsExactly(Email.of("chief@erni.example"));
        });
    }

    @Test
    void aHostWithoutABrandsNamespaceCreatesNothing() {
        UserId chief = signIn("chief", "chief@erni.example");

        assertThat(onboarding.onboard(chief, "app.example.com"))
                .as("the default namespace lists them, so they may work").isEqualTo(NamespaceOnboarding.Outcome.ALLOWED);

        assertThat(store.findById(ERNI)).isEmpty();
        assertThat(users.activeNamespace(chief)).as("the namespace this address serves")
                .contains(Namespace.DEFAULT);
        assertThat(store.findById(new Namespace("chief"))).as("and a place of their own").isPresent();
    }

    @Test
    void anOpenDefaultNamespaceIsNotAMembership_soASingleUserInstallationStaysOneNamespace() {
        InMemoryNamespaceRepository open = new InMemoryNamespaceRepository();
        NamespaceService service = new DefaultNamespaceService(open, Namespace.DEFAULT, Clock.fixed(NOW, ZoneOffset.UTC));
        NamespaceOnboarding local = new NamespaceOnboarding(service, users, new BrandingProperties(), null);
        UserId dev = signIn("mc_user", null);

        assertThat(local.onboard(dev, "localhost")).isEqualTo(NamespaceOnboarding.Outcome.ALLOWED);

        assertThat(open.findAll()).extracting(NamespaceDefinition::id).containsExactly(Namespace.DEFAULT);
    }

    @Test
    void aUserIdThatCouldNotBeANamespaceIdSimplyHasNoPersonalNamespace() {
        assertThat(NamespaceOnboarding.personalId(UserId.of("David.Beisert@erni.example"), null))
                .isEqualTo("david.beisert_erni.example".replace(".", "_"));
        assertThat(NamespaceOnboarding.personalId(UserId.of("alice"), ERNI))
                .as("one of their own per brand, and each only offered there").isEqualTo("erni_alice");
        assertThat(NamespaceOnboarding.personalId(UserId.of("system"), null)).isNull();
        assertThat(NamespaceOnboarding.personalId(UserId.of("__"), null)).isNull();
        assertThat(NamespaceOnboarding.personalId(UserId.of("-alice"), null)).isEqualTo("alice");
    }

    @Test
    void theEmailOfAnAccountIsWhatDecides_notItsUserName() {
        // The address is what a namespace lists, so a rename at the identity
        // provider does not lock anybody out as long as the address stays.
        UserId renamed = signIn("dbeisert", "david@erni.example");

        assertThat(onboarding.onboard(renamed, HOST)).isEqualTo(NamespaceOnboarding.Outcome.ALLOWED);
        assertThat(namespaces.role(renamed, ERNI)).contains(NamespaceRole.ADMIN);
        assertThat(Optional.of(namespaces.actor(renamed).email())).contains(DAVID);
    }

    @Test
    void underABrandsHostSomebodyWhoIsNotInItIsTurnedAway_evenWithANamespaceOfTheirOwn() {
        UserId david = signIn("david", "david@erni.example");
        onboarding.onboard(david, HOST);                      // creates erni, and david's own
        UserId chief = signIn("chief", "chief@erni.example"); // an admin of the default namespace
        onboarding.onboard(chief, "app.example.com");         // and so has one of their own

        assertThat(onboarding.onboard(chief, HOST))
                .as("this address is that namespace, and chief is not in it")
                .isEqualTo(NamespaceOnboarding.Outcome.NO_NAMESPACE);
    }

    @Test
    void awayFromItsAddressABrandsNamespaceIsNotWhereSomebodyLands() {
        UserId david = signIn("david", "david@erni.example");
        onboarding.onboard(david, HOST);                       // lands in erni, and gets his own

        assertThat(users.activeNamespace(david)).contains(ERNI);
        assertThat(onboarding.onboard(david, "app.example.com"))
                .as("his own namespace is served here, so he may work").isEqualTo(NamespaceOnboarding.Outcome.ALLOWED);
        assertThat(users.activeNamespace(david))
                .as("but not in ERNI's, which belongs to its own address")
                .contains(new Namespace("david"));
    }

    @Test
    void aGuestOfTheBrandWorksInTheirOwnNamespaceElsewhere_neverInTheBrandsOne() {
        UserId david = signIn("david", "david@erni.example");
        onboarding.onboard(david, HOST);
        namespaces.invite(ERNI, david, Email.of("guest@example.com"), NamespaceRole.USER);
        UserId guest = signIn("guest", "guest@example.com");
        onboarding.onboard(guest, HOST);

        assertThat(users.activeNamespace(guest)).contains(ERNI);

        assertThat(onboarding.onboard(guest, "app.example.com"))
                .as("their own namespace is served here").isEqualTo(NamespaceOnboarding.Outcome.ALLOWED);
        assertThat(users.activeNamespace(guest))
                .as("ERNI's is not — it belongs to its own address").contains(new Namespace("guest"));
    }

    @Test
    void withoutAnyNamespaceServedHereTheyAreTurnedAway() {
        // Nobody listed anywhere, so not even a namespace of their own: there
        // is nothing for them at any address.
        UserId stranger = signIn("stranger", "stranger@example.com");

        assertThat(onboarding.onboard(stranger, "app.example.com"))
                .isEqualTo(NamespaceOnboarding.Outcome.NO_NAMESPACE);
        assertThat(store.findById(new Namespace("stranger"))).isEmpty();
    }
}
