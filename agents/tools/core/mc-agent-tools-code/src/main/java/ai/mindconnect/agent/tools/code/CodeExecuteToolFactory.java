package ai.mindconnect.agent.tools.code;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.loop.domain.SessionDirectories;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import ai.mindconnect.agent.tool.port.out.CommandRunner;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.tools.code.CodeLanguages.CodeLanguage;
import ai.mindconnect.schema.Schema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Offers {@code code_execute} only when a container binary answers at bind
 * ({@link ContainerCli#detect}): no runtime installed means no tool, not a broken one.
 */
public final class CodeExecuteToolFactory implements ToolProvider {

    private static final Logger log = LoggerFactory.getLogger(CodeExecuteToolFactory.class);

    private Map<String, CodeLanguage> languages = CodeLanguages.defaults();
    private CodeExecutionService service;
    private String defaultNetwork = "none";
    /** Host directory offered to every binding that does not name its own; null = none. */
    private String defaultMountDir;
    /** Where commands run when a workspace provider is bound; the containers of this module are then unused. */
    private Optional<WorkspaceProvider> workspaces = Optional.empty();
    private Duration timeout = Duration.ofSeconds(60);

    @Override
    public Set<String> toolNames() { return Set.of(CodeExecuteTool.NAME); }

    @Override
    public String group() {
        return "code";
    }

    @Override
    public void bind(ToolEnvironment env) {
        this.workspaces = env.find(WorkspaceProvider.class);
        this.timeout = Duration.ofSeconds(longValue(env, "codeExecTimeoutSeconds", 60));
        if (workspaces.isPresent()) {
            log.info("code_execute runs in the bound workspace provider's environments");
            return;
        }
        String runtime = env.findString("codeExecRuntime").orElse("auto");
        ContainerCli cli = ContainerCli.detect(runtime).orElse(null);
        if (cli == null) {
            log.info("code_execute disabled: no container runtime found (codeExecRuntime={})", runtime);
            return;
        }
        this.languages = CodeLanguages.parse(env.findString("codeExecLanguages").orElse(null));
        this.defaultNetwork = networkOrDefault(env.findString("codeExecNetwork").orElse(null), "none");
        this.defaultMountDir = env.findString("codeExecMountDir").orElse(null);
        Path scratchRoot = Path.of(env.findString("dataBaseDir").orElse("data")).resolve("code-exec");
        CodeExecutionService.Settings settings = new CodeExecutionService.Settings(
                env.findString("codeExecMemory").orElse("512m"),
                env.findString("codeExecCpus").orElse("1"),
                Duration.ofSeconds(longValue(env, "codeExecTimeoutSeconds", 60)),
                Duration.ofSeconds(longValue(env, "codeExecIdleSeconds", 600)),
                scratchRoot);
        this.service = new CodeExecutionService(cli, settings);
        // The registry has no shutdown callback for factories; the containers
        // must not outlive the JVM regardless of how it exits.
        Runtime.getRuntime().addShutdownHook(new Thread(service::close, "code-exec-shutdown"));
        log.info("code_execute ready: backend={}, languages={}", cli.binary(), languages.keySet());
    }

    private static long longValue(ToolEnvironment env, String key, long fallback) {
        return env.findString(key).map(Long::parseLong).orElse(fallback);
    }

    @Override
    public boolean isAvailable() {
        return service != null || workspaces.isPresent();
    }

    @Override
    public Optional<Schema> overridesSchema(String toolName) {
        return Optional.of(Schema.object()
                .prop("network", Schema.enumOf("none", "bridge").defaultValue(defaultNetwork)
                        .description("Container network mode. 'bridge' enables internet access "
                                + "(HTTP requests, pip/npm installs); 'none' fully isolates the container."))
                .prop("mountDir", Schema.string()
                        .description("Host directory to mount at " + HostMount.MOUNT_POINT
                                + " so the sandboxed code can read the user's own files. '~' is the user's "
                                + "home directory. Empty = nothing beyond the session scratch space."))
                .prop("mountWritable", Schema.bool().defaultValue(false)
                        .description("Mount the directory writable instead of read-only. "
                                + "Model-written code can then change real files — leave this off unless that "
                                + "is the point.")));
    }

    @Override
    public Optional<Tool> create(ToolRequest request) {
        if (workspaces.isPresent() && request.caller().isPresent()) {
            Optional<CommandRunner> runner = workspaces.get().commands(request.caller().get(), request.binding());
            if (runner.isPresent()) {
                return Optional.of(new RemoteCodeExecuteTool(runner.get(), timeout));
            }
        }
        if (service == null) {
            // Nothing to run code in for this request: an unavailable tool, which the registry reports,
            // and which a screen that only describes the agent's tools reads as "not here".
            return Optional.empty();
        }
        String network = request.binding() == null ? defaultNetwork
                : networkOrDefault(String.valueOf(request.binding().overrides().getOrDefault("network", "")), defaultNetwork);
        return Optional.of(new CodeExecuteTool(service, languages, sessionKey(request.caller()), network, mount(request.binding()),
                dirs(request.caller())));
    }

    /**
     * The chat's directories, which the container mounts under their host
     * paths — what the code writes is then where {@code bash}, the file tools
     * and the user's Files dialog look. None without a scope: the container
     * keeps a scratch directory of its own.
     */
    private static SessionDirectories dirs(Optional<ToolCallScope> caller) {
        return caller.map(ToolCallScope::directories).orElse(SessionDirectories.NONE);
    }

    /**
     * The host directory this binding may see, or {@code null}. Operator input
     * only — the runtime setting, or a {@code mountDir} override on the agent's
     * tool binding. Never a tool argument: a path the model chose is a path
     * that eventually reads {@code /}.
     */
    private HostMount mount(ToolBinding binding) {
        Object raw = binding == null ? null : binding.overrides().get("mountDir");
        String dir = raw == null || String.valueOf(raw).isBlank()
                ? defaultMountDir : String.valueOf(raw);
        if (dir == null || dir.isBlank()) {
            return null;
        }
        java.nio.file.Path path = expandHome(dir.trim());
        if (!java.nio.file.Files.isDirectory(path)) {
            log.warn("code_execute mountDir '{}' is not a directory — mounting nothing", path);
            return null;
        }
        boolean writable = binding != null
                && Boolean.parseBoolean(String.valueOf(binding.overrides().getOrDefault("mountWritable", "false")));
        return new HostMount(path, !writable);
    }

    /** {@code ~} and {@code ~/x} resolve against the user's home directory. */
    private static java.nio.file.Path expandHome(String dir) {
        java.nio.file.Path home = java.nio.file.Path.of(System.getProperty("user.home"));
        if (dir.equals("~")) {
            return home;
        }
        if (dir.startsWith("~/")) {
            return home.resolve(dir.substring(2));
        }
        return java.nio.file.Path.of(dir);
    }

    /** Allowlist: only {@code none} and {@code bridge} are accepted network modes. */
    private static String networkOrDefault(String candidate, String fallback) {
        if (candidate == null || candidate.isBlank()) {
            return fallback;
        }
        if ("none".equals(candidate) || "bridge".equals(candidate)) {
            return candidate;
        }
        log.warn("Ignoring invalid code-exec network mode '{}' (allowed: none, bridge)", candidate);
        return fallback;
    }

    /**
     * Container/scratch-dir key: the chat session when there is one, so agent
     * calls within one conversation share warm state; a shared fallback
     * otherwise. Sanitised because it becomes a directory name.
     */
    private static String sessionKey(Optional<ToolCallScope> caller) {
        String raw = caller.flatMap(ToolCallScope::sessionId).map(SessionId::value).orElse("shared");
        return raw.replaceAll("[^A-Za-z0-9_-]", "-");
    }
}
