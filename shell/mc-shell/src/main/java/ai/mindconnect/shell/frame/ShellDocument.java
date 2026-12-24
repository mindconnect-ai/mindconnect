package ai.mindconnect.shell.frame;

/**
 * The HTML document a browser loads for any address of the shell: it starts the renderer, which then asks for the
 * screen in the address bar, or for {@code home} at the root.
 */
final class ShellDocument {

    private static final String TEMPLATE = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <title>%s</title>
              <link rel="stylesheet" href="/sui/sui.css">
              <link rel="stylesheet" href="/shell/shell.css">
            </head>
            <body>
              <div id="app"></div>
              <script type="module">
                import { SuiRenderer, installDefaultHandlers } from "/sui/renderer.js";
                import { SuiEventBus } from "/sui/eventbus.js";

                // Signing out leaves the page: the answer is a redirect to another origin, which a fetch cannot follow.
                document.addEventListener("click", (event) => {
                  const link = event.target instanceof Element ? event.target.closest('a[href="%s"]') : null;
                  if (!link) return;
                  event.preventDefault();
                  event.stopImmediatePropagation();
                  window.location.assign(link.getAttribute("href"));
                }, true);

                const host = document.getElementById("app");
                const bus = new SuiEventBus(installDefaultHandlers(new SuiRenderer().attach(host)), host);
                const path = window.location.pathname + window.location.search;
                bus.start(path === "/" ? "%s" : path);
              </script>
            </body>
            </html>
            """;

    private final String html;

    ShellDocument(ShellBranding branding, String home) {
        this.html = TEMPLATE.formatted(escaped(branding.title()), Shell.SIGN_OUT, home);
    }

    String html() {
        return html;
    }

    private static String escaped(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
