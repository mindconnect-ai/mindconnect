package ai.mindconnect.vectorstore.domain;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Where the chunks of the stores naming this index live: a pgvector table — in the application's
 * database or one of its own — or a directory of files. Stores say what belongs together; an index
 * says where it is kept, so chat uploads can live apart from knowledge bases, and a namespace can put
 * its vectors into a database of its own.
 *
 * <p>Two indexes are built in, from the host's settings: {@value #DEFAULT} and {@value #CHAT_UPLOADS}
 * (its own table). A namespace may save a definition under either name to move them, or add more.
 *
 * @param name        the index's name, which templates and stores refer to
 * @param kind        pgvector or file
 * @param table       pgvector: the table ({@value #DEFAULT_TABLE} if empty); its declared fields go
 *                    to {@code <table>_field}
 * @param url         pgvector: a JDBC URL of a database of its own; empty for the application's
 * @param user        pgvector with a URL: the database user
 * @param password    pgvector with a URL: stored encrypted ({@code enc:…}); a {@code ${VAR}} placeholder
 *                    is read from the environment
 * @param directory   file: the directory under {@code <data dir>/<namespace>/}; derived from the name if empty
 * @param description free text for the admin screen
 */
public record IndexDefinition(
        String name,
        IndexKind kind,
        Optional<String> table,
        Optional<String> url,
        Optional<String> user,
        Optional<String> password,
        Optional<String> directory,
        String description
) {

    public static final String DEFAULT = "default";
    public static final String CHAT_UPLOADS = "chat-uploads";
    /** The table of a pgvector index that names none. */
    public static final String DEFAULT_TABLE = "mc_embedding";

    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");
    private static final Pattern TABLE = Pattern.compile("[a-z_][a-z0-9_]{0,47}");
    private static final Pattern DIRECTORY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    public IndexDefinition {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("An index name is lower case letters, digits, '.', '_' and '-': '" + name + "'");
        }
        if (kind == null) {
            throw new IllegalArgumentException("An index is 'pgvector' or 'file'");
        }
        table = stripped(table);
        table.filter(t -> !TABLE.matcher(t).matches()).ifPresent(t -> {
            throw new IllegalArgumentException("A table name is lower case letters, digits and '_': '" + t + "'");
        });
        directory = stripped(directory);
        directory.filter(d -> !DIRECTORY.matcher(d).matches()).ifPresent(d -> {
            throw new IllegalArgumentException("A directory is one plain name under the namespace's data: '" + d + "'");
        });
        url = stripped(url);
        user = present(user);
        password = present(password);
        description = description == null ? "" : description;
    }

    /** A pgvector index in the application's database, in {@value #DEFAULT_TABLE}. */
    public static IndexDefinition pgvector(String name) {
        return new IndexDefinition(name, IndexKind.PGVECTOR, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), "");
    }

    /** An index on files, in the directory its name gives. */
    public static IndexDefinition file(String name) {
        return new IndexDefinition(name, IndexKind.FILE, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), "");
    }

    public IndexDefinition withTable(String table) {
        return new IndexDefinition(name, kind, Optional.ofNullable(table), url, user, password, directory, description);
    }

    /** In the database at {@code url}, opened as {@code user} with {@code password} (either may be null). */
    public IndexDefinition withDatabase(String url, String user, String password) {
        return new IndexDefinition(name, kind, table, Optional.ofNullable(url), Optional.ofNullable(user),
                Optional.ofNullable(password), directory, description);
    }

    /** The same definition with {@code password} as given — encrypted by whoever saves it. */
    public IndexDefinition withPassword(String password) {
        return new IndexDefinition(name, kind, table, url, user, Optional.ofNullable(password), directory, description);
    }

    public IndexDefinition withDirectory(String directory) {
        return new IndexDefinition(name, kind, table, url, user, password, Optional.ofNullable(directory), description);
    }

    public IndexDefinition withDescription(String description) {
        return new IndexDefinition(name, kind, table, url, user, password, directory, description);
    }

    public boolean isPgvector() {
        return kind == IndexKind.PGVECTOR;
    }

    /** The table this definition uses when it is pgvector. */
    public String effectiveTable() {
        return table.orElse(DEFAULT_TABLE);
    }

    /** The directory under the namespace's data this definition uses when it is files. */
    public String effectiveDirectory() {
        return directory.orElseGet(() -> DEFAULT.equals(name) ? "embeddings" : "embeddings-" + name);
    }

    private static Optional<String> stripped(Optional<String> value) {
        return value == null ? Optional.empty() : value.map(String::strip).filter(v -> !v.isEmpty());
    }

    private static Optional<String> present(Optional<String> value) {
        return value == null ? Optional.empty() : value.filter(v -> !v.isBlank());
    }

    /** The password never travels into a log or an exception message. */
    @Override
    public String toString() {
        return "IndexDefinition[" + name + " (" + kind + "), table=" + table.orElse(null) + ", url=" + url.orElse(null)
                + ", user=" + user.orElse(null) + ", directory=" + directory.orElse(null) + "]";
    }
}
