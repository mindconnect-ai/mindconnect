package ai.mindconnect.agent.admin.branding;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import lombok.Getter;
import lombok.Setter;

/**
 * Admin UI branding: one look (top level or a switch entry) with title, logo, tab, theme,
 * stylesheets and picker; unset inherits, empty means none.
 */
@Getter
@Setter
public class BrandingVariant {

    private String urlPattern;

    private String title;
    private String documentTitle;
    private String logo;
    private String logoHref;
    private String favicon;
    private String theme;
    private List<String> stylesheets = new ArrayList<>();
    private StylePicker stylePicker = new StylePicker();

    private BrandingNamespace namespace;

    public void setStylesheets(List<String> stylesheets) {
        this.stylesheets = stylesheets == null ? new ArrayList<>() : stylesheets;
    }

    public void setStylesheet(String stylesheet) {
        this.stylesheets = stylesheet == null || stylesheet.isBlank()
                ? new ArrayList<>() : new ArrayList<>(List.of(stylesheet));
    }

    public void setStylePicker(StylePicker stylePicker) {
        this.stylePicker = stylePicker == null ? new StylePicker() : stylePicker;
    }

    public List<String> stylesheetUrls() {
        return stylesheets.stream().filter(BrandingVariant::isSet).map(String::trim).toList();
    }

    public boolean matchesHost(String host) {
        return isSet(urlPattern) && isSet(host) && hostPattern(urlPattern.trim()).matcher(host.trim()).matches();
    }

    private static Pattern hostPattern(String glob) {
        StringBuilder regex = new StringBuilder();
        int from = 0;
        for (int star = glob.indexOf('*'); star >= 0; star = glob.indexOf('*', from)) {
            if (star > from) regex.append(Pattern.quote(glob.substring(from, star)));
            regex.append(".*");
            from = star + 1;
        }
        if (from < glob.length()) regex.append(Pattern.quote(glob.substring(from)));
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE);
    }

    static boolean isSet(String value) {
        return value != null && !value.isBlank();
    }

    static String normalizeHost(String host) {
        if (!isSet(host)) return null;
        String out = host.trim().toLowerCase(Locale.ROOT);
        int colon = out.lastIndexOf(':');
        if (colon > 0 && out.indexOf(':') == colon) out = out.substring(0, colon);
        return out;
    }
}
