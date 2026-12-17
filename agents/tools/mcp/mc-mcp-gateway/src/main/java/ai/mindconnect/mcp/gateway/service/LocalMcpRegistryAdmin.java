package ai.mindconnect.mcp.gateway.service;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.mcp.gateway.domain.McpDiscovery;
import ai.mindconnect.mcp.gateway.domain.McpGatewayException;
import ai.mindconnect.mcp.gateway.domain.McpProbeResult;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.domain.McpTool;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Administering the registrations of the in-process gateway.
 *
 * <p>Writes go to the repository; whatever the gateway had discovered for
 * that server is dropped in the same breath, so a saved change is visible on
 * the next lookup instead of at the next restart.
 *
 * <p>Registering, changing, probing, refreshing and deleting a server needs
 * {@link AccessAction#MANAGE} on it, asked of the installation's {@link AccessGuard}
 * where there is one: by the default rules the namespace's managers', and for a
 * server that runs on the host — a process or a container — the installation's
 * admins' alone; a rename — its display name changed — under both names. Whether such a server starts at
 * all stays {@link ai.mindconnect.mcp.gateway.service.McpStartPolicy}'s question. A server renamed or
 * deleted is told to the {@link AccessGrantFollower}, so that the grants on its name go with it. A stored
 * server one may not {@link AccessAction#READ read} is neither listed nor found, and none to change, refresh or
 * delete.
 */
public final class LocalMcpRegistryAdmin implements McpRegistryAdmin {

    private static final Logger log = LoggerFactory.getLogger(LocalMcpRegistryAdmin.class);

    private final McpServerRepository repository;
    private final LocalMcpGateway gateway;
    private final Supplier<Optional<AccessGuard>> guard;
    private final Supplier<Optional<AccessGrantFollower>> follower;

    /**
     * @param guard    the installation's access guard, if there is one, looked up at each write
     * @param follower what keeps the grants with the servers' names, if anything does, looked up at each write
     */
    public LocalMcpRegistryAdmin(McpServerRepository repository, LocalMcpGateway gateway,
                                 Supplier<Optional<AccessGuard>> guard,
                                 Supplier<Optional<AccessGrantFollower>> follower) {
        this.repository = repository;
        this.gateway = gateway;
        this.guard = guard;
        this.follower = follower;
    }

    /** The servers one may read. The gateway resolving servers for running agents reads its store itself. */
    @Override
    public List<McpServerRegistration> all() {
        return repository.findAll().stream().filter(this::reads).toList();
    }

    /** The server, where one may read it; empty where not, as for one that does not exist. */
    @Override
    public Optional<McpServerRegistration> findById(McpServerId id) {
        return repository.findById(id).filter(this::reads);
    }

    /** @throws NoSuchElementException for a stored server one may not read, as there were none */
    @Override
    public void save(McpServerRegistration registration) {
        Optional<McpServerRegistration> before = repository.findById(registration.id());
        if (before.isPresent() && !reads(before.get())) {
            throw new NoSuchElementException("There is no MCP server " + registration.id().value());
        }
        before.ifPresent(this::requireManage);
        requireManage(registration);
        McpServerRegistration stamped = new McpServerRegistration(
                registration.id(),
                registration.displayName(),
                registration.description(),
                registration.enabled(),
                registration.toolNamePrefix(),
                registration.target(),
                Instant.now());
        repository.save(stamped);
        gateway.forget(stamped.id());
        before.ifPresent(stored -> follower.get().ifPresent(found -> found.onRenamed(resource(stored), resource(stamped))));
    }

    /** A server one may not read is not deleted, as one that does not exist. */
    @Override
    public void delete(McpServerId id) {
        Optional<McpServerRegistration> before = repository.findById(id);
        if (before.isPresent() && !reads(before.get())) {
            return;
        }
        before.ifPresent(this::requireManage);
        repository.deleteById(id);
        gateway.forget(id);
        before.ifPresent(gone -> follower.get().ifPresent(found -> found.onDeleted(resource(gone))));
    }

    @Override
    public McpDiscovery discovery(McpServerId id) {
        return gateway.remembered(id);
    }

    @Override
    public void refresh(McpServerId id) {
        Optional<McpServerRegistration> stored = repository.findById(id);
        if (stored.isPresent() && !reads(stored.get())) {
            return;
        }
        stored.ifPresent(this::requireManage);
        gateway.forget(id);
        // Asked again now, so the answer is there to show; only a server one may read is reached.
        gateway.tools(id);
        log.info("MCP server '{}': discovered again", id);
    }

    @Override
    public McpProbeResult probe(McpServerRegistration draft) {
        requireManage(draft);
        long started = System.currentTimeMillis();
        try {
            List<McpTool> tools = gateway.probeTools(draft);
            return McpProbeResult.success(tools, System.currentTimeMillis() - started);
        } catch (RuntimeException e) {
            log.info("probe of MCP server '{}' failed: {}", draft.id(), e.toString());
            return McpProbeResult.failure(rootMessage(e), System.currentTimeMillis() - started);
        }
    }

    private boolean reads(McpServerRegistration registration) {
        return guard.get().map(found -> found.allows(AccessAction.READ, resource(registration))).orElse(true);
    }

    /** @throws AccessDeniedException if whoever the work runs for may not manage the server */
    private void requireManage(McpServerRegistration registration) {
        guard.get().ifPresent(found -> found.require(AccessAction.MANAGE, resource(registration)));
    }

    /** The server as the access policy knows it: by the name it shows, as its tools' subgroup does, and how it runs. */
    static AccessResource.McpServer resource(McpServerRegistration registration) {
        AccessResource.McpServer.Transport transport = switch (registration.target()) {
            case McpTarget.Process ignored -> AccessResource.McpServer.Transport.PROCESS;
            case McpTarget.Docker ignored -> AccessResource.McpServer.Transport.DOCKER;
            case McpTarget.Http ignored -> AccessResource.McpServer.Transport.REMOTE;
        };
        return AccessResource.McpServer.of(registration.displayName(), transport);
    }

    /**
     * The message an operator can act on.
     *
     * <p>Usually the innermost one, since the outer layers of a failed start say
     * nothing; but a {@link McpGatewayException} carries a sentence written for
     * this screen and wins, at whatever layer it sits. A root without a message (an
     * unknown host) yields to the outermost layer that says something, with the
     * root's name after it.
     */
    static String rootMessage(Throwable e) {
        for (Throwable layer = e; layer != null; layer = layer.getCause() == layer ? null : layer.getCause()) {
            if (layer instanceof McpGatewayException && hasMessage(layer)) {
                return layer.getMessage();
            }
        }
        Throwable root = e;
        Throwable spoken = hasMessage(e) ? e : null;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
            if (spoken == null && hasMessage(root)) spoken = root;
        }
        if (hasMessage(root)) return root.getMessage();
        if (spoken == null) return root.toString();
        String name = root.getClass().getSimpleName();
        return spoken.getMessage().contains(name) ? spoken.getMessage() : spoken.getMessage() + " (" + name + ")";
    }

    /** A message of its own — not the one {@code new Exception(cause)} copies from its cause. */
    private static boolean hasMessage(Throwable e) {
        String message = e.getMessage();
        return message != null && !message.isBlank()
                && (e.getCause() == null || !message.equals(e.getCause().toString()));
    }
}
