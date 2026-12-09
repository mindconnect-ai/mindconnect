package ai.mindconnect.vectorstore.tools;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import org.postgresql.ds.PGSimpleDataSource;

/** The databases pgvector indexes live in: the application's, the configured vector-store one, or one of their own. */
final class IndexDatabases {

    /** One DataSource per url+user for indexes in a database of their own — stateless, sharing is safe. */
    private static final Map<String, DataSource> DATA_SOURCES = new ConcurrentHashMap<>();

    private final DataSource runtimeDb;
    private final IndexDefinition builtInDefault;
    private final EncryptionHelper encryption;
    private final EnvVarResolver environment;

    /**
     * @param runtimeDb      the application's database; null on files
     * @param builtInDefault the built-in default index, whose URL names the vector-store database
     * @param encryption     decrypts the passwords of definitions; null for none
     * @param environment    where a {@code ${VAR}} password is looked up: a namespace writes the
     *                       definition and its URL, so never the whole process environment on a server
     */
    IndexDatabases(DataSource runtimeDb, IndexDefinition builtInDefault, EncryptionHelper encryption,
                   EnvVarResolver environment) {
        this.runtimeDb = runtimeDb;
        this.builtInDefault = builtInDefault;
        this.encryption = encryption;
        this.environment = environment;
    }

    /** Whether a definition without a URL lives in the application's database, which a namespace purge clears. */
    boolean inRuntimeDb(IndexDefinition definition) {
        return definition.url() == null && runtimeDb != null;
    }

    /**
     * The database of a pgvector definition: its own URL; without one the
     * application's database, or — on file persistence — the database the
     * built-in indexes are configured with ({@code mindconnect.vector-store.url});
     * null when there is none.
     */
    DataSource database(IndexDefinition definition) {
        if (definition.url() != null) {
            return dataSource(definition);
        }
        if (runtimeDb != null) {
            return runtimeDb;
        }
        return builtInDefault.pgvector() && builtInDefault.url() != null ? dataSource(builtInDefault) : null;
    }

    /** How the database of a definition without a URL is shown; empty when there is none. */
    Optional<String> systemDatabase() {
        if (runtimeDb != null) {
            return Optional.of("the application's database");
        }
        return builtInDefault.pgvector() && builtInDefault.url() != null
                ? Optional.of("the vector-store database, " + withoutCredentials(builtInDefault.url()))
                : Optional.empty();
    }

    private DataSource dataSource(IndexDefinition definition) {
        String password = definition.password();
        if (password != null && encryption != null) {
            password = encryption.resolve(password);
        }
        if (password != null) {
            password = environment.shared().resolve(password);
        }
        String resolved = password;
        return DATA_SOURCES.computeIfAbsent(definition.url() + "|" + definition.user() + "|" + (resolved == null ? 0 : resolved.hashCode()),
                key -> {
                    PGSimpleDataSource ds = new PGSimpleDataSource();
                    ds.setUrl(definition.url());
                    if (definition.user() != null) ds.setUser(definition.user());
                    if (resolved != null) ds.setPassword(resolved);
                    return ds;
                });
    }

    /** A JDBC URL as it may be shown: without {@code user:password@} and without user or password parameters. */
    static String withoutCredentials(String url) {
        String bare = url.replaceFirst("//[^/?#@]*@", "//");
        int query = bare.indexOf('?');
        if (query < 0) {
            return bare;
        }
        String kept = Arrays.stream(bare.substring(query + 1).split("&"))
                .filter(param -> !param.toLowerCase(Locale.ROOT).matches("(user|password)(=.*)?"))
                .collect(Collectors.joining("&"));
        return bare.substring(0, query) + (kept.isEmpty() ? "" : "?" + kept);
    }
}
