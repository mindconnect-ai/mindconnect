package ai.mindconnect.agent.api.service.registry;

import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.domain.RegistrySourceId;

/**
 * A repository agents, skills, workflows and LLM configs are installed from, read and written in one shape:
 * {@code owner}/{@code repo} at {@code ref}, with its index at {@code indexPath}. {@code tokenEnvVar} names the
 * variable a token for a private repository is read from, never the token. {@code id} is ignored in a body.
 */
public record RegistrySourceView(String id, String name, String owner, String repo, String ref, String indexPath,
                                 String tokenEnvVar, String baseUrl, Boolean enabled) {

    static RegistrySourceView of(RegistrySource source) {
        return new RegistrySourceView(source.id().value(), source.name(), source.owner(), source.repo(),
                source.ref(), source.indexPath(), source.tokenEnvVar(), source.baseUrl(), source.enabled());
    }

    RegistrySource toSource(RegistrySourceId sourceId, Long version) {
        return new RegistrySource(sourceId, name, owner, repo, ref, indexPath, tokenEnvVar, baseUrl, enabled,
                version);
    }
}
