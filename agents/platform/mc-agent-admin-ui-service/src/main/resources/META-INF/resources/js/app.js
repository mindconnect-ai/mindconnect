// Renderer, event bus and BFF helpers come from the mc-semantic-ui JARs (served at /sui/*),
// so a framework fix lands in every app by a version bump.
import { SuiRenderer, installDefaultHandlers } from "/sui/renderer.js";
import { SuiEventBus }                         from "/sui/eventbus.js";
import { bffFetch }                            from "/sui/bff.js";
// Every extension on the classpath declares its assets in META-INF/sui/assets.json;
// the server resolves them into this one module.
import { installAll }                   from "/sui/assets.js";
import { install }                      from "/js/mindconnect-installer.js";

const main = document.getElementById("main");

const renderer = installDefaultHandlers(new SuiRenderer(main));

// The shell is server-rendered (AdminLayout) inside #main, so the bus handles its links.
// UI paths are API paths: every admin section answers JSON on the URL the browser shows.

/**
 * The /login page signs in only on a click, never by redirect, so a failing
 * OAuth flow cannot loop.
 */
function handle401() {
    window.location.href = "/login";
    return true;
}

const bus = new SuiEventBus(renderer, main);
bus.setFetcher(bffFetch)
   .setOnUnauthenticated(handle401);

// Before anything renders, and after the bus exists: an extension may fire
// triggers through it. One that fails is logged and skipped.
await installAll(renderer, bus);
await install(renderer, bus, main);

// Keep the query string: a reload or deep link must land on that page, not the defaults.

bus.start(window.location.pathname === "/"
    ? "/admin/agents"
    : window.location.pathname + window.location.search);
