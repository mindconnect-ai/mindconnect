package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.Marker;
import org.slf4j.event.Level;
import org.slf4j.helpers.LegacyAbstractLogger;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.schema.Schema;

/**
 * The check of an agent's bindings runs once per agent, counts a tool a plugin added to the offer as
 * there, fails a shaping binding to an unknown tool only where no tool registry decides the tools, and
 * otherwise lets the turn go on.
 */
class ToolBindingCheckTest {

    private static final Tool LOOKUP = Tool.of("lookup", "Looks up.", Schema.object(), arguments -> "found");
    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("clerk")
            .description("Looks up.")
            .instructions("You look up.")
            .model("any")
            .toolBindings(
                    ToolBinding.of("lookup"),
                    ToolBinding.of("fetch_tool_result"),
                    ToolBinding.of("mail_send").withDescription("Sends a mail."))
            .build();
    private static final List<ToolDefinition> OFFERED = List.of(LOOKUP.definition(),
            Tool.of("fetch_tool_result", "Reads on.", Schema.object(), arguments -> "").definition());

    private final AtomicInteger asked = new AtomicInteger();
    private final List<String> lines = new CopyOnWriteArrayList<>();
    private final SessionToolResolver resolver = (agent, session) -> {
        asked.incrementAndGet();
        return ToolResolver.of(LOOKUP);
    };

    @Test
    void only_a_binding_neither_resolved_nor_offered_is_missing() {
        assertThat(ToolBindingCheck.missing(AGENT, ToolResolver.of(LOOKUP), OFFERED))
                .extracting(ToolBinding::name).containsExactly("mail_send");
    }

    @Test
    void with_a_registry_a_missing_tool_leaves_the_offer_as_it_is_and_is_checked_once_per_agent() {
        ToolBindingCheck check = new ToolBindingCheck(() -> List.of(resolver), () -> Optional.of(registry(Optional.empty())),
                Set::of, logger());
        AgentContext context = new AgentContext(null, AGENT, null);

        assertThat(check.check(context, OFFERED)).isSameAs(OFFERED);
        assertThat(check.check(context, OFFERED)).isSameAs(OFFERED);
        assertThat(asked).hasValue(1);
    }

    @Test
    void a_variant_of_the_agent_with_the_same_bindings_is_not_checked_again() {
        ToolBindingCheck check = new ToolBindingCheck(() -> List.of(resolver), () -> Optional.of(registry(Optional.empty())),
                Set::of, logger());

        for (int rounds = 1; rounds <= 5; rounds++) {
            check.check(new AgentContext(null, AGENT.toBuilder().maxRounds(rounds).build(), null), OFFERED);
        }
        check.check(new AgentContext(null, AGENT.toBuilder().toolBindings(ToolBinding.of("lookup")).build(), null), OFFERED);

        assertThat(asked).as("once for the five variants, once for the changed bindings").hasValue(2);
    }

    @Test
    void without_a_registry_a_shaping_binding_to_an_unknown_tool_fails() {
        ToolBindingCheck check = new ToolBindingCheck(() -> List.of(resolver), Optional::empty, Set::of, logger());

        assertThatThrownBy(() -> check.check(new AgentContext(null, AGENT, null), OFFERED))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("'mail_send'");
    }

    @Test
    void a_missing_tool_is_told_once_per_agent_name_and_tool_though_the_agents_settings_change() {
        ToolBindingCheck check = new ToolBindingCheck(() -> List.of(resolver), () -> Optional.of(registry(Optional.empty())),
                Set::of, logger());

        check.check(new AgentContext(null, AGENT, null), OFFERED);
        check.check(new AgentContext(null, AGENT.toBuilder().maxRounds(3).build(), null), OFFERED);

        assertThat(lines).singleElement().asString().contains("clerk, mail_send");
    }

    @Test
    void a_tool_the_registry_cannot_make_for_a_reason_of_its_own_is_left_to_the_registry_to_tell() {
        ToolBindingCheck check = new ToolBindingCheck(() -> List.of(resolver),
                () -> Optional.of(registry(Optional.of("mail.host is not set"))), Set::of, logger());

        check.check(new AgentContext(null, AGENT, null), OFFERED);

        assertThat(lines).isEmpty();
    }

    @Test
    void a_binding_of_a_tool_a_plugin_brings_is_left_to_the_plugin() {
        AgentDefinition lead = AGENT.toBuilder().toolBindings(ToolBinding.of("delegate").forTool("run_agent")).build();

        new ToolBindingCheck(() -> List.of(resolver), Optional::empty, () -> Set.of("run_agent"), logger())
                .check(new AgentContext(null, lead, null), OFFERED);
        new ToolBindingCheck(() -> List.of(resolver), () -> Optional.of(registry(Optional.empty())),
                () -> Set.of("run_agent"), logger()).check(new AgentContext(null, lead, null), OFFERED);

        assertThat(lines).isEmpty();
    }

    private static ToolRegistry registry(Optional<String> unavailableBecause) {
        return new ToolRegistry() {
            @Override
            public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> caller) {
                return Optional.empty();
            }

            @Override
            public Optional<String> unavailableBecause(String toolName) {
                return unavailableBecause;
            }
        };
    }

    /** A logger that keeps the info and warn lines it is given, by their arguments. */
    private Logger logger() {
        return new LegacyAbstractLogger() {
            @Override
            protected void handleNormalizedLoggingCall(Level level, Marker marker, String message, Object[] arguments,
                                                       Throwable thrown) {
                if (level == Level.INFO || level == Level.WARN) {
                    lines.add(message + " " + Arrays.toString(arguments));
                }
            }

            @Override
            protected String getFullyQualifiedCallerName() {
                return null;
            }

            @Override public boolean isTraceEnabled() { return true; }
            @Override public boolean isDebugEnabled() { return true; }
            @Override public boolean isInfoEnabled() { return true; }
            @Override public boolean isWarnEnabled() { return true; }
            @Override public boolean isErrorEnabled() { return true; }
        };
    }
}
