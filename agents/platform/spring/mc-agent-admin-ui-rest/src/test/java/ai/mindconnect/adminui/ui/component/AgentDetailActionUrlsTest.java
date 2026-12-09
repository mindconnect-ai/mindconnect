package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.adminui.service.NoSessionManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The agent detail page and its tool table, pinned to the routes their URL
 * strings used to produce.
 *
 * <p>The row actions are the interesting half: a table row supplies its own
 * id, so the URL has to keep the literal {@code {id}} the client substitutes.
 * That is what {@code UiActions.ROW_ID} is for, and getting it wrong would
 * ship a percent-encoded {@code %7Bid%7D} that silently matches nothing.
 */
class AgentDetailActionUrlsTest {

    private static final AgentId AGENT_ID = AgentId.of("11111111-2222-3333-4444-555555555555");

    private static ManagedAgent agent() {
        return new ManagedAgent(AGENT_ID,
                ai.mindconnect.agent.loop.domain.AgentDefinition.builder()
                        .name("Scout")
                        .description("A test agent")
                        .instructions("prompt")
                        .model("cfg")
                        .maxRounds(5)
                        .build(),
                Optional.of("assistants"), Optional.of("bot"), Optional.empty(), ManagedAgent.Status.ACTIVE,
                Optional.empty(), Optional.empty(), 0);
    }

    /** Renders without a runtime: the detail header only asks for the session list. */
    private static final SessionManagement NO_SESSIONS = new NoSessionManagement();

    private static String json(Object node) throws Exception {
        return new ObjectMapper().writeValueAsString(node);
    }

    @Test
    void theDetailHeaderKeepsItsRoutes() throws Exception {
        String out = json(new AgentDetailComponent(agent(), "u", NO_SESSIONS, null, null, new JsonMapperFactory(List.of()).create()).render());

        assertThat(out).contains("\"url\":\"/admin/api/agents/" + AGENT_ID.value() + "/edit\"");
        assertThat(out).contains("\"url\":\"/admin/api/agents/" + AGENT_ID.value() + "\"");
        assertThat(out).contains("\"method\":\"DELETE\"");
    }

    @Test
    void theToolTableKeepsItsRoutes() throws Exception {
        String out = json(new ToolTableComponent(agent(), new JsonMapperFactory(List.of()).create()).render());

        assertThat(out).contains("\"url\":\"/admin/api/agents/" + AGENT_ID.value() + "/tools/new\"");
        assertThat(out).contains("\"url\":\"/admin/api/agents/" + AGENT_ID.value() + "/tools/picker\"");
        assertThat(out).contains("Choose tools", "Add custom tool…");
    }

    /** The Tools tab counts the tools, so a change in place redraws the tabs, staying on Tools. */
    @Test
    void refreshingTheToolsAlsoRecountsTheirTab() throws Exception {
        ManagedAgent agent = agent().withDefinition(agent().definition().toBuilder().toolBindings(List.of(
                ai.mindconnect.agent.loop.domain.ToolBinding.of("file_read"),
                ai.mindconnect.agent.loop.domain.ToolBinding.of("bash"))).build());

        String out = json(new ai.mindconnect.adminui.ui.page.AgentDetailPage(agent, "u", NO_SESSIONS,
                new JsonMapperFactory(List.of()).create()).refreshTools());

        assertThat(out).contains("\"title\":\"Tools (2)\"", "\"initialSection\":\"tools\"",
                "\"id\":\"tool-table-" + AGENT_ID.value() + "\"");
    }

    @Test
    void a_tool_that_asks_by_default_is_shown_so_beside_the_agents_own_flag() throws Exception {
        ManagedAgent agent = agent().withDefinition(agent().definition().toBuilder().toolBindings(List.of(
                ai.mindconnect.agent.loop.domain.ToolBinding.of("file_edit"),
                ai.mindconnect.agent.loop.domain.ToolBinding.of("file_read"),
                ai.mindconnect.agent.loop.domain.ToolBinding.of("deploy").withNeedsApproval(true))).build());

        String out = json(new ToolTableComponent(agent, new JsonMapperFactory(List.of()).create())
                .asksByDefault("file_edit"::equals).render());

        assertThat(out).contains("\"name\":\"file_edit\"", "\"needsApproval\":\"asks by default\"");
        assertThat(new ObjectMapper().readTree(out).findValues("rows").get(0).findValuesAsText("needsApproval"))
                .containsExactly("asks by default", "—", "✓");
    }

    @Test
    void each_tool_carries_whether_this_installation_has_it() throws Exception {
        ManagedAgent agent = agent().withDefinition(agent().definition().toBuilder().toolBindings(List.of(
                ai.mindconnect.agent.loop.domain.ToolBinding.of("file_read"),
                ai.mindconnect.agent.loop.domain.ToolBinding.of("file_raed"))).build());

        String out = json(new ToolTableComponent(agent, new JsonMapperFactory(List.of()).create())
                .availability(tool -> tool.name().equals("file_raed") ? "missing" : "").render());

        assertThat(new ObjectMapper().readTree(out).findValues("rows").get(0).findValuesAsText("availability"))
                .containsExactly("", "missing");
    }

    @Test
    void aRowActionRendersThePlaceholderTheClientFillsIn() throws Exception {
        String out = json(new ToolTableComponent(agent(), new JsonMapperFactory(List.of()).create()).render());

        assertThat(out).contains("\"url\":\"/admin/api/agents/" + AGENT_ID.value() + "/tools/{id}\"");
        assertThat(out).contains("\"url\":\"/admin/api/agents/" + AGENT_ID.value() + "/tools/{id}/edit\"");
        // The braces must survive the URI builder unencoded, and the sentinel
        // must not leak into what the client sees.
        assertThat(out).doesNotContain("%7Bid%7D");
        assertThat(out).doesNotContain("0000000000ff");
    }

    /**
     * The session table spans two controllers: opening a session is a chat-UI
     * route, deleting it an admin one. The strings gave no hint of that; the
     * method names do.
     */
    @Test
    void theSessionTableReachesBothControllers() throws Exception {
        String out = json(new SessionTableComponent(AGENT_ID, "u", NO_SESSIONS).render());

        assertThat(out).contains("\"url\":\"/chat/api/agents/" + AGENT_ID.value() + "/sessions\"");
        assertThat(out).contains("\"url\":\"/chat/api/sessions/{id}\"");
        assertThat(out).contains("\"url\":\"/admin/api/agents/" + AGENT_ID.value() + "/sessions/{id}\"");
        assertThat(out).doesNotContain("%7Bid%7D");
    }
}
