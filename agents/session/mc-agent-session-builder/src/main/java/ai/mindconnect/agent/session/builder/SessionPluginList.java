package ai.mindconnect.agent.session.builder;

import ai.mindconnect.agent.session.setting.InstallationSetting;
import java.nio.file.Path;
import org.slf4j.LoggerFactory;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.stream.Collectors;
import ai.mindconnect.agent.session.plugin.SessionPlugin;
import ai.mindconnect.agent.session.port.out.ApprovalMemory;
import java.util.function.Supplier;
import java.util.List;
import java.util.stream.Stream;

import ai.mindconnect.agent.jackson.IdJsonPlugin;
import ai.mindconnect.agent.jackson.LlmJsonPlugin;
import ai.mindconnect.agent.loop.builder.UnnamedToolWarning;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.plugin.datetime.DateTimePlugin;
import ai.mindconnect.agent.plugin.guard.InputGuardPlugin;
import ai.mindconnect.agent.plugin.guard.OutputGuardPlugin;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.plugin.skill.SkillPlugin;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolsearch.ToolSearchPlugin;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.GuardResolver;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.port.out.ToolOfferPolicy;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * The plugins a runtime is installed from, in their order: the host's scope and queue, the
 * mappers, the session store, the model, the turn service, what the program handed over in code,
 * the default plugins; the plugins found on the class path where the stores go, unless the program
 * hands over one of the same name; each name once. A plugin of the program of a kind installed here takes that one's
 * place, so what the plugins add to a prompt keeps its order; every other one comes after.
 */
final class SessionPluginList {

    private SessionPluginList() {
    }

    /**
     * @param modelPlugins the plugins that provide the model; none where another plugin is to provide it
     * @param queue the queue the runtime runs on where no plugin provides one: made when first asked for
     */
    static List<Plugin> of(SessionPart part, List<Plugin> modelPlugins, Supplier<TaskQueue> queue) {
        PromptRenderer renderer = part.promptRenderer;
        ApprovalMemory approvalMemory = part.approvalMemory;
        List<Plugin> plugins = new ArrayList<>(List.of(
                // A queue in this process unless a plugin brings one: a host's, on a database.
                Plugin.of("host", into -> into.provideDefault(TaskQueue.class, queue)),
                // The mappers, made when first asked for: after every plugin has contributed its modules.
                new JacksonPlugin(),
                new IdJsonPlugin(),
                new LlmJsonPlugin(),
                new SessionPlugin()));
        // Where the file stores keep their files; the stores found on the class path go here, at the end.
        plugins.addAll(dataDirectory(part));
        int storesAt = plugins.size();
        plugins.addAll(modelPlugins);
        plugins.add(new TaskQueuePlugin());
        if (approvalMemory != null) {
            plugins.add(Plugin.of("approval-memory", into -> into.provide(ApprovalMemory.class, () -> approvalMemory)));
        }
        // Agents, skills, tools and guards handed over in code: a resolver each, beside those of other sources.
        AgentResolver agentResolver = AgentResolver.of(part.agents.toArray(AgentDefinition[]::new));
        SkillResolver skillResolver = SkillResolver.of(part.skills.toArray(SkillDefinition[]::new));
        ToolResolver toolResolver = ToolResolver.of(part.tools);
        GuardResolver guardResolver = GuardResolver.of(part.inputGuards, part.outputGuards);
        // A tool handed over in code that no agent names is offered to none: said once, at the first turn.
        UnnamedToolWarning unnamed = new UnnamedToolWarning(
                () -> toolResolver.toolDefinitions().stream().map(ToolDefinition::name).toList());
        List<AgentDefinition> subAgents = List.copyOf(part.agents);
        plugins.add(Plugin.of("source-in-memory", into -> {
            into.listen(SessionHook.TOOL_OFFER, (context, offered) -> unnamed.check(
                    Stream.concat(Stream.of(context.agent()), subAgents.stream()).toList()));
            BoundPluginToolResolver pluginToolResolver = new BoundPluginToolResolver(() -> into.all(SessionToolResolver.class),
                    () -> into.all(PluginTool.class));
            ToolBindingCheck bindingCheck = new ToolBindingCheck(() -> into.all(SessionToolResolver.class),
                    () -> into.find(ToolRegistry.class), pluginToolResolver::names, LoggerFactory.getLogger(ToolBindingCheck.class));
            into.after(SessionHook.TOOL_OFFER, bindingCheck::check);
            // After every hook: the bindings shape the tools the plugins added, then the decision takes out what it denies.
            into.provide(ToolOfferPolicy.class, () -> (context, offered) ->
                    PermissionPlugin.withoutDenied(into, context, pluginToolResolver.offered(context, offered)));
            into.contribute(SessionAgentResolver.class, SessionAgentResolver.of(agentResolver));
            into.contribute(SessionSkillResolver.class, SessionSkillResolver.of(skillResolver));
            into.contribute(SessionToolResolver.class, new BoundSessionToolResolver(SessionToolResolver.of(toolResolver)));
            // Ahead of the plugins' own resolvers: a binding by a plugin tool's own name shapes that tool.
            into.contribute(SessionToolResolver.class, pluginToolResolver, Ordered.FIRST);
            into.contribute(GuardResolver.class, guardResolver);
        }));
        plugins.add(Plugin.of("prompt-renderer", into -> {
            if (renderer != null) {
                into.provide(PromptRenderer.class, () -> renderer);
            } else {
                into.provideDefault(PromptRenderer.class, () -> (template, variables) -> template);
            }
        }));
        // The plugins every runtime has unless the program leaves one out, in the order they add to a prompt.
        plugins.addAll(List.of(new DateTimePlugin(), new SkillPlugin(), new ToolSearchPlugin(), new SubAgentPlugin(),
                new PermissionPlugin(), new MemoryPlugin(), new InputGuardPlugin(),
                new OutputGuardPlugin(), new ResponseReviewPlugin(), new SessionTitleGeneratorPlugin()));
        List<Plugin> replacing = part.plugins.stream()
                // Only a kind with a name of its own: the nameless ones installed here are each something else.
                .filter(given -> !given.getClass().isAnonymousClass()
                        && plugins.stream().anyMatch(own -> own.getClass() == given.getClass())).toList();
        plugins.replaceAll(own -> replacing.stream()
                .filter(given -> given.getClass() == own.getClass()).findFirst().orElse(own));
        part.plugins.stream().filter(given -> !replacing.contains(given)).forEach(plugins::add);
        // Where the stores were: before every plugin of the program, whose own services win over theirs.
        Set<String> named = plugins.stream().map(Plugin::name).collect(Collectors.toSet());
        plugins.addAll(storesAt, found().stream().filter(plugin -> !named.contains(plugin.name())).toList());
        return once(plugins).stream().filter(plugin -> !part.left.contains(plugin.getClass())).toList();
    }

    /** The data directory, where one was given: the file stores keep their files below it. */
    private static List<Plugin> dataDirectory(SessionPart part) {
        Path directory = part.dataDirectory;
        return directory == null ? List.of()
                : List.of(Plugin.of("data-directory", into -> into.set(InstallationSetting.DATA_DIRECTORY, directory)));
    }

    /**
     * The plugins on the class path that offer themselves through {@code ServiceLoader}, such as the store
     * plugins, which each provide their store only where its {@code PersistenceSetting} names their kind;
     * in the order of their names, so that a run does not depend on the order of the class path.
     */
    private static List<Plugin> found() {
        return ServiceLoader.load(Plugin.class).stream().map(ServiceLoader.Provider::get)
                .sorted(Comparator.comparing(Plugin::name)).toList();
    }

    /** Each plugin once, by name: the first of a name stays. */
    private static List<Plugin> once(List<Plugin> plugins) {
        Map<String, Plugin> byName = new LinkedHashMap<>();
        plugins.forEach(plugin -> byName.putIfAbsent(plugin.name(), plugin));
        return List.copyOf(byName.values());
    }
}
