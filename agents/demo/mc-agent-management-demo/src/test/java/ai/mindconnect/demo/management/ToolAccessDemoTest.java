package ai.mindconnect.demo.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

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
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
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
}
