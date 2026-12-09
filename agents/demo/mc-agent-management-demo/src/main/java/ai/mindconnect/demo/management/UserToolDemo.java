package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserToolId;

/**
 * A tool switched on for one user alone. The agent names no tool; {@code order_status} is the program's
 * own tool in the tool registry, and a row in anna's own tool account brings it into her sessions. Bob
 * asks the same agent the same question and has no tool to look it up with. The row is kept on files: a
 * runtime built anew on the same data directory still offers anna the tool, until she switches it off.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.UserToolDemo}
 */
public final class UserToolDemo {

    /** The program's own tool, in the tool registry; it says when it is called. */
    private static final Tool ORDER_STATUS = Tool.of("order_status", "The status of an order, by its number.",
            Schema.object().prop("order", Schema.string()).require("order"), arguments -> {
                System.out.println("   (order_status called for " + arguments.get("order") + ")");
                return "Order " + arguments.get("order") + " was shipped yesterday.";
            });

    private UserToolDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path data = Files.createTempDirectory("user-tool-demo");
        Scope anna = Scope.of(new Namespace("acme"), UserId.of("anna"));
        Scope bob = Scope.of(new Namespace("acme"), UserId.of("bob"));
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Answers questions about orders.")
                .instructions("Look things up with your tools. Without a tool that fits, say in one sentence that you cannot.")
                .model("gpt-6-luna")
                .build();
        String question = "What is the status of order A-1002?";

        UserToolId orderStatus;
        try (ManagementRuntime mgmtRt = mgmtRuntime(data)) {
            orderStatus = mgmtRt.userToolService()
                    .add(anna.user(), NewUserTool.builder("order_status").build()).id();
            System.out.println("1. order_status switched on for anna, not for bob");
            System.out.println("   anna: " + ask(mgmtRt, anna, assistant, question));
            System.out.println("   bob:  " + ask(mgmtRt, bob, assistant, question));
        }

        System.out.println("--- the runtime is closed; a new one reads " + data + " ---");

        try (ManagementRuntime mgmtRt = mgmtRuntime(data)) {
            System.out.println("2. anna: " + ask(mgmtRt, anna, assistant, question));
            mgmtRt.userToolService().setEnabled(anna.user(), orderStatus, false);
            System.out.println("3. order_status switched off for anna");
            System.out.println("   anna: " + ask(mgmtRt, anna, assistant, question));
        }
    }

    private static ManagementRuntime mgmtRuntime(Path data) {
        return new ManagementRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .dataDirectory(data)
                .tool(ORDER_STATUS)
                .build();
    }

    /** The answer in a new session of the scope's user, opened and asked in the scope's namespace. */
    private static String ask(ManagementRuntime mgmtRuntime, Scope scope, AgentDefinition agent, String question) {
        return mgmtRuntime.runIn(scope, () -> {
            Session session = mgmtRuntime.sessionService().open(SessionSpec.of(scope.user(), agent));
            return mgmtRuntime.turnService().ask(session.id(), question);
        });
    }
}
