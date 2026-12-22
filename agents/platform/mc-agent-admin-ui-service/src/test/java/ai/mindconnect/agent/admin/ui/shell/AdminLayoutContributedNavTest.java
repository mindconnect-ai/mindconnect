package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A module's screen gets into the sidebar through a {@code MenuContribution}.
 * The layout only places what it is handed: after the chat and before Settings,
 * or inside the shipped group it names, which waits behind Settings.
 * Whether a viewer may open an entry is the contribution's call, made before
 * the layout ever sees it.
 */
class AdminLayoutContributedNavTest {

    private static final UiMenuItem USAGE =
            UiMenuItem.link("nav-usage", "Usage", "/admin/usage").icon("chart");

    private static String menuJson(boolean chatOnly, String navigate, List<UiMenuItem> entries)
            throws Exception {
        AdminLayout layout = new AdminLayout("mc_user", false, null, null,
                new AdminMenu(chatOnly, false, false, "0.8.3", entries));
        UiPage page = UiPage.of(navigate, UiStack.of("body"));
        return new ObjectMapper().writeValueAsString(layout.withLayout(page));
    }

    @Test
    void a_contributed_entry_follows_the_chat_and_precedes_the_settings() throws Exception {
        String json = menuJson(false, "/chat", List.of(USAGE));

        assertThat(json).contains("nav-usage").contains("/admin/usage");
        assertThat(json.indexOf("nav-chat")).isLessThan(json.indexOf("nav-usage"));
        assertThat(json.indexOf("nav-usage")).isLessThan(json.indexOf("nav-settings"));
        assertThat(menuJson(false, "/admin/agents", List.of(USAGE)))
                .as("a page under Settings lists the settings alone").doesNotContain("nav-usage");
    }

    @Test
    void the_entry_is_selected_while_its_section_is_open() throws Exception {
        String json = menuJson(false, "/admin/usage?days=7", List.of(USAGE));

        // The selected flag sits on the usage item and on no other section.
        assertThat(json).contains("\"id\":\"nav-usage\"");
        assertThat(selectedIds(json)).containsExactly("nav-usage");
    }

    @Test
    void without_contributions_the_menu_is_as_before() throws Exception {
        assertThat(menuJson(false, "/admin/agents", List.of())).doesNotContain("nav-usage");
    }

    @Test
    void a_chat_only_viewer_sees_what_the_contribution_gave_for_them() throws Exception {
        String json = menuJson(true, "/chat", List.of(
                UiMenuItem.link("nav-my-usage", "My usage", "/admin/profile/usage").icon("chart")));

        assertThat(json).contains("nav-chat").contains("nav-my-usage");
        assertThat(json).doesNotContain("nav-agents").doesNotContain("nav-install");
        assertThat(json.indexOf("nav-chat")).isLessThan(json.indexOf("nav-my-usage"));
    }

    @Test
    void a_group_holds_its_links_and_opens_while_one_of_them_is_current() throws Exception {
        var reports = group("nav-reports", "Reports", "bar-chart", List.of(USAGE));
        String elsewhere = menuJson(false, "/chat", List.of(reports));
        String inside = menuJson(false, "/admin/usage?days=7", List.of(reports));

        var closed = new ObjectMapper().readTree(elsewhere).findParents("id").stream()
                .filter(n -> "nav-reports".equals(n.path("id").asText())).findFirst().orElseThrow();
        assertThat(closed.path("open").asBoolean()).isFalse();
        assertThat(closed.path("children").get(0).path("id").asText()).isEqualTo("nav-usage");
        assertThat(elsewhere.indexOf("nav-chat")).isLessThan(elsewhere.indexOf("nav-reports"));
        assertThat(elsewhere.indexOf("nav-reports")).isLessThan(elsewhere.indexOf("nav-settings"));

        var open = new ObjectMapper().readTree(inside).findParents("id").stream()
                .filter(n -> "nav-reports".equals(n.path("id").asText())).findFirst().orElseThrow();
        assertThat(open.path("open").asBoolean()).isTrue();
        assertThat(selectedIds(inside)).containsExactly("nav-usage");
    }

    @Test
    void two_contributions_to_one_group_share_it() throws Exception {
        var mine = group("nav-reports", "Reports", "bar-chart", List.of(USAGE));
        var theirs = group("nav-reports", "Reports", null, List.of(
                UiMenuItem.link("nav-audit", "Audit", "/admin/audit").icon("shield")));
        String json = menuJson(false, "/chat", List.of(mine, theirs));

        var groups = new ObjectMapper().readTree(json).findParents("id").stream()
                .filter(n -> "nav-reports".equals(n.path("id").asText())).toList();
        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).path("children")).extracting(n -> n.path("id").asText())
                .containsExactly("nav-usage", "nav-audit");
    }

    @Test
    void a_contribution_to_a_shipped_group_joins_it_instead_of_standing_beside_it() throws Exception {
        var data = group("nav-group-data", "Data", "database", List.of(USAGE));
        String json = menuJson(false, "/admin/usage?days=7", List.of(data));

        var groups = new ObjectMapper().readTree(json).findParents("id").stream()
                .filter(n -> "nav-group-data".equals(n.path("id").asText())).toList();
        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).path("children")).extracting(n -> n.path("id").asText())
                .startsWith("nav-vector-stores").endsWith("nav-usage");
        assertThat(groups.get(0).path("open").asBoolean()).as("open: usage is the current page").isTrue();
        assertThat(selectedIds(json)).containsExactly("nav-usage");
    }

    private static List<String> selectedIds(String json) throws Exception {
        var root = new ObjectMapper().readTree(json);
        var out = new java.util.ArrayList<String>();
        root.findParents("selected").forEach(node -> {
            if (node.path("selected").asBoolean() && node.has("id")) out.add(node.get("id").asText());
        });
        return out;
    }
    private static UiMenuItem group(String id, String label, String icon, List<UiMenuItem> children) {
        return UiMenuItem.group(id, label, children.toArray(UiMenuItem[]::new)).icon(icon);
    }
}
