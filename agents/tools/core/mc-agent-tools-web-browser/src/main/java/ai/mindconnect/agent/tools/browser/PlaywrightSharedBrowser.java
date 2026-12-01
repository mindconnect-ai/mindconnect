package ai.mindconnect.agent.tools.browser;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * One headless Chromium per JVM ({@link Playwright} and {@link Browser}), started
 * on first use so apps that never call the tool pay nothing.
 */
public final class PlaywrightSharedBrowser {

    private static final Logger log = LoggerFactory.getLogger(PlaywrightSharedBrowser.class);

    private PlaywrightSharedBrowser() {}

    private static volatile Playwright playwright;
    private static volatile Browser browser;

    public static Browser browser() {
        Browser local = browser;
        if (local != null) return local;
        synchronized (PlaywrightSharedBrowser.class) {
            if (browser != null) return browser;
            log.info("Starting Playwright + Chromium (first use)…");
            long t0 = System.currentTimeMillis();
            playwright = Playwright.create();
            // --disable-gpu and --no-sandbox keep the launch viable inside locked-down containers.
            browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                    .setHeadless(true)
                    .setArgs(List.of(
                            "--disable-gpu",
                            "--no-sandbox",
                            "--disable-dev-shm-usage")));
            Runtime.getRuntime().addShutdownHook(new Thread(PlaywrightSharedBrowser::close,
                    "playwright-shutdown"));
            log.info("Playwright + Chromium ready in {} ms", System.currentTimeMillis() - t0);
            return browser;
        }
    }

    private static synchronized void close() {
        try {
            if (browser != null) browser.close();
        } catch (Exception e) {
            log.warn("Browser close failed: {}", e.getMessage());
        }
        try {
            if (playwright != null) playwright.close();
        } catch (Exception e) {
            log.warn("Playwright close failed: {}", e.getMessage());
        }
        browser = null;
        playwright = null;
    }
}
