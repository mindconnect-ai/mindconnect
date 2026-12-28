package ai.mindconnect.agent.session.port.out;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SessionDirectories;

/**
 * Where rules come from: settings files in the home and working directory, a
 * user's configuration on a server, a company's policy. Contributed; of the rules
 * of every source that cover a tool the strongest holds — deny beats ask every
 * time beats ask beats allow ({@code ToolPermission}). The order of the
 * sources ({@code Ordered}) does not matter for the effect: no source can loosen
 * what another denies or asks by standing first, and a company's deny holds
 * against a developer's allow wherever either comes from. A source is asked with whose call it is and
 * where it works, not with a session, so the rules hold for a tool call outside a conversation too.
 */
public interface PermissionRuleSource {

    /**
     * @param user        whose call it is; empty for the installation's own
     * @param directories where the call works, the working directory naming the project
     */
    List<PermissionRule> rules(Optional<UserId> user, SessionDirectories directories);
}
