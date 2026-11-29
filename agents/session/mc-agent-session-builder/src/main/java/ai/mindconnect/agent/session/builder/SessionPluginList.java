package ai.mindconnect.agent.session.builder;

import java.util.ArrayList;
import ai.mindconnect.agent.session.service.SessionPlugin;
import ai.mindconnect.agent.session.api.port.out.ApprovalMemory;
import java.util.function.Supplier;
import java.util.List;
import java.util.function.Consumer;

import ai.mindconnect.agent.jackson.IdJsonPlugin;
import ai.mindconnect.agent.jackson.LlmJsonPlugin;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.session.api.port.out.GuardResolver;
import ai.mindconnect.agent.session.api.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.api.port.out.SessionSkillResolver;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.jackson.JacksonPlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * The plugins a runtime is installed from, in their order: the host's scope and queue, the
 * mappers, the session store, the model, the turn service, what the program handed over in code and
 * the default plugins. A plugin of the program of a kind installed here takes that one's
 * place, so what the plugins add to a prompt keeps its order; every other one comes after.
 */
final class SessionPluginList {

    private SessionPluginList() {
    }

    /** @param model the plugin that provides the model, or {@code null} where another plugin is to provide it */
    /**
     * @param model the plugins that provide the model; none where another plugin is to provide it
     * @param queue the queue the runtime runs on where no plugin provides one: made when first asked for
     */
    static List<Plugin> of(SessionPart part, List<Plugin> model, Supplier<TaskQueue> queue) {
        PromptRenderer renderer = part.promptRenderer;
        ApprovalMemory approvalMemory = part.approvalMemory;
        List<Plugin> plugins = new ArrayList<>(List.of(
                // A queue in this process unless a plugin brings one: a host's, on a database.
                provides("host", into -> into.provideDefault(TaskQueue.class, queue)),
                // The mappers, made when first asked for: after every plugin has contributed its modules.
                new JacksonPlugin(List.of()),
                new IdJsonPlugin(),
                new LlmJsonPlugin(),
                new SessionPlugin()));
        plugins.addAll(model);
        plugins.add(new TaskQueuePlugin());
        if (approvalMemory != null) {
            plugins.add(provides("approval-memory", into -> into.provide(ApprovalMemory.class, () -> approvalMemory)));
        }
        // Agents, skills, tools and guards handed over in code: a resolver each, beside those of other sources.
        AgentResolver agents = AgentResolver.of(part.agents.toArray(AgentDefinition[]::new));
        SkillResolver skills = SkillResolver.of(part.skills.toArray(SkillDefinition[]::new));
        ToolResolver tools = ToolResolver.of(part.tools);
        GuardResolver guards = GuardResolver.of(part.inputGuards, part.outputGuards);
        plugins.add(provides("source-in-memory", into -> {
            into.contribute(SessionAgentResolver.class, SessionAgentResolver.of(agents));
            into.contribute(SessionSkillResolver.class, SessionSkillResolver.of(skills));
            into.contribute(SessionToolResolver.class, SessionToolResolver.of(tools));
            into.contribute(GuardResolver.class, guards);
        }));
        plugins.add(provides("prompt-renderer", into -> into.provide(PromptRenderer.class, () -> renderer)));
        plugins.addAll(DefaultPlugin.of());
        List<Plugin> replacing = part.plugins.stream()
                // Only a kind with a name of its own: the nameless ones installed here are each something else.
                .filter(given -> !given.getClass().isAnonymousClass()
                        && plugins.stream().anyMatch(own -> own.getClass() == given.getClass())).toList();
        plugins.replaceAll(own -> replacing.stream()
                .filter(given -> given.getClass() == own.getClass()).findFirst().orElse(own));
        part.plugins.stream().filter(given -> !replacing.contains(given)).forEach(plugins::add);
        return plugins.stream().filter(plugin -> !part.left.contains(plugin.getClass())).toList();
    }

    /** A plugin without a class of its own: a name and what it installs. */
    static Plugin provides(String name, Consumer<PluginRegistry> install) {
        return new Plugin() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public void install(PluginRegistry registry) {
                install.accept(registry);
            }
        };
    }
}
