package ai.mindconnect.agent.admin.ui.shell;

import java.util.List;
import java.util.Objects;

/**
 * Admin shell: a module's entries in the admin sidebar; groups with the same id from different
 * contributions merge.
 */
public interface AdminMenuContribution {

    List<Entry> entries(boolean admin);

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
