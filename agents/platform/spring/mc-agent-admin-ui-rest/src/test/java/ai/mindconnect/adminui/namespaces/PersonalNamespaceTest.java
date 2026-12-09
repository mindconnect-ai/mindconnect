package ai.mindconnect.adminui.namespaces;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.service.DefaultUserService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A namespace of their own is offered to whoever is listed somewhere and has
 * none under this brand yet, and created only when they ask — with the id,
 * admin and brand that signing in used to give them.
 */
class PersonalNamespaceTest {

    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");
    private static final Namespace ERNI = new Namespace("erni");
    private static final Email DAVID = Email.of("david@erni.example");

    private final InMemoryNamespaceRepository store = new InMemoryNamespaceRepository();
    private final UserService users = new DefaultUserService(new InMemoryUserRepository(), Clock.fixed(NOW, ZoneOffset.UTC));
    private final NamespaceService namespaces = new DefaultNamespaceService(store, Namespace.DEFAULT,
            Clock.fixed(NOW, ZoneOffset.UTC), List.of(),
            id -> users.findUser(id).map(User::email).flatMap(Email::parse),
            "erni.example", List.of(Email.of("chief@erni.example")));
    private final PersonalNamespace personal = new PersonalNamespace(namespaces, users);

    private UserId signIn(String name, String email) {
        UserId id = UserId.of(name);
        users.recordLogin(id, "sub-" + name, "https://auth.example", name, email);
        return id;
    }

    private UserId davidInErni() {
        namespaces.ensure("erni", "ERNI AI", List.of(DAVID), ERNI);
        return signIn("david", "david@erni.example");
    }

    @Test
    void aMemberWithoutOneIsOffered_andTheClickCreatesItUnderTheBrand() {
        UserId david = davidInErni();

        assertThat(personal.offer(david, ERNI)).contains("erni_david");
        assertThat(store.findById(new Namespace("erni_david"))).as("an offer creates nothing").isEmpty();

        assertThat(personal.create(david, ERNI)).isPresent();

        assertThat(store.findById(new Namespace("erni_david"))).get().satisfies(ns -> {
            assertThat(ns.admins()).as("their own to shape").containsExactly(DAVID);
            assertThat(ns.createdBy()).isEqualTo(DAVID);
            assertThat(ns.label()).isEqualTo("david");
            assertThat(ns.brand()).as("and it belongs to the brand of the address").isEqualTo(ERNI);
        });
    }

    @Test
    void somebodyWhoHasOneIsOfferedNothing() {
        UserId david = davidInErni();
        personal.create(david, ERNI);

        assertThat(personal.offer(david, ERNI)).isEmpty();
        assertThat(personal.create(david, ERNI)).as("a second click changes nothing").isEmpty();
    }

    @Test
    void somebodyInNoNamespaceIsOfferedNothing() {
        UserId stranger = signIn("stranger", "stranger@example.com");

        assertThat(personal.offer(stranger, null)).isEmpty();
        assertThat(personal.create(stranger, null)).isEmpty();
        assertThat(store.findById(new Namespace("stranger")))
                .as("a namespace of their own would be a membership nobody granted").isEmpty();
    }

    @Test
    void theOpenDefaultNamespaceIsNoListing() {
        InMemoryNamespaceRepository open = new InMemoryNamespaceRepository();
        NamespaceService service = new DefaultNamespaceService(open, Namespace.DEFAULT, Clock.fixed(NOW, ZoneOffset.UTC));
        UserId dev = signIn("mc_user", null);

        assertThat(new PersonalNamespace(service, users).offer(dev, null)).isEmpty();
    }

    @Test
    void underAnAddressWithoutABrandTheBrandlessOneIsCreatedOnlyOnTheClick() {
        UserId david = davidInErni();
        personal.create(david, ERNI);

        assertThat(personal.offer(david, null)).as("their brand's own is no use here").contains("david");
        assertThat(store.findById(new Namespace("david"))).isEmpty();

        personal.create(david, null);

        assertThat(store.findById(new Namespace("david"))).get()
                .satisfies(ns -> assertThat(ns.brand()).isNull());
        assertThat(namespaces.forUser(david)).extracting(NamespaceDefinition::id)
                .containsExactlyInAnyOrder(ERNI, new Namespace("erni_david"), new Namespace("david"));
    }

    @Test
    void aNameThatIsTakenIsLeftAlone_andNotOffered() {
        UserId david = davidInErni();
        store.save(NamespaceDefinition.create(new Namespace("erni_david"), "Someone else's",
                List.of(Email.of("chief@erni.example")), NOW, ERNI));

        assertThat(personal.offer(david, ERNI)).isEmpty();
        assertThat(personal.create(david, ERNI)).isEmpty();
        assertThat(store.findById(new Namespace("erni_david"))).get()
                .satisfies(ns -> assertThat(ns.admins()).containsExactly(Email.of("chief@erni.example")));
    }

    @Test
    void aUserIdThatCouldNotBeANamespaceIdSimplyHasNoPersonalNamespace() {
        assertThat(PersonalNamespace.personalId(UserId.of("David.Beisert@erni.example"), null))
                .isEqualTo("david.beisert_erni.example".replace(".", "_"));
        assertThat(PersonalNamespace.personalId(UserId.of("alice"), ERNI))
                .as("one of their own per brand, and each only offered there").isEqualTo("erni_alice");
        assertThat(PersonalNamespace.personalId(UserId.of("system"), null)).isNull();
        assertThat(PersonalNamespace.personalId(UserId.of("__"), null)).isNull();
        assertThat(PersonalNamespace.personalId(UserId.of("-alice"), null)).isEqualTo("alice");
    }

    @Test
    void somebodyTheInstallationDoesNotLetCreateIsOfferedNothing() {
        NamespaceService closed = new DefaultNamespaceService(store, Namespace.DEFAULT, Clock.fixed(NOW, ZoneOffset.UTC),
                List.of(), id -> users.findUser(id).map(User::email).flatMap(Email::parse), "erni.example",
                ai.mindconnect.namespace.service.NamespaceGrants.of());
        UserId david = davidInErni();

        assertThat(new PersonalNamespace(closed, users).offer(david, ERNI)).isEmpty();
        assertThat(new PersonalNamespace(closed, users).create(david, ERNI)).isEmpty();
    }
}
