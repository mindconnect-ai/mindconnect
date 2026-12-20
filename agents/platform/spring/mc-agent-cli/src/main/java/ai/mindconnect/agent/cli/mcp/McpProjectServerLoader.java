package ai.mindconnect.agent.cli.mcp;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.hook.BeforeOutcome;

/**
 * Makes the servers of a project's {@code .mindconnect/mcp.json} tools of the sessions that work in
 * that project, beside those of the home's file: before each turn the gateway holds the home's
 * servers and those of the turn's project, and no other project's. A project's file counts only once
 * its user has trusted it ({@link McpProjectApprovalStore}); until then the turn is told once that
 * the file is there and how to trust it.
 */
public final class McpProjectServerLoader {

    /** Where a project keeps its servers, relative to the working directory. */
    public static final String PROJECT_FILE = ".mindconnect/mcp.json";

    private final McpServerFileLoader loader;
    private final McpProjectApprovalStore approvalStore;
    /** The files already said to wait for trust, so that not every turn says it again. */
    private final Set<Path> announced = ConcurrentHashMap.newKeySet();

    public McpProjectServerLoader(McpServerFileLoader loader, McpProjectApprovalStore approvalStore) {
        this.loader = loader;
        this.approvalStore = approvalStore;
    }

    /** The loader of a CLI whose home is {@code home}: its {@code mcp.json}, and its record of the projects trusted. */
    public static McpProjectServerLoader inHome(PluginRegistry registry, Path home, UserId user) {
        ObjectMapper mapper = registry.get(ObjectMapper.class);
        return new McpProjectServerLoader(
                new McpServerFileLoader(registry, new McpServerFileReader(mapper, System::getenv), home.resolve("mcp.json"), user),
                new McpProjectApprovalStore(home.resolve("mcp-projects.json"), mapper));
    }

    /**
     * Loads the home's servers now, and from here on before every turn those that hold for its session.
     *
     * @param said told each line about what changed
     */
    public void install(PluginRegistry registry, Consumer<String> said) {
        load(Optional.empty()).forEach(said);
        registry.before(SessionHook.TURN_INPUT, input -> {
            load(input.session().directories().workingDirectory()).forEach(said);
            return BeforeOutcome.proceed(input);
        });
    }

    /** @return what changed for a session working in {@code workingDirectory}, a line each */
    public synchronized List<String> load(Optional<Path> workingDirectory) {
        Optional<Path> file = projectFile(workingDirectory);
        if (file.isEmpty() || approvalStore.approves(file.get())) {
            return loader.load(file);
        }
        List<String> said = new ArrayList<>(loader.load(Optional.empty()));
        if (announced.add(file.get())) {
            said.add("This project names MCP servers in " + PROJECT_FILE + ". They start programs on this machine,"
                    + " so they are not used yet: read the file, then type /mcp trust");
        }
        return said;
    }

    /** Trusts the project's file as it is now and loads its servers; says what happened. */
    public synchronized String trust(Optional<Path> workingDirectory) {
        Optional<Path> file = projectFile(workingDirectory);
        if (file.isEmpty()) {
            return "[This session's working directory has no " + PROJECT_FILE + ".]";
        }
        approvalStore.approve(file.get());
        List<String> said = loader.load(file);
        return "[Trusted " + file.get() + " as it is now; a changed file asks again.]"
                + said.stream().map(line -> "\n[" + line + "]").reduce("", String::concat);
    }

    private static Optional<Path> projectFile(Optional<Path> workingDirectory) {
        return workingDirectory.map(directory -> directory.resolve(PROJECT_FILE)).filter(Files::isRegularFile);
    }
}
