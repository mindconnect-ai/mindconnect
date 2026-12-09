package ai.mindconnect.demo.loop;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * A turn that stops for a person: the agent may list files freely, but every deletion waits until
 * someone allows it. The turn ends waiting, the program reads {@code y} or {@code n} per deletion
 * from {@code System.in} and resumes the same turn with the answers. What a deletion asks is a
 * message of the turn's journal, and resuming writes the answer onto it: the journal is all the
 * turn goes on from, so a program that keeps it durably may answer after a restart.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls), answering at the prompts:
 * {@code mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.ApprovalAgentLoopDemo}
 */
public final class ApprovalAgentLoopDemo {

    private ApprovalAgentLoopDemo() {
    }

    /** A directory held in memory, so the demo touches no disk. */
    static final class Folder {

        private final TreeSet<String> files = new TreeSet<>(List.of("notes.md", "a.tmp", "b.tmp"));

        @ToolMethod(name = "list_files", description = "The names of the files in the folder.")
        String listFiles() {
            return String.join(", ", files);
        }

        @ToolMethod(name = "delete_file", description = "Deletes one file of the folder.")
        String deleteFile(@ToolParameter("the file's name") String name) {
            return files.remove(name) ? "deleted " + name : "no such file: " + name;
        }
    }

    public static void main(String[] args) throws IOException {
        Folder folder = new Folder();
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .turnAgent(AgentDefinition.builder()
                        .name("cleaner")
                        .description("Cleans up a folder.")
                        .instructions("You keep a folder tidy. Use the tools. "
                                + "Report only what the tool results say: a deletion that was refused deleted nothing.")
                        .model("gpt-6-luna")
                        .tools("list_files", "delete_file")
                        .build())
                .tool(MethodTool.of(folder::listFiles))
                .tool(MethodTool.of(folder::deleteFile))
                .permissionRule(PermissionRule.ask("delete_file"))
                .build()) {

            BufferedReader console = new BufferedReader(new InputStreamReader(System.in));
            String task = "Delete the .tmp files. Then list the files again and tell me, file by file, "
                    + "which were deleted and which were refused.";
            System.out.println("> " + task);
            TurnContext turn = TurnContext.of(new InMemoryTurnJournal(), ApprovalAgentLoopDemo::print);
            TurnOutcome outcome = loop.run(turn, TurnMessage.user(task));
            while (outcome.waitsForAnswer()) {
                List<InterruptionAnswer> answers = new ArrayList<>();
                for (Interruption waiting : outcome.interruptions()) {
                    System.out.println("Allow " + waiting.call().toolName() + " " + waiting.runsWith() + "? [y/n]");
                    answers.add("y".equals(console.readLine())
                            ? InterruptionAnswer.approve(waiting.id())
                            : InterruptionAnswer.reject(waiting.id(), "the user said no"));
                }
                outcome = loop.resume(turn, answers);
            }
            System.out.printf("%n[%s]%n", outcome.status());
        }
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallResult result -> System.out.println("  " + result.toolName() + " -> " + result.result());
            case TurnStreamEvent.ToolCallFailed failed -> System.out.println("  " + failed.toolName() + " failed: " + failed.error());
            case TurnStreamEvent.MessageWritten written when written.message().type() == TurnMessage.Type.INTERRUPTION ->
                    System.out.println(written.message().interruptionAnswer().isPresent()
                            ? "  (the answer is written onto the question in the journal)"
                            : "  (the question is a message of the journal)");
            default -> { }
        }
    }
}
