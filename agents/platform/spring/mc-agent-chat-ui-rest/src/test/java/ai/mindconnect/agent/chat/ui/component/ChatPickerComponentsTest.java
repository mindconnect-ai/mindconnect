package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.ui.shared.ToolPickerComponent;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.chat.ChatFixture;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent.ToolState;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

/**
 * The two pickers behind the "+": tools and sub-agents.
 *
 * <p>Both are rows with a switch rather than a form with an Apply, so what is
 * pinned here is the pair of things that makes that work — every switch
 * points at the states it is not in, and the redraw target id stays what
 * the controller patches.
 */
class ChatPickerComponentsTest {

    private static final String SESSION_VALUE = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    private static final SessionId SESSION = SessionId.of(SESSION_VALUE);

    private static String json(Object node) throws Exception {
        return new ObjectMapper().writeValueAsString(node);
    }

    private static String base() {
        return "/chat/api/sessions/" + SESSION_VALUE;
    }

    private static String toolsPicker(Map<String, ToolState> states) throws Exception {
        return toolsPicker(Map.of("files", List.of("read_file", "bash"), "web", List.of("web_search")),
                states, Map.of("web_search", "brave"));
    }

    /** With the chat's switches, as {@code ChatUiController} hands them in. */
    private static String toolsPicker(Map<String, List<String>> byGroup, Map<String, ToolState> states,
                                      Map<String, String> subgroups) throws Exception {
        return json(ToolPickerComponent.node(byGroup, states, subgroups,
                (tool, state) -> trigger(on(ChatUiController.class).setTool(SESSION_VALUE, tool, state, null)),
                (group, state) -> trigger(on(ChatUiController.class).setToolGroup(SESSION_VALUE, group, state, null))));
    }

    /** Every choice but the current one is a click away; the current one has nothing to do. */
    @Test
    void aToolOffersTheStatesItIsNotIn() throws Exception {
        String out = toolsPicker(Map.of("read_file", ToolState.ON, "web_search", ToolState.SEARCH));

        assertThat(out)
                .contains("\"url\":\"" + base() + "/tools?tool=read_file&state=OFF\"")
                .contains("\"url\":\"" + base() + "/tools?tool=read_file&state=SEARCH\"")
                .doesNotContain("/tools?tool=read_file&state=ON")
                .contains("\"url\":\"" + base() + "/tools?tool=web_search&state=ON\"")
                .doesNotContain("/tools?tool=web_search&state=SEARCH")
                .contains("\"url\":\"" + base() + "/tools?tool=bash&state=SEARCH\"")
                .doesNotContain("/tools?tool=bash&state=OFF");
    }

    /** Tool search is not a switch of its own — it is there when something is set to Search. */
    @Test
    void toolSearchIsSaidOnlyWhenSomethingIsSearchable() throws Exception {
        assertThat(toolsPicker(Map.of("read_file", ToolState.ON)))
                .doesNotContain("tool-search").doesNotContain("Tool search is on")
                .contains("Tools · 1 on, 0 by search, 3 available");
        assertThat(toolsPicker(Map.of("web_search", ToolState.SEARCH)))
                .contains("Tool search is on")
                .contains("Tools · 0 on, 1 by search, 3 available");
    }

    /**
     * A group sets all its tools at once, and shows a state only when they all
     * share it — a mixed group has every choice a click away.
     */
    @Test
    void aGroupSwitchSetsAllItsTools() throws Exception {
        String mixed = toolsPicker(Map.of("read_file", ToolState.ON));
        assertThat(mixed)
                .contains("\"url\":\"" + base() + "/tools/group?group=files&state=OFF\"")
                .contains("\"url\":\"" + base() + "/tools/group?group=files&state=ON\"")
                .contains("\"url\":\"" + base() + "/tools/group?group=files&state=SEARCH\"");

        String uniform = toolsPicker(Map.of("read_file", ToolState.ON, "bash", ToolState.ON));
        assertThat(uniform)
                .doesNotContain("/tools/group?group=files&state=ON")
                .contains("/tools/group?group=files&state=OFF");
    }

    /**
     * A group opens when something in it is on or searchable, so a chat's
     * actual reach is readable without a click; the rest stay shut, because a
     * picker of sixty rows is not a picker.
     */
    @Test
    void onlyTheGroupsWithSomethingOnStartOpen() throws Exception {
        String out = toolsPicker(Map.of("web_search", ToolState.SEARCH));

        assertThat(out)
                .contains("\"collapseSummary\":\"Web  ·  1 of 1\"")
                .contains("\"collapseSummary\":\"Files  ·  0 of 2\"")
                .contains("\"collapseOpen\":true")
                .contains("\"collapseOpen\":false");
    }

    /**
     * The "+" menu's Tools badge is the picker's "on" count. A deferred tool
     * is not up front, and a binding the registry cannot resolve on this host
     * (Gmail without credentials) has no row: counting every binding badged
     * 19 over a picker that said 12 on.
     */
    @Test
    void theToolsBadgeCountsWhatThePickerCountsOn() throws Exception {
        var agent = ChatFixture.agent("default-chat", "Chats", "You chat.", "agent-default",
                List.of(tool("read_file", false), tool("bash", false),
                        tool("web_search", true),
                        tool("gmail_send", false), tool("gmail_read", true)));
        Map<String, List<String>> byGroup =
                Map.of("files", List.of("read_file", "bash"), "web", List.of("web_search"));

        String picker = toolsPicker(byGroup, ToolPickerComponent.states(agent), Map.of());
        String composer = json(new ChatFormComponent(SESSION, ChatAgent.id(agent), false)
                .withAgentCounts(agent, ToolPickerComponent.offered(byGroup)).render());

        assertThat(picker).contains("Tools · 2 on, 1 by search, 3 available");
        assertThat(composer).contains("\"badge\":\"2\"").doesNotContain("\"badge\":\"5\"");
    }

    private static ToolBinding tool(String name, boolean deferred) {
        return new ToolBinding(name, deferred, Map.of());
    }

    /** Where a tool comes from is worth a line when the registry knows it. */
    @Test
    void aToolNamesItsSource() throws Exception {
        assertThat(toolsPicker(Map.of())).contains("\"description\":\"from brave\"");
    }

    /** The body id is what a toggle REPLACEs — losing it breaks every click. */
    @Test
    void thePickersKeepTheirRedrawTargets() throws Exception {
        assertThat(toolsPicker(Map.of()))
                .contains("\"id\":\"" + ToolPickerComponent.BODY_ID + "\"");
        assertThat(json(ChatSubAgentsComponent.node(SESSION, List.of(), Set.of())))
                .contains("\"id\":\"" + ChatSubAgentsComponent.BODY_ID + "\"");
    }

    private static String subAgents(Set<String> selected) throws Exception {
        return json(ChatSubAgentsComponent.node(SESSION, List.of(researcher(), verifier()), selected));
    }

    /** Every agent is offered with its own switch; on are the ones it may call. */
    @Test
    void everyAgentHasItsOwnSwitch() throws Exception {
        String out = subAgents(Set.of("web-researcher"));

        assertThat(out)
                .contains("\"url\":\"" + base() + "/subagents?agent=web-researcher&on=false\"")
                .contains("\"url\":\"" + base() + "/subagents?agent=verifier&on=true\"")
                .doesNotContain("agent=web-researcher&on=true")
                .contains("Sub-agents · 1 of 2 on")
                .doesNotContain("/delegation");
        assertThat(subAgents(Set.of()))
                .contains("Sub-agents · 0 of 2 on")
                .contains("calls no other agent");
    }

    /** Sub-agents are named as typed; a differently cased name is still the agent. */
    @Test
    void theSubAgentsAreReadIgnoringCase() throws Exception {
        assertThat(subAgents(Set.of("Web-Researcher"))).contains("Sub-agents · 1 of 2 on");
    }

    /** Test opens a dialog of its own, whether the agent is on or not. */
    @Test
    void everyAgentCanBeTested() throws Exception {
        assertThat(subAgents(Set.of()))
                .contains("\"url\":\"" + base() + "/subagents/test-dialog?agent=web-researcher\"")
                .contains("\"url\":\"" + base() + "/subagents/test-dialog?agent=verifier\"");
    }

    /** Send submits the dialog's own form, and the answer lands under it. */
    @Test
    void theTestDialogSendsItsFormAndShowsTheAnswer() throws Exception {
        String empty = json(ChatSubAgentTestComponent.node(SESSION, researcher(), null, null));
        assertThat(empty)
                .contains("\"url\":\"" + base() + "/subagents/test?agent=web-researcher\"")
                .contains("\"payload\":\"" + ChatSubAgentTestComponent.formId(SESSION) + "\"")
                .contains("\"id\":\"" + ChatSubAgentTestComponent.BODY_ID + "\"")
                .doesNotContain("Answered");

        assertThat(json(ChatSubAgentTestComponent.node(SESSION, researcher(), "hi",
                ChatSubAgentTestComponent.Result.answered("**Hello**", 12))))
                .contains("✓ Answered · 12 ms").contains("**Hello**");
        assertThat(json(ChatSubAgentTestComponent.node(SESSION, researcher(), "hi",
                ChatSubAgentTestComponent.Result.failed("boom", 3))))
                .contains("✗ Failed · 3 ms").contains("boom");
        assertThat(json(ChatSubAgentTestComponent.node(SESSION, researcher(), "hi",
                ChatSubAgentTestComponent.Result.asked(List.of(new Interruption(TurnId.of("t1"), SESSION,
                        Interruption.TOOL_APPROVAL, ToolCall.of("c1", "deploy", Map.of()),
                        Map.of(Interruption.ARGUMENTS, Map.of("target", "prod")), "m1", null)), 5))))
                .contains("? Asked · 5 ms").contains("deploy {target=prod}").contains("it ended there");
    }

    /** An empty picker explains itself rather than showing an empty box. */
    @Test
    void noAgentsSaysSo() throws Exception {
        assertThat(json(ChatSubAgentsComponent.node(SESSION, List.of(), Set.of())))
                .contains("No other agents are registered yet")
                .doesNotContain("/subagents/test-dialog");
    }

    private static ManagedAgent verifier() {
        return ChatFixture.agent("verifier", "Checks claims",
                "You verify.", "agent-default");
    }

    private static ManagedAgent researcher() {
        return ChatFixture.agent("web-researcher", "Reads the web and reports back",
                "You research.", "agent-default");
    }
}
