package ai.mindconnect.agent.cli;

import java.util.List;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * {@code /model} lists the LLM configs and switches the session to one. It changes the session's copy
 * of its agent, as the chat's model field does: the stored agent and the other sessions keep their
 * model, and the default for every session stays where it is set, in the agent or in
 * {@code settings.json}.
 */
public class ModelCommand implements SlashCommand {

    private final PluginRegistry registry;

    public ModelCommand(PluginRegistry registry) {
        this.registry = registry;
    }

    @Override
    public String name() {
        return "/model";
    }

    @Override
    public String usage() {
        return "list the LLM configs; /model <name> switches this session to one";
    }

    @Override
    public String run(ManagedSession session, String argument) {
        SessionManagement sessionManagement = registry.get(SessionManagement.class);
        AgentDefinition agent = sessionManagement.findAgent(session.id()).orElse(null);
        if (agent == null) {
            return "[This session has no agent whose model could change.]";
        }
        List<LlmConfig> configs = registry.get(LlmConfigService.class).getConfigs();
        String current = agent.modelSettings().model();
        if (argument.isEmpty()) {
            return list(configs, current);
        }
        if (configs.stream().noneMatch(config -> config.name().equals(argument))) {
            return "[No LLM config named '" + argument + "'. /model lists them.]";
        }
        if (argument.equals(current)) {
            return "[This session already talks to " + argument + ".]";
        }
        sessionManagement.changeAgent(session.id(), agent.withModel(argument));
        return "[This session talks to " + argument + " from its next turn on; the agent and the other"
                + " sessions keep theirs.]";
    }

    private static String list(List<LlmConfig> configs, String current) {
        if (configs.isEmpty()) {
            return "[No LLM configs.]";
        }
        return configs.stream()
                .map(config -> (config.name().equals(current) ? "  * " : "    ") + config.label())
                .collect(Collectors.joining("\n", "LLM configs (* this session's):\n",
                        "\n[/model <name> switches this session.]"));
    }
}
