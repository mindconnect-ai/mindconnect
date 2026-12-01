package ai.mindconnect.agent.tools.code;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tool.port.out.CommandRunner;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.tools.code.CodeLanguages.CodeLanguage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * Wires {@code code_execute} into the runtime. The tool is only offered when a
 * container binary (podman or docker, see {@link ContainerCli#detect}) answers
 * at bind time — no runtime installed simply means no tool, not a broken one.
 *
 * <p>Configuration (all optional, via ToolEnvironment strings):
 * <ul>
 *   <li>{@code codeExecRuntime} — {@code auto} (default) | {@code docker} |
 *       {@code podman} | path to a docker-CLI-compatible binary</li>
 *   <li>{@code codeExecLanguages} — image overrides / extra languages, see
 *       {@link CodeLanguages#parse}</li>
 *   <li>{@code codeExecNetwork} — default container network mode, {@code none}
 *       (default) or {@code bridge}; agents may override per tool via the
 *       {@code network} entry in {@link ToolBinding#overrides()}</li>
 *   <li>{@code codeExecMemory} / {@code codeExecCpus} — per-container limits
 *       (default 512m / 1)</li>
 *   <li>{@code codeExecTimeoutSeconds} — per-execution wall clock (default 60)</li>
 *   <li>{@code codeExecIdleSeconds} — session container idle reaping (default 600)</li>
 *   <li>{@code codeExecMountDir} — host directory mounted when the binding names
 *       no {@code mountDir} of its own</li>
 *   <li>{@code dataBaseDir} — scratch dirs live under {@code <dataBaseDir>/code-exec}</li>
 * </ul>
 */
public final class CodeExecuteToolFactory implements ToolFactory {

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
    public String name() {
        return "code_execute";
    }

    @Override
    public String group() {
        return "code";
    }

    @Override
    public void bind(ToolEnvironment env) {
        this.workspaces = env.get(WorkspaceProvider.class);
        this.timeout = Duration.ofSeconds(longValue(env, "codeExecTimeoutSeconds", 60));
        if (workspaces.isPresent()) {
            log.info("code_execute runs in the bound workspace provider's environments");
            return;
        }
        String runtime = env.getString("codeExecRuntime").orElse("auto");
        ContainerCli cli = ContainerCli.detect(runtime).orElse(null);
        if (cli == null) {
            log.info("code_execute disabled: no container runtime found (codeExecRuntime={})", runtime);
            return;
        }
        this.languages = CodeLanguages.parse(env.getString("codeExecLanguages").orElse(null));
        this.defaultNetwork = networkOrDefault(env.getString("codeExecNetwork").orElse(null), "none");
        this.defaultMountDir = env.getString("codeExecMountDir").orElse(null);
        Path scratchRoot = Path.of(env.getString("dataBaseDir").orElse("data")).resolve("code-exec");
        CodeExecutionService.Settings settings = new CodeExecutionService.Settings(
                env.getString("codeExecMemory").orElse("512m"),
                env.getString("codeExecCpus").orElse("1"),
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
        return env.getString(key).map(Long::parseLong).orElse(fallback);
    }

    @Override
    public boolean isAvailable() {
        return service != null || workspaces.isPresent();
    }

    @Override
    public Map<String, Object> overridesSchema() {
        Map<String, Object> network = new java.util.LinkedHashMap<>();
        network.put("type", "string");
        network.put("enum", java.util.List.of("none", "bridge"));
        network.put("default", defaultNetwork);
        network.put("description", "Container network mode. 'bridge' enables internet access "
                + "(HTTP requests, pip/npm installs); 'none' fully isolates the container.");
        Map<String, Object> mountDir = new java.util.LinkedHashMap<>();
        mountDir.put("type", "string");
        mountDir.put("description", "Host directory to mount at " + HostMount.MOUNT_POINT
                + " so the sandboxed code can read the user's own files. '~' is the user's "
                + "home directory. Empty = nothing beyond the session scratch space.");
        Map<String, Object> mountWritable = new java.util.LinkedHashMap<>();
        mountWritable.put("type", "boolean");
        mountWritable.put("default", false);
        mountWritable.put("description", "Mount the directory writable instead of read-only. "
                + "Model-written code can then change real files — leave this off unless that "
                + "is the point.");
        Map<String, Object> props = new java.util.LinkedHashMap<>();
        props.put("network", network);
        props.put("mountDir", mountDir);
        props.put("mountWritable", mountWritable);
        return Map.of("type", "object", "properties", props);
    }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        if (workspaces.isPresent() && caller.isPresent()) {
            Optional<CommandRunner> runner = workspaces.get().commands(caller.get(), binding);
            if (runner.isPresent()) {
                return new RemoteCodeExecuteTool(runner.get(), timeout);
            }
        }
        if (service == null) {
            throw new IllegalStateException("code_execute has no container runtime and no workspace provider for this call");
        }
        // Per-agent opt-in to network access via the agent-tool override
        // {"network": "bridge"} — the runtime default stays authoritative
        // for everything unlisted or invalid.
        String network = binding == null ? defaultNetwork
                : networkOrDefault(String.valueOf(binding.overrides().getOrDefault("network", "")), defaultNetwork);
        return new CodeExecuteTool(service, languages, sessionKey(caller), network, mount(binding),
                dirs(caller));
    }

    /**
     * The chat's directories, which the container mounts under their host
     * paths — what the code writes is then where {@code bash}, the file tools
     * and the user's Files dialog look. None without a scope: the container
     * keeps a scratch directory of its own.
     */
    private static SessionDirs dirs(Optional<ToolCallScope> caller) {
        return caller.map(scope -> new SessionDirs(scope.workingDirectory().orElse(null), scope.additionalDirectories()))
                .orElse(SessionDirs.none());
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
