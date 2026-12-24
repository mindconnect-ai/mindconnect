package ai.mindconnect.shell.starter;

import ai.mindconnect.shell.frame.ShellBranding;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * The page a browser nobody is signed in with lands on. Signing in takes a click here, so a sign-in the
 * provider keeps refusing ends on this page with a note, not in a loop of redirects.
 */
@RestController
class ShellSignInController {

    static final String PATH = "/shell/sign-in";
    static final String FAILED = PATH + "?error=sign-in";

    private final ShellBranding branding;
    private final Map<String, String> providerNameById;

    ShellSignInController(ShellBranding branding, Map<String, String> providerNameById) {
        this.branding = branding;
        this.providerNameById = Map.copyOf(providerNameById);
    }

    @GetMapping(value = PATH, produces = MediaType.TEXT_HTML_VALUE)
    String page(@RequestParam(name = "error", required = false) String error) {
        String title = HtmlUtils.htmlEscape(branding.title());
        String logo = branding.logo() == null ? ""
                : "<img class=\"logo\" alt=\"\" src=\"" + HtmlUtils.htmlEscape(branding.logo()) + "\">";
        String note = error == null ? ""
                : "<p class=\"note\" role=\"alert\">Signing in did not work. Please try again.</p>";
        String providers = providerNameById.entrySet().stream()
                .map(provider -> "<a class=\"provider\" href=\"" + SignInEntryPoint.AUTHORIZATION
                        + HtmlUtils.htmlEscape(provider.getKey()) + "\">Sign in with "
                        + HtmlUtils.htmlEscape(provider.getValue()) + "</a>")
                .collect(Collectors.joining("\n"));
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>%s</title>
                <style>
                body { margin: 0; min-height: 100vh; display: grid; place-items: center; font-family: system-ui, sans-serif;
                       background: #f4f5f7; color: #1f2430; }
                main { background: #fff; border-radius: 12px; padding: 2.5rem 3rem; text-align: center;
                       box-shadow: 0 6px 24px rgba(0, 0, 0, .08); }
                .logo { max-height: 56px; max-width: 220px; }
                h1 { font-size: 1.25rem; margin: 1rem 0 1.5rem; }
                .provider { display: block; margin-top: .5rem; padding: .7rem 1.5rem; border-radius: 8px;
                            background: #2f5bea; color: #fff; text-decoration: none; }
                .note { color: #b3261e; }
                </style>
                </head>
                <body>
                <main>
                %s
                <h1>%s</h1>
                %s
                %s
                </main>
                </body>
                </html>
                """.formatted(title, logo, title, note, providers);
    }
}
