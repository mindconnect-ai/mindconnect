package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.user.domain.UserToolId;

/**
 * A tool switched on for one user alone. The agent names no tool; {@code order_status} is on the class
 * path, and a row in anna's own tool account brings it into her sessions. Bob asks the same agent the
 * same question and has no tool to look it up with. The row is kept on files: a runtime built anew on the
 * same data directory still offers anna the tool, until she switches it off.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.UserToolDemo}
 */
public final class UserToolDemo {

    private UserToolDemo() {
    }

    /** The tool, found by the tool registry through {@code META-INF/services}; it says when it is called. */
    public static final class OrderStatusTool implements ToolFactory {

        @Override
        public String name() {
            return "order_status";
        }

        @Override
        public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
            return Tool.of("order_status", "The status of an order, by its number.",
                    Schema.object().prop("order", Schema.string()).require("order"), arguments -> {
                        System.out.println("   (order_status called for " + arguments.get("order") + ")");
                        return "Order " + arguments.get("order") + " was shipped yesterday.";
                    });
        }
    }

    public static void main(String[] args) throws IOException {
        Path data = Files.createTempDirectory("user-tool-demo");
        Scope anna = Scope.of(new Namespace("acme"), UserId.of("anna"));
        Scope bob = Scope.of(new Namespace("acme"), UserId.of("bob"));
        AgentDefinition assistant = AgentDefinition.of("assistant", "Answers questions about orders.",
                "Look things up with your tools. Without a tool that fits, say in one sentence that you cannot.");
        String question = "What is the status of order A-1002?";

        UserToolId orderStatus;
        try (ManagementRuntime runtime = runtime(data)) {
            orderStatus = runtime.userToolService()
                    .add(anna.user(), null, "order_status", null, null, Map.of(), null).id();
            System.out.println("1. order_status switched on for anna, not for bob");
            System.out.println("   anna: " + ask(runtime, anna, assistant, question));
            System.out.println("   bob:  " + ask(runtime, bob, assistant, question));
        }

        System.out.println("--- the runtime is closed; a new one reads " + data + " ---");

        try (ManagementRuntime runtime = runtime(data)) {
            System.out.println("2. anna: " + ask(runtime, anna, assistant, question));
            runtime.userToolService().setEnabled(anna.user(), orderStatus, false);
            System.out.println("3. order_status switched off for anna");
            System.out.println("   anna: " + ask(runtime, anna, assistant, question));
        }
    }

    private static ManagementRuntime runtime(Path data) {
        return new ManagementRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .dataDirectory(data)
                .build();
    }

    /** The answer in a new session of the scope's user, opened and asked in the scope's namespace. */
    private static String ask(ManagementRuntime runtime, Scope scope, AgentDefinition agent, String question) {
        return runtime.runIn(scope, () -> {
            Session session = runtime.sessionRuntime().sessionService().open(SessionSpec.of(scope.user(), agent));
            return runtime.sessionRuntime().ask(session, question);
        });
    }
}
