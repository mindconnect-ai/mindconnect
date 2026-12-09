/*
 * Logout has to leave the SPA, and the router will not let it.
 *
 * The EventBus routes every data-href click through fetch, but /admin/logout
 * answers with a 302 to Keycloak on another origin, which a fetch cannot follow.
 * A capture-phase listener sees the click first and makes it an ordinary
 * top-level navigation.
 */
document.addEventListener("click", (event) => {
    const target = event.target;
    const link = target instanceof Element
        ? target.closest('a[href="/admin/logout"]')
        : null;
    if (!link) return;

    // stopImmediatePropagation, not preventDefault alone: the bus listens on a
    // container further up and would otherwise still SPA-route the click.
    event.preventDefault();
    event.stopImmediatePropagation();
    window.location.assign("/admin/logout");
}, true);
