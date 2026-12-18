package ai.mindconnect.common.env;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A source that answers only for the names an operator allowed. On a server the
 * process environment holds the database password and the encryption key next to
 * the provider keys, and a namespace writes the configs whose {@code ${VAR}} is
 * looked up — without this, any of its admins could read every variable of the
 * process by sending it to a host of their own.
 *
 * @param source  where the allowed names are looked up
 * @param allowed the names that may be read; every other name is absent here
 */
record AllowedEnvVarResolver(EnvVarResolver source, Set<String> allowed) implements EnvVarResolver {

    AllowedEnvVarResolver {
        allowed = Set.copyOf(allowed);
    }

    @Override
    public Optional<String> get(String name) {
        return allowed.contains(name) ? source.get(name) : Optional.empty();
    }

    @Override
    public Map<String, String> asMap() {
        Map<String, String> kept = new LinkedHashMap<>();
        source.asMap().forEach((name, value) -> {
            if (allowed.contains(name)) kept.put(name, value);
        });
        return kept;
    }

    @Override
    public boolean personal() {
        return source.personal();
    }
}
