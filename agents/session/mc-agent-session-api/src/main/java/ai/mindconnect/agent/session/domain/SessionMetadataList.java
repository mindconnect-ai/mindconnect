package ai.mindconnect.agent.session.domain;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A list of names a session keeps in its metadata under one key, such as the tools its user
 * approved: stored as a plain list of strings, and read as empty where nothing or something
 * other than a list is kept.
 *
 * @param key the key in the session's metadata
 */
public record SessionMetadataList(String key) {

    /** The names the session keeps, in their order; empty where it keeps none. */
    public List<String> names(Session session) {
        return session.metadata().get(key) instanceof List<?> stored
                ? stored.stream().map(String::valueOf).toList() : List.of();
    }

    /** The session keeping {@code names} instead of what it kept. */
    public Session with(Session session, List<String> names) {
        return session.withMetadata(key, List.copyOf(names));
    }

    /** The session keeping its names and after them each of {@code added} it does not keep yet. */
    public Session withAdded(Session session, Collection<String> added) {
        Set<String> names = new LinkedHashSet<>(names(session));
        names.addAll(added);
        return with(session, List.copyOf(names));
    }
}
