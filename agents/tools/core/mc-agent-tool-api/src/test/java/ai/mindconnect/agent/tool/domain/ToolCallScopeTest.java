package ai.mindconnect.agent.tool.domain;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** The session's part of a scope, filled in per agent tool, working directory and all. */
class ToolCallScopeTest {

    @Test
    void theSessionScopeCarriesTheWorkingDirectoryToEveryAgentsTool() {
        UserId user = UserId.of("u");
        SessionId session = SessionId.random();
        AgentId agent = AgentId.random();
        ToolCallScope base = ToolCallScope.ofSession(user, session, new ai.mindconnect.agent.loop.domain.SessionDirectories(Optional.of(Path.of("/work")), List.of(Path.of("/lib"))));

        assertThat(base.agentId()).isEmpty();
        ToolCallScope scoped = base.forAgent(agent);
        assertThat(scoped).isEqualTo(new ToolCallScope(Optional.of(user), Optional.of(session), Optional.of(agent),
                Optional.of(session), new ai.mindconnect.agent.loop.domain.SessionDirectories(Optional.of(Path.of("/work")), List.of(Path.of("/lib")))));
        assertThat(scoped.directories().workingDirectory()).contains(Path.of("/work"));
    }

    @Test
    void aSessionScopeWithoutDirectoriesHasNoWorkingDirectory() {
        ToolCallScope scope = ToolCallScope.ofSession(UserId.of("u"), SessionId.random()).forAgent(AgentId.random());
        assertThat(scope.directories().workingDirectory()).isEmpty();
        assertThat(scope.directories().additionalDirectories()).isEmpty();
        assertThat(scope.rootSessionId()).isEqualTo(scope.sessionId());
    }
}
