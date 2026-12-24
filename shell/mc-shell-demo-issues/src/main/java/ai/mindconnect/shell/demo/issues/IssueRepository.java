package ai.mindconnect.shell.demo.issues;

import ai.mindconnect.shell.contribution.ShellSubject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** The issues of the demo, kept in memory, and who is told about a new one. */
public final class IssueRepository {

    private final Map<String, Issue> issues = Collections.synchronizedMap(new LinkedHashMap<>());
    private final List<Consumer<Issue>> listeners = new CopyOnWriteArrayList<>();

    public void save(Issue issue) {
        issues.put(issue.id(), issue);
        listeners.forEach(listener -> listener.accept(issue));
    }

    public Optional<Issue> find(String id) {
        return Optional.ofNullable(issues.get(id));
    }

    public List<Issue> all() {
        synchronized (issues) {
            return List.copyOf(issues.values());
        }
    }

    public List<Issue> about(ShellSubject subject) {
        return all().stream().filter(issue -> issue.about().filter(subject::equals).isPresent()).toList();
    }

    /** Tells {@code listener} about every issue saved from now on, until the returned handle is run. */
    public Runnable listen(Consumer<Issue> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
