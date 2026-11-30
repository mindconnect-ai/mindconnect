package ai.mindconnect.agent.session.api.port.out;

import java.util.List;

import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.session.api.domain.Session;

/**
 * Where rules come from: settings files in the home and working directory, a
 * user's configuration on a server. Contributed; sources are asked in the
 * order they were installed and the first rule that covers a tool decides.
 * A source that has layers of its own returns the narrower layer first.
 * A source whose rule only fills in for what nobody stated — the tool registry's, which allows every
 * tool — is contributed when its plugin starts, after every other source.
 */
public interface PermissionRuleSource {

    List<PermissionRule> rules(Session session);
}
