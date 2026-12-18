package ai.mindconnect.agent.tools.web;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Optional;

/**
 * Which addresses the web tools may read: public http and https pages only. The URL comes from the
 * model, and the model takes it from whatever it read — a page or a mail can name
 * {@code http://169.254.169.254/} (the cloud's metadata with its credentials), the database's admin
 * port or a {@code file:} path, and the answer would land in the conversation. Refused are loopback,
 * private networks (RFC 1918 and IPv6 unique-local), link-local, the any-address and multicast;
 * {@link WebReadToolFactory#INTERNAL_ADDRESSES} lets an operator allow them.
 */
public final class WebAddressPolicy {

    private WebAddressPolicy() {
    }

    /**
     * Why {@code url} may not be read, or empty where it may: a scheme other than http and https, or
     * a host that resolves to an internal address. A host that does not resolve is left to the fetch,
     * which fails on it with its own message.
     */
    public static Optional<String> refusal(String url) {
        URI uri;
        try {
            uri = URI.create(url.strip());
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return Optional.of("Error: only http and https URLs can be read, not " + url + ".");
        }
        String host = uri.getHost();
        if (host == null) {
            return Optional.empty();
        }
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (isInternal(address)) {
                    return Optional.of(refusal(url, address));
                }
            }
        } catch (UnknownHostException e) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    /** The refusal for {@code url} reached at {@code address}, for a check at the connection. */
    public static String refusal(String url, InetAddress address) {
        return "Error: " + url + " leads to " + address.getHostAddress() + ", an internal address (loopback, "
                + "private network or link-local, such as a cloud's metadata service). The web tools read "
                + "public pages only; do not retry it under another name. Use a different source.";
    }

    public static boolean isInternal(InetAddress address) {
        byte[] bytes = address.getAddress();
        boolean uniqueLocal = bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
        return address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                || address.isAnyLocalAddress() || address.isMulticastAddress() || uniqueLocal;
    }
}
