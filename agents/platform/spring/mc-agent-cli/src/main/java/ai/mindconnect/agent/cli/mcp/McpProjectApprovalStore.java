package ai.mindconnect.agent.cli.mcp;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Remembers which projects' {@code mcp.json} the user has read and trusted, in a file of the home. A
 * server of such a file is a program this machine starts, so a file that came with a cloned
 * repository counts for nothing until its user says so — and again once it has changed, which is
 * why the file is remembered by its content and not by its place alone.
 */
public final class McpProjectApprovalStore {

    private static final TypeReference<Map<String, String>> DIGEST_BY_FILE = new TypeReference<>() { };

    private final Path store;
    private final ObjectMapper mapper;

    /** @param store the file of the home the approvals are kept in */
    public McpProjectApprovalStore(Path store, ObjectMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    /** Whether the file, as it is now, is one the user trusted. */
    public boolean approves(Path projectFile) {
        return digest(projectFile).equals(approved().get(key(projectFile)));
    }

    /** Trusts the file as it is now. */
    public void approve(Path projectFile) {
        Map<String, String> approved = approved();
        approved.put(key(projectFile), digest(projectFile));
        try {
            Files.createDirectories(store.toAbsolutePath().getParent());
            mapper.writerWithDefaultPrettyPrinter().writeValue(store.toFile(), approved);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + store, e);
        }
    }

    private Map<String, String> approved() {
        try {
            return Files.isRegularFile(store) ? new TreeMap<>(mapper.readValue(store.toFile(), DIGEST_BY_FILE)) : new TreeMap<>();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + store, e);
        }
    }

    private static String key(Path projectFile) {
        return projectFile.toAbsolutePath().normalize().toString();
    }

    private static String digest(Path projectFile) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(projectFile)));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + projectFile, e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("This Java has no SHA-256", e);
        }
    }
}
