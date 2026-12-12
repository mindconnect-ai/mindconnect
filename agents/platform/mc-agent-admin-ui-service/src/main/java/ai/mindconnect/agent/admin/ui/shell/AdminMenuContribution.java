package ai.mindconnect.agent.admin.ui.shell;

import java.util.List;
import java.util.Objects;

/**
 * A screen a module brings to the admin UI: its entry in the sidebar, so a
 * module's page is reachable by more than its URL. Groups with the same id
 * from different contributions become one group, so modules can share a group
 * without knowing of each other.
 *
 * <p>A plain user of the namespace is refused the admin routes, and an entry
 * they may not open is worse than none: offer such a viewer only what is open
 * to them.
 */
public interface AdminMenuContribution {

    /**
     * The entries to add for this viewer, in the order they appear.
     *
     * @param admin whether the viewer administers the current namespace
     */
    List<Entry> entries(boolean admin);

    /**
     * One sidebar entry: a link, marked as the current one while the page's
     * {@code navigate} path falls under its {@code href}; or, with
     * {@code children}, a group of links that opens while one of them is
     * current.
     *
     * @param id       the menu item's id, unique across the menu — by
     *                 convention {@code nav-<section>}
     * @param href     where a link leads, and its section prefix for "is
     *                 current"; null for a group
     * @param icon     an icon name the shell knows, or null for none
     * @param children the links of a group, empty for a link
     */
    record Entry(String id, String label, String href, String icon, List<Entry> children) {

        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(label, "label");
            children = children == null ? List.of() : List.copyOf(children);
            if (href == null && children.isEmpty()) {
                throw new IllegalArgumentException("Entry " + id + " needs an href or children");
            }
        }

        public static Entry of(String id, String label, String href, String icon) {
            return new Entry(id, label, Objects.requireNonNull(href, "href"), icon, List.of());
        }

        /** A group of links, like the shipped Install group. */
        public static Entry group(String id, String label, String icon, List<Entry> children) {
            if (children == null || children.isEmpty()) {
                throw new IllegalArgumentException("Group " + id + " needs at least one child");
            }
            return new Entry(id, label, null, icon, children);
        }

        public boolean isGroup() {
            return !children.isEmpty();
        }
    }
}
