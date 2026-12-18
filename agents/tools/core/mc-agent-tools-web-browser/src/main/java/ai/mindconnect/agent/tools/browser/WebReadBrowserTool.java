package ai.mindconnect.agent.tools.browser;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tools.web.HtmlLinkExtractor;
import ai.mindconnect.agent.tools.web.HtmlToMarkdown;
import ai.mindconnect.agent.tools.web.RelevantExcerpts;
import ai.mindconnect.agent.tools.web.WebAddressPolicy;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitUntilState;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Browser-rendered counterpart to {@code web_read}, for sites whose static HTML
 * is only a JavaScript loading shell: the page rendered in headless Chromium,
 * as Markdown.
 */
public class WebReadBrowserTool implements Tool {

    public static final String NAME = "web_read_browser";

    private static final Logger log = LoggerFactory.getLogger(WebReadBrowserTool.class);

    private static final int BODY_CHAR_LIMIT = 20_000;
    /** For {@code DOMCONTENTLOADED}: the initial HTML and first JS pass, the minimum needed. */
    private static final double NAV_TIMEOUT_MS = 20_000;
    /** Best-effort wait for the page to fetch its data; what is there then is taken. */
    private static final double SETTLE_TIMEOUT_MS = 8_000;
    /** The most redirects one navigation follows, as a browser would give up too. */
    private static final int MAX_REDIRECTS = 10;

    /** Whether loopback, private and link-local addresses may be read; see {@link WebAddressPolicy}. */
    private final boolean internalAddresses;

    public WebReadBrowserTool(boolean internalAddresses) {
        this.internalAddresses = internalAddresses;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(NAME, "Fetches a URL via a headless browser (JavaScript executed) and returns the rendered "
             + "page as Markdown with inline `[text](url)` links. Use this when web_read returns an "
             + "empty body, a cookie banner, or only the SPA loading shell. Much slower than web_read "
             + "(1-5 seconds per call) — always try web_read first.\n"
             + "Pass the same `query` you gave web_read: only the passages bearing on it are "
             + "returned, so a long page cannot flood the context.", Map.of(
                "type", "object",
                "properties", Map.of(
                        "url", Map.of(
                                "type", "string",
                                "description", "The fully-qualified URL to load."
                        ),
                        "query", Map.of(
                                "type", "string",
                                "description", "What you want to find on this page, in a few "
                                        + "words. Only the matching passages are returned. Omit "
                                        + "only when you genuinely need the whole page."
                        ),
                        "create_link_list", Map.of(
                                "type", "boolean",
                                "default", false,
                                "description", "Leave unset (false) for normal reading — "
                                        + "the inline `[text](url)` Markdown links in the rendered "
                                        + "body are sufficient for citing. Only set true when the "
                                        + "caller explicitly needs a verbatim machine-readable list "
                                        + "of every `<a href>` on the page (e.g. crawling all items "
                                        + "from a listing page)."
                        )
                ),
                "required", new String[]{"url"}
        ));
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(execute(call.arguments()));
    }

    public String execute(Map<String, Object> arguments) {
        String url = (String) arguments.get("url");
        if (url == null || url.isBlank()) return "Error: url is required";
        // createLinkList is the name of before 0.9.0, still in agent files and workflow steps.
        boolean createLinkList = Boolean.TRUE.equals(
                arguments.getOrDefault("create_link_list", arguments.get("createLinkList")));
        String query = arguments.get("query") instanceof String q && !q.isBlank() ? q : null;

        log.info("web_read_browser url={} query={} createLinkList={}", url, query, createLinkList);
        if (!internalAddresses) {
            Optional<String> refusal = WebAddressPolicy.refusal(url);
            if (refusal.isPresent()) {
                log.warn("web_read_browser refused {}: internal address or scheme", url);
                return refusal.get();
            }
        }
        long t0 = System.currentTimeMillis();
        Browser browser = PlaywrightSharedBrowser.browser();
        // Fresh context per call: isolated cookies, no leak between requests.
        try (BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                .setUserAgent("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
                        + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                .setLocale("de-CH")
                .setTimezoneId("Europe/Zurich")
                .setViewportSize(1280, 800));
             Page page = newStealthPage(context)) {

            AtomicReference<String> refused = new AtomicReference<>();
            blockJunkResources(page, refused);

            page.setDefaultTimeout(NAV_TIMEOUT_MS);
            // Not `load`: on bloated sites trackers and images keep loading past any timeout.
            try {
                page.navigate(url, new Page.NavigateOptions()
                        .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                        .setTimeout(NAV_TIMEOUT_MS));
            } catch (Exception navEx) {
                if (refused.get() != null) {
                    log.warn("web_read_browser refused a hop of {}: {}", url, refused.get());
                    return refused.get();
                }
                long durMs = System.currentTimeMillis() - t0;
                log.warn("web_read_browser DCL failed for {} after {} ms: {}",
                        url, durMs, navEx.getMessage());
                return "Error reading page (browser, navigation timeout): " + navEx.getMessage();
            }

            try {
                page.waitForLoadState(LoadState.NETWORKIDLE,
                        new Page.WaitForLoadStateOptions().setTimeout(SETTLE_TIMEOUT_MS));
            } catch (Exception ignore) {
                log.debug("networkidle timeout for {} — proceeding with current DOM", url);
            }

            String title = page.title();
            Document doc = parseRendered(page);
            String bodyMarkdown = doc == null ? "" : reduce(HtmlToMarkdown.convert(doc), query);

            long durMs = System.currentTimeMillis() - t0;
            // Anti-bot pages answer 200; flag them so the caller tries another URL.
            String blockReason = detectBotBlock(title, bodyMarkdown);
            if (blockReason != null) {
                log.info("web_read_browser {} → BLOCKED ({}) in {} ms", url, blockReason, durMs);
                return "BLOCKED: " + blockReason + " for " + url + "\n"
                     + "Hint: try a different URL or a different site — repeated retries with the same URL will keep failing.";
            }
            String linkList = createLinkList && doc != null ? HtmlLinkExtractor.extract(doc) : "";
            log.info("web_read_browser {} → {} chars body, {} ms",
                    url, bodyMarkdown.length(), durMs);
            return format(url, title, bodyMarkdown, linkList);
        } catch (Exception e) {
            long durMs = System.currentTimeMillis() - t0;
            log.warn("web_read_browser failed for {} after {} ms: {}", url, durMs, e.getMessage());
            return "Error reading page (browser): " + e.getMessage();
        }
    }

    /**
     * Blocks what brings no text but keeps a page loading for tens of seconds:
     * images, media, fonts, stylesheets and tracker hosts. Scripts and fetches
     * stay, since the page needs them to fill in its text.
     */
    private void blockJunkResources(Page page, AtomicReference<String> refused) {
        page.route("**/*", route -> {
            String type = route.request().resourceType();
            if ("image".equals(type) || "media".equals(type)
                    || "font".equals(type) || "stylesheet".equals(type)) {
                route.abort();
                return;
            }
            String url = route.request().url();
            if (isTrackerHost(url)) {
                route.abort();
                return;
            }
            if (internalAddresses) {
                route.resume();
                return;
            }
            boolean navigation = route.request().isNavigationRequest();
            Optional<String> refusal = WebAddressPolicy.refusal(url);
            if (refusal.isPresent()) {
                if (navigation) refused.compareAndSet(null, refusal.get());
                route.abort("blockedbyclient");
            } else if (navigation) {
                navigateChecked(route, refused);
            } else {
                route.resume();
            }
        });
    }

    /**
     * Follows a navigation's redirects here, each target checked before it is asked for: a route
     * handler does not see the browser's own redirects, so a public page answering 302 to an internal
     * address would get through. The response is handed over as it came; after a redirect the browser
     * is sent to the checked target itself, so the page keeps its real address.
     */
    private static void navigateChecked(Route route, AtomicReference<String> refused) {
        String original = route.request().url();
        String current = original;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            APIResponse response = route.fetch(new Route.FetchOptions().setUrl(current).setMaxRedirects(0));
            String location = response.headers().get("location");
            if (response.status() < 300 || response.status() >= 400 || location == null) {
                if (current.equals(original)) {
                    route.fulfill(new Route.FulfillOptions().setResponse(response));
                } else {
                    route.fulfill(new Route.FulfillOptions().setStatus(302).setHeaders(Map.of("Location", current)));
                }
                return;
            }
            response.dispose();
            try {
                current = URI.create(current).resolve(location.strip()).toString();
            } catch (IllegalArgumentException e) {
                route.abort("failed");
                return;
            }
            Optional<String> refusal = WebAddressPolicy.refusal(current);
            if (refusal.isPresent()) {
                refused.compareAndSet(null, refusal.get());
                route.abort("blockedbyclient");
                return;
            }
        }
        route.abort("failed");
    }

    /** The chronic offenders only, not an exhaustive list. */
    private static boolean isTrackerHost(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.ROOT);
        return u.contains("google-analytics.com")
            || u.contains("googletagmanager.com")
            || u.contains("googletagservices.com")
            || u.contains("doubleclick.net")
            || u.contains("googlesyndication.com")
            || u.contains("facebook.net") || u.contains("facebook.com/tr")
            || u.contains("connect.facebook.net")
            || u.contains("hotjar.com") || u.contains("hotjar.io")
            || u.contains("mouseflow.com")
            || u.contains("optimizely.com")
            || u.contains("segment.io") || u.contains("segment.com")
            || u.contains("mixpanel.com")
            || u.contains("amplitude.com")
            || u.contains("newrelic.com") || u.contains("nr-data.net")
            || u.contains("datadoghq.com") || u.contains("datadoghq-browser-agent")
            || u.contains("sentry.io") || u.contains("sentry-cdn")
            || u.contains("onetrust.com") || u.contains("cookielaw.org")
            || u.contains("trustarc.com")
            || u.contains("usercentrics.eu")
            || u.contains("tealium.com") || u.contains("tealiumiq.com")
            || u.contains("adobedtm.com") || u.contains("adobe.com/b/ss")
            || u.contains("demdex.net") || u.contains("omtrdc.net")
            || u.contains("criteo.com") || u.contains("criteo.net")
            || u.contains("taboola.com") || u.contains("outbrain.com")
            || u.contains("bing.com/bat") || u.contains("clarity.ms")
            || u.contains("linkedin.com/li") || u.contains("ads.linkedin.com")
            || u.contains("pinterest.com/ct") || u.contains("ct.pinterest")
            || u.contains("tiktok.com/i18n/pixel") || u.contains("analytics.tiktok");
    }

    /** The {@link StealthScript} runs before any page script sees the navigator object. */
    private static Page newStealthPage(BrowserContext context) {
        context.addInitScript(StealthScript.SOURCE);
        return context.newPage();
    }

    /** A short reason when the page is a known anti-bot interstitial; {@code null} for real content. */
    private static String detectBotBlock(String title, String body) {
        String t = title == null ? "" : title.toLowerCase(Locale.ROOT);
        String b = body == null ? "" : body.toLowerCase(Locale.ROOT);
        // Interstitials are short; only small payloads are checked for signatures.
        if (b.length() > 1500) return null;
        if (t.contains("bot or not")) return "site asked 'Bot or Not?' (Akamai)";
        if (t.contains("just a moment")) return "Cloudflare 'Just a moment...' challenge";
        if (t.contains("access denied")) return "access denied";
        if (b.contains("verify you are human")) return "human verification prompt";
        if (b.contains("cloudflare") && b.contains("challenge")) return "Cloudflare challenge";
        if (b.contains("show us your human side")) return "Akamai 'show us your human side'";
        if (b.contains("attention required") && b.contains("cloudflare")) return "Cloudflare attention-required";
        if (b.contains("enable javascript") && b.contains("continue")) return "JS-gate / cookie-wall";
        return null;
    }

    /** The rendered HTML as a Jsoup document; {@code null} on any failure. */
    private static Document parseRendered(Page page) {
        try {
            String html = page.content();
            if (html == null || html.isEmpty()) return null;
            return Jsoup.parse(html, page.url());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Cuts the rendered page down: by relevance when the caller said what it is
     * after, by position otherwise. Bot detection runs on the result, so the
     * reduction has to keep enough text for {@link #detectBotBlock} to judge —
     * which it does: an interstitial is short enough to survive either path.
     */
    private static String reduce(String markdown, String query) {
        if (query == null || query.isBlank()) return cap(markdown);
        return RelevantExcerpts.select(markdown, query);
    }

    private static String cap(String s) {
        if (s == null) return "";
        if (s.length() <= BODY_CHAR_LIMIT) return s;
        return s.substring(0, BODY_CHAR_LIMIT)
             + "\n…\n[truncated at " + BODY_CHAR_LIMIT + " chars]";
    }

    /**
     * Inline-link Markdown ({@code [text](url)}) in the body is the default
     * link surface — a trailing footer block of raw URLs is only appended
     * when the caller opted in via {@code create_link_list=true} (passed
     * down as a non-empty {@code linkList} string here).
     */
    private static String format(String url, String title, String bodyMarkdown, String linkList) {
        StringBuilder sb = new StringBuilder();
        sb.append("URL: ").append(url).append('\n');
        if (title != null && !title.isEmpty()) sb.append("Title: ").append(title).append('\n');
        sb.append('\n').append(bodyMarkdown).append('\n');
        if (linkList != null && !linkList.isEmpty()) sb.append(linkList);
        return sb.toString();
    }
}
