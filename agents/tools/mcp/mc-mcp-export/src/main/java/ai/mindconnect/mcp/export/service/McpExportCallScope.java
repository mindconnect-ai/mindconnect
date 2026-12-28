package ai.mindconnect.mcp.export.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;

/**
 * Whose call a call of an export is and where it works. The same caller of the same export gets the
 * same scope every time, so what a tool keeps under a session id and in a directory is there at the
 * next call although no session exists. A user id is whatever the identity provider hands over, so
 * neither the id nor a directory's name is made of it directly.
 */
final class McpExportCallScope {

    /** Below the namespace's area: the directories of the exports' workspaces. */
    static final String WORKSPACES_DIRECTORY = "mcp-exports";

    /** Below an export's directory: the workspace every caller shares. */
    static final String SHARED_DIRECTORY = "shared";

    private final Supplier<Namespace> namespace;
    private final Supplier<Optional<Path>> area;

    /** @param area the namespace's area on disk; empty where the installation confines no tool to one */
    McpExportCallScope(Supplier<Namespace> namespace, Supplier<Optional<Path>> area) {
        this.namespace = namespace;
        this.area = area;
    }

    ToolCallScope of(McpExportDefinition export, UserId caller) {
        String key = key(namespace.get().value() + "\n" + export.name() + "\n" + caller.value());
        SessionId sessionId = SessionId.of("mcp-export-" + key);
        return new ToolCallScope(Optional.of(caller), Optional.of(sessionId), Optional.empty(), Optional.of(sessionId),
                directories(export, key));
    }

    private SessionDirectories directories(McpExportDefinition export, String callerKey) {
        if (export.workspace() == McpExportWorkspace.NONE) {
            return SessionDirectories.NONE;
        }
        Path exportDirectory = area.get()
                .orElseThrow(() -> new IllegalStateException("The MCP export '" + export.name()
                        + "' has a workspace, and this installation names no area for it"))
                .resolve(WORKSPACES_DIRECTORY).resolve(export.name());
        Path directory = exportDirectory.resolve(
                export.workspace() == McpExportWorkspace.SHARED ? SHARED_DIRECTORY : callerKey);
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create the workspace " + directory, e);
        }
        return SessionDirectories.of(directory);
    }

    private static String key(String of) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(of.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every Java runtime", e);
        }
    }
}
