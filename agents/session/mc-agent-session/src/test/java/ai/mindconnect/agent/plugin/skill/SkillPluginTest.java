package ai.mindconnect.agent.plugin.skill;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.ToolInvocation;
import ai.mindconnect.agent.session.port.in.SessionSkillCatalog;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** A loaded skill is told with where it was found, so whoever follows the session need not read paths. */
class SkillPluginTest {

    private static final Session SESSION = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null,
            Map.of(), Instant.EPOCH);
    private static final AgentContext CODER = new AgentContext(SESSION,
            AgentDefinition.of("coder", "any")
                    .withDescription("Codes.")
                    .withInstructions("You code."), TurnId.of("t1"));

    private final List<TurnEvent> told = new CopyOnWriteArrayList<>();
    private final SessionEventPublisher publisher = new SessionEventPublisher() {
        @Override
        public void publish(TurnEvent event) {
            told.add(event);
        }

        @Override
        public void publish(SessionLifecycleEvent event) {
        }
    };

    @Test
    void a_loaded_skill_is_told_with_its_origin_and_a_failed_load_not_at_all() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.contribute(SessionSkillResolver.class, SessionSkillResolver.of(SkillResolver.of(
                SkillDefinition.of("java-test", "How tests are written.", "Write a main.").withOrigin("this project"))));
        registry.provide(SessionEventPublisher.class, () -> publisher);
        registry.add(new SkillPlugin());
        registry.start();

        load(registry, "java-test", ToolOutput.ok("Write a main."));
        load(registry, "nothing", ToolOutput.failed("Error: there is no skill named nothing"));

        assertThat(told).singleElement().satisfies(event -> {
            assertThat(event.sessionId()).isEqualTo(SESSION.id());
            assertThat(event.as(SkillPlugin.SKILL_LOADED))
                    .contains(new SkillPlugin.SkillLoaded("java-test", "this project"));
        });
    }

    @Test
    void a_skill_loaded_under_a_bindings_alias_with_its_name_fixed_is_told_too() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.contribute(SessionSkillResolver.class, SessionSkillResolver.of(SkillResolver.of(
                SkillDefinition.of("java-test", "How tests are written.", "Write a main."))));
        registry.provide(SessionEventPublisher.class, () -> publisher);
        registry.add(new SkillPlugin());
        registry.start();
        AgentContext reader = new AgentContext(SESSION, AgentDefinition.of("coder", "any")
                .withDescription("Codes.")
                .withInstructions("You code.")
                .withToolBindings(ToolBinding.of("read_howto").forTool("skill").withFixedParameter("name", "java-test")),
                TurnId.of("t1"));

        registry.run(SessionHook.TOOL_CALL, new ToolInvocation(reader,
                new ToolCall("c1", "read_howto", Map.of(), "skill"), Optional.empty()), running -> ToolOutput.ok("Write a main."));

        assertThat(told).singleElement().satisfies(event -> assertThat(event.as(SkillPlugin.SKILL_LOADED))
                .contains(new SkillPlugin.SkillLoaded("java-test", null)));
    }

    @Test
    void a_skill_the_sessions_user_may_not_use_is_not_there_for_them_and_a_system_session_has_every_skill() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.contribute(SessionSkillResolver.class, SessionSkillResolver.of(SkillResolver.of(
                SkillDefinition.of("java-test", "How tests are written.", "Write a main."),
                SkillDefinition.of("trading", "How to trade.", "Buy low."))));
        registry.provide(AccessGuard.class, () -> new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return true;
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return !(action == AccessAction.USE && what.equals(AccessResource.Skill.of("trading")));
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
            }
        });
        registry.add(new SkillPlugin());
        registry.start();
        AgentContext system = new AgentContext(new Session(SessionId.of("s2"), null, Optional.empty(), null,
                Map.of(), Instant.EPOCH), CODER.agent(), TurnId.of("t2"));

        String adas = registry.run(SessionHook.INSTRUCTIONS, CODER, context -> "You code.");
        String systems = registry.run(SessionHook.INSTRUCTIONS, system, context -> "You code.");

        assertThat(adas).contains("java-test").doesNotContain("trading");
        assertThat(systems).contains("java-test", "trading");
    }

    @Test
    void the_catalog_answers_the_skills_the_agent_picked_as_far_as_the_sessions_user_may_use_them() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.contribute(SessionSkillResolver.class, SessionSkillResolver.of(SkillResolver.of(
                SkillDefinition.of("java-test", "How tests are written.", "Write a main."),
                SkillDefinition.of("release", "How a release is cut.", "Tag it."),
                SkillDefinition.of("trading", "How to trade.", "Buy low."))));
        registry.provide(AccessGuard.class, () -> new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return true;
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return !what.equals(AccessResource.Skill.of("trading"));
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
            }
        });
        registry.add(new SkillPlugin());
        registry.start();
        SessionSkillCatalog catalog = registry.get(SessionSkillCatalog.class);
        AgentDefinition picking = CODER.agent().withSkills(List.of("JAVA-TEST", "trading"));

        assertThat(catalog.usableBy(CODER.agent(), SESSION).all()).extracting(SkillDefinition::name)
                .containsExactly("java-test", "release");
        assertThat(catalog.usableBy(picking, SESSION).all()).extracting(SkillDefinition::name)
                .containsExactly("java-test");
        assertThat(catalog.usableBy(picking, SESSION).resolve("Java-Test")).isPresent();
        assertThat(catalog.usableBy(picking, SESSION).resolve("release")).isEmpty();
    }

    private static void load(PluginRegistry registry, String skill, ToolOutput output) {
        registry.run(SessionHook.TOOL_CALL, new ToolInvocation(CODER,
                ToolCall.of("c1", "skill", Map.of("name", skill)), Optional.empty()), running -> output);
    }
}
