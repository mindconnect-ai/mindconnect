package ai.mindconnect.agent.admin.branding;

import ai.mindconnect.ui.assets.SuiAssetRegistry;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Admin UI branding: the HTML documents of the browser side (the SPA shell, the sign-in page, the
 * no-access page) dressed in the branding of the host they are asked under.
 */
public class BrandedDocuments {

    private static final Pattern HEAD_END = Pattern.compile("</head>", Pattern.CASE_INSENSITIVE);

    private final BrandingProperties branding;
    private final SuiAssetRegistry assetRegistry;

    public BrandedDocuments(BrandingProperties branding, SuiAssetRegistry assetRegistry) {
        this.branding = branding;
        this.assetRegistry = assetRegistry;
    }

    public Branding brandOf(String host) {
        return branding.resolve(host);
    }

    public String index(String host) {
        Branding brand = brandOf(host);
        String links = assetRegistry == null ? "" : assetRegistry.headTags("");
        return BrandingHtml.apply(withHeadLinks(read("shell/index.html"), links), brand, brand.documentTitle());
    }

    public String login(String host) {
        Branding brand = brandOf(host);
        return BrandingHtml.apply(read("shell/login.html"), brand, "Sign in — " + brand.title());
    }

    public String noAccess(String host) {
        Branding brand = brandOf(host);
        return BrandingHtml.apply(read("shell/no-access.html"), brand, "No access — " + brand.title());
    }

    static String withHeadLinks(String html, String links) {
        if (links == null || links.isEmpty()) return html;
        Matcher end = HEAD_END.matcher(html);
        if (!end.find()) return html;
        return html.substring(0, end.start()) + "    " + links + "\n" + html.substring(end.start());
    }

    private static String read(String location) {
        try (InputStream in = BrandedDocuments.class.getClassLoader().getResourceAsStream(location)) {
            if (in == null) throw new IllegalStateException("The UI shell " + location + " is not on the classpath");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the UI shell " + location, e);
        }
    }
}
