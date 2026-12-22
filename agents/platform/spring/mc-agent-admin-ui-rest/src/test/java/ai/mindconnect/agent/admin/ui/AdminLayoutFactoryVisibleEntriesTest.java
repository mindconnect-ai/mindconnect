package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.agent.admin.ui.shell.AdminMenu;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An extension switched off in the namespace takes its sidebar entries with
 * it: the ids its manifest declares are left out before the layout sees
 * them, links and group members alike. And an id contributed twice — by a
 * module's bean and by its manifest — appears once, as the first said.
 */
class AdminLayoutFactoryVisibleEntriesTest {

    private static final UiMenuItem USAGE =
            UiMenuItem.link("nav-usage", "Usage", "/admin/usage").icon("chart");
    private static final UiMenuItem ACME =
            UiMenuItem.link("nav-acme", "Acme", "/admin/acme").icon("briefcase");

    @Test
    void a_hidden_link_goes_the_rest_stays() {
        var kept = AdminMenuFactory.visibleEntries(List.of(USAGE, ACME), Set.of("nav-acme")::contains);

        assertThat(kept).containsExactly(USAGE);
    }

    @Test
    void a_group_loses_hidden_members_and_goes_once_empty() {
        var reports = group("nav-reports", "Reports", "bar-chart", List.of(USAGE, ACME));

        var partly = AdminMenuFactory.visibleEntries(List.of(reports), Set.of("nav-acme")::contains);
        assertThat(partly).singleElement().satisfies(group -> {
            assertThat(group.getId()).isEqualTo("nav-reports");
            assertThat(group.getChildren()).containsExactly(USAGE);
        });

        var none = AdminMenuFactory.visibleEntries(List.of(reports), Set.of("nav-acme", "nav-usage")::contains);
        assertThat(none).isEmpty();

        var whole = AdminMenuFactory.visibleEntries(List.of(reports), Set.of("nav-reports")::contains);
        assertThat(whole).isEmpty();
    }

    @Test
    void with_nothing_hidden_the_entries_are_as_contributed() {
        assertThat(AdminMenuFactory.visibleEntries(List.of(USAGE, ACME), id -> false)).containsExactly(USAGE, ACME);
    }

    @Test
    void an_id_contributed_twice_appears_once_as_the_first_said() {
        var fromManifest = UiMenuItem.link("nav-acme", "Acme (manifest)", "/admin/acme-2");

        var kept = AdminMenu.distinct(List.of(ACME, fromManifest, USAGE));

        assertThat(kept).containsExactly(ACME, USAGE);
    }

    @Test
    void groups_with_one_id_merge_members_once_each() {
        var bean = group("nav-reports", "Reports", "bar-chart", List.of(USAGE));
        var manifest = group("nav-reports", "nav-reports", null, List.of(USAGE, ACME));

        var kept = AdminMenu.distinct(List.of(bean, manifest));

        assertThat(kept).singleElement().satisfies(group -> {
            assertThat(group.getLabel()).isEqualTo("Reports");
            assertThat(group.getIcon()).isEqualTo("bar-chart");
            assertThat(group.getChildren()).containsExactly(USAGE, ACME);
        });
    }
    private static UiMenuItem group(String id, String label, String icon, List<UiMenuItem> children) {
        return UiMenuItem.group(id, label, children.toArray(UiMenuItem[]::new)).icon(icon);
    }
}
