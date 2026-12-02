package ai.mindconnect.agent.loop.builder;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.loop.adapter.memory.LoopAgentRunner;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.agent.loop.service.DefaultAgentRound;
import ai.mindconnect.agent.loop.service.SkillToolResolver;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.loop.service.SynchronousToolExecutor;
import ai.mindconnect.agent.loop.tool.AliasTool;
import ai.mindconnect.agent.loop.tool.BoundToolResolver;

/**
 * Makes a loop out of what the program said once — model, tools, skills, agents, rules — the way
 * a session makes a turn: an agent takes its share, the tools it names, the skills it picks, the
 * sub-agents it may call, and each sub-agent runs as a loop of its own made here the same way,
 * with its conversation in memory. A loop without an agent takes everything there is.
 */
final class AgentLoopFactory {

    private final ModelGateway model;
    private final ToolResolver toolResolver;
    private final SkillResolver skillResolver;
    private final AgentResolver agentResolver;
    private final List<PermissionRule> permissionRules;
    private final Optional<PermissionEffect> unruled;
    private final UnaryOperator<String> instructionRenderer;

    /** @param instructionRenderer turns an agent's instructions into what the model reads, asked on every call */
    AgentLoopFactory(ModelGateway model, ToolResolver toolResolver, SkillResolver skillResolver,
                     AgentResolver agentResolver,
                     List<PermissionRule> permissionRules, Optional<PermissionEffect> unruled,
                     UnaryOperator<String> instructionRenderer) {
        this.model = model;
        this.toolResolver = toolResolver;
        this.skillResolver = skillResolver;
        this.agentResolver = agentResolver;
        this.permissionRules = List.copyOf(permissionRules);
        this.unruled = unruled;
        this.instructionRenderer = instructionRenderer;
    }

    /**
     * The loop of {@code runner}: the tools it names, as its bindings shape them, the skills it picks and
     * the sub-agents it names.
     *
     * @throws IllegalStateException when a binding of the agent shapes a tool the builder does not have
     */
    AgentLoop loopFor(AgentDefinition runner) {
        ToolResolver ofRunner = toolsOf(runner);
        UnaryOperator<String> toolNameOf = name -> AliasTool.registryName(runner, name);
        // A binding that says to ask makes a tool ask that would run; a denied one stays denied.
        List<PermissionRule> rules = new ArrayList<>();
        runner.tools().stream().filter(ToolBinding::needsApproval)
                .filter(binding -> !denied(binding.name(), toolNameOf))
                .forEach(binding -> rules.add(PermissionRule.ask(binding.name())));
        rules.addAll(permissionRules);
        return loop(runner.instructions(), runner.modelSettings(), runner.maxRounds(),
                new ToolChoice(ofRunner, runner::uses, rules, runner.tools(), toolNameOf), pickedBy(runner),
                callableBy(runner));
    }

    private SkillResolver pickedBy(AgentDefinition agent) {
        Optional<List<String>> picks = agent.skills();
        return () -> skillResolver.all().stream()
                .filter(one -> picks.map(names -> names.stream().anyMatch(one.name()::equalsIgnoreCase)).orElse(true)).toList();
    }

    private AgentResolver callableBy(AgentDefinition agent) {
        return () -> agent.subAgents().stream().map(agentResolver::resolve).flatMap(Optional::stream).toList();
    }

    /** The loop of a program that names no agent: these instructions, and every tool, skill and agent there is. */
    AgentLoop loopFor(String instructions) {
        return loop(instructions, ModelSettings.NONE, AgentDefinition.DEFAULT_MAX_ROUNDS,
                new ToolChoice(toolResolver, name -> true, permissionRules, List.of(), UnaryOperator.identity()),
                skillResolver, agentResolver);
    }

    private AgentLoop loop(String instructions, ModelSettings settings, int maxRounds, ToolChoice choice,
                           SkillResolver picked, AgentResolver callable) {
        SkillToolResolver skillTool = new SkillToolResolver(picked);
        // A rule that denies a tool of the loop's own takes it from the offer, as it does a tool of the builder.
        ToolResolver own = only(ToolResolver.combined(skillTool, new SubAgentToolResolver(callable, false)),
                name -> !denied(name, choice.toolNameOf()));
        boolean skillsListed = !denied(SkillToolResolver.TOOL, choice.toolNameOf());
        // A binding brings no tool of the loop's own that is not there, a skill tool without skills say;
        // an alias replaces the name it shows, as it does for a tool of the builder.
        ToolResolver listed = only(own, name -> own.toolDefinitions().stream().anyMatch(tool -> tool.name().equals(name)));
        ToolResolver offered = ToolResolver.combined(allowed(choice),
                BoundToolResolver.of(choice.bindings(), listed), only(own, name -> !aliasedAway(choice.bindings(), name)));
        // What a sub-agent leaves open of its model settings it runs with its caller's, as in a session.
        LoopAgentRunner runner = new LoopAgentRunner(callable,
                subAgent -> loopFor(subAgent.withModelSettings(subAgent.modelSettings().over(settings))));
        return new DefaultAgentLoop(new DefaultAgentRound(model,
                new SynchronousToolExecutor(offered, runner, choice.rules(), choice.toolNameOf(), unruled),
                () -> withListing(instructionRenderer.apply(instructions), skillsListed ? skillTool.listing() : ""), offered, settings),
                maxRounds);
    }

    /**
     * The tools {@code agent} works with: what its bindings make of the builder's tools, ahead of them.
     *
     * @throws IllegalStateException when a binding of the agent shapes a tool the builder does not have, or
     *                               limits its results, which a loop does not page
     */
    ToolResolver toolsOf(AgentDefinition agent) {
        ToolResolver bound = ToolResolver.combined(BoundToolResolver.of(agent.tools(), toolResolver), toolResolver);
        // A binding may also shape a tool the loop offers of its own: the skill tool, the sub-agent tools.
        ToolResolver own = ToolResolver.combined(new SkillToolResolver(pickedBy(agent)),
                new SubAgentToolResolver(callableBy(agent), false));
        BoundToolResolver.requireTools(agent, ToolResolver.combined(bound, BoundToolResolver.of(agent.tools(), own)),
                "the tools of the builder");
        agent.tools().stream().filter(binding -> binding.maxResultChars().isPresent()).findFirst().ifPresent(binding -> {
            throw new IllegalStateException("The binding '" + binding.name() + "' of the agent '" + agent.name()
                    + "' limits its results with withMaxResultChars, but a loop does not page tool results;"
                    + " drop the limit, or run the agent in a session with ToolResultPlugin");
        });
        return bound;
    }

    /** The tools of the choice as far as it names them and no rule forbids them. */
    private ToolResolver allowed(ToolChoice choice) {
        return only(choice.toolResolver(), name -> choice.named().test(name) && !denied(name, choice.toolNameOf()));
    }

    /** Whether a binding shows the tool {@code name} under another name and none shows it under its own. */
    private static boolean aliasedAway(List<ToolBinding> bindings, String name) {
        return bindings.stream().anyMatch(binding -> AliasTool.registryName(binding).equals(name)
                && !binding.name().equals(name))
                && bindings.stream().noneMatch(binding -> binding.name().equals(name));
    }

    /** The tools of {@code given} whose names {@code offered} lets through. */
    private static ToolResolver only(ToolResolver given, Predicate<String> offered) {
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinitions() {
                return given.toolDefinitions().stream().filter(definition -> offered.test(definition.name())).toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return offered.test(name) ? given.resolve(name) : Optional.empty();
            }
        };
    }

    /**
     * Whether a rule takes away what {@code name} offers — a rule naming it, or naming the tool it is an
     * alias of ({@code toolNameOf}); whether the tool asks makes no difference to that.
     */
    private boolean denied(String name, UnaryOperator<String> toolNameOf) {
        return PermissionRule.effectOf(permissionRules, name, toolNameOf.apply(name), unruled, () -> false)
                == PermissionEffect.DENY;
    }

    /**
     * Which tools a loop takes and the rules its calls are asked by: the program's, behind what the
     * agent's own bindings say; {@code bindings} also shape the tools the loop offers of its own, and
     * {@code toolNameOf} says which tool a name they give stands for.
     */
    private record ToolChoice(ToolResolver toolResolver, Predicate<String> named, List<PermissionRule> rules,
                              List<ToolBinding> bindings, UnaryOperator<String> toolNameOf) { }

    private static String withListing(String instructions, String skillListing) {
        return skillListing.isBlank() ? instructions : instructions + "\n\n" + skillListing;
    }
}
