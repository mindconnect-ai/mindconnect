package ai.mindconnect.agent.management.directory;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.management.skill.service.AccessCheckedSkillRepository;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.session.directory.SkillFilePlugin;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.scope.Namespace;

/**
 * An agent's skills come from the project's files, the user's files and the store; the more
 * specific place wins a name, and a stored skill switched off is not offered.
 */
class SkillSourcePluginTest {

    @TempDir
    Path dir;

    private final SkillRepository stored = new InMemorySkillRepository(ScopeSupplier.local());

    @Test
    void theProjectsSkillWinsOverTheUsers_andTheUsersOverTheStoredOne() throws Exception {
        stored.save(Skill.create("report", "Stored way.", "Write it the stored way.", List.of()));
        stored.save(Skill.create("stored-only", "Only stored.", "Do it.", List.of()));
        stored.save(Skill.create("hidden", "Off.", "Do it.", List.of())
                .withFields("hidden", "Off.", "Do it.", List.of(), false));
        Path users = Files.createDirectories(dir.resolve("skills-of").resolve("ada"));
        Files.writeString(users.resolve("report.md"), "Write it the user's way.");
        Files.writeString(users.resolve("mine.md"), "Ada's own.");
        Path project = Files.createDirectories(dir.resolve("project"));
        Path projectSkills = Files.createDirectories(project.resolve(".mindconnect").resolve("skills"));
        Files.writeString(projectSkills.resolve("report.md"), "Write it the project's way.");
        Session session = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null,
                Map.of(Session.WORKING_DIRECTORY, project.toString()), Instant.EPOCH);

        SkillResolver skills = skills(dir.resolve("skills-of").resolve("{user}").toString(), session);

        assertThat(skills.all()).extracting(SkillDefinition::name)
                .containsExactlyInAnyOrder("mine", "report", "stored-only");
        assertThat(skills.resolve("report").orElseThrow().instructions()).contains("the project's way");
        // Somebody else, working nowhere: the stored skills only.
        Session other = new Session(SessionId.of("s2"), UserId.of("bob"), Optional.empty(), null, Map.of(), Instant.EPOCH);
        SkillResolver others = skills(dir.resolve("skills-of").resolve("{user}").toString(), other);
        assertThat(others.all()).extracting(SkillDefinition::name).containsExactly("report", "stored-only");
        assertThat(others.resolve("report").orElseThrow().instructions()).contains("the stored way");
    }

    @Test
    void the_stored_skills_are_read_as_the_system_whoever_the_work_runs_for_so_the_session_asks_using_them_once() {
        stored.save(Skill.create("payroll", "Pays.", "Pay.", List.of()));
        UserId ada = UserId.of("ada");
        ScopeSupplier scope = ScopeSupplier.fixed(Scope.of(Namespace.DEFAULT, ada));
        AccessGuard nobodyReadsPayroll = new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return scope.get().user() == null || !(what instanceof AccessResource.Skill skill
                        && skill.name().equals("payroll"));
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return allows(action, what);
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
                if (!allows(action, what)) {
                    throw new AccessDeniedException(AccessPrincipal.of(scope.get()), action, what);
                }
            }
        };
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.provide(SkillRepository.class, () -> new AccessCheckedSkillRepository(stored,
                () -> Optional.of(nobodyReadsPayroll), Optional::empty));
        registry.install(new SkillSourcePlugin());
        Session adas = new Session(SessionId.of("s1"), ada, Optional.empty(), null, Map.of(), Instant.EPOCH);

        assertThat(registry.get(SkillRepository.class).findAll()).as("ada reads no payroll skill").isEmpty();
        assertThat(SessionSkillResolver.combinedEachTime(() -> registry.all(SessionSkillResolver.class))
                .forSession(adas).all()).extracting(SkillDefinition::name).containsExactly("payroll");
    }

    private SkillResolver skills(String userSkills, Session session) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.set(SkillFilePlugin.USER_SKILLS, userSkills);
        registry.provide(SkillRepository.class, () -> stored);
        registry.install(new SkillSourcePlugin());
        return SessionSkillResolver.combinedEachTime(() -> registry.all(SessionSkillResolver.class)).forSession(session);
    }
}
