package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.agent.admin.ui.shell.AdminMenu;
import ai.mindconnect.extension.domain.Extension;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whole sidebar for the shipped groups together with a module's bean and an extension's
 * manifest: order, labels and icons of every item, groups with their members.
 */
class AdminMenuOrderTest {

    private static final List<UiMenuItem> FROM_BEANS = List.of(
            UiMenuItem.link("nav-usage", "Usage", "/admin/usage").icon("chart"),
            group("nav-group-data", "Data again", null, List.of(
                    UiMenuItem.link("nav-archive", "Archive", "/admin/archive").icon("box"))));

    private static ExtensionService.Status office() {
        var email = new ExtensionManifest.Ui.MenuEntry("nav-office-email", "Email", "/admin/office/email", "mail",
                "nav-office", "Office", null, null);
        var link = new ExtensionManifest.Ui.MenuEntry("nav-office-home", "Office home", "/admin/office-home", "home",
                null, null, null, null);
        var files = new ExtensionManifest.Ui.MenuEntry("nav-office-files", "Files", "/admin/office/files", "folder",
                "nav-office", "Ignored", "briefcase", null);
        var manifest = new ExtensionManifest(ExtensionId.of("office"), null, null, null, null, null, null, null, null,
                new ExtensionManifest.Contributes(null, null, null,
                        new ExtensionManifest.Ui(List.of(email, link, files), null, null),
                        null, null, null, null));
        return new ExtensionService.Status(new Extension(manifest, "office.jar"), true, Optional.empty());
    }

    private static List<UiMenuItem> contributions() {
        return AdminMenuFactory.menuEntries(FROM_BEANS, List.of(office()), true);
    }

    private static List<String> menu(boolean chatOnly, String navigate) throws Exception {
        return menu(chatOnly, navigate, contributions());
    }

    private static List<String> menu(boolean chatOnly, String navigate, List<UiMenuItem> entries)
            throws Exception {
        AdminLayout layout = new AdminLayout("mc_user", false, null, null,
                new AdminMenu(chatOnly, true, true, "0.8.3", entries));
        JsonNode root = new ObjectMapper().valueToTree(layout.withLayout(UiPage.of(navigate, UiStack.of("body"))));
        JsonNode menu = root.findParents("id").stream()
                .filter(n -> "app-menu".equals(n.path("id").asText())).findFirst().orElseThrow();
        List<String> lines = new ArrayList<>();
        for (JsonNode item : menu.path("items")) {
            lines.add(line(item));
            for (JsonNode child : item.path("children")) lines.add("  " + line(child));
        }
        return lines;
    }

    private static String line(JsonNode item) {
        return item.path("id").asText() + " | " + item.path("label").asText() + " | " + item.path("icon").asText()
                + (item.path("open").asBoolean() ? " | open" : "") + (item.path("selected").asBoolean() ? " | *" : "");
    }

    @Test
    void the_admin_menu_with_a_bean_and_an_extension() throws Exception {
        assertThat(menu(false, "/admin/archive")).containsExactly(
                "nav-back | Back to app | arrow-left",
                "nav-group-ai | AI | bot",
                "  nav-agents | Agents | bot",
                "  nav-llm-configs | LLM Configs | ai",
                "  nav-skills | Skills | graduation-cap",
                "nav-group-tools | Tools | tools",
                "  nav-tools | Tools | tools",
                "  nav-mcp | MCP Servers | plug",
                "  nav-workflows | Workflows | branch",
                "nav-group-data | Data | database | open",
                "  nav-vector-stores | Vector Stores | database",
                "  nav-memories | Memory | brain",
                "  nav-archive | Archive | box | *",
                "nav-install | Install | download",
                "  nav-registry | Registry | package",
                "  nav-initial-data-updates | Initial data updates | refresh",
                "  nav-extensions | Extensions | package",
                "nav-api | API | code",
                "nav-version | 0.8.3 | info");
    }

    @Test
    void the_admins_everyday_menu_with_a_bean_and_an_extension() throws Exception {
        assertThat(menu(false, "/admin/office/email")).containsExactly(
                "nav-chat | Chat | chat",
                "nav-usage | Usage | chart",
                "nav-office-home | Office home | home",
                "nav-office | Office | briefcase | open",
                "  nav-office-email | Email | mail | *",
                "  nav-office-files | Files | folder",
                "nav-settings | Settings | settings");
    }

    @Test
    void the_chat_only_menu_with_a_bean_and_an_extension() throws Exception {
        assertThat(menu(true, "/admin/office/email")).containsExactly(
                "nav-chat | Chat | chat",
                "nav-usage | Usage | chart",
                "nav-group-data | Data again | ",
                "  nav-archive | Archive | box",
                "nav-office-home | Office home | home",
                "nav-office | Office | briefcase | open",
                "  nav-office-email | Email | mail | *",
                "  nav-office-files | Files | folder",
                "nav-version | 0.8.3 | info");
    }

    @Test
    void a_contribution_to_install_joins_the_shipped_group_in_its_place() throws Exception {
        var setup = group("nav-install", "Not this label", "not-this-icon", List.of(
                UiMenuItem.link("nav-office-setup", "Office setup", "/admin/office/setup").icon("wrench")));

        assertThat(menu(false, "/admin/office/setup", List.of(setup))).endsWith(
                "nav-install | Install | download | open",
                "  nav-registry | Registry | package",
                "  nav-initial-data-updates | Initial data updates | refresh",
                "  nav-extensions | Extensions | package",
                "  nav-office-setup | Office setup | wrench | *",
                "nav-api | API | code",
                "nav-version | 0.8.3 | info");
    }
    private static UiMenuItem group(String id, String label, String icon, List<UiMenuItem> children) {
        return UiMenuItem.group(id, label, children.toArray(UiMenuItem[]::new)).icon(icon);
    }
}
