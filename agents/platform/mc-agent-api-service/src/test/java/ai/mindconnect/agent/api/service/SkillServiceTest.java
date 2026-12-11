package ai.mindconnect.agent.api.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.agent.management.skill.service.AccessCheckedSkillRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;

/**
 * What a {@link SkillEdit} means for a stored skill — a field left out keeps, an empty one clears where a skill
 * can be without it — and the caller's own files beside the stored skills, readable and never changed here.
 */
class SkillServiceTest {

    private static final UserId ALICE = UserId.of("alice");

    @TempDir
    Path dir;

    private SkillService service;

    @BeforeEach
    void setUp() throws Exception {
        Path alices = Files.createDirectories(dir.resolve("alice"));
        Files.writeString(alices.resolve("notes.md"), "---\ndescription: Use when taking notes\n---\nWrite them down.");
        service = new SkillService(new AccessCheckedSkillRepository(new InMemorySkillRepository(ScopeSupplier.local()),
                Optional::empty), () -> Optional.of(UserSkillDirectory.of(dir.resolve("{user}").toString())));
    }

    private static SkillEdit edit(String name, String instructions) {
        return new SkillEdit(null, name, null, null, instructions, null, null);
    }

    private Skill release() {
        return service.create(new SkillEdit(null, "release", "Use when releasing", "ops", "Tag, then push.",
                List.of("bash", "git"), null));
    }

    @Test
    void a_new_skill_is_switched_on_and_in_the_general_group_unless_the_edit_says_otherwise() {
        Skill plain = service.create(edit("plain", "Do it."));
        Skill off = service.create(new SkillEdit(null, "off", null, "Ops", "Do it.", null, false));

        assertThat(plain.enabled()).isTrue();
        assertThat(plain.group()).isEqualTo(Skill.GENERAL);
        assertThat(plain.tools()).isEmpty();
        assertThat(plain.description()).isEmpty();
        assertThat(off.enabled()).isFalse();
        assertThat(off.group()).isEqualTo("ops");
    }

    @Test
    void a_field_left_out_keeps_what_is_stored() {
        Skill stored = release();

        Skill updated = service.update(stored.id(), new SkillEdit(null, null, null, null, null, null, null), ALICE);

        assertThat(updated).usingRecursiveComparison().ignoringFields("updatedAt", "version").isEqualTo(stored);
        assertThat(updated.version()).isEqualTo(stored.version() + 1);
    }

    @Test
    void every_field_given_is_changed() {
        Skill stored = release();

        Skill updated = service.update(stored.id(), new SkillEdit(null, "hotfix", "Use when it burns", "urgent",
                "Patch, then push.", List.of("git"), false), ALICE);

        assertThat(updated.name()).isEqualTo("hotfix");
        assertThat(updated.description()).isEqualTo("Use when it burns");
        assertThat(updated.group()).isEqualTo("urgent");
        assertThat(updated.instructions()).isEqualTo("Patch, then push.");
        assertThat(updated.tools()).containsExactly("git");
        assertThat(updated.enabled()).isFalse();
    }

    @Test
    void an_empty_description_tools_and_group_clear_them() {
        Skill stored = release();

        Skill updated = service.update(stored.id(), new SkillEdit(null, null, "", "", null, List.of(), null), ALICE);

        assertThat(updated.description()).isEmpty();
        assertThat(updated.tools()).isEmpty();
        assertThat(updated.group()).isEqualTo(Skill.GENERAL);
    }

    @Test
    void a_skill_without_a_name_or_instructions_is_refused() {
        Skill stored = release();

        assertCode(() -> service.create(edit("empty", null)), "INVALID");
        assertCode(() -> service.create(edit("empty", " ")), "INVALID");
        assertCode(() -> service.create(edit(null, "Do it.")), "INVALID");
        assertCode(() -> service.update(stored.id(), edit(null, ""), ALICE), "INVALID");
        assertCode(() -> service.update(stored.id(), edit("", null), ALICE), "INVALID");
        assertThat(service.getSkill(stored.id(), ALICE)).isEqualTo(stored);
    }

    @Test
    void a_name_another_skill_has_is_taken() {
        Skill stored = release();
        service.create(edit("hotfix", "Patch."));

        assertCode(() -> service.create(edit("Release", "Again.")), "NAME_TAKEN");
        assertCode(() -> service.update(stored.id(), edit("hotfix", null), ALICE), "NAME_TAKEN");
    }

    @Test
    void a_version_given_must_be_the_stored_one_and_one_left_out_changes_the_skill_as_stored() {
        Skill stored = release();
        service.update(stored.id(), new SkillEdit(stored.version(), null, "Changed once", null, null, null, null), ALICE);

        assertThatThrownBy(() -> service.update(stored.id(), new SkillEdit(stored.version(), null, "Stale", null, null,
                null, null), ALICE)).isInstanceOf(StaleVersionException.class);
        Skill updated = service.update(stored.id(), new SkillEdit(null, null, "Changed twice", null, null, null, null),
                ALICE);

        assertThat(updated.description()).isEqualTo("Changed twice");
        assertThat(updated.version()).isEqualTo(stored.version() + 2);
    }

    @Test
    void the_callers_own_files_come_after_the_stored_skills_and_are_found_by_their_name() {
        Skill stored = release();

        assertThat(service.getSkills(ALICE)).extracting(Skill::name, Skill::source)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("release", SkillSource.MANAGED),
                        org.assertj.core.groups.Tuple.tuple("notes", SkillSource.USER));
        assertThat(service.getSkills(UserId.of("bob"))).containsExactly(stored);
        assertThat(service.getSkill(SkillId.of("notes"), ALICE).instructions()).isEqualTo("Write them down.");
        assertCode(() -> service.getSkill(SkillId.of("notes"), UserId.of("bob")), "NOT_FOUND");
    }

    @Test
    void a_file_is_changed_where_it_lies_not_here() {
        assertThatThrownBy(() -> service.update(SkillId.of("notes"), edit(null, "Other."), ALICE))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.code()).isEqualTo(ApiError.Code.READ_ONLY));
        assertThatThrownBy(() -> service.delete(SkillId.of("notes"), ALICE))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.code()).isEqualTo(ApiError.Code.READ_ONLY));
        assertThat(service.getSkill(SkillId.of("notes"), ALICE).instructions()).isEqualTo("Write them down.");
    }

    @Test
    void a_skill_that_is_not_there_is_not_found() {
        SkillId nobody = SkillId.of("nobody");

        assertCode(() -> service.getSkill(nobody, ALICE), "NOT_FOUND");
        assertCode(() -> service.update(nobody, edit(null, "Do it."), ALICE), "NOT_FOUND");
        assertCode(() -> service.delete(nobody, ALICE), "NOT_FOUND");
    }

    @Test
    void a_deleted_skill_is_gone() {
        Skill stored = release();

        service.delete(stored.id(), ALICE);

        assertCode(() -> service.getSkill(stored.id(), ALICE), "NOT_FOUND");
    }

    @Test
    void without_a_directory_of_the_users_own_only_the_stored_skills_are_listed() {
        SkillService storedOnly = new SkillService(new InMemorySkillRepository(ScopeSupplier.local()), Optional::empty);

        assertThat(storedOnly.getSkills(ALICE)).isEmpty();
    }

    private static void assertCode(ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
