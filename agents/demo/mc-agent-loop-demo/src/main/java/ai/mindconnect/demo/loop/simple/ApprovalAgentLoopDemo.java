package ai.mindconnect.demo.loop.simple;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.stream.Stream;

import ai.mindconnect.agent.loop.adapter.llm.LlmChatProvider;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.ToolCalls;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.agent.loop.service.GatedToolExecutor;
import ai.mindconnect.agent.loop.service.SynchronousToolExecutor;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;

/**
 * A turn that stops for a person: the agent may list files freely, but every
 * deletion waits until someone allows it. The turn ends waiting for tools, the
 * program asks at the console, and the same turn resumes with the answers.
 *
 * <p>The answers can also come as arguments, {@code y} or {@code n} in order, so
 * the demo runs without a keyboard. Makes paid calls to OpenAI; the key comes
 * from {@link OpenAiKey}.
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

            ToolResolver tools = ToolResolver.of(List.of(listFiles(workspace), deleteFile(workspace)));
            GatedToolExecutor gate = new GatedToolExecutor(new SynchronousToolExecutor(tools),
                    call -> call.name().equals("delete_file"));
            AgentLoop loop = DefaultAgentLoop.of(new LlmChatProvider(llm.chat(), "openai-mini",
                    "You work in a directory of your own. Use the tools.", tools), gate);

            Deque<String> answers = new ArrayDeque<>(List.of(args));
            System.out.println("> " + TASK);
            TurnContext turn = TurnContext.of(new InMemoryTurnJournal(), ApprovalAgentLoopDemo::print);
            TurnOutcome outcome = loop.start(turn, TurnMessage.user(TASK));
            while (outcome.waitsForTools()) {
                for (ToolCalls.Call call : gate.pending()) {
                    if (allowed(call, answers)) gate.approve(call.callId());
                    else gate.deny(call.callId(), "the user said no");
                }
                outcome = loop.resume(turn);
            }
            System.out.println("\n[" + outcome + "]");
        }
    }

    private static boolean allowed(ToolCalls.Call call, Deque<String> answers) {
        System.out.print("Allow " + call.name() + " " + call.arguments() + "? [y/n] ");
        if (answers.isEmpty()) return new Scanner(System.in).nextLine().strip().equalsIgnoreCase("y");
        String given = answers.removeFirst();
        System.out.println(given);
        return given.strip().equalsIgnoreCase("y");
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
