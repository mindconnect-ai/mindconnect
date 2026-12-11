package ai.mindconnect.namespace.adapter.file;

import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Actor;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.filerepo.DocumentDirectory;
import ai.mindconnect.filerepo.FileRepo;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.namespace.adapter.env.EncryptingNamespaceRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class FileNamespaceRepositoryTest {

    @TempDir
    Path dir;

    private final ObjectMapper mapper = new JsonMapperFactory(List.of(new IdJsonModule())).create().registerModule(new JavaTimeModule());

    private static final Email DAVID = Email.of("david@local");
    private static final Email ALICE = Email.of("alice@local");

    private static NamespaceDefinition acme(Email... users) {
        return new NamespaceDefinition(new Namespace("acme"), "ACME", DAVID,
                Instant.parse("2026-09-15T12:00:00Z"), Set.of(), Set.of(users), null, null, null, null);
    }

    private static Actor who(String name) {
        return Actor.of(UserId.of(name), Email.of(name + "@local"));
    }

    @Test
    void aNamespaceSurvivesTheRoundTripUnderTheSystemDirectory() throws Exception {
        var repo = new FileNamespaceRepository(dir, mapper);
        NamespaceDefinition acme = acme(ALICE);
        repo.save(acme);

        assertThat(repo.findById(new Namespace("acme"))).contains(acme);
        assertThat(repo.findAll()).containsExactly(acme);
        assertThat(Files.exists(dir.resolve("system/namespaces/acme.json"))).isTrue();
        assertThat(Files.readString(dir.resolve("system/namespaces/acme.json")))
                .contains("\"id\" : \"acme\"")                       // ids are plain values in JSON
                .contains("\"createdBy\" : \"david@local\"")     // and so are addresses
                .contains("\"users\" : [ \"alice@local\" ]");
    }

    @Test
    void theNamespacesVariablesSurviveTheRoundTrip() {
        var repo = new FileNamespaceRepository(dir, mapper);
        NamespaceDefinition acme = acme(ALICE).withEnvironment(java.util.Map.of("OPENAI_API_KEY", "enc:abc"));
        repo.save(acme);

        assertThat(repo.findById(new Namespace("acme"))).contains(acme);
        assertThat(repo.findById(new Namespace("acme"))).get().extracting(NamespaceDefinition::environment)
                .isEqualTo(java.util.Map.of("OPENAI_API_KEY", "enc:abc"));
    }

    @Test
    void insertRefusesAnIdThatIsTaken() {
        var repo = new FileNamespaceRepository(dir, mapper);

        assertThat(repo.insert(acme())).isTrue();
        assertThat(repo.insert(new NamespaceDefinition(new Namespace("acme"), "Other", Email.of("bob@local"),
                Instant.parse("2026-09-15T12:00:00Z"), Set.of(), Set.of(), null, null, null, null))).isFalse();
        assertThat(repo.findById(new Namespace("acme"))).get().extracting(NamespaceDefinition::createdBy).isEqualTo(DAVID);
    }

    @Test
    void aRecordWrittenWhenTheFieldWasStillCalledOwnerAndMembersWasOneListReadsOnceMigrated() throws Exception {
        // What NamespaceCreatorAndUsersMigration (mc-agent-migration) makes of owner and members.
        Files.createDirectories(dir.resolve("system/namespaces"));
        Files.writeString(dir.resolve("system/namespaces/old.json"), """
                {"id":"old","displayName":null,"createdBy":"david@local","createdAt":"2026-09-15T12:00:00Z",\
                "users":["david@local","alice@local"]}
                """);

        assertThat(new FileNamespaceRepository(dir, mapper).findById(new Namespace("old"))).get()
                .satisfies(ns -> assertThat(ns.createdBy()).isEqualTo(DAVID))
                .satisfies(ns -> assertThat(ns.admins()).as("the creator shapes it").containsExactly(DAVID))
                .satisfies(ns -> assertThat(ns.users()).as("everyone else worked in it").containsExactly(ALICE));
    }

    @Test
    void aRecordFrom082ListsUserIds_andTheyKeepTheirNamespaceAfterTheUpgrade() throws Exception {
        // What 0.8.2 wrote, the creator and the members by user id, not by address; members migrated to users.
        Files.createDirectories(dir.resolve("system/namespaces"));
        Files.writeString(dir.resolve("system/namespaces/old.json"), """
                {"id":"old","displayName":null,"createdBy":"david","createdAt":"2026-09-15T12:00:00Z",\
                "users":["david","alice"]}
                """);
        var repo = new FileNamespaceRepository(dir, mapper);
        Actor david = Actor.of(UserId.of("david"), Email.of("david@corp.example"));
        Actor alice = Actor.of(UserId.of("Alice"), Email.of("alice@corp.example"));
        Actor mallory = Actor.of(UserId.of("mallory"), Email.of("david@evil.example"));

        NamespaceDefinition old = repo.findById(new Namespace("old")).orElseThrow();
        assertThat(old.role(david)).contains(NamespaceRole.ADMIN);
        assertThat(old.isCreator(david)).isTrue();
        assertThat(old.role(alice)).as("an id matches whatever case it signs in with").contains(NamespaceRole.USER);
        assertThat(old.role(mallory)).as("an old entry is an id, never the local part of an address").isEmpty();
        assertThat(repo.findFor(alice)).extracting(NamespaceDefinition::id).containsExactly(new Namespace("old"));
        assertThat(old.entryOf(alice)).contains(Email.of("alice"));
    }

    @Test
    void findForAnswersTheNMSide() {
        var repo = new FileNamespaceRepository(dir, mapper);
        repo.save(acme(ALICE));
        repo.save(new NamespaceDefinition(new Namespace("beta"), null, ALICE,
                Instant.parse("2026-09-15T12:00:00Z"), Set.of(), Set.of(), null, null, null, null));

        assertThat(repo.findFor(who("alice"))).extracting(NamespaceDefinition::id)
                .containsExactly(new Namespace("acme"), new Namespace("beta"));
        assertThat(repo.findFor(who("david"))).extracting(NamespaceDefinition::id)
                .containsExactly(new Namespace("acme"));
        assertThat(repo.findFor(who("nobody"))).isEmpty();
    }

    @Test
    void saveReplacesAndDeleteRemoves() {
        var repo = new FileNamespaceRepository(dir, mapper);
        repo.save(acme());
        repo.save(acme(ALICE));

        assertThat(repo.findById(new Namespace("acme")).orElseThrow())
                .satisfies(ns -> assertThat(ns.admins()).containsExactly(DAVID))
                .satisfies(ns -> assertThat(ns.users()).containsExactly(ALICE));
        assertThat(repo.deleteById(new Namespace("acme"))).isTrue();
        assertThat(repo.deleteById(new Namespace("acme"))).isFalse();
        assertThat(repo.findAll()).isEmpty();
    }

    @Test
    void theGroupsAndGrantsSurviveTheRoundTrip() {
        var repo = new FileNamespaceRepository(dir, mapper);
        NamespaceDefinition acme = acme(ALICE).withGroup("support", Set.of(ALICE))
                .withGrant(AccessGrant.of(AccessGrant.Kind.AGENT, "helpdesk", Set.of("group:support")))
                .withGrant(AccessGrant.of(AccessGrant.Kind.LLM_CONFIG, "opus", Set.of("group:support")))
                .withGrant(AccessGrant.of(AccessGrant.Kind.WORKFLOW, "payroll", Set.of("group:support")));
        repo.save(acme);

        assertThat(repo.findById(new Namespace("acme"))).contains(acme);
    }

    @Test
    void aRecordWrittenBeforeGroupsAndGrantsReadsWithNone() throws Exception {
        Files.createDirectories(dir.resolve("system/namespaces"));
        Files.writeString(dir.resolve("system/namespaces/old.json"), """
                {"id":"old","displayName":"Old","createdBy":"david@local","createdAt":"2026-09-15T12:00:00Z",\
                "admins":["david@local"],"users":["alice@local"],"environment":{},"brand":null}
                """);

        assertThat(new FileNamespaceRepository(dir, mapper).findById(new Namespace("old"))).get()
                .satisfies(ns -> assertThat(ns.groups()).isEmpty())
                .satisfies(ns -> assertThat(ns.grants()).isEmpty());
    }

    /** A grant of a kind this version does not know, as a newer version wrote it. */
    private static final String NEWER_GRANT =
            "{\"kind\":\"SOMETHING_NEW\",\"name\":\"gpt-*\",\"grantees\":[\"group:support\"],\"action\":\"USE\"}";

    private void writtenByANewerVersion(String environment) throws Exception {
        Files.createDirectories(dir.resolve("system/namespaces"));
        Files.writeString(dir.resolve("system/namespaces/acme.json"), """
                {"id":"acme","displayName":"ACME","createdBy":"david@local","createdAt":"2026-09-15T12:00:00Z",\
                "admins":["david@local"],"users":["alice@local"],"environment":%s,"brand":null,\
                "groups":{"support":["alice@local"]},"grants":[\
                {"kind":"AGENT","name":"helpdesk","grantees":["group:support"],"action":"USE"},%s]}
                """.formatted(environment, NEWER_GRANT));
    }

    private List<JsonNode> storedGrants() throws Exception {
        List<JsonNode> grants = new java.util.ArrayList<>();
        mapper.readTree(dir.resolve("system/namespaces/acme.json").toFile()).get("grants").forEach(grants::add);
        return grants;
    }

    @Test
    void a_grant_of_a_kind_this_version_does_not_know_is_ignored_and_kept_through_every_change() throws Exception {
        writtenByANewerVersion("{}");
        var repo = new FileNamespaceRepository(dir, mapper);
        Namespace id = new Namespace("acme");

        NamespaceDefinition read = repo.findById(id).orElseThrow();
        assertThat(read.grants()).containsExactly(AccessGrant.of(AccessGrant.Kind.AGENT, "helpdesk", Set.of("group:support")));
        assertThat(read.grantsOn(AccessGrant.Kind.AGENT, "gpt-4")).isEmpty();

        repo.save(read.withUser(Email.of("bob@local")));
        repo.save(repo.findById(id).orElseThrow().withGrantsRenamed(AccessGrant.Kind.AGENT, "helpdesk", "frontdesk"));
        repo.save(repo.findById(id).orElseThrow().withGrant(AccessGrant.of(AccessGrant.Kind.TOOL, "gpt-*", Set.of("group:support"))));
        repo.save(repo.findById(id).orElseThrow().withoutGrants(AccessGrant.Kind.TOOL, "gpt-*"));
        repo.save(repo.findById(id).orElseThrow().withoutGroup("support"));

        assertThat(storedGrants()).last().isEqualTo(mapper.readTree(NEWER_GRANT));
        assertThat(repo.findById(id).orElseThrow().grants()).singleElement()
                .satisfies(grant -> assertThat(grant.name()).isEqualTo("frontdesk"))
                .satisfies(grant -> assertThat(grant.grantees()).as("the group is gone").isEmpty());
        assertThat(repo.findAll()).singleElement().extracting(NamespaceDefinition::users).asInstanceOf(
                org.assertj.core.api.InstanceOfAssertFactories.ITERABLE).contains(Email.of("bob@local"));
    }

    @Test
    void rewriting_the_variables_of_the_earlier_scheme_at_start_keeps_a_grant_this_version_does_not_know() throws Exception {
        Cipher ecb = Cipher.getInstance("AES/ECB/PKCS5Padding");
        ecb.init(Cipher.ENCRYPT_MODE, new SecretKeySpec("0123456789abcdef".getBytes(StandardCharsets.UTF_8), "AES"));
        String earlier = SecretCipher.ENC + Base64.getEncoder().encodeToString(ecb.doFinal("sk-acme".getBytes(StandardCharsets.UTF_8)));
        writtenByANewerVersion("{\"KEY\":\"" + earlier + "\"}");

        var encrypting = new EncryptingNamespaceRepository(new FileNamespaceRepository(dir, mapper),
                new SecretCipher("0123456789abcdef"));

        assertThat(encrypting.rewriteEarlierScheme()).isEqualTo(1);
        assertThat(storedGrants()).last().isEqualTo(mapper.readTree(NEWER_GRANT));
        assertThat(encrypting.findById(new Namespace("acme")).orElseThrow().environment()).isEqualTo(Map.of("KEY", "sk-acme"));
    }

    @Test
    void a_record_with_only_known_grants_is_written_byte_for_byte_as_before() throws Exception {
        ObjectMapper runtime = new JsonMapperFactory(List.of(new IdJsonModule())).builder().addModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
        NamespaceDefinition acme = acme(ALICE).withEnvironment(Map.of("KEY", "enc:abc")).withGroup("support", Set.of(ALICE))
                .withGrant(AccessGrant.of(AccessGrant.Kind.AGENT, "helpdesk", Set.of("group:support")));
        Path before = dir.resolve("before");
        DocumentDirectory.of(NamespaceDefinition.class).path((Namespace id) -> "namespaces/" + id.value() + ".json")
                .prettyPrint().build(FileRepo.open(before, FileRepo.SYSTEM_PARTITION), runtime).save(acme.id(), acme);

        new FileNamespaceRepository(dir, runtime).save(acme);
        new FileNamespaceRepository(dir, runtime).save(acme);

        assertThat(Files.readString(dir.resolve("system/namespaces/acme.json")))
                .isEqualTo(Files.readString(before.resolve("system/namespaces/acme.json")));
    }
}
