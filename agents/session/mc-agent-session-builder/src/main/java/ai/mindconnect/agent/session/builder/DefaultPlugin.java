package ai.mindconnect.agent.session.builder;

import java.util.List;

import ai.mindconnect.agent.plugin.guard.InputGuardPlugin;
import ai.mindconnect.agent.plugin.guard.OutputGuardPlugin;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.datetime.DateTimePlugin;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.plugin.skill.SkillPlugin;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolsearch.ToolSearchPlugin;
import ai.mindconnect.plugin.Plugin;

/**
 * The plugins every runtime of the builder has unless the program leaves one out, in the
 * order they add to a prompt, each with what an embedding without users and stores needs.
 */
final class DefaultPlugin {

    private DefaultPlugin() {
    }

    static List<Plugin> of() {
        return List.of(new DateTimePlugin(), new SkillPlugin(), new ToolSearchPlugin(), new SubAgentPlugin(),
                new PermissionPlugin(), new MemoryPlugin(), new InputGuardPlugin(),
                new OutputGuardPlugin(), new ResponseReviewPlugin(), new SessionTitleGeneratorPlugin());
    }
}
