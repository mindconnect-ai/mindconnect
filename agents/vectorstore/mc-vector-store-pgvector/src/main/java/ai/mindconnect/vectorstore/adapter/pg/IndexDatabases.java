package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import org.postgresql.ds.PGSimpleDataSource;

import javax.sql.DataSource;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** The databases pgvector indexes live in: the application's, the configured vector-store one, or one of their own. */
final class IndexDatabases {

    /** One DataSource per url+user for indexes in a database of their own — stateless, sharing is safe. */
    private static final Map<String, DataSource> DATA_SOURCES = new ConcurrentHashMap<>();

    private final Supplier<Optional<DataSource>> applicationDatabase;
    private final Optional<IndexDefinition> vectorStoreDatabase;
    private final Supplier<Optional<SecretCipher>> secretCipher;
    private final Supplier<EnvVarResolver> environment;

    /**
     * @param applicationDatabase the application's database, under Postgres persistence
     * @param vectorStoreDatabase an index on the database {@code vector-store.url} names, when it names one
     * @param secretCipher        decrypts the passwords of saved definitions
     * @param environment         where a {@code ${VAR}} password is looked up: a namespace writes the
     *                            definition and its URL, so never the whole process environment on a server
     */
    IndexDatabases(Supplier<Optional<DataSource>> applicationDatabase, Optional<IndexDefinition> vectorStoreDatabase,
                   Supplier<Optional<SecretCipher>> secretCipher, Supplier<EnvVarResolver> environment) {
        this.applicationDatabase = applicationDatabase;
        this.vectorStoreDatabase = vectorStoreDatabase;
        this.secretCipher = secretCipher;
        this.environment = environment;
    }

    /** Whether a definition lives in the application's database, which the namespace purge clears. */
    boolean isInApplicationDatabase(IndexDefinition definition) {
        return definition.url().isEmpty() && applicationDatabase.get().isPresent();
    }

    /**
     * The database of a pgvector definition: its own URL; without one the application's database, or the
     * one {@code vector-store.url} names; empty when there is none.
     */
    Optional<DataSource> database(IndexDefinition definition) {
        if (definition.url().isPresent()) {
            return Optional.of(dataSource(definition));
        }
        return applicationDatabase.get().or(() -> vectorStoreDatabase.map(this::dataSource));
    }

    /** How the database of a definition without a URL is shown; empty when there is none. */
    Optional<String> systemDatabase() {
        if (applicationDatabase.get().isPresent()) {
            return Optional.of("the application's database");
        }
        return vectorStoreDatabase.flatMap(IndexDefinition::url)
                .map(url -> "the vector-store database, " + withoutCredentials(url));
    }

    private DataSource dataSource(IndexDefinition definition) {
        String url = definition.url().orElseThrow();
        Optional<String> password = definition.password()
                .map(p -> secretCipher.get().map(cipher -> cipher.resolve(p)).orElse(p))
                .map(p -> environment.get().shared().resolve(p));
        String key = url + "|" + definition.user().orElse("") + "|" + password.map(String::hashCode).orElse(0);
        return DATA_SOURCES.computeIfAbsent(key, k -> {
            PGSimpleDataSource ds = new PGSimpleDataSource();
            ds.setUrl(url);
            definition.user().ifPresent(ds::setUser);
            password.ifPresent(ds::setPassword);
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
