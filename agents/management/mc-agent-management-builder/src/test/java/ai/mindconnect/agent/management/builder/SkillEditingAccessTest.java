package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.UnaryOperator;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.skill.SkillEditingService;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.plugin.Plugin;

/**
 * The skill editing the runtime offers asks the access policy as the store of skills does: the namespace's manager
 * and the system edit, a user reads but may not edit, a skill a user may not read does not exist for them, and
 * nobody edits nothing. A user's own skill files are theirs alone: listed and refused as read-only for them, not
 * there for anybody else.
 */
class SkillEditingAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BEN = UserId.of("ben");
    private static final SkillId NOTES = SkillId.of("notes");

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private SkillEditingService editing;

    @BeforeEach
    void setUp() throws Exception {
        Path annas = Files.createDirectories(data.resolve("skills").resolve("anna"));
        Files.writeString(annas.resolve("notes.md"), "---\ndescription: Use when taking notes\n---\nWrite them down.");
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data).skillDirectory(data.resolve("skills").resolve("{user}"))
                .without(SessionTitleGeneratorPlugin.class)
                .plugin(Plugin.of("secret-is-annas", registry -> registry.contribute(AccessRule.class,
                        (who, action, what) -> what instanceof AccessResource.Skill skill
                                && skill.name().equals("secret") && !who.isSystem() && !who.is(CAROL)
                                ? (who.is(ANNA) ? AccessVote.ALLOW : AccessVote.DENY) : AccessVote.ABSTAIN)))
                .build();
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        editing = runtime.get(SkillEditingService.class);
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void the_manager_and_the_system_edit_a_user_reads_but_may_not_edit() throws Exception {
        Skill created = as(Scope.of(ACME, CAROL), () -> editing.create(skill("release")));
        Skill changed = as(Scope.system(ACME), () -> editing.update(created.id(), described("Ships.")));
        assertThat(changed.description()).isEqualTo("Ships.");

        assertThat(as(Scope.of(ACME, ANNA), () -> editing.getSkill(created.id()))).isNotNull();
        assertThatThrownBy(() -> as(Scope.of(ACME, ANNA), () -> editing.update(created.id(), described("Mine."))))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(Scope.of(ACME, ANNA), () -> editing.create(skill("mine"))))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(Scope.of(ACME), () -> editing.create(skill("nobodys"))))
                .isInstanceOfAny(AccessDeniedException.class, IllegalStateException.class);
    }

    @Test
    void a_skill_a_user_may_not_read_does_not_exist_for_them() throws Exception {
        Skill secret = as(Scope.of(ACME, CAROL), () -> editing.create(skill("secret")));

        assertThat(as(Scope.of(ACME, ANNA), () -> editing.getSkill(secret.id()))).isNotNull();
        assertThat(as(Scope.of(ACME, BEN), () -> editing.getSkills())).isEmpty();
        assertCode(() -> as(Scope.of(ACME, BEN), () -> editing.getSkill(secret.id())), "NOT_FOUND");
        assertCode(() -> as(Scope.of(ACME, BEN), () -> editing.update(secret.id(), described("Gone."))), "NOT_FOUND");
        assertCode(() -> as(Scope.of(ACME, BEN), () -> {
            editing.delete(secret.id());
            return null;
        }), "NOT_FOUND");
        assertThat(as(Scope.system(ACME), () -> editing.getSkill(secret.id()))).isNotNull();
    }

    @Test
    void a_users_own_skill_files_are_theirs_alone_and_read_only() throws Exception {
        assertThat(as(Scope.of(ACME, ANNA), () -> editing.getSkills())).extracting(Skill::id).containsExactly(NOTES);
        assertThat(as(Scope.of(ACME, ANNA), () -> editing.getSkill(NOTES)).instructions())
                .isEqualTo("Write them down.");
        assertCode(() -> as(Scope.of(ACME, ANNA), () -> editing.update(NOTES, described("Other."))),
                SkillEditingService.READ_ONLY);

        assertThat(as(Scope.of(ACME, BEN), () -> editing.getSkills())).isEmpty();
        assertCode(() -> as(Scope.of(ACME, BEN), () -> editing.getSkill(NOTES)), "NOT_FOUND");
        assertCode(() -> as(Scope.of(ACME, BEN), () -> editing.update(NOTES, described("Other."))), "NOT_FOUND");
        assertCode(() -> as(Scope.system(ACME), () -> editing.getSkill(NOTES)), "NOT_FOUND");
        assertCode(() -> as(Scope.of(ACME), () -> editing.getSkill(NOTES)), "NOT_FOUND");
    }

    private static Skill skill(String name) {
        return SkillEditingService.draft().withFields(name, null, "Do it.", List.of(), true);
    }

    private static UnaryOperator<Skill> described(String description) {
        return skill -> skill.withFields(skill.name(), description, skill.instructions(), skill.tools(), skill.enabled());
    }

    private static void assertCode(ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private <T> T as(Scope scope, Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(scope, body);
    }
}
