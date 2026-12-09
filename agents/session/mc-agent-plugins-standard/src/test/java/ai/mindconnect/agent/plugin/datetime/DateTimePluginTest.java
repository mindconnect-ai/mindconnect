package ai.mindconnect.agent.plugin.datetime;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.PromptVariableProvider;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

class DateTimePluginTest {

    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("planner")
            .description("Plans.")
            .instructions("You plan.")
            .model("any")
            .toolBindings(List.of(ToolBinding.of("bash")))
            .maxRounds(5)
            .build();
    // 22:30 UTC on the 24th is half past midnight on the 25th in Zurich.
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-24T22:30:00Z"), ZoneOffset.UTC);

    private final PluginRegistry registry = zurich();

    private static PluginRegistry zurich() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(Clock.class, () -> CLOCK);
        registry.provide(UserTimeZone.class, () -> user -> ZoneId.of("Europe/Zurich"));
        return registry.install(new DateTimePlugin());
    }

    @Test
    void a_template_can_refer_to_the_users_date_and_time() {
        Map<String, Object> variables = variables(session(UserId.of("ada")));

        assertThat(variables).containsEntry("current_date", "2026-09-25")
                .containsEntry("current_time", "00:30").containsEntry("time_zone", "Europe/Zurich")
                .containsEntry("current_datetime", "2026-09-24T22:30:00Z");
    }

    @Test
    void the_instructions_say_what_day_it_is_for_the_user() {
        AgentContext context = new AgentContext(session(UserId.of("ada")), AGENT, TurnId.of("t1"));

        String instructions = registry.run(SessionHook.INSTRUCTIONS, context, ignored -> "You plan.");

        assertThat(instructions).startsWith("You plan.\n\n## Date and time\n"
                + "Today is Friday, 25 September 2026 (Europe/Zurich, UTC+02:00).");
    }

    @Test
    void the_time_of_day_is_left_to_the_tool_only_where_the_agent_has_it() {
        AgentDefinition timed = AgentDefinition.builder()
                .name("planner")
                .description("Plans.")
                .instructions("You plan.")
                .model("any")
                .toolBindings(List.of(ToolBinding.of("bash"), ToolBinding.of(DateTimePlugin.TIME_TOOL)))
                .maxRounds(5)
                .build();

        assertThat(instructions(timed)).endsWith(" For the time of day, call get_current_datetime.");
        assertThat(instructions(AGENT)).doesNotContain("get_current_datetime").endsWith("are in Europe/Zurich too.");
    }

    private String instructions(AgentDefinition agent) {
        return registry.run(SessionHook.INSTRUCTIONS, new AgentContext(session(UserId.of("ada")), agent, TurnId.of("t1")),
                ignored -> "You plan.");
    }

    private Map<String, Object> variables(Session session) {
        Map<String, Object> variables = new HashMap<>();
        registry.all(PromptVariableProvider.class).forEach(provider ->
                variables.putAll(provider.variables(AGENT, session)));
        return variables;
    }

    private static Session session(UserId user) {
        return new Session(SessionId.of("s1"), user, Optional.empty(), null, Map.of(), Instant.EPOCH);
    }
}
