package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Set;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.access.port.out.GroupProvider;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;

/**
 * Which tools a user's agent may use. One agent, the teller, names three tools: {@code bank_balance},
 * {@code bank_transfer} and {@code weather}. A plugin of the program puts ada in the group {@code trading}
 * and brings a rule of its own: the {@code bank_*} tools are trading's alone. So the model is offered all
 * three in ada's session and only {@code weather} in bob's — and a call of {@code bank_transfer} in bob's
 * session, which the model was not offered, is answered in the tool's place before the tool runs.
 *
 * <p>Prints the tools the model is offered in each session, what the bank runs, and each answer.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.ToolAccessDemo}
 */
public final class ToolAccessDemo {

    static final UserId ADA = UserId.of("ada");
    static final UserId BOB = UserId.of("bob");
    static final AgentDefinition TELLER = AgentDefinition.of("teller", "gpt-6-luna")
            .withDescription("Answers questions about accounts and the weather.")
            .withInstructions("Use the tools you have; say so in one sentence when you have none for the question.")
            .withToolBindings(ToolBinding.of("bank_balance"), ToolBinding.of("bank_transfer"), ToolBinding.of("weather"));

    private ToolAccessDemo() {
    }

    @ToolMethod(name = "bank_balance", description = "The balance of an account.")
    static String bankBalance(@ToolParameter("the account number") String account) {
        System.out.println("[bank] balance of " + account);
        return "Account " + account + ": EUR 1,200.";
    }

    @ToolMethod(name = "bank_transfer", description = "Transfers money from the house account.")
    static String bankTransfer(@ToolParameter("the account to pay") String to,
                               @ToolParameter("the amount in EUR") String amount) {
        System.out.println("[bank] transfer of EUR " + amount + " to " + to);
        return "Transferred EUR " + amount + " to " + to + ".";
    }

    @ToolMethod(name = "weather", description = "Today's weather in a city.")
    static String weather(@ToolParameter("the city") String city) {
        return "Sunny in " + city + ".";
    }

    public static void main(String[] args) throws IOException {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("tool-access-demo"))
                .tool(MethodTool.of(ToolAccessDemo::bankBalance), MethodTool.of(ToolAccessDemo::bankTransfer),
                        MethodTool.of(ToolAccessDemo::weather))
                .plugin(tradingDesk(), offeredTools())
                .build()) {
            run(runtime);
        }
    }

    /**
     * The trading desk: ada is in the group {@code trading} — an identity provider's token would say so, here
     * the group provider does — and the {@code bank_*} tools are trading's alone. Contributed at the default
     * order, the rule is asked before the installation's own, which let every user use every tool. It concerns
     * tools alone, so the lists of sessions and agents are still filtered in the store.
     */
    static Plugin tradingDesk() {
        return Plugin.of("trading-desk", registry -> {
            registry.contribute(GroupProvider.class,
                    (user, namespace) -> user.equals(ADA) ? Set.of("trading") : Set.of());
            registry.contribute(AccessRule.class, AccessRule.on(AccessResource.Tool.class, (who, action, tool) ->
                    action == AccessAction.USE && tool.name().startsWith("bank_")
                            ? (who.inGroup("trading") ? AccessVote.ALLOW : AccessVote.DENY)
                            : AccessVote.ABSTAIN));
        });
    }

    /**
     * Prints what the model is offered, after the tools the session's user may not use were taken out: the
     * after-hooks run the highest order first, and the access filter stands at {@link Ordered#FIRST}.
     */
    static Plugin offeredTools() {
        return Plugin.of("offered-tools", registry -> registry.after(SessionHook.TOOL_OFFER, (context, tools) -> {
            System.out.println("[offered to " + context.session().userId().value() + "] "
                    + String.join(", ", tools.stream().map(ToolDefinition::name).toList()));
            return tools;
        }, Ordered.FIRST - 1));
    }

    /** The demo on a runtime given to it: {@link #main} gives it one on a real model, the test one on a scripted model. */
    static void run(LocalManagementRuntime runtime) {
        ManagedAgent teller = runtime.agentManagement().create(ManagedAgent.of(TELLER));
        try (ManagedSessionHandle session = runtime.in(Scope.of(Namespace.DEFAULT, ADA)).openSession(teller.id())) {
            System.out.println("ada asks: " + session.ask("What is the balance of account 4711?"));
        }
        try (ManagedSessionHandle session = runtime.in(Scope.of(Namespace.DEFAULT, BOB)).openSession(teller.id())) {
            System.out.println("bob asks: " + session.ask("Pay EUR 500 to account 0815, please."));
        }
    }
}
