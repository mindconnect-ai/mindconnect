package ai.mindconnect.agent.admin.ui.shell;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.ui.shared.LivePage;
import ai.mindconnect.agent.ui.shared.LiveParticipant;
import ai.mindconnect.agent.ui.shared.LiveRequest;
import ai.mindconnect.agent.ui.shared.LiveSubscription;
import ai.mindconnect.agent.ui.shared.MenuContribution;
import ai.mindconnect.agent.ui.shared.MenuRequest;
import ai.mindconnect.ui.model.UiPatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Admin UI shell: keeps the menu of every open page current. Each contribution is watched for the page's user; when
 * one reports a change, its entry is drawn again by the menu that drew the page and replaced on the page. Reports
 * that follow one another closely become one patch, here and nowhere else.
 */
public final class MenuLiveParticipant implements LiveParticipant, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(MenuLiveParticipant.class);

    public static final Duration BUNDLED_WITHIN = Duration.ofMillis(150);

    private final Function<MenuRequest, AdminMenu> menuOf;
    private final Function<LiveRequest, MenuRequest> menuRequestOf;
    private final Supplier<List<MenuContribution>> contributions;
    private final ScopeSupplier scope;
    private final Duration bundledWithin;
    private final ScheduledExecutorService bundling = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("menu-live-update").daemon(true).inheritInheritableThreadLocals(false).factory());

    public MenuLiveParticipant(Function<MenuRequest, AdminMenu> menuOf, Function<LiveRequest, MenuRequest> menuRequestOf,
                        Supplier<List<MenuContribution>> contributions, ScopeSupplier scope, Duration bundledWithin) {
        this.menuOf = menuOf;
        this.menuRequestOf = menuRequestOf;
        this.contributions = contributions;
        this.scope = scope;
        this.bundledWithin = bundledWithin;
    }

    @Override
    public LiveSubscription attach(LiveRequest request, LivePage page) {
        MenuRequest menuRequest = menuRequestOf.apply(request);
        WatchedPage watched = new WatchedPage(request, menuRequest, page);
        List<LiveSubscription> watches = contributions.get().stream()
                .map(contribution -> contribution.watch(menuRequest, () -> watched.changed(contribution.id())))
                .toList();
        return () -> {
            watched.close();
            watches.forEach(LiveSubscription::close);
        };
    }

    @Override
    public void close() {
        bundling.shutdownNow();
    }

    private final class WatchedPage {

        private final LiveRequest request;
        private final MenuRequest menuRequest;
        private final LivePage page;
        private final Set<String> changedSlots = new LinkedHashSet<>();
        private boolean closed;

        WatchedPage(LiveRequest request, MenuRequest menuRequest, LivePage page) {
            this.request = request;
            this.menuRequest = menuRequest;
            this.page = page;
        }

        synchronized void changed(String slot) {
            if (closed) return;
            boolean first = changedSlots.isEmpty();
            changedSlots.add(slot);
            if (first && !bundling.isShutdown()) {
                bundling.schedule(this::redraw, bundledWithin.toMillis(), TimeUnit.MILLISECONDS);
            }
        }

        synchronized void close() {
            closed = true;
            changedSlots.clear();
        }

        private void redraw() {
            List<String> slots;
            synchronized (this) {
                slots = List.copyOf(changedSlots);
                changedSlots.clear();
            }
            if (slots.isEmpty()) return;
            try {
                scope.runIn(request.scope(), () -> {
                    AdminMenu menu = menuOf.apply(menuRequest);
                    UiPatch patch = UiPatch.of();
                    for (String slot : slots) {
                        Optional.ofNullable(slot).flatMap(menu::everydayEntry)
                                .ifPresent(entry -> patch.patch(UiPatch.Operation.replace(slot, entry)));
                    }
                    if (patch.getPatches() != null && !patch.getPatches().isEmpty()) {
                        page.patch(patch);
                    }
                });
            } catch (RuntimeException e) {
                log.warn("The menu of an open page was not redrawn: {}", e.toString(), e);
            }
        }
    }
}
