package ai.mindconnect.agent.plugin.toolregistry;

import ai.mindconnect.agent.session.domain.TurnAgentContext;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.UserToolSource;

/**
 * In the session a user chats in, the tools they keep in their own account
 * are laid over the agent's; a sub-agent keeps what its definition gives it.
 */
class ManagedToolResolverTest {

    private static final AgentDefinition HELPER = AgentDefinition.of("helper", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withToolBindings(List.of(ToolBindingId.entry("bash"), ToolBindingId.entry("web_search")))
            .withMaxRounds(5);
    private static final Session CHAT = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), HELPER, Map.of(),
            Instant.EPOCH);
    private static final Session UNDER_A_CHAT = new Session(SessionId.of("s2"), UserId.of("ada"), Optional.of(SessionId.of("s1")),
            HELPER, Map.of(), Instant.EPOCH);

    /** Every tool there is resolves; a tool is what its entry names. */
    private final ToolRegistry everything = request -> Optional.of(new Tool() {

        private final ToolBinding entry = request.binding();

        @Override public ToolDefinition definition() {
            return new ToolDefinition(entry.name(), "Does " + entry.name() + ".", Map.of());
        }

        @Override public ToolOutput execute(ToolCall call) {
            return ToolOutput.ok(execute(call.arguments()));
        }

        public String execute(Map<String, Object> arguments) { return entry.name() + " ran"; }
    });

    /** Ada keeps a mail tool of her own, switched web_search off and wants to be asked about bash. */
    private final UserToolSource adas = (user, agent, named) -> {
        List<ToolBinding> own = new ArrayList<>();
        for (ToolBinding tool : named) {
            if (tool.name().equals("web_search")) {
                continue;
            }
            own.add(tool.name().equals("bash")
                    ? tool.withNeedsApproval(true)
                    : tool);
        }
        own.add(ToolBinding.of("mail_search"));
        return own;
    };

    private final ManagedToolResolver resolver = new ManagedToolResolver(() -> everything);

    @Test
    void a_chat_has_what_its_user_added_and_lacks_what_they_switched_off() {
        AgentDefinition adasHelper = ToolRegistryPlugin.withUserTools(HELPER, TurnAgentContext.of(CHAT), adas);

        assertThat(resolver.forSession(adasHelper, CHAT).toolDefinitions()).extracting(ToolDefinition::name)
                .containsExactly("bash", "mail_search");
        assertThat(resolver.forSession(adasHelper, CHAT).resolve("mail_search")).isPresent();
        assertThat(resolver.forSession(adasHelper, CHAT).resolve("web_search")).as("switched off by the user").isEmpty();
    }

    @Test
    void a_tool_the_user_wants_to_be_asked_about_asks() {
        assertThat(ToolRegistryPlugin.withUserTools(HELPER, TurnAgentContext.of(CHAT), adas).binding("bash"))
                .hasValueSatisfying(bash -> assertThat(bash.needsApproval()).isTrue());
        assertThat(ToolRegistryPlugin.withUserTools(HELPER, TurnAgentContext.of(UNDER_A_CHAT), adas).binding("bash"))
                .hasValueSatisfying(bash -> assertThat(bash.needsApproval()).isFalse());
    }

    @Test
    void a_sub_agent_keeps_the_tools_its_definition_gives_it() {
        AgentDefinition underAChat = ToolRegistryPlugin.withUserTools(HELPER, TurnAgentContext.of(UNDER_A_CHAT), adas);

        assertThat(resolver.forSession(underAChat, UNDER_A_CHAT).toolDefinitions()).extracting(ToolDefinition::name)
                .containsExactly("bash", "web_search");
        assertThat(resolver.forSession(underAChat, UNDER_A_CHAT).resolve("mail_search")).isEmpty();
    }

    @Test
    void where_nobody_keeps_tools_of_their_own_the_agents_are_all_there_is() {
        assertThat(ToolRegistryPlugin.withUserTools(HELPER, TurnAgentContext.of(CHAT), UserToolSource.none())).isEqualTo(HELPER);
    }
}
