package ai.mindconnect.agent.management.skill;

import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.DefaultPluginRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.function.UnaryOperator;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;

/**
 * A skill created whole or changed by a function of the stored one — what the store owns of it stays the store's —
 * and the caller's own files beside the stored skills, readable and never changed here.
 */
class SkillEditingServiceTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");

    private final ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(Scope.of(Namespace.DEFAULT, ALICE));
    private final SkillRepository skillRepository = new InMemorySkillRepository(ScopeSupplier.local());

    @TempDir
    Path dir;

    private SkillEditingService service;

    @BeforeEach
    void setUp() throws Exception {
        Path alices = Files.createDirectories(dir.resolve("alice"));
        Files.writeString(alices.resolve("notes.md"), "---\ndescription: Use when taking notes\n---\nWrite them down.");
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(UserSkillDirectory.class, () -> UserSkillDirectory.of(dir.resolve("{user}").toString()));
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.provide(SkillRepository.class, () -> skillRepository);
        service = new DefaultSkillEditingService(registry);
    }

    private static Skill skill(String name, String instructions) {
        return Skill.create(name, null, instructions, List.of());
    }

    private static UnaryOperator<Skill> named(String name) {
        return skill -> skill.withFields(name, skill.description(), skill.instructions(), skill.tools(), skill.enabled());
    }

    private static UnaryOperator<Skill> instructed(String instructions) {
        return skill -> skill.withFields(skill.name(), skill.description(), instructions, skill.tools(), skill.enabled());
    }

    private static UnaryOperator<Skill> described(String description) {
        return skill -> skill.withFields(skill.name(), description, skill.instructions(), skill.tools(), skill.enabled());
    }

    private Skill release() {
        return service.create(Skill.create("release", "ops", "Use when releasing", "Tag, then push.",
                List.of("bash", "git")));
    }

    @Test
    void a_new_skill_is_switched_on_and_in_the_general_group_unless_it_says_otherwise() {
        Skill plain = service.create(SkillEditingService.draft().withFields("plain", null, "Do it.", List.of(), true));
        Skill off = service.create(skill("off", "Do it.").withGroup("Ops").withFields("off", null, "Do it.", List.of(),
                false));

        assertThat(plain.enabled()).isTrue();
        assertThat(plain.group()).isEqualTo(Skill.GENERAL);
        assertThat(plain.tools()).isEmpty();
        assertThat(plain.description()).isEmpty();
        assertThat(off.enabled()).isFalse();
        assertThat(off.group()).isEqualTo("ops");
    }

    @Test
    void what_the_store_owns_of_a_new_skill_is_the_stores() {
        Skill forged = new Skill(SkillId.of("mine"), "forged", null, null, "Do it.", List.of(), true, SkillSource.USER,
                "/etc", Instant.EPOCH, Instant.EPOCH, 9L);

        Skill created = service.create(forged);

        assertThat(created.id()).isNotEqualTo(SkillId.of("mine"));
        assertThat(created.source()).isEqualTo(SkillSource.MANAGED);
        assertThat(created.directory()).isNull();
        assertThat(created.createdAt()).isAfter(Instant.EPOCH);
        assertThat(created.version()).isEqualTo(1L);
    }

    @Test
    void a_change_that_changes_nothing_keeps_what_is_stored_and_what_the_store_owns_is_kept_whatever_it_says() {
        Skill stored = release();

        Skill unchanged = service.update(stored.id(), UnaryOperator.identity());
        Skill forging = service.update(stored.id(), skill -> new Skill(SkillId.of("other"), skill.name(),
                skill.description(), skill.group(), skill.instructions(), skill.tools(), skill.enabled(),
                SkillSource.USER, "/etc", Instant.EPOCH, Instant.EPOCH, 99L));

        assertThat(unchanged).usingRecursiveComparison().ignoringFields("updatedAt", "version").isEqualTo(stored);
        assertThat(unchanged.version()).isEqualTo(stored.version() + 1);
        assertThat(forging).usingRecursiveComparison().ignoringFields("updatedAt", "version").isEqualTo(stored);
    }

    @Test
    void every_field_given_is_changed() {
        Skill stored = release();

        Skill updated = service.update(stored.id(), skill -> skill.withGroup("urgent").withFields("hotfix",
                "Use when it burns", "Patch, then push.", List.of("git"), false));

        assertThat(updated.name()).isEqualTo("hotfix");
        assertThat(updated.description()).isEqualTo("Use when it burns");
        assertThat(updated.group()).isEqualTo("urgent");
        assertThat(updated.instructions()).isEqualTo("Patch, then push.");
        assertThat(updated.tools()).containsExactly("git");
        assertThat(updated.enabled()).isFalse();
    }

    @Test
    void no_description_tools_or_group_clear_them() {
        Skill stored = release();

        Skill updated = service.update(stored.id(), skill -> skill.withGroup(null).withFields(skill.name(), null,
                skill.instructions(), List.of(), skill.enabled()));

        assertThat(updated.description()).isEmpty();
        assertThat(updated.tools()).isEmpty();
        assertThat(updated.group()).isEqualTo(Skill.GENERAL);
    }

    @Test
    void a_skill_without_a_name_or_instructions_is_refused() {
        Skill stored = release();

        assertCode(() -> service.create(skill("empty", null)), "INVALID");
        assertCode(() -> service.create(skill("empty", " ")), "INVALID");
        assertCode(() -> service.create(skill(null, "Do it.")), "INVALID");
        assertCode(() -> service.update(stored.id(), instructed("")), "INVALID");
        assertCode(() -> service.update(stored.id(), named("")), "INVALID");
        assertThat(service.getSkill(stored.id())).isEqualTo(stored);
    }

    @Test
    void a_name_another_skill_has_is_taken() {
        Skill stored = release();
        service.create(skill("hotfix", "Patch."));

        assertCode(() -> service.create(skill("Release", "Again.")), "NAME_TAKEN");
        assertCode(() -> service.update(stored.id(), named("hotfix")), "NAME_TAKEN");
    }

    @Test
    void a_version_given_must_be_the_stored_one_and_one_left_out_changes_the_skill_as_stored() {
        Skill stored = release();
        service.update(stored.id(), stored.version(), described("Changed once"));

        assertThatThrownBy(() -> service.update(stored.id(), stored.version(), described("Stale")))
                .isInstanceOf(StaleVersionException.class);
        Skill updated = service.update(stored.id(), described("Changed twice"));

        assertThat(updated.description()).isEqualTo("Changed twice");
        assertThat(updated.version()).isEqualTo(stored.version() + 2);
    }

    @Test
    void the_callers_own_files_come_after_the_stored_skills_and_are_found_by_their_name() {
        Skill stored = release();

        assertThat(service.getSkills()).extracting(Skill::name, Skill::source)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("release", SkillSource.MANAGED),
                        org.assertj.core.groups.Tuple.tuple("notes", SkillSource.USER));
        assertThat(scope.runIn(Scope.of(Namespace.DEFAULT, BOB), () -> service.getSkills())).containsExactly(stored);
        assertThat(service.getSkill(SkillId.of("notes")).instructions()).isEqualTo("Write them down.");
        assertCode(() -> scope.runIn(Scope.of(Namespace.DEFAULT, BOB), () -> service.getSkill(SkillId.of("notes"))),
                "NOT_FOUND");
        assertThat(scope.runIn(Scope.system(Namespace.DEFAULT), () -> service.getSkills())).containsExactly(stored);
    }

    @Test
    void a_file_is_changed_where_it_lies_not_here() {
        assertThatThrownBy(() -> service.update(SkillId.of("notes"), instructed("Other.")))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.code()).isEqualTo(SkillEditingService.READ_ONLY));
        assertThatThrownBy(() -> service.delete(SkillId.of("notes")))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.code()).isEqualTo(SkillEditingService.READ_ONLY));
        assertThat(service.getSkill(SkillId.of("notes")).instructions()).isEqualTo("Write them down.");
    }

    @Test
    void a_skill_that_is_not_there_is_not_found() {
        SkillId nobody = SkillId.of("nobody");

        assertCode(() -> service.getSkill(nobody), "NOT_FOUND");
        assertCode(() -> service.update(nobody, instructed("Do it.")), "NOT_FOUND");
        assertCode(() -> service.delete(nobody), "NOT_FOUND");
    }

    @Test
    void a_deleted_skill_is_gone() {
        Skill stored = release();

        service.delete(stored.id());

        assertCode(() -> service.getSkill(stored.id()), "NOT_FOUND");
    }

    @Test
    void without_a_directory_of_the_users_own_only_the_stored_skills_are_listed() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.provide(SkillRepository.class, () -> new InMemorySkillRepository(ScopeSupplier.local()));

        assertThat(new DefaultSkillEditingService(registry).getSkills()).isEmpty();
    }

    private static void assertCode(ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
