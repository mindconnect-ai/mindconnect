package ai.mindconnect.agent.admin.branding;

import ai.mindconnect.ui.assets.SuiAssetRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Admin UI branding: serves the static HTML shells (SPA and login) with the branding of the host
 * in the address bar and the asset registry's stylesheets.
 */
@Controller
public class BrandingShellController {

    private static final String HTML = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8";

    private static final java.util.regex.Pattern HEAD_END =
            java.util.regex.Pattern.compile("</head>", java.util.regex.Pattern.CASE_INSENSITIVE);

    private final BrandingProperties branding;
    private final ObjectProvider<SuiAssetRegistry> assets;

    public BrandingShellController(BrandingProperties branding, ObjectProvider<SuiAssetRegistry> assets) {
        this.branding = branding;
        this.assets = assets;
    }

    @GetMapping(value = "/index.html", produces = HTML)
    @ResponseBody
    public ResponseEntity<String> index(HttpServletRequest request) {
        Branding resolved = branding.resolve(request.getServerName());
        return shell("static/index.html", resolved, resolved.documentTitle(),
                assetLinks(request.getContextPath()));
    }

    @GetMapping(value = "/login.html", produces = HTML)
    @ResponseBody
    public ResponseEntity<String> login(HttpServletRequest request) {
        Branding resolved = branding.resolve(request.getServerName());
        return shell("static/login.html", resolved, "Sign in \u2014 " + resolved.title());
    }

    public String render(String classpathLocation, Branding resolved, String documentTitle) {
        ResponseEntity<String> answer = shell(classpathLocation, resolved, documentTitle);
        return answer.getBody();
    }

    private ResponseEntity<String> shell(String classpathLocation, Branding resolved, String documentTitle) {
        return shell(classpathLocation, resolved, documentTitle, "");
    }

    private String assetLinks(String contextPath) {
        SuiAssetRegistry registry = assets == null ? null : assets.getIfAvailable();
        return registry == null ? "" : registry.headTags(contextPath == null ? "" : contextPath);
    }

    static String withHeadLinks(String html, String links) {
        if (links == null || links.isEmpty()) return html;
        java.util.regex.Matcher end = HEAD_END.matcher(html);
        if (!end.find()) return html;
        return html.substring(0, end.start()) + "    " + links + "\n" + html.substring(end.start());
    }

    private ResponseEntity<String> shell(String classpathLocation, Branding resolved, String documentTitle,
                                         String assetLinks) {
        Resource resource = new ClassPathResource(classpathLocation);
        if (!resource.exists()) {
            return ResponseEntity.notFound().build();
        }
        try (var in = resource.getInputStream()) {
            String html = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return ResponseEntity.ok(BrandingHtml.apply(withHeadLinks(html, assetLinks), resolved, documentTitle));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the UI shell " + classpathLocation, e);
        }
    }
}
