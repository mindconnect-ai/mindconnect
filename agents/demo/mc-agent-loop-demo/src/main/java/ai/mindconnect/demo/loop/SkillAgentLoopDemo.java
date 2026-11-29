package ai.mindconnect.demo.loop;

import java.net.URISyntaxException;
import java.nio.file.Path;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * An agent with skills: the skills are {@code SKILL.md} files in a directory
 * ({@code src/main/resources/skills}). The builder lists them in the agent's instructions and offers
 * the tool that loads one; the agent loads the one the task needs and follows it.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.SkillAgentLoopDemo}
 */
public final class SkillAgentLoopDemo {

    private SkillAgentLoopDemo() {
    }

    public static void main(String[] args) throws URISyntaxException {
        Path skillDirectory = Path.of(SkillAgentLoopDemo.class.getResource("/skills").toURI());
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .agent(AgentDefinition.of("assistant", "Helps a software team.",
                        "You are a helpful assistant for a software team."))
                .skillDirectory(skillDirectory)
                .build()) {

            String task = "Write a commit message for this change: the config loader used to throw a "
                    + "NullPointerException when the file had no API key line; now it falls back to the environment.";
            System.out.println("> " + task);
            TurnOutcome outcome = loop.start(TurnContext.of(new InMemoryTurnJournal(), SkillAgentLoopDemo::print),
                    TurnMessage.user(task));
            System.out.printf("%n[%s]%n", outcome);
        }
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call -> System.out.println("  calls " + call.toolName() + " " + call.arguments());
            default -> { }
        }
    }
}
