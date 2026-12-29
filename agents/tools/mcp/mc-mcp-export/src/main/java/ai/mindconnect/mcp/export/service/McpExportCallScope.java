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
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.common.file.FileTrees;
import ai.mindconnect.agent.tool.service.ToolPathConfinement;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SharedSetting;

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
    private final Supplier<Path> area;

    /** @param area the area on disk of the namespace the current call works in */
    McpExportCallScope(Supplier<Namespace> namespace, Supplier<Path> area) {
        this.namespace = namespace;
        this.area = area;
    }

    /**
     * The scopes of {@code registry}'s runtime. A workspace lies in the area the namespace's tools are
     * confined to, and in its folder of the data directory where the installation confines no tool,
     * as on one's own machine.
     */
    static McpExportCallScope in(PluginRegistry registry) {
        Supplier<Namespace> namespace = () -> registry.get(ScopeSupplier.class).namespace();
        return new McpExportCallScope(namespace, () -> registry.find(ToolPathConfinement.class)
                .map(ToolPathConfinement::area)
                .orElseGet(() -> registry.getSetting(SharedSetting.DATA_DIRECTORY).resolve(namespace.get().value())));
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
        Path exportDirectory = area.get().resolve(WORKSPACES_DIRECTORY).resolve(export.name());
        Path directory = exportDirectory.resolve(
                export.workspace() == McpExportWorkspace.SHARED ? SHARED_DIRECTORY : callerKey);
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create the workspace " + directory, e);
        }
        return SessionDirectories.of(directory);
    }

    /** Removes the workspaces of an export that is deleted, so that a later export of its name starts empty. */
    void forget(McpExportDefinition export) {
        Path exportDirectory = area.get().resolve(WORKSPACES_DIRECTORY).resolve(export.name());
        try {
            FileTrees.deleteRecursively(exportDirectory);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot remove the workspaces in " + exportDirectory, e);
        }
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
