package ai.mindconnect.demo.loop.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * An agent loop with the tools mindconnect ships: {@code BuiltInTools} finds them on the classpath
 * ({@code mc-agent-tools-builtin}), and {@code only} lets through the ones named, since the loop names no agent; files and bash work in a fresh temporary
 * directory, which stays for a look.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-loop-tools-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.tools.BuiltInToolsAgentLoopDemo}
 */
public final class BuiltInToolsAgentLoopDemo {

    private BuiltInToolsAgentLoopDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("built-in-tools-demo");
        System.out.println("workspace: " + workspace);

        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .instructions("You work in a directory of your own. Use the tools, then answer in one sentence.")
                .builtInTools(BuiltInTools.in(workspace).only("file_write", "file_read", "bash"))
                // Writing and running commands ask unless allowed; here they work in a directory of their own.
                .permissionRule(PermissionRule.allow("file_write"), PermissionRule.allow("bash"))
                .build()) {

            String task = "Write the numbers 1 to 5 to numbers.txt, one per line, then use bash to print the "
                    + "file's line count and the sum of its numbers.";
            System.out.println("> " + task);
            TurnOutcome outcome = loop.run(TurnContext.of(new InMemoryTurnJournal(), BuiltInToolsAgentLoopDemo::print),
                    TurnMessage.user(task));
            System.out.printf("%n[%s]%n", outcome.status());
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
