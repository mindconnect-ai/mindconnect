package ai.mindconnect.mail.view;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.common.file.AtomicFiles;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The views as one JSON file per user, under
 * {@code <dataDir>/<namespace>/mail-views/<user>.json}.
 *
 * <p>Every save and delete rewrites the user's file under the file's lock,
 * through a temporary file of its own, so a crash leaves the old file whole
 * and two concurrent saves cannot lose one.
 */
public final class FileViewStore implements ViewStore {

    private final Supplier<Path> dataDir;
    private final Supplier<Namespace> namespace;
    private final ObjectMapper json;
    /** One lock per user file: a read-change-write of it is one step. */
    private final java.util.concurrent.ConcurrentHashMap<Path, java.util.concurrent.locks.ReentrantLock> locks =
            new java.util.concurrent.ConcurrentHashMap<>();

    public FileViewStore(Supplier<Path> dataDir, Supplier<Namespace> namespace, ObjectMapper json) {
        this.dataDir = Objects.requireNonNull(dataDir, "dataDir");
        this.namespace = Objects.requireNonNull(namespace, "namespace");
        this.json = Objects.requireNonNull(json, "json");
    }

    @Override
    public Optional<StoredView> findView(UserId user, ViewId id) {
        Record found = read(user).get(id.value());
        return Optional.ofNullable(found).map(r -> r.toView(user, id));
    }

    @Override
    public void save(StoredView view) {
        java.util.concurrent.locks.ReentrantLock lock = lockOf(view.owner());
        lock.lock();
        try {
            Map<String, Record> all = read(view.owner());
            all.put(view.id().value(), Record.of(view));
            write(view.owner(), all);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void delete(UserId user, ViewId id) {
        java.util.concurrent.locks.ReentrantLock lock = lockOf(user);
        lock.lock();
        try {
            Map<String, Record> all = read(user);
            if (all.remove(id.value()) != null) write(user, all);
        } finally {
            lock.unlock();
        }
    }

    private java.util.concurrent.locks.ReentrantLock lockOf(UserId user) {
        return locks.computeIfAbsent(file(user).toAbsolutePath().normalize(),
                k -> new java.util.concurrent.locks.ReentrantLock());
    }

    @Override
    public List<StoredView> findByUserIdAndKind(UserId user, String kind) {
        List<StoredView> out = new ArrayList<>();
        for (Map.Entry<String, Record> entry : read(user).entrySet()) {
            if (kind == null || kind.equals(entry.getValue().kind)) {
                out.add(entry.getValue().toView(user, ViewId.of(entry.getKey())));
            }
        }
        out.sort(Comparator.comparing(StoredView::updatedAt).reversed());
        return out;
    }

    Path file(UserId user) {
        return dataDir.get().resolve(namespace.get().value()).resolve("mail-views")
                .resolve(safe(user.value()) + ".json");
    }

    /**
     * The file name of a user id, escaped so that two ids never share a file:
     * the identity provider decides what an id holds, and a file name must not
     * reach outside the folder.
     */
    static String safe(String name) {
        return java.net.URLEncoder.encode(name, StandardCharsets.UTF_8);
    }

    /**
     * The name files had before: anything but letters, digits and {@code ._@-}
     * an underscore, so {@code a b} and {@code a_b} shared one. Read only to
     * move it to {@link #safe}.
     */
    static String legacy(String name) {
        return name.replaceAll("[^A-Za-z0-9._@-]", "_");
    }

    private Map<String, Record> read(UserId user) {
        Path file = file(user);
        adoptLegacy(user, file);
        if (!Files.exists(file)) return new LinkedHashMap<>();
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            Map<String, Record> all = json.readValue(text, new TypeReference<LinkedHashMap<String, Record>>() { });
            return all == null ? new LinkedHashMap<>() : all;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the mail views of " + user.value(), e);
        }
    }

    /**
     * The file under its old name moved to the new one, once, under the file's
     * lock, when only the old one is there: the views stay, under a name
     * nobody else's id can have.
     */
    private void adoptLegacy(UserId user, Path file) {
        Path old = file.resolveSibling(legacy(user.value()) + ".json");
        if (old.equals(file) || Files.exists(file) || !Files.exists(old)) return;
        java.util.concurrent.locks.ReentrantLock lock = lockOf(user);
        lock.lock();
        try {
            if (Files.exists(file) || !Files.exists(old)) return;
            Files.move(old, file);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not move the mail views of " + user.value() + " to their new name", e);
        } finally {
            lock.unlock();
        }
    }

    private void write(UserId user, Map<String, Record> all) {
        Path file = file(user);
        try {
            AtomicFiles.writeString(file, json.writerWithDefaultPrettyPrinter().writeValueAsString(all));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write the mail views of " + user.value(), e);
        }
    }

    /** The JSON shape — plain fields, so the file reads without the domain types. */
    static final class Record {
        public String kind;
        public String title;
        public List<String> selected = List.of();
        public String query;
        public int page = 1;
        public Map<String, String> extra = Map.of();
        public Map<String, String> data = Map.of();
        public Instant updatedAt;

        static Record of(StoredView view) {
            Record r = new Record();
            r.kind = view.kind();
            r.title = view.title();
            r.selected = new ArrayList<>(view.state().selected());
            r.query = view.state().query();
            r.page = view.state().page();
            r.extra = view.state().extra();
            r.data = view.data();
            r.updatedAt = view.updatedAt();
            return r;
        }

        StoredView toView(UserId owner, ViewId id) {
            return new StoredView(id, kind, owner, title,
                    new ViewState(new LinkedHashSet<>(selected == null ? List.of() : selected), query, page, extra),
                    data, updatedAt);
        }
    }
}
