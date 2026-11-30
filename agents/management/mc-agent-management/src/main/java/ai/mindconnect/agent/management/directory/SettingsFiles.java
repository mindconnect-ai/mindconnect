package ai.mindconnect.agent.management.directory;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.port.out.ApprovalMemory;
import ai.mindconnect.agent.session.api.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.api.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.api.port.out.SessionStore;

/**
 * The settings files that hold for a session, strongest first: the project's
 * {@value SettingsFilePlugin#PROJECT_SETTINGS} in its working directory, then
 * the user's {@code settings.json}. A project says how it wants to be worked
 * on, the user how they usually work.
 *
 * <p>"Allow always" is a line in the strongest of them, so it holds for every
 * later session there and the user can read and take back what they allowed.
 */
final class SettingsFiles implements PermissionRuleSource, ModelSettingsResolver, ApprovalMemory {

    private final Path userFile;
    private final Supplier<SessionStore> sessions;
    private final Supplier<ObjectMapper> json;

    SettingsFiles(Path userDirectory, Supplier<SessionStore> sessions, Supplier<ObjectMapper> json) {
        this.userFile = userDirectory.resolve(SettingsFilePlugin.FILE_NAME);
        this.sessions = sessions;
        this.json = json;
    }

    @Override
    public List<PermissionRule> rules(Session session) {
        List<PermissionRule> rules = new ArrayList<>();
        files(session).forEach(file -> rules.addAll(file.permissionRules()));
        return rules;
    }

    @Override
    public List<ModelSettings> layers(Session session) {
        return files(session).stream().map(SettingsFile::modelSettings).toList();
    }

    /** What was allowed always: also where the same file asks, since the user answered that question for good. */
    @Override
    public boolean approved(SessionId sessionId, String toolName) {
        return sessions.get().find(sessionId).map(session -> strongest(session).allows(toolName)).orElse(false);
    }

    @Override
    public synchronized void remember(SessionId sessionId, String toolName) {
        sessions.get().find(sessionId).ifPresent(session -> strongest(session).allow(toolName));
    }

    private SettingsFile strongest(Session session) {
        return files(session).get(0);
    }

    private List<SettingsFile> files(Session session) {
        List<SettingsFile> files = new ArrayList<>();
        if (session.metadata().get(ManagedSession.WORKING_DIRECTORY) instanceof String working && !working.isBlank()) {
            try {
                files.add(SettingsFile.read(Path.of(working).resolve(SettingsFilePlugin.PROJECT_SETTINGS), json.get()));
            } catch (InvalidPathException e) {
                // A working directory that is no path has no settings file.
            }
        }
        files.add(SettingsFile.read(userFile, json.get()));
        return files;
    }
}
