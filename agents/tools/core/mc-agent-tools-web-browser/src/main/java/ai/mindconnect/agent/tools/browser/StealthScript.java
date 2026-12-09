package ai.mindconnect.agent.tools.browser;

/**
 * Init-script that masks the most common headless-Chromium tell-tales
 * before any page JavaScript runs. Injected via
 * {@link com.microsoft.playwright.BrowserContext#addInitScript(String)}
 * so it executes on every navigation (including iframes) in the context.
 *
 * <p>The few "puppeteer-extra-plugin-stealth" overrides that matter against
 * default-config bot detectors; aggressive setups still block, and then
 * {@link WebReadBrowserTool} answers with a "BLOCKED:" result.
 */
final class StealthScript {

    private StealthScript() {}

    static final String SOURCE = """
            // ── navigator.webdriver: must look undefined ─────────────────────
            Object.defineProperty(Navigator.prototype, 'webdriver', {
              get: () => undefined,
              configurable: true
            });

            // ── navigator.plugins: synthesise a plausible list ───────────────
            (() => {
              const fake = [
                { name: 'PDF Viewer', filename: 'internal-pdf-viewer', description: '' },
                { name: 'Chrome PDF Viewer', filename: 'internal-pdf-viewer', description: '' },
                { name: 'Chromium PDF Viewer', filename: 'internal-pdf-viewer', description: '' }
              ];
              const arr = Object.create(PluginArray.prototype);
              fake.forEach((p, i) => { arr[i] = p; arr[p.name] = p; });
              Object.defineProperty(arr, 'length', { get: () => fake.length });
              Object.defineProperty(Navigator.prototype, 'plugins', {
                get: () => arr, configurable: true
              });
            })();

            // ── navigator.languages: realistic list ──────────────────────────
            Object.defineProperty(Navigator.prototype, 'languages', {
              get: () => ['de-CH', 'de', 'en'],
              configurable: true
            });

            // ── window.chrome: minimal stub ──────────────────────────────────
            if (!window.chrome) {
              window.chrome = {
                runtime: {},
                loadTimes: () => ({}),
                csi: () => ({}),
                app: { isInstalled: false }
              };
            }

            // ── WebGL vendor / renderer ──────────────────────────────────────
            (() => {
              const orig = WebGLRenderingContext.prototype.getParameter;
              WebGLRenderingContext.prototype.getParameter = function (p) {
                // UNMASKED_VENDOR_WEBGL and UNMASKED_RENDERER_WEBGL
                if (p === 37445) return 'Intel Inc.';
                if (p === 37446) return 'Intel Iris OpenGL Engine';
                return orig.call(this, p);
              };
            })();

            // ── permissions API: notifications should report 'prompt' ────────
            (() => {
              const origQuery = navigator.permissions && navigator.permissions.query;
              if (!origQuery) return;
              navigator.permissions.query = (parameters) => {
                if (parameters && parameters.name === 'notifications') {
                  return Promise.resolve({ state: 'prompt', onchange: null });
                }
                return origQuery.call(navigator.permissions, parameters);
              };
            })();
            """;
}
