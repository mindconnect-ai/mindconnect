package ai.mindconnect.agent.loop.adapter.memory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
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

/**
 * Puts an agent loop together the way a session puts a turn together, with
 * the same words as {@code AgentRuntime.builder()}: the program says once
 * which model, tools, skills, agents and rules there are, and the agent it
 * runs takes its share — the tools it names, the skills it picks, the
 * sub-agents it may call. Each sub-agent runs as a loop of its own, put
 * together the same way for that agent, with its conversation in memory.
 */
public final class InMemoryAgentLoop {

    private ModelGateway model;
    private AgentDefinition agent;
    private final List<ToolResolver> toolResolver = new ArrayList<>();
    private final List<Tool> tool = new ArrayList<>();
    private final List<SkillResolver> skillResolver = new ArrayList<>();
    private final List<SkillDefinition> skill = new ArrayList<>();
    private final List<AgentResolver> agentResolver = new ArrayList<>();
    private final List<PermissionRule> permissionRule = new ArrayList<>();

    private InMemoryAgentLoop() {
    }

    public static InMemoryAgentLoop builder() {
        return new InMemoryAgentLoop();
    }

    /** The model every agent of the loop asks; an agent's own model settings travel with each call. */
    public InMemoryAgentLoop model(ModelGateway model) {
        this.model = model;
        return this;
    }

    /** The agent the loop runs: its instructions, model settings, tools, skills and sub-agents. */
    public InMemoryAgentLoop agent(AgentDefinition agent) {
        this.agent = agent;
        return this;
    }

    public InMemoryAgentLoop tool(Tool tool) {
        this.tool.add(tool);
        return this;
    }

    /** Where tools come from besides the ones given one by one, such as our tool plugins. */
    public InMemoryAgentLoop toolResolver(ToolResolver resolver) {
        toolResolver.add(resolver);
        return this;
    }

    public InMemoryAgentLoop skill(SkillDefinition skill) {
        this.skill.add(skill);
        return this;
    }

    /** Skills from elsewhere than code, such as a directory of {@code SKILL.md} files. */
    public InMemoryAgentLoop skillResolver(SkillResolver resolver) {
        skillResolver.add(resolver);
        return this;
    }

    /** The agents an agent may hand a task to, as far as it names them. */
    public InMemoryAgentLoop agentResolver(AgentResolver resolver) {
        agentResolver.add(resolver);
        return this;
    }

    /** Whether a tool runs, waits for a person or is not there; the first rule that covers a tool decides. */
    public InMemoryAgentLoop permissionRule(PermissionRule... rule) {
        permissionRule.addAll(List.of(rule));
        return this;
    }

    public AgentLoop build() {
        if (model == null) throw new IllegalStateException("A loop needs a model: call model(...) before build()");
        if (agent == null) throw new IllegalStateException("A loop needs an agent: call agent(...) before build()");
        List<ToolResolver> every = new ArrayList<>(toolResolver);
        every.add(ToolResolver.of(tool));
        AgentResolver callable = callable();
        SkillToolResolver skills = new SkillToolResolver(picked());
        ToolResolver offered = ToolResolver.firstOf(named(ToolResolver.firstOf(every)), skills,
                new SubAgentToolResolver(callable));
        LoopAgentRunner runner = new LoopAgentRunner(callable, subAgent -> sameFor(subAgent).build());
        return new DefaultAgentLoop(new DefaultAgentRound(model,
                new SynchronousToolExecutor(offered, runner, permissionRule),
                () -> instructionsWith(skills.listing()), offered, agent.modelSettings()), agent.maxRounds());
    }

    /** The program's tools as far as the agent names them and no rule forbids them. */
    private ToolResolver named(ToolResolver all) {
        Predicate<String> offered = name -> agent.uses(name)
                && PermissionRule.effectOf(permissionRule, name, PermissionEffect.ALLOW) != PermissionEffect.DENY;
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinition() {
                return all.toolDefinition().stream().filter(tool -> offered.test(tool.name())).toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return offered.test(name) ? all.resolve(name) : Optional.empty();
            }
        };
    }

    private String instructionsWith(String skillListing) {
        return skillListing.isBlank() ? agent.instructions() : agent.instructions() + "\n\n" + skillListing;
    }

    private SkillResolver picked() {
        List<SkillResolver> every = new ArrayList<>(skillResolver);
        every.add(SkillResolver.of(skill.toArray(SkillDefinition[]::new)));
        SkillResolver all = SkillResolver.firstOf(every);
        Optional<List<String>> picks = agent.skill();
        return () -> all.all().stream().filter(one -> picks.map(names -> names.contains(one.name())).orElse(true))
                .toList();
    }

    /** The agents there are that the agent names as its sub-agents, in the order it names them. */
    private AgentResolver callable() {
        AgentResolver all = AgentResolver.firstOf(agentResolver);
        return () -> agent.subAgent().stream().map(all::resolve).flatMap(Optional::stream).toList();
    }

    /** This loop's model, tools, skills, agents and rules, for another agent — a sub-agent of this one. */
    private InMemoryAgentLoop sameFor(AgentDefinition other) {
        InMemoryAgentLoop same = new InMemoryAgentLoop();
        same.model = model;
        // What the sub-agent leaves open of its model settings it runs with its caller's, as in a session.
        same.agent = other.withModelSettings(other.modelSettings().over(agent.modelSettings()));
        same.toolResolver.addAll(toolResolver);
        same.tool.addAll(tool);
        same.skillResolver.addAll(skillResolver);
        same.skill.addAll(skill);
        same.agentResolver.addAll(agentResolver);
        same.permissionRule.addAll(permissionRule);
        return same;
    }
}
