package ai.mindconnect.webscraper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
public class HtmlCleaner {

    public static String cleanHtml(String htmlContent) {
        Document document = Jsoup.parse(htmlContent);

        document.getAllElements().forEach(element -> {
            if (element.nodeName().equals("#comment")) {
                element.remove();
            }
        });

        document.select("script, style, meta, link, nav, aside, footer, iframe").forEach(Element::remove);

        for (Element element : document.getAllElements()) {
            element.clearAttributes();
        }
        String text = document.wholeText().replaceAll("\\s+", " ").trim();

        return text;
    }

    public static String extractTextOnlyFromHtml(String htmlContent) {
        Document document = Jsoup.parse(htmlContent);

        StringBuilder textContent = new StringBuilder();

        for (Element element : document.body().select("*")) {
            if (isBlockLevelElement(element)) {
                String text = element.ownText().trim();
                if (!text.isEmpty()) {
                    textContent.append(text).append("\n\n");
                }
            }
        }

        return textContent.toString().trim();
    }

    private static boolean isBlockLevelElement(Element element) {
        String tagName = element.tagName();
        return tagName.matches("p|div|h1|h2|h3|h4|h5|h6|li|ul|ol|blockquote|pre");
    }
}
