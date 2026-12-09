package ai.mindconnect.agent.tools.web;

/**
 * What {@code web_read} answers with for a page, whatever its type: the URL and the page's
 * Markdown, cut down to size — by relevance when a query is given, by position otherwise. The
 * query path has the smaller budget on purpose: selected passages carry far more answer per
 * character than a prefix does, and a head-truncated page drops whatever sits in its last third
 * — often exactly the figure the caller asked for. A link list a reader appended (after
 * {@link HtmlLinkExtractor#HEADING}) is kept out of the cut and shown only when asked for.
 */
public final class WebPageText {

    public static final int MAX_CHARS = 20_000;

    private WebPageText() {
    }

    /** The answer for the page at {@code url} that a reader turned into {@code markdown}. */
    public static String of(String url, String markdown, boolean createLinkList, String query) {
        int links = markdown.indexOf(HtmlLinkExtractor.HEADING);
        String body = links < 0 ? markdown : markdown.substring(0, links);
        String answer = "URL: " + url + "\n\n" + reduce(body, query);
        return createLinkList && links >= 0 ? answer + markdown.substring(links) : answer;
    }

    public static String truncate(String text) {
        return truncate(text, MAX_CHARS);
    }

    public static String truncate(String text, int limit) {
        if (text.length() > limit) {
            return text.substring(0, limit) + "\n\n[truncated after " + limit + " chars]";
        }
        return text;
    }

    private static String reduce(String text, String query) {
        if (query == null || query.isBlank()) return truncate(text);
        return RelevantExcerpts.select(text, query);
    }
}
