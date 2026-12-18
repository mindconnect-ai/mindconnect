package ai.mindconnect.namespace.access.check;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import ai.mindconnect.common.NotFoundException;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import ai.mindconnect.common.DomainException;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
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
 * a name an unreadable skill has stays taken.
 */
class AccessCheckedSkillRepositoryTest {

    private static final Namespace TEST = new Namespace("test");
    /** Reads {@link #SECRET} and manages skills. */
    private static final UserId OWNER = UserId.of("ada");
    /** Manages skills, and reads all but {@link #SECRET}. */
    private static final UserId MANAGER = UserId.of("max");
    private static final UserId BEN = UserId.of("ben");
    private static final String SECRET = "secret";

    private final ScopeSupplier scope = ScopeSupplier.withHome(TEST);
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
    };
    private final AccessGrantFollower follower = new AccessGrantFollower() {
        @Override
        public void onRenamed(AccessResource from, AccessResource to) {
            told.add("renamed " + ((AccessResource.Skill) from).name() + " to " + ((AccessResource.Skill) to).name());
        }

        @Override
        public void onDeleted(AccessResource what) {
            told.add("deleted " + ((AccessResource.Skill) what).name());
        }
    };
    private final SkillRepository raw = new InMemorySkillRepository(scope);
    private final SkillRepository skills = new AccessCheckedSkillRepository(raw, guard, follower);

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
    void a_rename_needs_manage_on_the_stored_and_on_the_new_name() {
        Skill payroll = raw.save(skill("payroll"));
        Skill mine = raw.save(skill("mine-a"));
        AccessGuard minesOnly = new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return action != AccessAction.MANAGE || ((AccessResource.Skill) what).name().startsWith("mine-");
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return allows(action, what);
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
                if (!allows(action, what)) {
                    throw new AccessDeniedException(AccessPrincipal.of(Scope.local()), action, what);
                }
            }
        };
        SkillRepository checked = new AccessCheckedSkillRepository(raw, minesOnly, follower);

        assertThatThrownBy(() -> checked.save(renamed(payroll, "mine-x"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> checked.save(renamed(mine, "payroll-2"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> checked.deleteById(payroll.id())).isInstanceOf(AccessDeniedException.class);
        assertThat(raw.findAll()).extracting(Skill::name).containsExactlyInAnyOrder("payroll", "mine-a");
        assertThat(told).isEmpty();

        Skill mineB = checked.save(renamed(mine, "mine-b"));
        checked.deleteById(mineB.id());
        assertThat(told).as("told only of what the guard let manage").containsExactly("renamed mine-a to mine-b",
                "deleted mine-b");
    }

    @Test
    void a_skill_one_may_not_read_is_not_there_to_change_or_delete() throws Exception {
        Skill secret = raw.save(skill(SECRET));

        assertThatThrownBy(() -> as(MANAGER, () -> skills.save(renamed(secret, "mine"))))
                .isInstanceOf(NotFoundException.class).hasMessage("Skill not found: " + secret.id().value());
        as(MANAGER, () -> {
            skills.deleteById(secret.id());
            return null;
        });
        assertThat(raw.findById(secret.id())).get().extracting(Skill::name).isEqualTo(SECRET);
        assertThat(told).isEmpty();
    }

    private static Skill renamed(Skill skill, String name) {
        return skill.withFields(name, skill.description(), skill.instructions(), skill.tools(), skill.enabled());
    }
}
