package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** A session's usage: the model calls of its own turns, per model, with or without its sub-agents' sessions. */
@Timeout(20)
class SessionUsageTest {

    private static final AgentDefinition RESEARCHER = AgentDefinition.builder()
            .name("researcher")
            .description("Researches.")
            .instructions("You research.")
            .modelSettings(ModelSettings.ofModel("small"))
            .build();
    private static final AgentDefinition ASSISTANT = AgentDefinition.builder()
            .name("assistant")
            .description("Helps.")
            .instructions("You help.")
            .modelSettings(ModelSettings.ofModel("fast"))
            .build();

    private final ScriptedModel researcher = new ScriptedModel().usage(50, 5).answer("Found it.");
    private final ScriptedModel model = new ScriptedModel().forAgent("You research", researcher);
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final SessionRuntime runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
            .agent(RESEARCHER).without(SessionTitleGeneratorPlugin.class).build();
    private final SessionService sessionService = registry.get(SessionService.class);

    @AfterEach
    void close() {
        runtime.close();
    }

    @Test
    void two_turns_on_different_models_are_summed_and_kept_apart_per_model() {
        model.usage(100, 10).answer("First.").usage(200, 20).answer("Second.");
        Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));
        runtime.turnService().ask(session.id(), "One?");
        sessionService.changeAgent(session.id(), ASSISTANT.toBuilder().modelSettings(ModelSettings.ofModel("strong")).build());

        runtime.turnService().ask(session.id(), "Two?");

        SessionUsage usage = sessionService.getUsage(session.id());
        assertThat(usage.total()).isEqualTo(Usage.of(300, 30));
        assertThat(usage.byModel()).extracting(SessionUsage.ModelUsage::llmConfigName, SessionUsage.ModelUsage::usage)
                .containsExactly(tuple("fast", Usage.of(100, 10)), tuple("strong", Usage.of(200, 20)));
        assertThat(usage.byModel()).allSatisfy(entry -> assertThat(entry.day()).isNotNull());
    }

    @Test
    void a_sub_agents_calls_are_in_its_own_session_and_counted_with_the_child_sessions() {
        model.usage(100, 10)
                .callTool("run_agent", Map.of("name", "researcher", "message", "Find SUP-42."))
                .answer("It is found.");
        Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT.toBuilder().subAgents(List.of("researcher")).build()));

        runtime.turnService().ask(session.id(), "Where is SUP-42?");

        assertThat(sessionService.getUsage(session.id()).total()).isEqualTo(Usage.of(200, 20));
        SessionUsage withChildren = sessionService.getUsageIncludingChildSessions(session.id());
        assertThat(withChildren.total()).isEqualTo(Usage.of(250, 25));
        assertThat(withChildren.byModel()).extracting(SessionUsage.ModelUsage::llmConfigName)
                .containsExactly("fast", "small");
    }

    @Test
    void a_fork_counts_its_own_turns_and_not_the_history_it_started_with() {
        model.usage(100, 10).answer("Before the fork.").answer("In the fork.");
        Session source = runtime.sessionService().open(SessionSpec.of(ASSISTANT));
        runtime.turnService().ask(source.id(), "Before?");
        Session fork = runtime.sessionService().open(SessionSpec.forkOf(source));

        runtime.turnService().ask(fork.id(), "After?");

        assertThat(sessionService.getUsage(fork.id()).total()).isEqualTo(Usage.of(100, 10));
        assertThat(sessionService.getUsage(source.id()).total()).isEqualTo(Usage.of(100, 10));
    }
}
