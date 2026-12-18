package ai.mindconnect.mail.index;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.mail.domain.Fetched;
import ai.mindconnect.mail.domain.Location;
import ai.mindconnect.mail.domain.MailMessage;
import ai.mindconnect.mail.domain.MailPage;
import ai.mindconnect.mail.domain.MailQuery;
import ai.mindconnect.mail.port.out.MailStore;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The window index, read through and written through.
 *
 * <p><b>Read through:</b> a folder somebody opens gets a window that holds
 * what was looked at — the first page shown, and each page right below it
 * as somebody pages on. Nothing is read ahead: with Gmail every head is a
 * request of its own, and a thousand of them on the first click spent the
 * user's quota. A page the window holds comes from it; a page it does not
 * hold is read live, and the window grows to it when it follows on. A
 * window older than {@link #ttl} is compared with the provider's newest
 * heads, as many as it holds and at most a {@link #PAGE}, before it answers:
 * new heads come in, changed flags follow, heads the provider no longer
 * lists in that stretch go.
 *
 * <p><b>A search runs over the window</b>, grown first to {@link #window}
 * heads (one provider page), with a {@link Coverage} that says how far it
 * reached — so an answer can say "47 in the newest 200, back to 12 March;
 * 2,300 older not searched" instead of pretending the window was the
 * folder.
 *
 * <p><b>Written through:</b> what the person deletes, moves or marks is
 * taken out of, moved between or changed in the windows at once; the next
 * comparison with the provider finds it already done.
 *
 * <p>A total the provider only estimates (Gmail) is taken as unknown: a
 * window never ends or grows on a guess.
 *
 * <p>Nothing here runs in the background: the index is only ever as fresh
 * as the last time somebody looked.
 */
public final class MailIndex {

    /** The heads a window is grown to before a search runs over it. */
    public static final int WINDOW = 200;
    /** Past this a window is a mirror; what is looked at beyond the window is kept, the oldest go. */
    public static final int CAP = 2_000;
    /** The most heads asked of the provider at once when growing or comparing. */
    public static final int PAGE = 200;
    /** How long a window answers without comparing its top with the provider. */
    public static final Duration TTL = Duration.ofMinutes(2);

    private final MailIndexStore store;
    private final Clock clock;
    private final int window;
    private final Duration ttl;

    public MailIndex(MailIndexStore store) {
        this(store, Clock.systemUTC(), WINDOW, TTL);
    }

    public MailIndex(MailIndexStore store, Clock clock, int window, Duration ttl) {
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.window = Math.max(1, window);
        this.ttl = Objects.requireNonNull(ttl, "ttl");
    }

    /** One page of a folder, and where it came from. */
    public record Slice(List<Fetched<MailMessage>> fetched, long total, boolean counted, Instant asOf) {
        public List<MailMessage> messages() {
            return fetched.stream().map(Fetched::value).toList();
        }
    }

    /** How far a search reached: {@code searched} of {@code total} heads, back to {@code oldestAt}. */
    public record Coverage(int searched, long total, Instant oldestAt) {
        public boolean whole() {
            return total >= 0 && searched >= total;
        }
        public long unsearched() {
            return total < 0 ? -1 : Math.max(0, total - searched);
        }
    }

    /** Matches in the window, newest first, with the coverage they rest on. */
    public record Found(List<MailMessage> matches, Coverage coverage) { }

    /**
     * The folder's window, grown to {@link #window} heads and freshened as
     * needed — what a search runs over. {@code force} compares with the
     * provider whatever the age — the refresh button.
     */
    public FolderWindow window(UserId user, MailStore mail, Location at, boolean force) {
        FolderWindow w = current(user, mail, at, force);
        if (w.size() >= window || w.complete()) return w;
        return grown(user, mail, w, w.size(), window - w.size());
    }

    /**
     * A page of the folder: from the window when it holds it, live from the
     * provider when it does not — and then into the window, which grows to
     * where somebody looked, when the page follows on from it. A page
     * further down is served live and leaves the window alone. With a query
     * the page is a page of the matches in the window.
     */
    public Slice page(UserId user, MailStore mail, Location at, int offset, int limit, MailQuery query) {
        if (query != null && !query.isEmpty()) {
            FolderWindow w = window(user, mail, at, false);
            List<MailMessage> matches = w.search(query);
            List<Fetched<MailMessage>> out = new ArrayList<>();
            for (MailMessage m : matches.stream().skip(offset).limit(limit).toList()) {
                out.add(new Fetched<>(m, w.syncedAt(), Fetched.Freshness.CACHED));
            }
            return new Slice(out, matches.size(), true, w.syncedAt());
        }
        FolderWindow w = current(user, mail, at, false);
        if (w.covers(offset, limit)) {
            int end = Math.min(offset + limit, w.size());
            return new Slice(w.page(offset, end - offset), w.total(), w.counted(), w.syncedAt());
        }
        MailPage live = mail.list(at.folderId(), offset, limit, plain());
        FolderWindow grown = w.extended(offset, live.messages(), totalAfter(live, offset, limit, w.total()), CAP);
        if (grown != w) store.save(user, grown);
        return new Slice(live.fetched(), live.total(), exact(live) >= 0, live.asOf());
    }

    /** Everything in the window that matches, and how far that reaches. */
    public Found search(UserId user, MailStore mail, Location at, MailQuery query) {
        FolderWindow w = window(user, mail, at, false);
        return new Found(w.search(query), new Coverage(w.size(), w.total(), w.oldestAt()));
    }

    /**
     * The heads of these ids as the window has them — for a gathered list,
     * which reads its rows fresh each time. Ids the window does not hold
     * are left out; the caller asks the provider for those.
     */
    public Map<String, Fetched<MailMessage>> heads(UserId user, Location at, Collection<String> ids) {
        FolderWindow w = store.load(user, at).orElse(null);
        Map<String, Fetched<MailMessage>> out = new LinkedHashMap<>();
        if (w == null) return out;
        for (String id : ids) {
            MailMessage head = w.head(id);
            if (head != null) out.put(id, new Fetched<>(head, w.syncedAt(), Fetched.Freshness.CACHED));
        }
        return out;
    }

    /** Whether the folder has a window at all — nothing is read to find out. */
    public boolean has(UserId user, Location at) {
        return store.load(user, at).isPresent();
    }

    /** These are gone from the folder — deleted, or moved away. */
    public void removed(UserId user, Location at, Collection<String> ids) {
        if (ids == null || ids.isEmpty()) return;
        store.update(user, at, w -> w.without(ids));
    }

    /** A message that arrived in {@code to} — by a move, under its new id — when {@code to} has a window. */
    public void arrived(UserId user, Location to, MailMessage head) {
        store.update(user, to, w -> w.with(head));
    }

    public void seen(UserId user, Location at, String id, boolean seen) {
        store.update(user, at, w -> {
            MailMessage head = w.head(id);
            return head == null ? w : w.replaced(head.withSeen(seen));
        });
    }

    /** The window forgotten; the next look fills it again. */
    public void forget(UserId user, Location at) {
        store.delete(user, at);
    }

    /**
     * The stored window, compared with the provider when stale or forced; a
     * folder without one gets an empty window, saved once something is in it.
     */
    private FolderWindow current(UserId user, MailStore mail, Location at, boolean force) {
        Instant now = clock.instant();
        FolderWindow w = store.load(user, at).orElse(null);
        if (w == null) return new FolderWindow(at, List.of(), -1, now, window);
        if (!force && !w.syncedAt().plus(ttl).isBefore(now)) return w;
        int asked = Math.min(PAGE, Math.max(1, w.size()));
        MailPage top = mail.list(at.folderId(), 0, asked, plain());
        List<MailMessage> heads = top.messages();
        long total = totalAfter(top, 0, asked, -1);
        // The provider's newest heads are the whole folder, or share not one
        // id with the window — more arrived than were compared, or the
        // provider renamed every message, as an IMAP server does when it
        // changes a folder's UIDVALIDITY. Either way they are its top and
        // the window starts over from them; merged, the heads below would
        // sit in places that are not theirs any more.
        FolderWindow fresh = heads.size() < asked || !w.joins(heads)
                ? new FolderWindow(at, heads, total, now, window)
                : w.merged(heads, total, now);
        store.save(user, fresh);
        return fresh;
    }

    /** The window with {@code limit} heads from {@code offset} read live and added, saved at once. */
    private FolderWindow grown(UserId user, MailStore mail, FolderWindow w, int offset, int limit) {
        MailPage live = mail.list(w.location().folderId(), offset, limit, plain());
        FolderWindow grown = w.extended(offset, live.messages(), totalAfter(live, offset, limit, w.total()), CAP);
        store.save(user, grown);
        return grown;
    }

    /**
     * The folder's size after reading {@code limit} from {@code offset}: the
     * provider's count, or where the folder ended when the page came back
     * short, or {@code otherwise}. An estimate is no count.
     */
    private static long totalAfter(MailPage page, int offset, int limit, long otherwise) {
        if (exact(page) >= 0) return page.total();
        if (page.messages().size() < limit) return offset + page.messages().size();
        return otherwise;
    }

    private static long exact(MailPage page) {
        return page.counted() && !page.estimate() ? page.total() : -1;
    }

    private static MailQuery plain() {
        return MailQuery.of(false, null);
    }
}
