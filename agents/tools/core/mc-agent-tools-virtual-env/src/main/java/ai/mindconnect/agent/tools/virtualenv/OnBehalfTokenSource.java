package ai.mindconnect.agent.tools.virtualenv;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;

/**
 * The token for a tool call: signed for the user the call runs for, in the
 * namespace the runtime is working in right now. A call without a user — the
 * installation's own runs — is signed for {@value #INSTALLATION}.
 */
public class OnBehalfTokenSource implements TokenSource {

    /** Subject of calls no user made. */
    public static final String INSTALLATION = "installation";

    private final OnBehalfTokens tokens;
    private final ScopeSupplier scopeSupplier;

    /** @param scopeSupplier where the current namespace comes from; null means {@link Namespace#DEFAULT} */
    public OnBehalfTokenSource(OnBehalfTokens tokens, ScopeSupplier scopeSupplier) {
        this.tokens = tokens;
        this.scopeSupplier = scopeSupplier;
    }

    @Override
    public Optional<String> token(ToolCallScope scope) {
        String subject = scope == null ? INSTALLATION : scope.userId().map(UserId::value).orElse(INSTALLATION);
        Namespace namespace = scopeSupplier == null ? Namespace.DEFAULT : scopeSupplier.namespace();
        return Optional.of(tokens.token(subject, namespace.value()));
    }
}
