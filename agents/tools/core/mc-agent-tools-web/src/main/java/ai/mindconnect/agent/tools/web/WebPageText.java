package ai.mindconnect.agent.tools.web;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

/**
 * What {@code web_read} answers with for a page: the URL, for an HTML page its title and its
 * body as Markdown, cut down to size — by relevance when a query is given, by position
 * otherwise. The query path has the smaller budget on purpose: selected passages carry far
 * more answer per character than a prefix does, and a head-truncated page drops whatever sits
 * in its last third — often exactly the figure the caller asked for.
 */
public final class WebPageText {

    public static final int MAX_CHARS = 20_000;

    private WebPageText() {
    }

    /**
     * An HTML page. Inline {@code [text](url)} links in the body already give the agent
     * everything it needs to drill into specifics, so a trailing block of raw URLs
     * ({@link HtmlLinkExtractor}) is added only with {@code createLinkList} — for a caller that
     * needs a verbatim list, to cite or to follow links mechanically.
     */
    public static String ofHtml(String url, String html, boolean createLinkList, String query) {
        Document doc = Jsoup.parse(html, url);
        String head = "URL: " + url + "\nTitle: " + doc.title() + "\n\n" + reduce(HtmlToMarkdown.convert(doc), query);
        if (!createLinkList) return head;
        String linkBlock = HtmlLinkExtractor.extract(doc);
        return linkBlock.isEmpty() ? head : head + linkBlock;
    }

    /** A page that is not HTML, already turned into text. */
    public static String ofText(String url, String text, String query) {
        return "URL: " + url + "\n\n" + reduce(text, query);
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
