package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.llm.management.domain.LlmConfig;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Chat UI: opens chats, on the seeded default agent or a built-in fallback when none is named, and knows
 * the models a user may pick.
 */
public final class DefaultChat {

    private static final List<String> DEFAULT_TOOLS = List.of("todo_read", "todo_write");
    private static final int FALLBACK_MAX_ROUNDS = 10;
    private static final String DEFAULT_LLM_CONFIG = "agent-default";
    private static final String CHAT_SYSTEM_PROMPT = """
            You are a helpful assistant. Be concise and practical.

            Today's date: {{ current_date }}

            Use `todo_write` to publish a plan before starting anything with
            several steps.
            """;

    private final ChatRuntime runtime;
    private final AgentManagement agentManagement;
    private final SessionManagement sessionManagement;
    private final ChatSetup setup;

    public DefaultChat(ChatRuntime runtime, ChatSetup setup) {
        this.runtime = runtime;
        this.agentManagement = runtime.agentManagement();
        this.sessionManagement = runtime.sessionManagement();
        this.setup = setup;
    }

    public ManagedSession open(UserId user) {
        return agentManagement.findAgentByName(ManagedAgent.DEFAULT_CHAT_AGENT)
                .map(agent -> sessionManagement.createSession(agent.sessionSpec(user)))
                .orElseGet(() -> sessionManagement.createSession(SessionSpec.of(user, fallbackAgent())));
    }

    /** A chat of {@code user} on the stored agent; {@code type} marks what kind of session it is, {@code null} a chat. */
    public Optional<ManagedSession> open(AgentId agentId, UserId user, String type) {
        return agentManagement.findAgentById(agentId).map(agent -> sessionManagement.createSession(
                Optional.ofNullable(type).map(kind -> agent.sessionSpec(user).withMetadata(ManagedSession.TYPE, kind))
                        .orElseGet(() -> agent.sessionSpec(user))));
    }

    public List<LlmConfig> pickableConfigs(String current) {
        return setup.llmConfigService().getConfigs().stream()
                .filter(config -> config.name().equals(current) || usable(config.name()))
                .toList();
    }

    private AgentDefinition fallbackAgent() {
        var known = setup.toolCatalog().registered();
        String model = defaultLlmConfigName();
        if (model == null) {
            throw DomainException.invalid("There is no LLM config to chat with");
        }
        return AgentDefinition.of("Chat", model)
                .withInstructions(CHAT_SYSTEM_PROMPT)
                .withToolBindings(DEFAULT_TOOLS.stream().filter(known::contains)
                        .map(name -> ToolBindingId.entry(name))
                        .toList())
                .withMaxRounds(FALLBACK_MAX_ROUNDS)
                .withMetadata(AgentDefinition.AGENT_ID, UUID.randomUUID().toString())
                .withSubAgents(List.of());
    }

    private boolean usable(String name) {
        return runtime.management().accessGuard().allows(AccessAction.USE, AccessResource.LlmConfig.of(name));
    }

    private String defaultLlmConfigName() {
        var names = setup.llmConfigService().getConfigs().stream()
                .map(LlmConfig::name)
                .filter(this::usable)
                .toList();
        return names.stream().filter(DEFAULT_LLM_CONFIG::equals).findFirst()
                .or(() -> names.stream().findFirst())
                .orElse(null);
    }
}
