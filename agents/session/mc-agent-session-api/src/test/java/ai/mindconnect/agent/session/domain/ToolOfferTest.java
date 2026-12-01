package ai.mindconnect.agent.session.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.ToolDefinition;

class ToolOfferTest {

    private static ToolDefinition tool(String name, String description) {
        return new ToolDefinition(name, description, Map.of("type", "object"));
    }

    @Test
    void anAddedToolComesAfterTheOffered_unlessOneOfItsNameIsOfferedAlready() {
        List<ToolDefinition> offered = List.of(tool("bash", "the agent's"));

        assertThat(ToolOffer.adding(offered, tool("view_attachment", "added")))
                .containsExactly(tool("bash", "the agent's"), tool("view_attachment", "added"));
        assertThat(ToolOffer.adding(offered, tool("bash", "the plugin's"))).isSameAs(offered);
        assertThat(ToolOffer.adding(offered, List.of(tool("run_agent", "a"), tool("run_agent", "b"))))
                .containsExactly(tool("bash", "the agent's"), tool("run_agent", "a"));
    }
}
