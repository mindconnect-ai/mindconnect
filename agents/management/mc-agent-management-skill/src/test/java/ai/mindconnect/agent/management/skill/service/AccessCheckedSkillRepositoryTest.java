package ai.mindconnect.agent.management.skill.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import ai.mindconnect.common.DomainException;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;

/**
 * The stored skills as the registry hands them out: one the caller may not read does not exist for them, saving
 * and deleting one is managing it, the system does everything and so does everybody where no guard is
 * installed. A skill renamed or deleted is told to the access guard, so that the grants on its name go with it;
 * a name no model could type, or one another stored skill has, is refused whoever saves.
 */
class AccessCheckedSkillRepositoryTest {

    private static final Namespace TEST = new Namespace("test");
    /** Reads {@link #SECRET} and manages skills. */
    private static final UserId OWNER = UserId.of("ada");
    /** Manages skills, and reads all but {@link #SECRET}. */
    private static final UserId MANAGER = UserId.of("max");
    private static final UserId BEN = UserId.of("ben");
    private static final String SECRET = "secret";

    private final ScopeSupplier scope = ScopeSupplier.fixed(TEST);
    private final List<String> told = new CopyOnWriteArrayList<>();
    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return allows(scope.get().user(), action, what);
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            if (user == null) {
                return true;
            }
            String name = ((AccessResource.Skill) what).name();
            return switch (action) {
                case READ, USE -> !SECRET.equals(name) || user.equals(OWNER);
                case MANAGE -> user.equals(OWNER) || user.equals(MANAGER);
                default -> false;
            };
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(scope.get()), action, what);
            }
        }

        @Override
        public void renamed(AccessResource from, AccessResource to) {
            told.add("renamed " + ((AccessResource.Skill) from).name() + " to " + ((AccessResource.Skill) to).name());
        }

        @Override
        public void deleted(AccessResource what) {
            told.add("deleted " + ((AccessResource.Skill) what).name());
        }
    };
    private final SkillRepository raw = new InMemorySkillRepository(scope);
    private final SkillRepository skills = new AccessCheckedSkillRepository(raw, () -> Optional.of(guard));

    private static Skill skill(String name) {
        return Skill.create(name, "Use when " + name, "Do it.", List.of());
    }

    private <T> T as(UserId user, Callable<T> body) throws Exception {
        return scope.callIn(Scope.of(TEST, user), body);
    }

    @Test
    void a_new_skill_is_no_rename_a_changed_name_is_and_a_delete_is_told() {
        Skill saved = skills.save(Skill.create("summarize", "Summarizes.", "Summarize.", List.of()));
        Skill renamed = skills.save(saved.withFields("digest", saved.description(), saved.instructions(),
                saved.tools(), saved.enabled()));

        skills.deleteById(renamed.id());

        assertThat(told).containsExactly("renamed summarize to digest", "deleted digest");
        assertThat(skills.findAll()).isEmpty();
    }

    @Test
    void a_skill_a_user_may_not_read_does_not_exist_for_them() throws Exception {
        Skill secret = raw.save(skill(SECRET));
        raw.save(skill("release"));

        assertThat(as(BEN, skills::findAll)).extracting(Skill::name).containsExactly("release");
        assertThat(as(BEN, () -> skills.findById(secret.id()))).isEmpty();
        assertThat(as(BEN, () -> skills.findByName(SECRET))).isEmpty();
        assertThat(as(OWNER, () -> skills.findByName(SECRET))).isPresent();
        assertThat(skills.findAll()).as("the system reads every skill").hasSize(2);
    }

    @Test
    void saving_and_deleting_a_skill_is_the_managers() throws Exception {
        Skill release = raw.save(skill("release"));

        assertThatThrownBy(() -> as(BEN, () -> skills.save(skill("hotfix")))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> skills.save(release.withFields("release", "Changed.",
                release.instructions(), release.tools(), true)))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> {
            skills.deleteById(release.id());
            return null;
        })).isInstanceOf(AccessDeniedException.class);
        assertThat(raw.findAll()).extracting(Skill::name).containsExactly("release");

        assertThat(as(MANAGER, () -> skills.save(skill("hotfix")))).isNotNull();
        assertThat(skills.save(skill("by-the-system"))).as("the system shapes every skill").isNotNull();
        as(MANAGER, () -> {
            skills.deleteById(release.id());
            return null;
        });
        assertThat(raw.findAll()).extracting(Skill::name).containsExactly("by-the-system", "hotfix");
    }

    @Test
    void without_a_guard_everybody_reads_saves_and_deletes() throws Exception {
        SkillRepository unguarded = new AccessCheckedSkillRepository(raw, Optional::empty);
        raw.save(skill(SECRET));

        Skill saved = as(BEN, () -> unguarded.save(skill("release")));

        assertThat(as(BEN, unguarded::findAll)).extracting(Skill::name).containsExactly("release", SECRET);
        as(BEN, () -> {
            unguarded.deleteById(saved.id());
            return null;
        });
        assertThat(raw.findAll()).extracting(Skill::name).containsExactly(SECRET);
    }

    @Test
    void a_name_no_model_could_type_is_invalid() {
        assertCode(() -> skills.save(skill("weekly report")), "INVALID");
        assertCode(() -> skills.save(skill(null)), "INVALID");
        assertCode(() -> skills.save(skill(" ")), "INVALID");
        assertThat(skills.findAll()).isEmpty();
    }

    @Test
    void a_name_another_stored_skill_has_whatever_its_case_is_taken_on_create_and_on_rename() {
        skills.save(skill("release"));
        Skill hotfix = skills.save(skill("hotfix"));

        assertCode(() -> skills.save(skill("RELEASE")), "NAME_TAKEN");
        assertCode(() -> skills.save(hotfix.withFields("release", hotfix.description(), hotfix.instructions(),
                hotfix.tools(), true)), "NAME_TAKEN");
        assertThat(skills.findAll()).extracting(Skill::name).containsExactly("hotfix", "release");
    }

    @Test
    void a_name_an_unreadable_skill_has_is_taken_without_telling_of_that_skill() throws Exception {
        Skill secret = raw.save(skill(SECRET));

        assertThatThrownBy(() -> as(MANAGER, () -> skills.save(skill(SECRET))))
                .isInstanceOfSatisfying(DomainException.class, e -> {
                    assertThat(e.code()).isEqualTo("NAME_TAKEN");
                    assertThat(e.getMessage()).doesNotContain(secret.id().value());
                });
        assertThat(raw.findAll()).containsExactly(secret);
    }

    @Test
    void a_skill_keeping_its_own_name_breaks_no_rule() {
        Skill saved = skills.save(skill("release"));

        Skill changed = skills.save(saved.withFields("release", "Use when cutting a release", saved.instructions(),
                saved.tools(), true));

        assertThat(changed.description()).isEqualTo("Use when cutting a release");
    }

    private static void assertCode(ThrowingCallable save, String code) {
        assertThatThrownBy(save).isInstanceOfSatisfying(DomainException.class,
                refusal -> assertThat(refusal.code()).isEqualTo(code));
    }
}
