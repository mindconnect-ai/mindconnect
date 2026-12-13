package ai.mindconnect.agent.browsertest;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.assertions.PlaywrightAssertions;

/**
 * Headless Chromium for the browser smoke tests: one browser for the whole run, a fresh context and page
 * for every test, a screenshot into {@code target/browser-failures} when a test fails. Playwright never
 * downloads a browser here; without an installed Chromium every test is skipped.
 */
final class ChatBrowser implements BeforeAllCallback, BeforeEachCallback, AfterTestExecutionCallback,
        AfterEachCallback {

    static final double WAIT_MILLIS = 15_000;

    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(ChatBrowser.class);

    private BrowserContext context;
    private Page page;

    Page page() {
        return page;
    }

    @Override
    public void beforeAll(ExtensionContext extension) {
        browser(extension);
    }

    @Override
    public void beforeEach(ExtensionContext extension) {
        context = browser(extension).newContext(new Browser.NewContextOptions().setViewportSize(1440, 900));
        context.setDefaultTimeout(WAIT_MILLIS);
        page = context.newPage();
    }

    @Override
    public void afterTestExecution(ExtensionContext extension) {
        if (extension.getExecutionException().isPresent() && page != null) {
            page.screenshot(new Page.ScreenshotOptions().setFullPage(true).setPath(Path.of("target",
                    "browser-failures", extension.getRequiredTestClass().getSimpleName() + "-"
                            + extension.getRequiredTestMethod().getName() + ".png")));
        }
    }

    @Override
    public void afterEach(ExtensionContext extension) {
        if (context != null) {
            context.close();
        }
        context = null;
        page = null;
    }

    /** The one browser of the run, launched on first use and closed when the run ends. */
    private static Browser browser(ExtensionContext extension) {
        Launched launched = extension.getRoot().getStore(NAMESPACE)
                .getOrComputeIfAbsent(Launched.class, key -> Launched.start(), Launched.class);
        Assumptions.assumeTrue(launched.browser() != null,
                () -> "no Chromium for Playwright installed, browser tests skipped: " + launched.problem());
        return launched.browser();
    }

    private record Launched(Playwright playwright, Browser browser, String problem)
            implements ExtensionContext.Store.CloseableResource {

        static Launched start() {
            PlaywrightAssertions.setDefaultAssertionTimeout(WAIT_MILLIS);
            Playwright playwright = Playwright.create(new Playwright.CreateOptions()
                    .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
            try {
                return new Launched(playwright, playwright.chromium().launch(new BrowserType.LaunchOptions()), null);
            } catch (PlaywrightException e) {
                playwright.close();
                return new Launched(null, null, e.getMessage().lines().findFirst().orElse(""));
            }
        }

        @Override
        public void close() {
            if (playwright != null) {
                playwright.close();
            }
        }
    }
}
