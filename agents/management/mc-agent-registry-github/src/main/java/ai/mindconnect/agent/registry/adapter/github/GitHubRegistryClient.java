package ai.mindconnect.agent.registry.adapter.github;

import ai.mindconnect.agent.registry.domain.RegistryException;
import ai.mindconnect.agent.registry.domain.RegistryIndex;
import ai.mindconnect.agent.registry.domain.RegistryItemType;
import ai.mindconnect.agent.registry.domain.RegistryPackage;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.port.out.RegistryClient;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Reads a registry as what it is: raw files in a GitHub repository.
 *
 * <p>Raw URLs need no API and nothing on the registry's side. A private
 * repository's token is named by environment variable, so the store holding
 * the source can never hold the secret. Which hosts and variables a source
 * may name is the operator's {@link RegistryAccess}.
 *
 * <p>Answers are cached for a TTL, so a list followed by an entry does not
 * fetch the index twice; {@link #refresh} drops the cache. An answer is cached
 * under its URL and the token variable it was read with: one namespace's source
 * without a token must not be served what another's read with one.
 */
public class GitHubRegistryClient implements RegistryClient {

    private static final Logger log = LoggerFactory.getLogger(GitHubRegistryClient.class);

    /**
     * Cap on a single fetched file: a hand-written registry entry never comes
     * near it, and reading more into memory could take the process down.
     */
    private static final int MAX_BYTES = 4 * 1024 * 1024;

    /** Redirects followed for one file; GitHub needs one at most, for a renamed repository. */
    private static final int MAX_REDIRECTS = 5;

    private final HttpClient http;
    private final ObjectMapper objectMapper;
    private final Duration ttl;
    private final Duration timeout;
    /** Where a token named by a source is looked up — the process environment, or a test's map. */
    private final Function<String, String> env;
    private final RegistryAccess access;
    /** Token variables a stored source names without being listed, warned about once each. */
    private final Set<String> unlistedTokenVariables = ConcurrentHashMap.newKeySet();

    private final Map<CacheKey, CacheEntry> cache = new ConcurrentHashMap<>();

    public GitHubRegistryClient(JsonMapperFactory json) {
        this(Duration.ofMinutes(10), Duration.ofSeconds(20), System::getenv, RegistryAccess.defaults(), json);
    }

    public GitHubRegistryClient(Duration ttl, Duration timeout, Function<String, String> env, JsonMapperFactory json) {
        this(ttl, timeout, env, RegistryAccess.defaults(), json);
    }

    public GitHubRegistryClient(Duration ttl, Duration timeout, Function<String, String> env, RegistryAccess access,
                                JsonMapperFactory json) {
        this.ttl = ttl == null ? Duration.ZERO : ttl;
        this.timeout = timeout == null ? Duration.ofSeconds(20) : timeout;
        this.env = env == null ? name -> null : env;
        this.access = access == null ? RegistryAccess.defaults() : access;
        this.objectMapper = json.create();
        // Redirects are followed by hand, so that each hop is checked against the allowed hosts.
        this.http = HttpClient.newBuilder()
                .connectTimeout(this.timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public void check(RegistrySource source, RegistrySource stored) {
        try {
            access.checkSaved(source, stored);
        } catch (IllegalArgumentException e) {
            throw new RegistryException("'" + source.baseUrl() + "' is not a URL", e);
        }
    }

    @Override
    public RegistryIndex fetchIndex(RegistrySource source) {
        return parse(source, source.indexPath(), this::readIndex, "index");
    }

    @Override
    public RegistryPackage fetchPackage(RegistrySource source, String path) {
        return parse(source, path, this::readPackage, "package manifest");
    }

    @Override
    public String fetchText(RegistrySource source, String path) {
        String url = rawUrl(source, path);
        CacheKey key = new CacheKey(url, source.tokenEnvVar());
        CacheEntry cached = cache.get(key);
        if (cached != null && cached.isFresh(ttl)) {
            return cached.body();
        }
        String body = get(source, url);
        cache.put(key, new CacheEntry(body, Instant.now()));
        return body;
    }

    @Override
    public void refresh(RegistrySource source) {
        String prefix = rawUrl(source, "");
        cache.keySet().removeIf(key -> key.url().startsWith(prefix));
        log.debug("Dropped the cached files of {}", source.coordinates());
    }

    private <T> T parse(RegistrySource source, String path, Reader<T> reader, String what) {
        String body = fetchText(source, path);
        try {
            T parsed = reader.read(body);
            if (parsed == null) {
                throw new RegistryException("The " + what + " of " + source.coordinates() + " is empty");
            }
            return parsed;
        } catch (RegistryException e) {
            throw e;
        } catch (Exception e) {
            throw new RegistryException("The " + what + " of " + source.coordinates()
                    + " (" + path + ") could not be read: " + e.getMessage(), e);
        }
    }

    /**
     * An index as this version can read it. An entry of a type this version does
     * not know is left out and counted rather than failing the whole index — a
     * registry that gained a kind of entry in a newer Mindconnect is still a
     * registry to an older one, minus those entries. An entry without a type
     * stays an error.
     *
     * @return {@code null} for an empty file
     */
    RegistryIndex readIndex(String body) throws IOException {
        JsonNode tree = objectMapper.readTree(body);
        if (tree == null || tree.isNull() || tree.isMissingNode()) return null;
        int unknown = withoutUnknownTypes(tree.get("entries"));
        RegistryIndex index = objectMapper.treeToValue(tree, RegistryIndex.class);
        return new RegistryIndex(index.schemaVersion(), index.name(), index.description(), index.entries(), unknown);
    }

    /** A package manifest, its inline items read as tolerantly as the entries of an index. */
    RegistryPackage readPackage(String body) throws IOException {
        JsonNode tree = objectMapper.readTree(body);
        if (tree == null || tree.isNull() || tree.isMissingNode()) return null;
        withoutUnknownTypes(tree.get("items"));
        return objectMapper.treeToValue(tree, RegistryPackage.class);
    }

    /** Takes the entries of a type this version does not know out of {@code entries}; how many they were. */
    private static int withoutUnknownTypes(JsonNode entries) {
        if (!(entries instanceof ArrayNode list)) return 0;
        List<JsonNode> known = new ArrayList<>();
        for (JsonNode entry : list) {
            JsonNode type = entry.get("type");
            boolean unknown = type != null && type.isTextual() && !type.asText().isBlank()
                    && RegistryItemType.fromWireOrNull(type.asText()) == null;
            if (!unknown) known.add(entry);
        }
        int dropped = list.size() - known.size();
        list.removeAll();
        list.addAll(known);
        return dropped;
    }

    /** Turns a fetched file into what it holds. */
    private interface Reader<T> {
        T read(String body) throws IOException;
    }

    /**
     * The raw URL of one repository file. Every path segment is encoded, and a
     * path that tries to climb out of the repository is refused here: entries
     * come from a file somebody else wrote, and {@code ../../} in one of them
     * must not turn into a request to another repository.
     */
    String rawUrl(RegistrySource source, String path) {
        String relative = path == null ? "" : path.strip();
        if (relative.startsWith("/")) relative = relative.substring(1);
        if (relative.contains("..") || relative.contains("://")) {
            throw new RegistryException("'" + path + "' is not a path inside a registry repository");
        }
        StringBuilder url = new StringBuilder(trimSlash(source.baseUrl()))
                .append('/').append(encode(source.owner()))
                .append('/').append(encode(source.repo()))
                .append('/').append(encode(source.ref()))
                .append('/');
        if (!relative.isEmpty()) {
            String[] segments = relative.split("/");
            for (int i = 0; i < segments.length; i++) {
                if (i > 0) url.append('/');
                url.append(encode(segments[i]));
            }
        }
        return url.toString();
    }

    /** One file over HTTP, redirects followed; package-private so a test can stand in for the network. */
    String get(RegistrySource source, String url) {
        String token = token(source);
        URI target = uri(url);
        HttpResponse<byte[]> response = send(source, target, token);
        for (int hop = 0; isRedirect(response.statusCode()); hop++) {
            if (hop == MAX_REDIRECTS) {
                throw new RegistryException("Registry " + source.coordinates() + " redirected more than "
                        + MAX_REDIRECTS + " times for " + fileOf(url));
            }
            String location = response.headers().firstValue("Location").orElseThrow(() -> new RegistryException(
                    "Registry " + source.coordinates() + " redirected without a location for " + fileOf(url)));
            target = nextHop(target, location);
            response = send(source, target, token);
        }
        if (response.statusCode() == 404) {
            throw new RegistryException("Registry " + source.coordinates() + " has no " + fileOf(url)
                    + (token == null && source.tokenEnvVar() == null
                            ? " (a private repository needs a token)" : ""));
        }
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            throw new RegistryException("Registry " + source.coordinates() + " refused the request ("
                    + response.statusCode() + ")"
                    + (token == null ? " — it may need a token" : " — check the token in "
                            + source.tokenEnvVar()));
        }
        if (response.statusCode() / 100 != 2) {
            throw new RegistryException("Registry " + source.coordinates() + " answered "
                    + response.statusCode() + " for " + fileOf(url));
        }
        byte[] body = response.body();
        if (body.length > MAX_BYTES) {
            throw new RegistryException(fileOf(url) + " of registry " + source.coordinates()
                    + " is larger than " + (MAX_BYTES / (1024 * 1024)) + " MB — refusing to read it");
        }
        return new String(body, StandardCharsets.UTF_8);
    }

    private HttpResponse<byte[]> send(RegistrySource source, URI target, String token) {
        access.checkUrl(target);
        HttpRequest.Builder request = HttpRequest.newBuilder(target)
                .timeout(timeout)
                .header("Accept", "text/plain, application/json, */*")
                .header("User-Agent", "mindconnect-registry")
                .GET();
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new RegistryException("Registry " + source.coordinates() + " is unreachable: "
                    + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RegistryException("Reading registry " + source.coordinates() + " was interrupted", e);
        }
    }

    /** Where a redirect from {@code current} leads, refused unless it is https on an allowed host. */
    URI nextHop(URI current, String location) {
        URI next;
        try {
            next = current.resolve(location);
        } catch (IllegalArgumentException e) {
            throw new RegistryException("A registry redirected to '" + location + "', which is not a URL", e);
        }
        access.checkUrl(next);
        return next;
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static URI uri(String url) {
        try {
            return URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new RegistryException("'" + url + "' is not a URL", e);
        }
    }

    /**
     * The token a source names, from the environment — {@code null} for a public repository.
     * A variable the operator did not list is still read when a source names it: sources are
     * checked when saved, so such a source was saved before the list existed. It is warned
     * about once, and works only towards the allowed hosts.
     */
    String token(RegistrySource source) {
        if (source.tokenEnvVar() == null) return null;
        if (!access.allowsToken(source.tokenEnvVar()) && unlistedTokenVariables.add(source.tokenEnvVar())) {
            log.warn("Registry {} reads its token from {}, which is not listed in mindconnect.{}; it was saved "
                            + "before that list existed and is read for now — add the variable to the list",
                    source.coordinates(), source.tokenEnvVar(), GitHubRegistryClientPlugin.TOKEN_ENV_VARS.key());
        }
        String value = env.apply(source.tokenEnvVar());
        if (value == null || value.isBlank()) {
            log.warn("Registry {} names the token variable {}, which is not set",
                    source.coordinates(), source.tokenEnvVar());
            return null;
        }
        return value.strip();
    }

    private static String fileOf(String url) {
        int slash = url.lastIndexOf('/');
        return slash < 0 ? url : url.substring(slash + 1);
    }

    private static String trimSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    /** Path segments are encoded, but a space becomes {@code %20}, not {@code +}. */
    private static String encode(String segment) {
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private record CacheKey(String url, String tokenEnvVar) {
    }

    private record CacheEntry(String body, Instant fetchedAt) {
        boolean isFresh(Duration ttl) {
            return !ttl.isZero() && fetchedAt.plus(ttl).isAfter(Instant.now());
        }
    }
}
