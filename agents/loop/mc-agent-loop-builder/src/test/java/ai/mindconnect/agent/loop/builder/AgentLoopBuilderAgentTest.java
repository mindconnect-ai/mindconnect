package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;

/** The loop put together the way a session is: the agent takes the tools, skills and sub-agents it names. */
class AgentLoopBuilderAgentTest {

    private final List<LlmPrompt> asked = new ArrayList<>();

    /** Hands a task to the researcher on its first call, answers with what it got on every other. */
    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            asked.add(prompt);
            TurnMessage last = prompt.history().getLast();
            if (prompt.instructions().startsWith("You lead.") && last.type() == TurnMessage.Type.USER) {
                return LlmAnswer.of(List.of(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "run_agent",
                        Map.of("name", "researcher", "message", "Find it."))))), Usage.of(1, 1));
            }
            return LlmAnswer.of(List.of(TurnMessage.assistant("answer to: " + last.text())), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @Test
    void the_agent_takes_the_tools_and_skills_it_names_and_calls_only_the_sub_agents_it_names() {
        AgentDefinition lead = AgentDefinition.builder()
                .name("lead")
                .description("Leads.")
                .instructions("You lead.")
                .model("big")
                .tools(List.of("search"))
                .skills(List.of("citations"))
                .subAgents(List.of("researcher"))
                .build();
        AgentDefinition researcher = AgentDefinition.builder()
                .name("researcher")
                .description("Looks things up.")
                .instructions("You research.")
                .model("small")
                .tools(List.of("bash"))
                .build();
        AgentDefinition stranger = AgentDefinition.builder()
                .name("stranger")
                .description("Nobody called.")
                .instructions("You lurk.")
                .model("any")
                .build();

        TurnOutcome outcome = new AgentLoopBuilder()
                .modelGateway(model)
                .turnAgent(lead)
                .tool(tool("search"))
                .tool(tool("bash"))
                .skill(SkillDefinition.of("citations", "Use when citing.", "Cite."))
                .skill(SkillDefinition.of("poetry", "Use when rhyming.", "Rhyme."))
                .agentResolver(AgentResolver.of(researcher, stranger))
                .build()
                .run(TurnContext.of(new InMemoryTurnJournal(), event -> { }), TurnMessage.user("Go."));

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        LlmPrompt leading = asked.get(0);
        assertThat(leading.modelSettings().model()).isEqualTo("big");
        assertThat(leading.tools()).extracting(ToolDefinition::name)
                .containsExactly("search", "skill", "run_agent", "run_agents", "list_agents");
        assertThat(leading.instructions()).contains("citations").doesNotContain("poetry");
        assertThat(leading.tools().stream().filter(tool -> tool.name().equals("run_agent")).findFirst().orElseThrow()
                .description()).endsWith("Available to you: researcher.");
        LlmPrompt researching = asked.get(1);
        assertThat(researching.modelSettings().model()).as("the sub-agent's own model").isEqualTo("small");
        assertThat(researching.tools()).as("its tool, and the skills: it picks none, so every one is in reach")
                .extracting(ToolDefinition::name).containsExactly("bash", "skill");
        assertThat(outcome.text()).isEqualTo("answer to: answer to: Find it.");
    }

    private static Tool tool(String name) {
        return Tool.of(new ToolDefinition(name, "Does " + name + ".", Map.of("type", "object")), arguments -> name);
    }
}
