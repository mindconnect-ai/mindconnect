package ai.mindconnect.agent.admin.branding;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Admin UI and chat shell branding: applies a resolved branding to the static HTML shells
 * (index.html, login.html) by text replacement on the way out.
 */
public final class BrandingHtml {

    public static final String THEME_ATTRIBUTE = "data-default-theme";
    public static final String PICKER_ATTRIBUTE = "data-theme-picker";

    private static final Pattern FIRST_TITLE_NON_GREEDY = Pattern.compile("<title>.*?</title>", Pattern.DOTALL);
    private static final Pattern LOGIN_PAGE_HEADING =
            Pattern.compile("(<h1\\s+id=\"brand-title\"[^>]*>).*?(</h1>)", Pattern.DOTALL);
    private static final Pattern HTML_OPEN = Pattern.compile("<html\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEAD_END = Pattern.compile("</head>", Pattern.CASE_INSENSITIVE);

    private BrandingHtml() {
    }

    public static String apply(String html, Branding branding) {
        return apply(html, branding, branding.documentTitle());
    }

    public static String apply(String html, Branding branding, String documentTitle) {
        String out = replaceFirst(FIRST_TITLE_NON_GREEDY, html,
                quotedAroundLiveGroupReferences("<title>" + escapeText(documentTitle) + "</title>"));
        out = setOnHtmlElement(out, THEME_ATTRIBUTE, branding.theme());
        out = setOnHtmlElement(out, PICKER_ATTRIBUTE, branding.pickerAttribute());
        out = replaceFirst(LOGIN_PAGE_HEADING, out, "$1" + quotedAroundLiveGroupReferences(escapeText(branding.title())) + "$2");
        return insertIntoHead(out, headLinks(branding));
    }

    static String headLinks(Branding branding) {
        StringBuilder head = new StringBuilder();
        if (branding.favicon() != null) {
            head.append("    <link rel=\"icon\" href=\"").append(escapeAttribute(branding.favicon())).append("\">\n");
        }
        for (String stylesheet : branding.stylesheets()) {
            head.append("    <link rel=\"stylesheet\" href=\"").append(escapeAttribute(stylesheet)).append("\">\n");
        }
        if (head.isEmpty()) {
            return "";
        }
        return "    <!-- Branding (mindconnect.branding): last in <head>, so these win. -->\n" + head;
    }

    static String setOnHtmlElement(String html, String name, String value) {
        Matcher open = HTML_OPEN.matcher(html);
        if (!open.find()) return html;
        String tag = open.group();
        String attribute = name + "=\"" + escapeAttribute(value == null ? "" : value) + "\"";
        Pattern existing = Pattern.compile("\\s" + Pattern.quote(name) + "=\"[^\"]*\"");
        Matcher inTag = existing.matcher(tag);
        String replaced = inTag.find()
                ? inTag.replaceFirst(quotedAroundLiveGroupReferences(" " + attribute))
                : tag.substring(0, tag.length() - 1).stripTrailing() + " " + attribute + ">";
        return html.substring(0, open.start()) + replaced + html.substring(open.end());
    }

    private static String insertIntoHead(String html, String snippet) {
        if (snippet.isEmpty()) {
            return html;
        }
        Matcher end = HEAD_END.matcher(html);
        if (!end.find()) {
            return html;
        }
        return html.substring(0, end.start()) + snippet + html.substring(end.start());
    }

    private static String replaceFirst(Pattern pattern, String html, String replacement) {
        Matcher matcher = pattern.matcher(html);
        return matcher.find() ? matcher.replaceFirst(replacement) : html;
    }

    private static String quotedAroundLiveGroupReferences(String value) {
        return Matcher.quoteReplacement(value);
    }

    private static String escapeText(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String escapeAttribute(String value) {
        return escapeText(value).replace("\"", "&quot;");
    }
}
