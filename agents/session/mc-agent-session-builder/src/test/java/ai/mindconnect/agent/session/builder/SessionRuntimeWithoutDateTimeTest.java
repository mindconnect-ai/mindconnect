package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.plugin.datetime.DateTimePlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** Without the date and time, an agent's instructions still know who and where they are, and lengths are still counted. */
class SessionRuntimeWithoutDateTimeTest {

    @Test
    void the_plain_facts_and_the_token_counter_stay_when_the_date_and_time_go() throws Exception {
        ScriptedModel model = new ScriptedModel();
        PluginRegistry registry = new DefaultPluginRegistry();
        AgentDefinition agent = AgentDefinition.builder()
                .name("planner")
                .description("Plans.")
                .instructions("You are {{ agent_name }}.")
                .model("any")
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
                .promptRenderer((template, variables) -> template.replace("{{ agent_name }}",
                        String.valueOf(variables.get("agent_name"))))
                .without(DateTimePlugin.class).without(SessionTitleGeneratorPlugin.class).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(agent));
            model.answer(TurnMessage.assistant("Done."));
            runtime.turnService().run(TurnRequest.text(session.id(), "Plan."));

            String instructions = model.nextRequest().instructions();
            assertThat(instructions).startsWith("You are planner.").doesNotContain("## Date and time");
            assertThat(registry.find(TokenCounter.class)).isPresent();
        }
    }
}
