package ai.mindconnect.llm.gateway.app;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Where the gateway keeps its configs and prices: {@code mindconnect.llm.persistence}, {@code postgres} or
 * {@code memory}. Unset, it follows {@code mindconnect.persistence.kind} (formerly {@code mindconnect.persistence}) where that names one of the two, and is
 * {@code postgres} otherwise: the gateway keeps nothing on files, so {@code file} there leaves its own
 * default. {@code mindconnect.llm.store}, the key of earlier releases, is read where the new one is not set.
 */
public final class LlmPersistence {

    private static final Logger log = LoggerFactory.getLogger(LlmPersistence.class);

    static final String KEY = "mindconnect.llm.persistence";
    static final String FORMER_KEY = "mindconnect.llm.store";
    static final String SHARED_KEY = "mindconnect.persistence.kind";
    static final String FORMER_SHARED_KEY = "mindconnect.persistence";
    static final String MEMORY = "memory";
    static final String POSTGRES = "postgres";

    private static final AtomicBoolean WARNED = new AtomicBoolean();

    private LlmPersistence() {
    }

    /**
     * {@code memory} or {@code postgres}, as set or followed.
     *
     * @throws IllegalStateException for a value the gateway has no store for
     */
    public static String of(Environment environment) {
        String set = environment.getProperty(KEY);
        if (set == null) {
            set = environment.getProperty(FORMER_KEY);
            if (set != null && WARNED.compareAndSet(false, true)) {
                log.warn("Setting {} is set under the key it had before; use {}", FORMER_KEY, KEY);
            }
        }
        if (set == null) {
            String shared = environment.getProperty(SHARED_KEY,
                    environment.getProperty(FORMER_SHARED_KEY, POSTGRES)).strip().toLowerCase(Locale.ROOT);
            return MEMORY.equals(shared) ? MEMORY : POSTGRES;
        }
        String value = set.strip().toLowerCase(Locale.ROOT);
        if (!MEMORY.equals(value) && !POSTGRES.equals(value)) {
            throw new IllegalStateException(KEY + " is '" + set + "': the gateway keeps its configs in memory "
                    + "or postgres only");
        }
        return value;
    }

    /** Configs and prices in memory. */
    public static final class InMemory implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return MEMORY.equals(of(context.getEnvironment()));
        }
    }

    /** Configs and prices in Postgres, the default. */
    public static final class InPostgres implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return POSTGRES.equals(of(context.getEnvironment()));
        }
    }
}
