package ai.mindconnect.demo.loop.simple;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryAgentLoop;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;

/**
 * A turn that stops for a person: the agent may list files freely, but every
 * deletion waits until someone allows it. The turn ends waiting for tools, the
 * program waits for an answer on {@code System.in}, and the same turn resumes
 * with it.
 *
 * <p>Makes paid calls to OpenAI; the key comes from {@link OpenAiKey}.
 */
public final class ApprovalAgentLoopDemo {

    private static final String TASK = "Clean up the .tmp files in your directory, then tell me what you did.";

    private ApprovalAgentLoopDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("approval-demo");
        for (String name : List.of("notes.md", "a.tmp", "b.tmp")) Files.writeString(workspace.resolve(name), name);
        System.out.println("workspace: " + workspace);

        try (LlmRuntime llm = LlmRuntime.builder()
                .gatewayProvider(LlmStandardProviders.create())
                .configRepository(InMemoryLlmConfigRepository.of(
                        LlmConfig.openAi("openai-mini", "gpt-5.4-mini", OpenAiKey.find())))
                .build()) {

            AgentLoop loop = InMemoryAgentLoop.builder()
                    .model(LlmChatModelGateway.of(llm.chat(), "openai-mini"))
                    .agent(AgentDefinition.of("cleaner", "Cleans up a directory.",
                            "You work in a directory of your own. Use the tools.")
                            .withTool("list_files", "delete_file"))
                    .tool(listFiles(workspace))
                    .tool(deleteFile(workspace))
                    .permissionRule(PermissionRule.ask("delete_file"))
                    .build();

            BufferedReader console = new BufferedReader(new InputStreamReader(System.in));
            System.out.println("> " + TASK);
            TurnContext turn = TurnContext.of(new InMemoryTurnJournal(), ApprovalAgentLoopDemo::print);
            TurnOutcome outcome = loop.start(turn, TurnMessage.user(TASK));
            while (outcome.waitsForAnswer()) {
                InterruptionAnswer[] answer = outcome.interruption().stream()
                        .map(waiting -> decision(waiting, console)).toArray(InterruptionAnswer[]::new);
                outcome = loop.resume(turn, answer);
            }
            System.out.println("\n[" + outcome + "]");
        }
    }

    /** Waits for a line on {@code System.in}; only {@code y} allows the call, and no more input refuses it. */
    private static InterruptionAnswer decision(Interruption waiting, BufferedReader console) {
        System.out.print("Allow " + waiting.call().toolName() + " " + waiting.call().arguments() + "? [y/n] ");
        System.out.flush();
        try {
            String said = console.readLine();
            return said != null && said.strip().equalsIgnoreCase("y")
                    ? InterruptionAnswer.approve(waiting.id())
                    : InterruptionAnswer.reject(waiting.id(), "the user said no");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Tool listFiles(Path workspace) {
        return Tool.of(new ToolDefinition("list_files", "The names of the files in your directory.",
                Map.of("type", "object", "properties", Map.of())), arguments -> {
                    try (Stream<Path> files = Files.list(workspace)) {
                        return String.join("\n", files.map(file -> file.getFileName().toString()).sorted().toList());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
    }

    private static Tool deleteFile(Path workspace) {
        return Tool.of(new ToolDefinition("delete_file", "Deletes one file in your directory.",
                Map.of("type", "object",
                        "properties", Map.of("path", Map.of("type", "string", "description", "The file's name")),
                        "required", List.of("path"))), arguments -> {
                    Path file = workspace.resolve((String) arguments.get("path")).normalize();
                    if (!file.startsWith(workspace)) throw new IllegalArgumentException("Only files in your directory");
                    try {
                        return Files.deleteIfExists(file) ? "deleted " + file.getFileName() : "no such file";
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call ->
                    System.out.println("  calls " + call.toolName() + " " + call.arguments());
            case TurnStreamEvent.ToolCallResult result ->
                    System.out.println("  " + result.toolName() + " -> " + result.result().replace('\n', ' '));
            case TurnStreamEvent.ToolCallFailed failed ->
                    System.out.println("  " + failed.toolName() + " failed: " + failed.error());
            default -> { }
        }
    }
}
