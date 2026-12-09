package ai.mindconnect.demo.directory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.session.directory.builder.DirectorySessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.BeforeOutcome;
import ai.mindconnect.plugin.Plugin;

/**
 * The {@code main} of a department that ships its own coding harness: {@code DirectorySessionRuntimeBuilder}
 * with the company's parts in one builder chain, on top of everything the directory runtime brings (the
 * built-in tools, the user's and the project's files). The reader learns how to add a company agent with
 * house instructions, an own tool that looks a ticket up in the company's tracker (here a map), a skill
 * given in code, a permission rule that takes {@code bash} away, and a plugin that writes every tool call
 * to an audit line on the console through the hook for tool calls ({@code SessionHook.TOOL_CALL}). One
 * question in a temporary working directory makes the agent use the own tool; the audit line shows it.
 * The home is a temporary directory, not {@code ~/.mindconnect}.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-directory-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.directory.CompanyHarnessDemo}
 */
public final class CompanyHarnessDemo {

    private CompanyHarnessDemo() {
    }

    /** The company's ticket tracker, as far as this demo needs one. */
    static final class TicketTracker {

        private final Map<String, String> tickets = Map.of(
                "SUP-42", "Open. Login fails after the password reset; fixed in release 3.2, shipping Friday.",
                "SUP-43", "Closed. Invoice PDF was empty; fixed in release 3.1.");

        @ToolMethod(name = "look_up_ticket", description = "Looks a ticket of the company's tracker up by its key.")
        String lookUpTicket(@ToolParameter("The ticket key, such as SUP-42") String key) {
            return tickets.getOrDefault(key, "No such ticket.");
        }
    }

    public static void main(String[] args) throws IOException {
        AgentDefinition companyCoder = AgentDefinition.builder()
                .name("company-coder")
                .description("The company's coding agent.")
                .instructions("""
                        You are the coding agent of ACME. House rules: look up every ticket a request names before
                        you answer, never guess its state, and load a skill before doing what it is for.""")
                .model("gpt-6-luna")
                .tools("look_up_ticket", "bash", "file_read", "file_list", "grep")
                .build();

        Path workingDirectory = Files.createTempDirectory("project");
        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .home(Files.createTempDirectory("home"))
                .agent(companyCoder)
                // Beside the built-in tools.
                .tool(MethodTool.of(new TicketTracker()::lookUpTicket))
                .skill(SkillDefinition.of("customer-reply", "How we answer a customer about a ticket.", """
                        Two sentences: the state of the ticket in plain words, then when the customer can expect
                        the fix. Name the ticket key. No internal details."""))
                // Not offered at all: the harness runs no shell commands.
                .permissionRule(PermissionRule.deny("bash"))
                .plugin(Plugin.before(SessionHook.TOOL_CALL, invocation -> {
                    System.out.printf("[audit] %s called %s with %s%n", invocation.context().session().userId().value(),
                            invocation.call().toolName(), invocation.call().arguments());
                    return BeforeOutcome.proceed(invocation);
                }))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(companyCoder).inDirectory(workingDirectory));
            String question = "A customer asks about SUP-42. What do I tell them?";
            System.out.println("> " + question);
            System.out.println(runtime.turnService().ask(session.id(), question));
        }
    }
}
