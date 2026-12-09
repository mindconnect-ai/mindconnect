package ai.mindconnect.agent.plugin.toolsearch;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.ToolActivation;
import org.junit.jupiter.api.Test;

class ToolSearchToolTest {

    private static final Session SESSION = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null,
            Map.of(), Instant.EPOCH);

    private final List<String> activated = new ArrayList<>();

    @Test
    void a_tool_named_for_the_query_ranks_before_earlier_bound_tools_that_only_share_short_words() {
        List<Tool> tools = List.of(
                tool("document_outline", "Shows the outline of a document, to find where to look."),
                tool("read_document", "Reads a document or a part of it."),
                tool("grep_document", "Finds lines in a document that match a pattern."),
                tool("calendar_list_events", "List events in the calendar, to plan the day."),
                tool("calendar_create_event", "Creates an event in the calendar for a date to remember."),
                tool("calendar_delete_event", "Deletes an event or a series."),
                tool("office_todo_list", "List todos in Microsoft To Do, open or done."));

        ToolOutput output = search(tools, "Microsoft To Do / Office tasks list my open tasks or todos");

        assertThat(activated).first().isEqualTo("office_todo_list");
        assertThat(activated).hasSize(5);
        assertThat(((ToolOutput.Completed) output).text()).contains("- office_todo_list: List todos in Microsoft To Do, open or done.");
    }

    @Test
    void tools_matching_only_in_their_description_do_not_crowd_out_a_name_match() {
        List<Tool> tools = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            tools.add(tool("convert_" + i, "Converts a file, a PDF too."));
        }
        tools.add(tool("read_pdf", "Reads a PDF."));

        search(tools, "read pdf");

        assertThat(activated).hasSize(5).first().isEqualTo("read_pdf");
    }

    @Test
    void a_query_nothing_matches_lists_what_is_searchable_and_activates_nothing() {
        ToolOutput output = search(List.of(tool("read_pdf", "Reads a PDF.")), "spreadsheet");

        assertThat(output).isEqualTo(ToolOutput.ok("No tool matches 'spreadsheet'. Searchable: read_pdf"));
        assertThat(activated).isEmpty();
    }

    private ToolOutput search(List<Tool> tools, String query) {
        AgentDefinition agent = AgentDefinition.builder()
                .name("assistant")
                .description("Assists.")
                .instructions("You assist.")
                .model("any")
                .toolBindings(tools.stream().map(tool -> ToolBinding.deferred(tool.definition().name())).toList())
                .maxRounds(5)
                .build();
        ToolActivation activation = new ToolActivation() {
            @Override
            public Set<String> activated(SessionId sessionId) {
                return Set.copyOf(activated);
            }

            @Override
            public void activate(SessionId sessionId, Collection<String> toolNames) {
                activated.addAll(toolNames);
            }
        };
        return new ToolSearchTool(agent, SESSION, () -> ToolResolver.of(tools), activation)
                .execute(ToolCall.of("c1", ToolSearchTool.NAME, Map.of("query", query)));
    }

    private static Tool tool(String name, String description) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, description, Map.of("type", "object"));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok("ran " + name);
            }
        };
    }
}
