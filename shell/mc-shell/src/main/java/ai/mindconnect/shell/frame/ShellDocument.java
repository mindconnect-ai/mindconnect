package ai.mindconnect.shell.frame;

import ai.mindconnect.shell.contribution.ShellModule;

import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The HTML document a browser loads for any address of the shell: it carries what the modules' screens need in a
 * document and starts the renderer, which then asks for the screen in the address bar, or for {@code home} at the
 * root.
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
            %s  <link rel="stylesheet" href="/shell/shell.css">
            </head>
            <body>
              <div id="main"></div>
              <script>
                // Signing out leaves the page: the answer is a redirect to another origin, which a fetch cannot follow.
                document.addEventListener("click", (event) => {
                  const link = event.target instanceof Element ? event.target.closest('a[href="%s"]') : null;
                  if (!link) return;
                  event.preventDefault();
                  event.stopImmediatePropagation();
                  window.location.assign(link.getAttribute("href"));
                }, true);
              </script>
            %s%s</body>
            </html>
            """;

    private static final String OWN_START = """
              <script type="module">
                import { SuiRenderer, installDefaultHandlers } from "/sui/renderer.js";
                import { SuiEventBus } from "/sui/eventbus.js";

                const host = document.getElementById("main");
                const bus = new SuiEventBus(installDefaultHandlers(new SuiRenderer().attach(host)), host);
                const path = window.location.pathname + window.location.search;
                bus.start(path === "/" ? "%s" : path);
              </script>
            """;

    private final String html;

    ShellDocument(ShellHost host, List<ShellModule> modules, String home) {
        String start = host.bootModule()
                .map(module -> "  <script type=\"module\" src=\"%s\"></script>\n".formatted(escaped(module)))
                .orElseGet(() -> OWN_START.formatted(home));
        this.html = TEMPLATE.formatted(escaped(host.branding().title()),
                tags(modules, ShellModule::stylesheets, "  <link rel=\"stylesheet\" href=\"%s\">\n"), Shell.SIGN_OUT,
                start, tags(modules, ShellModule::scripts, "  <script src=\"%s\" defer></script>\n"));
    }

    String html() {
        return html;
    }

    private static String tags(List<ShellModule> modules, Function<ShellModule, List<String>> addresses,
                               String tag) {
        return modules.stream().flatMap(module -> addresses.apply(module).stream()).distinct()
                .map(address -> tag.formatted(escaped(address))).collect(Collectors.joining());
    }

    private static String escaped(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
