package ai.mindconnect.taskqueue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The retention rule over task trees, shared by every {@link TaskStore}'s {@code purgeTerminal}. */
public final class TaskTrees {

    private TaskTrees() {
    }

    /**
     * The ids of every tree that is finished as a whole and ended before {@code before} as a whole.
     * A task whose parent is already gone is a root itself, or it could never be purged.
     */
    public static List<String> purgeable(Collection<TaskRecord> records, Instant before) {
        Map<String, TaskRecord> byId = new HashMap<>();
        records.forEach(record -> byId.put(record.id(), record));
        Map<String, List<String>> childIds = new HashMap<>();
        List<String> roots = new ArrayList<>();
        for (TaskRecord record : records) {
            String parent = record.parentTaskId();
            if (parent == null || !byId.containsKey(parent)) {
                roots.add(record.id());
            } else {
                childIds.computeIfAbsent(parent, key -> new ArrayList<>()).add(record.id());
            }
        }
        List<String> purgeable = new ArrayList<>();
        for (String root : roots) {
            List<String> tree = new ArrayList<>();
            collectTree(root, childIds, tree);
            if (tree.stream().map(byId::get).allMatch(record -> endedBefore(record, before))) {
                purgeable.addAll(tree);
            }
        }
        return purgeable;
    }

    private static boolean endedBefore(TaskRecord record, Instant before) {
        return record.status().terminal() && record.endedAt() != null && record.endedAt().isBefore(before);
    }

    private static void collectTree(String id, Map<String, List<String>> childIds, List<String> into) {
        into.add(id);
        for (String child : childIds.getOrDefault(id, List.of())) {
            collectTree(child, childIds, into);
        }
    }
}
