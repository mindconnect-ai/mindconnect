package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource.Account;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource.State;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Whether the accounts the tools run on still work, in one place for every
 * screen that says so: a chip per account in the tool picker's group headings
 * (the chat's Tools dialog and an agent's "Choose tools"), and the badge over
 * the chat's composer.
 *
 * <p>The picker opens with what is stored and then asks for a check
 * ({@link #check}): the chips come back from {@link #checked}, each account
 * tried out first, and replace the ones shown. The badge stays with what is
 * stored; a chat page is loaded too often to try every account each time.
 *
 * <p>Says nothing on a host whose {@link ChatConnectionSource} keeps no accounts.
 */
public final class ConnectionChipComponent {

    /** Where the picker asks for its chips again, the accounts tried out first. */
    public static final String CHECK_URL = "/chat/api/tool-connections/check";

    /** The badge over the composer, beside the one a lost stream shows. */
    public static final String BADGE_ID = "chat-connection-banner";

    private final ToolRegistry toolRegistry;
    private final ChatConnectionSource chatConnectionSource;

    public ConnectionChipComponent(ToolRegistry toolRegistry, ChatConnectionSource chatConnectionSource) {
        this.toolRegistry = Objects.requireNonNull(toolRegistry, "toolRegistry");
        this.chatConnectionSource = chatConnectionSource == null ? ChatConnectionSource.NONE : chatConnectionSource;
    }

    /**
     * One account behind a group of tools, or the lack of any.
     *
     * @param title what the provider's card is called; null for a group that
     *              takes several kinds of account and has none of them
     * @param state null when the user has no account for the group at all
     */
    public record Status(String title, String label, State state) {

        public boolean usable() {
            return state == State.CONNECTED;
        }

        public boolean missing() {
            return state == null;
        }
    }

    /**
     * What a tool picker shows of the accounts.
     *
     * @param chips group &rarr; its chips; a group whose tools need no account has none
     * @param check what asks for them again, each account tried out; null when there are none
     */
    public record ForPicker(Map<String, UiNode> chips, UiTrigger check) {

        public static final ForPicker NONE = new ForPicker(Map.of(), null);
    }

    /** The chips of every group as stored, and the check that follows once the picker is open. */
    public ForPicker forPicker(UserId user, Map<String, ? extends Collection<String>> byGroup) {
        var chips = new LinkedHashMap<String, UiNode>();
        statuses(user, byGroup, false).forEach((group, statuses) -> chips.put(group, node(group, statuses)));
        return new ForPicker(chips, check(chips.keySet()));
    }

    /** The click that asks for the chips of {@code groups} again; null when there are none. */
    UiTrigger check(Collection<String> groups) {
        if (groups == null || groups.isEmpty()) return null;
        return UiTrigger.api("GET", CHECK_URL + "?" + groups.stream()
                .map(group -> "group=" + URLEncoder.encode(group, StandardCharsets.UTF_8))
                .collect(Collectors.joining("&")));
    }

    /** The chips of {@code groups}, each account tried out first, replacing the ones shown. */
    public UiPatch checked(UserId user, Collection<String> groups) {
        var byGroup = new LinkedHashMap<String, Collection<String>>();
        toolRegistry.toolNamesByGroup().forEach((group, names) -> {
            if (groups.contains(group)) byGroup.put(group, names);
        });
        var patch = UiPatch.of();
        statuses(user, byGroup, true).forEach((group, statuses) ->
                patch.patch(UiPatch.Operation.replace(chipsId(group), node(group, statuses))));
        return patch;
    }

    /**
     * The badge over the composer: every account the given tools run on that
     * is not usable, and every kind the user has no account of. Empty when
     * nothing stands in the way.
     */
    public Optional<UiNode> badge(UserId user, Collection<String> toolNames) {
        String href = chatConnectionSource.connectHref();
        if (href == null || user == null || toolNames == null) return Optional.empty();
        var needs = new LinkedHashSet<Set<String>>();
        toolNames.forEach(name -> {
            Set<String> providers = toolRegistry.connectionProvidersOf(name);
            if (!providers.isEmpty()) needs.add(new TreeSet<>(providers));
        });
        if (needs.isEmpty()) return Optional.empty();
        var accounts = chatConnectionSource.of(user, union(needs));
        var titles = titles();
        var problems = new LinkedHashSet<Status>();
        needs.forEach(providers -> statuses(providers, accounts, titles).stream()
                .filter(status -> !status.usable())
                .forEach(problems::add));
        if (problems.isEmpty()) return Optional.empty();
        boolean onlyMissing = problems.stream().allMatch(Status::missing);
        return Optional.of(UiStack.of(BADGE_ID).direction(UiStack.Direction.HORIZONTAL).gap(8)
                .child(UiText.of(BADGE_ID + "-text", "⚠ " + problems.stream().map(ConnectionChipComponent::problem)
                        .distinct().collect(Collectors.joining(", ")) + " ·"))
                .child(UiLink.of(BADGE_ID + "-link", href, onlyMissing ? "Connect" : "Reconnect"))
                .withCssClass("chat-connection-badge"));
    }

    /** The id the chips of one group are replaced under. */
    public static String chipsId(String group) {
        return "chat-tool-group-" + ToolPickerComponent.slug(group) + "-conn";
    }

    private Map<String, List<Status>> statuses(UserId user, Map<String, ? extends Collection<String>> byGroup,
                                               boolean check) {
        if (chatConnectionSource.connectHref() == null || user == null || byGroup == null) return Map.of();
        var providersByGroup = new LinkedHashMap<String, Set<String>>();
        byGroup.forEach((group, names) -> {
            var providers = new TreeSet<String>();
            names.forEach(name -> providers.addAll(toolRegistry.connectionProvidersOf(name)));
            if (!providers.isEmpty()) providersByGroup.put(group, providers);
        });
        if (providersByGroup.isEmpty()) return Map.of();
        Set<String> all = union(providersByGroup.values());
        var accounts = check ? chatConnectionSource.checked(user, all) : chatConnectionSource.of(user, all);
        var titles = titles();
        var statuses = new LinkedHashMap<String, List<Status>>();
        providersByGroup.forEach((group, providers) -> statuses.put(group, statuses(providers, accounts, titles)));
        return statuses;
    }

    /** One status per account of {@code providers}; one "not connected" when there is none. */
    private static List<Status> statuses(Set<String> providers, List<Account> accounts, Map<String, String> titles) {
        var statuses = new ArrayList<Status>();
        for (Account account : accounts) {
            if (providers.contains(account.provider())) {
                statuses.add(new Status(titles.getOrDefault(account.provider(), account.provider()),
                        account.label(), account.state()));
            }
        }
        if (statuses.isEmpty()) {
            String only = providers.size() == 1 ? providers.iterator().next() : null;
            statuses.add(new Status(only == null ? null : titles.getOrDefault(only, only), null, null));
        }
        return statuses;
    }

    private Map<String, String> titles() {
        var titles = new LinkedHashMap<String, String>();
        for (ConnectionSpec spec : toolRegistry.connectionSpecs()) titles.put(spec.provider(), spec.title());
        return titles;
    }

    private static Set<String> union(Collection<? extends Set<String>> sets) {
        var all = new TreeSet<String>();
        sets.forEach(all::addAll);
        return all;
    }

    private UiNode node(String group, List<Status> statuses) {
        String id = chipsId(group);
        var row = UiStack.of(id).direction(UiStack.Direction.HORIZONTAL).gap(6);
        for (int i = 0; i < statuses.size(); i++) {
            row.child(chip(id + "-" + i, statuses.get(i), chatConnectionSource.connectHref()));
        }
        return row.withCssClass("chat-conn-chips");
    }

    private static UiNode chip(String id, Status status, String href) {
        var chip = UiStack.of(id).direction(UiStack.Direction.HORIZONTAL).gap(4)
                .child(UiText.of(id + "-text", text(status)));
        if (!status.usable()) {
            chip.child(UiLink.of(id + "-link", href, status.missing() ? "Connect" : "Reconnect"));
        }
        return chip.withCssClass("chat-conn-chip chat-conn-chip--" + (status.usable() ? "ok"
                : status.missing() ? "missing" : "warn"));
    }

    private static String text(Status status) {
        if (status.usable()) {
            return "✓ " + status.title()
                    + (status.label() == null || status.label().isBlank() ? "" : " · " + status.label());
        }
        if (status.missing()) return "Not connected ·";
        return "⚠ " + status.title() + ": " + (status.state() == State.EXPIRED ? "expired" : "error") + " ·";
    }

    /** One problem as the badge names it: "Microsoft account expired". */
    private static String problem(Status status) {
        if (status.missing()) {
            return status.title() == null ? "No account connected" : status.title() + " not connected";
        }
        return status.title() + (status.state() == State.EXPIRED ? " expired" : " not usable");
    }
}
