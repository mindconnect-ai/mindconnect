package ai.mindconnect.agent.session.port.out;

import java.util.List;

import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.session.domain.Session;

/**
 * Where rules come from: settings files in the home and working directory, a
 * user's configuration on a server, a company's policy. Contributed; of the rules
 * of every source that cover a tool the strongest holds — deny beats ask every
 * time beats ask beats allow ({@code PermissionRule.effectOf}). The order of the
 * sources ({@code Ordered}) does not matter for the effect: no source can loosen
 * what another denies or asks by standing first, and a company's deny holds
 * against a developer's allow wherever either comes from.
 */
public interface PermissionRuleSource {

    List<PermissionRule> rules(Session session);
}
