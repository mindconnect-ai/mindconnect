package ai.mindconnect.shell.mindconnect;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.identity.ShellApiToken;
import ai.mindconnect.shell.identity.ShellApiTokenService;
import ai.mindconnect.user.domain.ApiToken;
import ai.mindconnect.user.domain.ApiTokenId;
import ai.mindconnect.user.port.in.ApiTokenService;
import ai.mindconnect.user.port.in.UserService;

import java.util.List;
import java.util.Optional;

/** The shell's API tokens are mindconnect's, so a token issued on the account page is one the REST API takes. */
final class MindconnectShellApiTokenService implements ShellApiTokenService {

    private final ApiTokenService tokens;
    private final UserService users;

    MindconnectShellApiTokenService(ApiTokenService tokens, UserService users) {
        this.tokens = tokens;
        this.users = users;
    }

    @Override
    public Issued issue(ShellViewer owner, String name) {
        ApiTokenService.Issued issued = tokens.issue(UserId.of(owner.id()), name, null);
        return new Issued(shellToken(issued.token()), issued.secret());
    }

    @Override
    public List<ShellApiToken> list(ShellViewer owner) {
        return tokens.list(UserId.of(owner.id())).stream().map(MindconnectShellApiTokenService::shellToken).toList();
    }

    @Override
    public boolean revoke(ShellViewer owner, String tokenId) {
        return tokens.revoke(UserId.of(owner.id()), ApiTokenId.of(tokenId));
    }

    @Override
    public Optional<ShellViewer> authenticate(String secret) {
        return tokens.authenticate(secret).map(ApiToken::userId).map(owner -> new ShellViewer(owner.value(),
                users.findUser(owner).map(user -> user.label()).orElse(owner.value())));
    }

    private static ShellApiToken shellToken(ApiToken token) {
        return new ShellApiToken(token.id().value(), token.name(), token.hint(), token.createdAt());
    }
}
