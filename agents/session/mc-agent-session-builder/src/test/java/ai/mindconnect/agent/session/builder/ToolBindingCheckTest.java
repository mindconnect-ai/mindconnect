package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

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
    private static final AgentDefinition AGENT = AgentDefinition.of("clerk", "Looks up.", "You look up.")
            .withToolBindings(ToolBinding.of("lookup"), ToolBinding.of("fetch_tool_result"),
                    ToolBinding.of("mail_send").withDescription("Sends a mail."));
    private static final List<ToolDefinition> OFFERED = List.of(LOOKUP.definition(),
            Tool.of("fetch_tool_result", "Reads on.", Schema.object(), arguments -> "").definition());

    private final AtomicInteger asked = new AtomicInteger();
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
        ToolBindingCheck check = new ToolBindingCheck(() -> List.of(resolver), () -> Optional.of(new ToolRegistry() {
            @Override
            public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> caller) {
                return Optional.empty();
            }
        }));
        AgentContext context = new AgentContext(null, AGENT, null);

        assertThat(check.check(context, OFFERED)).isSameAs(OFFERED);
        assertThat(check.check(context, OFFERED)).isSameAs(OFFERED);
        assertThat(asked).hasValue(1);
    }

    @Test
    void without_a_registry_a_shaping_binding_to_an_unknown_tool_fails() {
        ToolBindingCheck check = new ToolBindingCheck(() -> List.of(resolver), Optional::empty);

        assertThatThrownBy(() -> check.check(new AgentContext(null, AGENT, null), OFFERED))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("'mail_send'");
    }
}
