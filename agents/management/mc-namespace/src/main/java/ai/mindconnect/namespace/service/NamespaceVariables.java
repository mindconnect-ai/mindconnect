package ai.mindconnect.namespace.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.namespace.domain.NamespaceDefinition;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The variables of a namespace. Admins set them: they are the namespace's shared secrets, and whoever
 * shapes the namespace works with them anyway.
 */
final class NamespaceVariables {

    private final NamespaceRecords records;

    NamespaceVariables(NamespaceRecords records) {
        this.records = records;
    }

    /** Replaces the variables with exactly {@code environment}; the caller has already merged an edit into the full set. */
    NamespaceDefinition setEnvironment(Namespace id, UserId actor, Map<String, String> environment) {
        EnvVarResolver.requireValid(environment);
        synchronized (records.lockFor(id)) {
            return save(variablesOf(id, actor), environment);
        }
    }

    NamespaceDefinition put(Namespace id, UserId actor, String name, String value) {
        EnvVarResolver.requireValid(name, value);
        synchronized (records.lockFor(id)) {
            NamespaceDefinition ns = variablesOf(id, actor);
            Map<String, String> merged = new LinkedHashMap<>(ns.environment());
            merged.put(name, value);
            return save(ns, merged);
        }
    }

    Optional<NamespaceDefinition> remove(Namespace id, UserId actor, String name) {
        synchronized (records.lockFor(id)) {
            NamespaceDefinition ns = variablesOf(id, actor);
            Map<String, String> merged = new LinkedHashMap<>(ns.environment());
            if (merged.remove(name) == null) return Optional.empty();
            return Optional.of(save(ns, merged));
        }
    }

    private NamespaceDefinition save(NamespaceDefinition ns, Map<String, String> environment) {
        NamespaceDefinition updated = ns.withEnvironment(environment);
        records.repository().save(updated);
        return updated;
    }

    /**
     * The namespace, when {@code actor} may set its variables. The open default namespace is refused:
     * nobody created it and everyone works there, so it has no variables of its own and a {@code ${VAR}}
     * there means the server's environment.
     */
    private NamespaceDefinition variablesOf(Namespace id, UserId actor) {
        if (records.defaultNamespace().equals(id) && records.defaultIsOpen()) {
            throw new IllegalArgumentException("The default namespace '" + id + "' has no variables of its own"
                    + " — everyone works there, so set them in the server's environment");
        }
        return records.adminOnly(id, actor, "set the variables of");
    }
}
