package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.extension.domain.Extension;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.port.in.ExtensionService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ExtensionMenuContributionTest {

    private static ExtensionManifest.Ui.MenuEntry entry(String id, String label, String href, String group,
                                                        String groupLabel, List<String> roles) {
        return new ExtensionManifest.Ui.MenuEntry(id, label, href, null, group, groupLabel, roles);
    }

    private static ExtensionService.Status status(String id, boolean enabled, ExtensionManifest.Ui.MenuEntry... menu) {
        var manifest = new ExtensionManifest(ExtensionId.of(id), null, null, null, null, null, null, null, null,
                new ExtensionManifest.Contributes(null, null, null,
                        new ExtensionManifest.Ui(List.of(menu), null, null), null, null, null, null));
        return new ExtensionService.Status(new Extension(manifest, id + ".jar"), enabled, Optional.empty());
    }

    @Test
    void a_renderable_entry_of_an_enabled_extension_becomes_a_link_a_declaration_only_does_not() {
        var entries = ExtensionMenuContribution.entries(List.of(
                status("acme-crm", true, entry("nav-acme", "Acme", "/admin/acme", null, null, null),
                        entry("nav-acme-hidden", null, null, null, null, null))), true);

        assertThat(entries).singleElement().satisfies(link -> {
            assertThat(link.getId()).isEqualTo("nav-acme");
            assertThat(link.getHref()).isEqualTo("/admin/acme");
            assertThat(AdminMenu.isGroup(link)).isFalse();
        });
    }

    @Test
    void a_switched_off_extension_contributes_nothing() {
        assertThat(ExtensionMenuContribution.entries(List.of(
                status("acme-crm", false, entry("nav-acme", "Acme", "/admin/acme", null, null, null))), true)).isEmpty();
    }

    @Test
    void a_plain_user_sees_only_entries_that_name_the_user_role() {
        var statuses = List.of(status("acme-crm", true,
                entry("nav-acme", "Acme", "/admin/acme", null, null, null),
                entry("nav-my-acme", "My Acme", "/admin/profile/acme", null, null, List.of("ADMIN", "USER"))));

        assertThat(ExtensionMenuContribution.entries(statuses, false)).extracting(UiMenuItem::getId)
                .containsExactly("nav-my-acme");
        assertThat(ExtensionMenuContribution.entries(statuses, true)).extracting(UiMenuItem::getId)
                .containsExactly("nav-acme", "nav-my-acme");
    }

    @Test
    void entries_with_a_group_are_grouped_under_the_first_label_given() {
        var entries = AdminMenu.distinct(ExtensionMenuContribution.entries(List.of(
                status("acme-crm", true, entry("nav-acme", "Acme", "/admin/acme", "nav-group-tools", null, null)),
                status("demo", true, entry("nav-demo", "Demo", "/admin/demo", "nav-reports", "Reports", null),
                        entry("nav-demo-2", "Demo 2", "/admin/demo2", "nav-reports", "Ignored", null))), true));

        assertThat(entries).extracting(UiMenuItem::getId).containsExactly("nav-group-tools", "nav-reports");
        assertThat(entries.get(0).getLabel()).isEqualTo("nav-group-tools");
        assertThat(entries.get(0).getChildren()).extracting(UiMenuItem::getId).containsExactly("nav-acme");
        assertThat(entries.get(1).getLabel()).isEqualTo("Reports");
        assertThat(entries.get(1).getChildren()).extracting(UiMenuItem::getId)
                .containsExactly("nav-demo", "nav-demo-2");
    }

    @Test
    void a_new_group_takes_the_icon_the_first_entry_names_for_it() {
        var first = new ExtensionManifest.Ui.MenuEntry("nav-office-email", "Email", "/admin/office/email", "mail",
                "nav-office", "Office", null, null);
        var second = new ExtensionManifest.Ui.MenuEntry("nav-office-files", "Files", "/admin/office/files", "folder",
                "nav-office", "Office", "briefcase", null);
        var third = new ExtensionManifest.Ui.MenuEntry("nav-office-todos", "Todos", "/admin/office/todos", "check",
                "nav-office", "Office", "list", null);

        var entries = AdminMenu.distinct(ExtensionMenuContribution.entries(List.of(
                status("office", true, first, second), status("office-extra", true, third)), true));

        assertThat(entries).singleElement().satisfies(group -> {
            assertThat(AdminMenu.isGroup(group)).isTrue();
            assertThat(group.getIcon()).isEqualTo("briefcase");
            assertThat(group.getChildren()).hasSize(3);
        });
    }

    @Test
    void a_group_no_entry_names_an_icon_for_has_none() {
        var entries = ExtensionMenuContribution.entries(List.of(
                status("acme-crm", true, entry("nav-acme", "Acme", "/admin/acme", "nav-acme-group", "Acme", null))),
                true);

        assertThat(entries).singleElement().satisfies(group -> assertThat(group.getIcon()).isNull());
    }
}
