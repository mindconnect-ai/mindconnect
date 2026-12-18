package ai.mindconnect.agent.tools.web;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Verbatim body links for the model to cite instead of re-deriving URLs from prose.
 */
public final class HtmlLinkExtractor {

    public static final int MAX_LINKS = 50;
    /** The heading the link block starts with, which is where a reader of the text finds it. */
    public static final String HEADING = "\n\n## Links found on this page\n";
    private static final int MAX_TEXT_CHARS = 120;

    private HtmlLinkExtractor() {}

    /** A Markdown block that can be appended to other Markdown directly, or "" without usable links. */
    public static String extract(Document doc) {
        Element root = pickRoot(doc);
        if (root == null) return "";

        // A clone, so the caller's document is not changed.
        Element scoped = root.clone();
        scoped.select("nav, footer, header, aside, script, style, noscript, iframe, form, " +
                      "button, svg").remove();

        Elements anchors = scoped.select("a[href]");
        if (anchors.isEmpty()) return "";

        Map<String, String> linkLines = new LinkedHashMap<>();
        for (Element a : anchors) {
            String href = a.absUrl("href");
            if (href.isEmpty()) href = a.attr("href");
            if (!isUsableHref(href)) continue;

            String text = anchorText(a);
            if (text.isEmpty()) continue;

            String line = "- [" + truncate(text) + "](" + href + ")";
            linkLines.putIfAbsent(href, line);
            if (linkLines.size() >= MAX_LINKS) break;
        }

        if (linkLines.isEmpty()) return "";

        StringBuilder sb = new StringBuilder();
        sb.append(HEADING);
        sb.append("(Verbatim `<a href>` values from the page body. Use these directly when citing links — do not modify them.)\n");
        for (String line : linkLines.values()) {
            sb.append(line).append('\n');
        }
        if (anchors.size() > linkLines.size()) {
            sb.append("\n_…showing ").append(linkLines.size())
              .append(" of ").append(anchors.size()).append(" anchors found._\n");
        }
        return sb.toString();
    }

    private static Element pickRoot(Document doc) {
        Element main = doc.selectFirst("main, article, [role=main]");
        if (main != null) return main;
        return doc.body();
    }

    private static boolean isUsableHref(String href) {
        if (href == null || href.isBlank()) return false;
        String h = href.trim();
        if (h.startsWith("#") || h.startsWith("javascript:") || h.startsWith("mailto:")
                || h.startsWith("tel:") || h.startsWith("data:")) return false;
        // Resolved absolute URLs only — relative leftovers are ambiguous to the LLM.
        try {
            URI u = URI.create(h);
            String scheme = u.getScheme();
            return scheme != null && (scheme.equals("http") || scheme.equals("https"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** An image's alt text is marked {@code (image link)} so the model does not take the URL for an image asset. */
    private static String anchorText(Element a) {
        String txt = a.text().trim();
        if (!txt.isEmpty()) return txt;

        Element img = a.selectFirst("img[alt]");
        if (img != null) {
            String alt = img.attr("alt").trim();
            if (!alt.isEmpty()) return "(image link) " + alt;
        }
        String title = a.attr("title").trim();
        if (!title.isEmpty()) return title;
        return "";
    }

    private static String truncate(String text) {
        String single = text.replaceAll("\\s+", " ");
        if (single.length() > MAX_TEXT_CHARS) {
            return single.substring(0, MAX_TEXT_CHARS - 1) + "…";
        }
        return single;
    }

    /** Convenience for tests. */
    public static List<String> extractAsList(Document doc) {
        String block = extract(doc);
        if (block.isEmpty()) return List.of();
        List<String> out = new ArrayList<>();
        for (String line : block.split("\n")) {
            if (line.startsWith("- [")) out.add(line);
        }
        return out;
    }
}
