package ai.mindconnect.agent.api.service.apitoken;

import java.util.List;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.user.domain.ApiTokenId;
import ai.mindconnect.user.port.in.ApiTokenService;

/**
 * The API tokens a program signs in with as the caller: listed, made and revoked by the caller alone. A token's
 * secret is answered when it is made and at no other time.
 */
public final class ApiTokenApiService {

    private final ManagementRuntime runtime;

    public ApiTokenApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public List<ApiTokenView> getTokens() {
        return tokens().list(caller()).stream().map(ApiTokenView::of).toList();
    }

    public IssuedApiToken issue(NewApiToken wanted) {
        ApiTokenService.Issued issued = tokens().issue(caller(), wanted.name(), wanted.expiresAt());
        return new IssuedApiToken(ApiTokenView.of(issued.token()), issued.secret());
    }

    public void revoke(String id) {
        if (!tokens().revoke(caller(), ApiTokenId.of(id))) {
            throw new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND, "No such API token");
        }
    }

    private UserId caller() {
        return runtime.scope().user();
    }

    private ApiTokenService tokens() {
        return runtime.get(ApiTokenService.class);
    }
}
