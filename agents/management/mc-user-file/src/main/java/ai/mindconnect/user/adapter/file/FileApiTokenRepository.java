package ai.mindconnect.user.adapter.file;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.user.domain.ApiToken;
import ai.mindconnect.user.domain.ApiTokenId;
import ai.mindconnect.user.port.out.ApiTokenRepository;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link ApiTokenRepository} on the file system: one JSON document per token
 * under {@code <storageDir>/system/api-tokens/<id>.json} — installation-wide, beside the namespaces. A lookup
 * by hash reads the directory — an installation has a handful of tokens per
 * user, not millions.
 *
 * <p>Recording a use reads and writes the token under its file's write lock,
 * so a revocation in between is not overwritten by the older token.
 */
public class FileApiTokenRepository implements ApiTokenRepository {

    private final SystemDocumentDirectory<ApiToken> tokenDirectory;

    public FileApiTokenRepository(Path storageDir, JsonMapperFactory json) {
        Objects.requireNonNull(storageDir, "storageDir");
        this.tokenDirectory = new SystemDocumentDirectory<>(storageDir, "api-tokens", ApiToken.class, json);
    }

    @Override
    public void save(ApiToken token) {
        tokenDirectory.save(token.id().value(), token);
    }

    @Override
    public Optional<ApiToken> findById(ApiTokenId id) {
        return tokenDirectory.findById(id.value()).filter(token -> token.id().equals(id));
    }

    @Override
    public Optional<ApiToken> findByHash(String tokenHash) {
        return tokenDirectory.findAll().stream().filter(token -> token.tokenHash().equals(tokenHash)).findFirst();
    }

    @Override
    public List<ApiToken> findByUser(UserId userId) {
        return tokenDirectory.findAll().stream().filter(token -> token.userId().equals(userId)).toList();
    }

    @Override
    public void deleteById(ApiTokenId id) {
        tokenDirectory.deleteById(id.value());
    }

    @Override
    public void recordUse(ApiTokenId id, Instant at) {
        tokenDirectory.update(id.value(), token -> token.id().equals(id) ? token.usedAt(at) : token);
    }
}
