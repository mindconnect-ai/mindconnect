package ai.mindconnect.mcp.proxy;

import ai.mindconnect.common.env.InheritedEnvironment;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapperSupplier;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A started MCP server is somebody else's code: it starts with the trimmed environment. */
class TrimmedStdioClientTransportTest {

    @Test
    void the_stdio_transport_starts_its_process_with_the_trimmed_environment() {
        // On the map the JDK hands out, not a copy: that is the one the process
        // starts with, and removing from it has to work.
        ProcessBuilder builder = new SdkMcpProxy.TrimmedStdioClientTransport(
                ServerParameters.builder("sh").build(), new JacksonMcpJsonMapperSupplier().get())
                .getProcessBuilder();

        assertThat(builder.environment().keySet()).allMatch(InheritedEnvironment.standard()::kept);
        if (System.getenv("PATH") != null) {
            assertThat(builder.environment()).containsKey("PATH");
        }
    }
}
