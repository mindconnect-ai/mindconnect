package ai.mindconnect.demo.management;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What {@link ToolAccessDemo} claims, with a model the test speaks for: in ada's session the model is offered
 * the bank's tools and the weather, in bob's the weather alone; bob's model calls the transfer anyway, and the
 * call is answered in the tool's place — the bank runs ada's balance and nothing of bob's.
 */
@Timeout(60)
class ToolAccessDemoTest {

    @TempDir
    Path data;

    @Test
    void the_trading_group_alone_is_offered_and_runs_the_bank_tools() {
        ScriptedModel teller = new ScriptedModel()
                .callTool("bank_balance", Map.of("account", "4711"))
                .answer("Account 4711 holds EUR 1,200.")
                .callTool("bank_transfer", Map.of("to", "0815", "amount", "500"))
                .answer("I may not make transfers.");
        ScriptedModel model = new ScriptedModel().forAgent(ToolAccessDemo.TELLER.instructions(), teller);
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        PrintStream out = System.out;
        System.setOut(new PrintStream(printed, true, StandardCharsets.UTF_8));
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .tool(MethodTool.of(ToolAccessDemo::bankBalance), MethodTool.of(ToolAccessDemo::bankTransfer),
                        MethodTool.of(ToolAccessDemo::weather))
                .plugin(ToolAccessDemo.tradingDesk(), ToolAccessDemo.offeredTools()).build()) {
            ToolAccessDemo.run(runtime);
        } finally {
            System.setOut(out);
        }

        assertThat(teller.requests().get(0).toolNames()).contains("bank_balance", "bank_transfer", "weather");
        assertThat(teller.requests().get(2).toolNames()).contains("weather")
                .doesNotContain("bank_balance", "bank_transfer");
        List<String> bobsResults = teller.requests().get(3).messages().stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT).map(TurnMessage::text).toList();
        assertThat(bobsResults).containsExactly("Error: bank_transfer is not permitted for this user");
        assertThat(printed.toString(StandardCharsets.UTF_8))
                .contains("[offered to ada] ").contains("[offered to bob] weather")
                .contains("[bank] balance of 4711")
                .doesNotContain("[bank] transfer")
                .contains("ada asks: Account 4711 holds EUR 1,200.")
                .contains("bob asks: I may not make transfers.");
    }

    @Test
    void the_trading_rule_concerns_tools_alone_and_the_lists_of_sessions_stay_filtered_precisely() {
        AtomicReference<PluginRegistry> registry = new AtomicReference<>();
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel())
                .dataDirectory(data).plugin(ToolAccessDemo.tradingDesk(), Plugin.of("registry", registry::set)).build()) {
            AccessPolicy policy = registry.get().get(AccessPolicy.class);
            AccessPrincipal bob = AccessPrincipal.of(Scope.local().withUser(ToolAccessDemo.BOB));
            AccessPrincipal ada = AccessPrincipal.of(Scope.local().withUser(ToolAccessDemo.ADA), Set.of("trading"));

            assertThat(policy.filterFor(bob, AccessAction.READ, AccessResource.Session.class))
                    .isEqualTo(AccessFilter.ownedBy(ToolAccessDemo.BOB));
            assertThat(policy.filterFor(ada, AccessAction.READ, AccessResource.Session.class))
                    .isEqualTo(AccessFilter.ownedBy(ToolAccessDemo.ADA));
            assertThat(policy.filterFor(bob, AccessAction.USE, AccessResource.Tool.class))
                    .as("its own kind it cannot narrow").isEqualTo(AccessFilter.allImprecise());
            assertThat(policy.allows(bob, AccessAction.USE, AccessResource.Tool.of("bank_transfer"))).isFalse();
            assertThat(policy.allows(ada, AccessAction.USE, AccessResource.Tool.of("bank_transfer"))).isTrue();
        }
    }
}
