package ai.mindconnect.agent.tool.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

/**
 * A {@link ToolRegistry} whose tools stay inside one area on disk — on a server the namespace's
 * own directory. A path override outside it is left out ({@link ToolPathConfinement#confined}),
 * and a call whose session names no working directory — the admin's tool test, a chat from before
 * chats had directories — works in {@value #TOOLS_DIRECTORY} below it rather than in the
 * installation's shared default, which every namespace would otherwise read and write alike.
 */
public final class ConfinedToolRegistry extends ForwardingToolRegistry {

    /** Below the area: where a call without a working directory works. */
    public static final String TOOLS_DIRECTORY = "tools";

    private final ToolPathConfinement confinement;

    public ConfinedToolRegistry(ToolRegistry delegate, ToolPathConfinement confinement) {
        super(delegate);
        this.confinement = confinement;
    }

    @Override
    public Optional<Tool> resolve(ToolRequest request) {
        return super.resolve(new ToolRequest(confinement.confined(request.binding()),
                request.caller().map(this::withWorkingDirectory)));
    }

    private ToolCallScope withWorkingDirectory(ToolCallScope scope) {
        if (scope.directories().workingDirectory().isPresent()) return scope;
        Path directory = confinement.area().resolve(TOOLS_DIRECTORY);
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create the tools' directory " + directory, e);
        }
        return new ToolCallScope(scope.userId(), scope.sessionId(), scope.agentId(), scope.rootSessionId(),
                scope.directories().withWorkingDirectory(Optional.of(directory)));
    }
}
