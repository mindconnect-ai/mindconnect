package ai.mindconnect.agent.responses;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * Fetches a URL a caller named, on the caller's behalf, without letting it reach what only
 * the server can reach.
 *
 * <p>Only http and https, and only hosts every one of whose addresses is public: loopback,
 * link-local (the cloud metadata address among them), private ranges, unique-local, multicast
 * and the like are refused. Redirects are followed by hand and each hop is checked the same
 * way. Hosts the operator lists are fetched without the address check. Size and time are
 * bounded. Every refusal is an {@link IllegalArgumentException}, which the API answers with 400.
 *
 * <p>The address is checked before the request and resolved again by the HTTP client, so a
 * host whose DNS answer changes in between is not caught.
 */
public final class UrlFetcher {

    /** The most a fetched file may weigh — a document, not a dataset. */
    public static final long MAX_BYTES = 25L * 1024 * 1024;

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration TOTAL_TIMEOUT = Duration.ofSeconds(30);
    private static final int MAX_REDIRECTS = 5;

    /** Resolves a host to every address it has. */
    public interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    /** What a fetch brought back: the body and the media type the server named, if any. */
    public record Fetched(byte[] body, Optional<String> mediaType) {
    }

    private final Set<String> allowedHosts;
    private final Resolver resolver;
    private final HttpClient http;

    /** @param allowedHosts hosts fetched without the address check, e.g. an internal document server */
    public UrlFetcher(Set<String> allowedHosts, Resolver resolver) {
        this.allowedHosts = allowedHosts.stream().map(host -> host.strip().toLowerCase(Locale.ROOT))
                .filter(host -> !host.isEmpty()).collect(Collectors.toUnmodifiableSet());
        this.resolver = resolver;
        this.http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
    }

    /** Public hosts only. */
    public static UrlFetcher publicOnly() {
        return allowing(Set.of());
    }

    /** Public hosts and {@code allowedHosts}, resolved by the system's resolver. */
    public static UrlFetcher allowing(Set<String> allowedHosts) {
        return new UrlFetcher(allowedHosts, InetAddress::getAllByName);
    }

    /** A comma-separated host list as a property holds it. */
    public static Set<String> hosts(String text) {
        if (text == null) return Set.of();
        return Arrays.stream(text.split(",")).map(String::strip).filter(host -> !host.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The file at {@code url}.
     *
     * @throws IllegalArgumentException when the URL is refused, unreachable, answers with
     *                                  anything but 2xx, or is too large or too slow
     */
    public Fetched fetch(String url) {
        URI target = check(parse(url));
        long deadline = System.nanoTime() + TOTAL_TIMEOUT.toNanos();
        for (int hop = 0; ; hop++) {
            HttpResponse<byte[]> response = send(target, url, deadline);
            int status = response.statusCode();
            if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                if (hop == MAX_REDIRECTS) {
                    throw new IllegalArgumentException("Fetching " + url + " redirected more than "
                            + MAX_REDIRECTS + " times");
                }
                String location = response.headers().firstValue("location").orElseThrow(() ->
                        new IllegalArgumentException("Fetching " + url + " redirected without a location"));
                target = check(resolve(target, location));
                continue;
            }
            if (status / 100 != 2) {
                throw new IllegalArgumentException("Fetching " + url + " answered HTTP " + status);
            }
            Optional<String> mediaType = response.headers().firstValue("content-type")
                    .map(contentType -> contentType.split(";")[0].strip())
                    .filter(contentType -> !contentType.isBlank());
            return new Fetched(response.body(), mediaType);
        }
    }

    /** {@code url}, or why it may not be fetched. */
    URI check(URI url) {
        String scheme = url.getScheme() == null ? "" : url.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new IllegalArgumentException("Only http(s) URLs can be fetched: " + url);
        }
        String host = url.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Not a URL with a host: " + url);
        }
        String bare = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        if (allowedHosts.contains(bare.toLowerCase(Locale.ROOT))) return url;
        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(bare);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("Fetching " + url + " failed: unknown host " + bare);
        }
        for (InetAddress address : addresses) {
            if (!isPublic(address)) {
                throw new IllegalArgumentException("Fetching " + url + " is refused: " + bare
                        + " is not a public address. An operator can allow the host in "
                        + "mindconnect.responses.fetch.allowed-hosts");
            }
        }
        return url;
    }

    /** Whether an address is on the public internet, as far as a server may reach out on a caller's behalf. */
    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address) {
            return isPublicV4(bytes);
        }
        if (address instanceof Inet6Address) {
            if ((bytes[0] & 0xfe) == 0xfc) return false;          // fc00::/7 unique local
            if (isZero(bytes, 0, 10) && (bytes[10] & 0xff) == 0xff && (bytes[11] & 0xff) == 0xff
                    || isZero(bytes, 0, 12)) {                     // ::ffff:a.b.c.d, ::a.b.c.d
                return isPublicV4(Arrays.copyOfRange(bytes, 12, 16));
            }
            if ((bytes[0] & 0xff) == 0x00 && (bytes[1] & 0xff) == 0x64 && (bytes[2] & 0xff) == 0xff
                    && (bytes[3] & 0xff) == 0x9b && isZero(bytes, 4, 12)) { // 64:ff9b::/96 NAT64
                return isPublicV4(Arrays.copyOfRange(bytes, 12, 16));
            }
            if ((bytes[0] & 0xff) == 0x20 && (bytes[1] & 0xff) == 0x02) {  // 2002::/16 6to4
                return isPublicV4(Arrays.copyOfRange(bytes, 2, 6));
            }
            return !((bytes[0] & 0xff) == 0x20 && (bytes[1] & 0xff) == 0x01
                    && (bytes[2] & 0xff) == 0x0d && (bytes[3] & 0xff) == 0xb8); // 2001:db8::/32 documentation
        }
        return false;
    }

    private static boolean isPublicV4(byte[] b) {
        int first = b[0] & 0xff;
        int second = b[1] & 0xff;
        return !(first == 0                                      // 0.0.0.0/8
                || first == 10                                   // 10.0.0.0/8
                || first == 127                                  // loopback
                || first == 100 && second >= 64 && second < 128  // 100.64.0.0/10 shared
                || first == 169 && second == 254                 // link-local, cloud metadata
                || first == 172 && second >= 16 && second < 32   // 172.16.0.0/12
                || first == 192 && second == 168                 // 192.168.0.0/16
                || first == 192 && second == 0 && (b[2] & 0xff) == 0 // 192.0.0.0/24
                || first == 198 && (second == 18 || second == 19)    // benchmarking
                || first >= 224);                                // multicast, reserved, broadcast
    }

    private static boolean isZero(byte[] bytes, int from, int to) {
        for (int i = from; i < to; i++) {
            if (bytes[i] != 0) return false;
        }
        return true;
    }

    private HttpResponse<byte[]> send(URI target, String url, long deadline) {
        long left = deadline - System.nanoTime();
        if (left <= 0) throw tooSlow(url);
        HttpRequest request = HttpRequest.newBuilder(target).timeout(Duration.ofNanos(left)).GET().build();
        CompletableFuture<HttpResponse<byte[]>> pending = http.sendAsync(request, info -> new Bounded(url));
        try {
            return pending.get(left, TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            pending.cancel(true);
            throw tooSlow(url);
        } catch (InterruptedException e) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalArgumentException("Fetching " + url + " was interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IllegalArgumentException refused) throw refused;
            if (cause instanceof IOException && cause.getCause() instanceof IllegalArgumentException refused) {
                throw refused;
            }
            throw new IllegalArgumentException("Fetching " + url + " failed: "
                    + (cause == null ? e.getMessage() : cause.getMessage()));
        }
    }

    private static IllegalArgumentException tooSlow(String url) {
        return new IllegalArgumentException("Fetching " + url + " took longer than "
                + TOTAL_TIMEOUT.toSeconds() + " seconds");
    }

    private static URI parse(String url) {
        try {
            return URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Not a URL: " + url);
        }
    }

    private static URI resolve(URI current, String location) {
        try {
            return current.resolve(location);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("A redirect led to '" + location + "', which is not a URL");
        }
    }

    /** Collects a body and gives up as soon as it grows past {@link #MAX_BYTES}. */
    private static final class Bounded implements HttpResponse.BodySubscriber<byte[]> {

        private final String url;
        private final ByteArrayOutputStream body = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;

        Bounded(String url) {
            this.url = url;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return result;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            if (result.isDone()) return;
            for (ByteBuffer buffer : buffers) {
                if (body.size() + (long) buffer.remaining() > MAX_BYTES) {
                    subscription.cancel();
                    result.completeExceptionally(new IllegalArgumentException("The file at " + url
                            + " is larger than " + (MAX_BYTES / (1024 * 1024)) + " MB"));
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                body.writeBytes(chunk);
            }
        }

        @Override
        public void onError(Throwable error) {
            result.completeExceptionally(error);
        }

        @Override
        public void onComplete() {
            result.complete(body.toByteArray());
        }
    }
}
