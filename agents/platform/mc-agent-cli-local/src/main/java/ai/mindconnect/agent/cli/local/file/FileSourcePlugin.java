package ai.mindconnect.agent.cli.local.file;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.session.api.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.api.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.api.port.out.SessionSkillResolver;
import ai.mindconnect.agent.session.api.port.out.SessionAgentResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Everything a harness reads from {@code .mc} folders — agents, skills,
 * model settings, permission rules — and the file tools that work in a
 * session's working directory. Which folders hold for a session is read
 * from the session, so one process can serve sessions in different
 * directories. The folders are the registry's {@link HarnessDirectories}, under
 * the user's home where nobody provides any; the files are read with the
 * registry's mapper.
 */
public final class FileSourcePlugin implements Plugin {

    @Override
    public String name() {
        return "source-file";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(HarnessDirectories.class,
                () -> new HarnessDirectories(Path.of(System.getProperty("user.home"))));
        Supplier<HarnessDirectories> folders = registry.supplier(HarnessDirectories.class);
        Supplier<ObjectMapper> json = registry.supplier(ObjectMapper.class);
        registry.contribute(SessionAgentResolver.class,
                session -> new FileAgentResolver(folders.get()).forSession(session));
        registry.contribute(SessionSkillResolver.class,
                session -> new FileSkillResolver(folders.get()).forSession(session));
        registry.contribute(ModelSettingsResolver.class,
                session -> new FileModelSettingsResolver(folders.get(), json.get()).layers(session));
        registry.contribute(PermissionRuleSource.class,
                session -> new FilePermissionRuleSource(folders.get(), json.get()).rules(session));
        registry.contribute(SessionToolResolver.class, (agent, session) -> {
            HarnessDirectories directories = folders.get();
            return ToolResolver.of(List.of(
                new ReadFileTool(directories, session), new WriteFileTool(directories, session),
                new ListFilesTool(directories, session), new SearchFilesTool(directories, session)));
        });
    }
}
