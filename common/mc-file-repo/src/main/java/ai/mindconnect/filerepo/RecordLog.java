package ai.mindconnect.filerepo;

import ai.mindconnect.common.TestOnly;
import ai.mindconnect.common.file.AtomicFiles;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongFunction;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;
import java.util.function.UnaryOperator;

/**
 * An ordered log of records under a parent key — the messages of a
 * conversation, its summaries — one JSON file per record, named by the record's
 * key and id: {@code 0000000012_<id>.json}.
 *
 * <pre>{@code
 * RecordLog<ConversationId, Message> messages = RecordLog.of(Message.class)
 *         .dir((ConversationId c) -> "conversations/" + c.value() + "/messages")
 *         .key(Message::sequenceNum)
 *         .id(m -> m.id().value())
 *         .build(FileRepo.open(dataDir, namespace), objectMapper);
 *
 * messages.append(conversation, seq -> Message.of(…, (int) seq));   // the next key, handed out under the lock
 * messages.page(conversation, 0, 50);
 * messages.update(conversation, id, m -> m.withTokenCount(42));
 * messages.deleteKeyRange(conversation, 10, 15);
 * }</pre>
 *
 * <p><b>The index.</b> What files a directory holds — keys, ids, the highest key
 * ever handed out — lives in memory beside the {@link FileRepo}, shared by
 * every log on that directory in the JVM. It is read from the file names once,
 * under the directory's write lock, and every write publishes the next version.
 * Appending therefore lists nothing, a page reads only its own records, and
 * finding a record by id opens exactly one file. A long log is not held in
 * memory, only its names.
 *
 * <p><b>Reading</b> takes no lock once the index is there, and never sees a
 * half-written record. <b>Writing</b> — append, put, update, delete — holds the
 * directory's write lock ({@link PathLocks}): records of one parent are written
 * one at a time, different parents in parallel.
 *
 * <p><b>Keys are never handed out twice.</b> When the records holding the
 * highest key are deleted, that key is kept in {@value LogState#SEQUENCE_FILE}
 * beside them, so the next append continues above it — also after a restart.
 *
 * <p><b>Groups.</b> A log may sort its records into groups — the messages of
 * one turn among a session's — given by the record ({@link Builder#group}). The
 * group is the last part of the file name, {@code 0000000012_<id>@<group>.json},
 * so the index knows it from the names alone and {@link #findAll(Object, String)}
 * opens only that group's files. A record without a group keeps the plain name.
 * A file written before its log had groups is read once, when the index is
 * loaded, and renamed to name its group.
 *
 * <p>The function given to {@link #append} and {@link #update} runs under the
 * lock: build the record, nothing else.
 */
public class RecordLog<P, R> {

    private final Supplier<FileRepo> repo;
    private final Function<P, String> dir;
    private final ToLongFunction<R> key;
    private final Function<R, String> id;
    private final Function<R, Optional<String>> group;
    private final int keyWidth;
    private final JsonFiles<R> files;

    private RecordLog(Builder<P, R> b, Supplier<FileRepo> repo, ObjectMapper mapper) {
        this.repo = repo;
        this.dir = b.dir;
        this.key = b.key;
        this.id = b.id;
        this.group = b.group;
        this.keyWidth = b.keyWidth;
        this.files = new JsonFiles<>(mapper, b.type, b.prettyPrint, b.lockTimeout, "record");
    }

    public static <R> Builder<Object, R> of(Class<R> type) {
        return new Builder<>(type);
    }

    /** The directory holding the records of {@code parent}. */
    public Path dirOf(P parent) {
        return repo.get().resolve(dir.apply(parent));
    }

    /** Up to {@code limit} records in key order, skipping the first {@code offset}. */
    public List<R> page(P parent, long offset, int limit) {
        if (offset < 0 || limit < 0) {
            throw new IllegalArgumentException("offset and limit must not be negative");
        }
        Path d = dirOf(parent);
        List<LogState.Entry> entries = getState(d).entries();
        int from = (int) Math.min(offset, entries.size());
        int to = (int) Math.min((long) from + limit, entries.size());
        return read(d, entries.subList(from, to));
    }

    /** Every record, in key order. */
    public List<R> findAll(P parent) {
        Path d = dirOf(parent);
        return read(d, getState(d).entries());
    }

    /** Every record of the group, in key order; only their files are opened. */
    public List<R> findAll(P parent, String group) {
        Path d = dirOf(parent);
        return read(d, getState(d).entriesOf(group));
    }

    public Optional<R> find(P parent, String recordId) {
        Path d = dirOf(parent);
        LogState.Entry entry = getState(d).byId(recordId);
        return entry == null ? Optional.empty() : files.read(d.resolve(entry.fileName()));
    }

    public int count(P parent) {
        return getState(dirOf(parent)).entries().size();
    }

    /**
     * Stores the record {@code create} builds for the next key — one above the
     * highest ever handed out in this log. Two appends never get the same key.
     *
     * @throws IllegalStateException when the record does not carry the key it was handed
     */
    public R append(P parent, LongFunction<R> create) {
        Path d = dirOf(parent);
        return files.locked(d, () -> {
            LogState state = loaded(d);
            long next = state.highWater() + 1;
            R record = Objects.requireNonNull(create.apply(next), "append: the record was null");
            if (key.applyAsLong(record) != next) {
                throw new IllegalStateException("append: the record must carry the key it was handed ("
                        + next + "), it carries " + key.applyAsLong(record));
            }
            store(d, state, record);
            return record;
        });
    }

    /**
     * Stores {@code record} under its own key, replacing the record of the same
     * id — for importing, and for records whose key is their own (a summary's
     * first message, say). To change a stored record, use {@link #update}.
     */
    public R save(P parent, R record) {
        Objects.requireNonNull(record, "record");
        Path d = dirOf(parent);
        return files.locked(d, () -> {
            store(d, loaded(d), record);
            return record;
        });
    }

    /**
     * Reads the record, applies {@code change} and writes the result under the
     * directory's lock. Returning the given instance writes nothing.
     *
     * @return the changed record, or empty when there is none with this id
     * @throws IllegalStateException when the change alters the record's key, id or group
     */
    public Optional<R> update(P parent, String recordId, UnaryOperator<R> change) {
        Path d = dirOf(parent);
        return files.locked(d, () -> {
            LogState.Entry entry = loaded(d).byId(recordId);
            if (entry == null) {
                return Optional.<R>empty();
            }
            Path file = d.resolve(entry.fileName());
            Optional<R> current = files.read(file);
            if (current.isEmpty()) {
                return Optional.<R>empty();
            }
            R changed = Objects.requireNonNull(change.apply(current.get()), "update: the change returned null");
            if (changed != current.get()) {
                if (key.applyAsLong(changed) != entry.key() || !entry.id().equals(id.apply(changed))
                        || !Objects.equals(entry.group(), groupOf(changed))) {
                    throw new IllegalStateException("update must not change the key, id or group of " + file);
                }
                files.write(file, changed);
            }
            return Optional.of(changed);
        });
    }

    /** Deletes the records whose key lies in [{@code fromKey}, {@code toKey}]; returns how many. */
    public int deleteKeyRange(P parent, long fromKey, long toKey) {
        Path d = dirOf(parent);
        return files.locked(d, () -> {
            LogState state = loaded(d);
            return remove(d, state, state.entries().stream()
                    .filter(e -> e.key() >= fromKey && e.key() <= toKey)
                    .toList());
        });
    }

    /** Deletes all but the {@code keep} records with the highest keys; returns how many went. */
    public int retainLast(P parent, int keep) {
        Path d = dirOf(parent);
        return files.locked(d, () -> {
            LogState state = loaded(d);
            List<LogState.Entry> entries = state.entries();
            return remove(d, state, entries.subList(0, Math.max(0, entries.size() - Math.max(0, keep))));
        });
    }

    /** Deletes every record of {@code parent}; returns how many. */
    public int deleteAll(P parent) {
        Path d = dirOf(parent);
        return files.locked(d, () -> {
            LogState state = loaded(d);
            return remove(d, state, state.entries());
        });
    }

    /**
     * Deletes every record of {@code parent}, the key it remembers and its directory, if nothing
     * else lies in it: for a parent that is gone for good, whose keys nobody hands out again.
     * Returns how many records were deleted.
     */
    public int deleteDirectory(P parent) {
        Path d = dirOf(parent);
        return files.locked(d, () -> {
            LogState state = loaded(d);
            int deleted = remove(d, state, state.entries());
            Files.deleteIfExists(d.resolve(LogState.SEQUENCE_FILE));
            repo.get().forgetLogState(d);
            try (var left = Files.list(d)) {
                if (left.findAny().isEmpty()) {
                    Files.delete(d);
                }
            } catch (NoSuchFileException gone) {
                // Never written: there is no directory to delete.
            }
            return deleted;
        });
    }

    /**
     * The index for reading. Loaded under the directory's lock the first time —
     * unless this thread is inside a write already, where taking a second lock is
     * refused; then the directory is listed for this one read.
     */
    private LogState getState(Path d) {
        LogState state = repo.get().logState(d);
        if (state != null) {
            return state;
        }
        if (PathLocks.isHeldByCurrentThread()) {
            try {
                return listed(d, false);
            } catch (IOException e) {
                throw new FileRepoException("Cannot list " + d, e);
            }
        }
        return files.locked(d, () -> loaded(d));
    }

    /** The index, loading and publishing it if needed. The caller holds the directory's lock. */
    private LogState loaded(Path d) throws IOException {
        LogState state = repo.get().logState(d);
        if (state == null) {
            state = listed(d, true);
            repo.get().putLogState(d, state);
        }
        return state;
    }

    /**
     * The directory's index from its file names. In a log with groups, a record whose name names
     * no group is read: where it has one after all — written before the log had groups — its file
     * is renamed to name it ({@code rename}, under the directory's lock), or it is only counted in
     * its group for this read.
     */
    private LogState listed(Path d, boolean rename) throws IOException {
        LogState state = LogState.load(d, group != null);
        if (group == null) {
            return state;
        }
        for (LogState.Entry e : state.entries()) {
            Optional<String> named = e.group() != null ? Optional.empty()
                    : files.read(d.resolve(e.fileName())).flatMap(group);
            if (named.isPresent()) {
                String name = fileName(e.key(), e.id(), named.get());
                if (rename) {
                    Files.move(d.resolve(e.fileName()), d.resolve(name), StandardCopyOption.ATOMIC_MOVE);
                }
                state = state.with(new LogState.Entry(e.key(), e.id(), named.get(), rename ? name : e.fileName()));
            }
        }
        return state;
    }

    /** The record's group; null for a record without one, and in a log without groups. */
    private String groupOf(R record) {
        return group == null ? null : group.apply(record).orElse(null);
    }

    private void store(Path d, LogState state, R record) throws IOException {
        long k = key.applyAsLong(record);
        String recordId = id.apply(record);
        String recordGroup = groupOf(record);
        String name = fileName(k, recordId, recordGroup);
        files.write(d.resolve(name), record);
        LogState.Entry previous = state.byId(recordId);
        if (previous != null && !previous.fileName().equals(name)) {
            Files.deleteIfExists(d.resolve(previous.fileName()));
        }
        repo.get().putLogState(d, state.with(new LogState.Entry(k, recordId, recordGroup, name)));
    }

    private int remove(Path d, LogState state, List<LogState.Entry> gone) throws IOException {
        if (gone.isEmpty()) {
            return 0;
        }
        if (gone.stream().anyMatch(e -> e.key() == state.highWater())) {
            // Written before the files go: a crash in between still remembers the key.
            AtomicFiles.writeString(d.resolve(LogState.SEQUENCE_FILE), Long.toString(state.highWater()));
        }
        for (LogState.Entry e : gone) {
            Files.deleteIfExists(d.resolve(e.fileName()));
        }
        repo.get().putLogState(d, state.without(gone));
        return gone.size();
    }

    /** @param recordGroup the record's group, named last; null for none */
    private String fileName(long k, String recordId, String recordGroup) {
        if (k < 0) {
            throw new IllegalArgumentException("A record key must not be negative: " + k);
        }
        String digits = Long.toString(k);
        if (digits.length() > keyWidth) {
            throw new IllegalArgumentException("Key " + k + " is wider than " + keyWidth + " digits");
        }
        if (recordId == null || recordId.isEmpty() || recordId.contains("/") || recordId.contains("\\")
                || recordId.startsWith(".")) {
            throw new IllegalArgumentException("A record id must be usable in a file name: " + recordId);
        }
        String named = "0".repeat(keyWidth - digits.length()) + digits + "_" + recordId;
        if (group == null) {
            return named + ".json";
        }
        if (recordId.indexOf(LogState.GROUP_SEPARATOR) >= 0) {
            throw new IllegalArgumentException("A record id of a log with groups must not hold '"
                    + LogState.GROUP_SEPARATOR + "': " + recordId);
        }
        if (recordGroup == null) {
            return named + ".json";
        }
        if (recordGroup.isEmpty() || recordGroup.contains("/") || recordGroup.contains("\\")
                || recordGroup.indexOf(LogState.GROUP_SEPARATOR) >= 0) {
            throw new IllegalArgumentException("A record group must be usable in a file name: " + recordGroup);
        }
        return named + LogState.GROUP_SEPARATOR + recordGroup + ".json";
    }

    private List<R> read(Path d, List<LogState.Entry> entries) {
        List<R> records = new ArrayList<>(entries.size());
        for (LogState.Entry e : entries) {
            files.read(d.resolve(e.fileName())).ifPresent(records::add);
        }
        return records;
    }

    public static class Builder<P, R> {

        private final Class<R> type;
        private Function<P, String> dir;
        private ToLongFunction<R> key;
        private Function<R, String> id;
        private Function<R, Optional<String>> group;
        private int keyWidth = 10;
        private Duration lockTimeout = PathLocks.DEFAULT_TIMEOUT;
        private boolean prettyPrint;

        private Builder(Class<R> type) {
            this.type = type;
        }

        /**
         * The directory of a parent's records, relative to the data directory. Give
         * the lambda parameter its type: {@code .dir((ConversationId c) -> …)}.
         */
        @SuppressWarnings("unchecked")
        public <P2> Builder<P2, R> dir(Function<P2, String> dir) {
            Builder<P2, R> self = (Builder<P2, R>) (Builder<?, R>) this;
            self.dir = Objects.requireNonNull(dir, "dir");
            return self;
        }

        /** The record's key: its position in the log, the number in front of its file name. */
        public Builder<P, R> key(ToLongFunction<R> key) {
            this.key = Objects.requireNonNull(key, "key");
            return this;
        }

        /** The record's id, unique within its parent; part of its file name. */
        public Builder<P, R> id(Function<R, String> id) {
            this.id = Objects.requireNonNull(id, "id");
            return this;
        }

        /**
         * The group a record belongs to, if any — the turn of a message, say: the last part of its
         * file name, so the records of one group are read without opening the others
         * ({@link RecordLog#findAll(Object, String)}). The record's id must not hold {@code '@'} then.
         */
        public Builder<P, R> group(Function<R, Optional<String>> group) {
            this.group = Objects.requireNonNull(group, "group");
            return this;
        }

        /** How many digits the key is padded to in the file name; 10 by default. */
        public Builder<P, R> keyWidth(int keyWidth) {
            if (keyWidth < 1 || keyWidth > 19) throw new IllegalArgumentException("keyWidth must be 1..19");
            this.keyWidth = keyWidth;
            return this;
        }

        @TestOnly
        public Builder<P, R> lockTimeout(Duration lockTimeout) {
            this.lockTimeout = Objects.requireNonNull(lockTimeout, "lockTimeout");
            return this;
        }

        /** Indented JSON, for records people read by hand. */
        public Builder<P, R> prettyPrint() {
            this.prettyPrint = true;
            return this;
        }

        public RecordLog<P, R> build(FileRepo repo, ObjectMapper mapper) {
            Objects.requireNonNull(repo, "repo");
            return build(() -> repo, mapper);
        }

        /**
         * For one instance that serves several partitions: {@code repo} names the
         * partition of the current call. It is asked on every operation and must
         * answer the same throughout one — a partition bound to the calling thread does.
         */
        public RecordLog<P, R> build(Supplier<FileRepo> repo, ObjectMapper mapper) {
            if (dir == null) throw new IllegalStateException("dir() is required");
            if (key == null) throw new IllegalStateException("key() is required");
            if (id == null) throw new IllegalStateException("id() is required");
            return new RecordLog<>(this, Objects.requireNonNull(repo, "repo"), Objects.requireNonNull(mapper, "mapper"));
        }
    }
}
