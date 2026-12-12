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
 * Chat UI and the agent's "Choose tools": the connection chips in the tool picker's group headings
 * and the badge over the composer that says whether the accounts the tools run on still work.
 */
public final class ConnectionChipComponent {

    public static final String CHECK_URL = "/chat/api/tool-connections/check";

    public static final String BADGE_ID = "chat-connection-banner";

    private final ToolRegistry toolRegistry;
    private final ChatConnectionSource chatConnectionSource;

    public ConnectionChipComponent(ToolRegistry toolRegistry, ChatConnectionSource chatConnectionSource) {
        this.toolRegistry = Objects.requireNonNull(toolRegistry, "toolRegistry");
        this.chatConnectionSource = chatConnectionSource == null ? ChatConnectionSource.NONE : chatConnectionSource;
    }

    public record Status(String title, String label, State state) {

        public boolean usable() {
            return state == State.CONNECTED;
        }

        public boolean missing() {
            return state == null;
        }
    }

    public record ForPicker(Map<String, UiNode> chipsByGroup, UiTrigger recheck) {

        public static final ForPicker NONE = new ForPicker(Map.of(), null);
    }

    public ForPicker forPicker(UserId user, Map<String, ? extends Collection<String>> toolNamesByGroup) {
        var chips = new LinkedHashMap<String, UiNode>();
        statusesByGroup(user, toolNamesByGroup, false).forEach((group, statuses) -> chips.put(group, chipRow(group, statuses)));
        return new ForPicker(chips, recheckTrigger(chips.keySet()));
    }

    UiTrigger recheckTrigger(Collection<String> groups) {
        if (groups == null || groups.isEmpty()) return null;
        return UiTrigger.api("GET", CHECK_URL + "?" + groups.stream()
                .map(group -> "group=" + URLEncoder.encode(group, StandardCharsets.UTF_8))
                .collect(Collectors.joining("&")));
    }

    public UiPatch checked(UserId user, Collection<String> groups) {
        var toolNamesByGroup = new LinkedHashMap<String, Collection<String>>();
        toolRegistry.toolNamesByGroup().forEach((group, names) -> {
            if (groups.contains(group)) toolNamesByGroup.put(group, names);
        });
        var patch = UiPatch.of();
        statusesByGroup(user, toolNamesByGroup, true).forEach((group, statuses) ->
                patch.patch(UiPatch.Operation.replace(chipsId(group), chipRow(group, statuses))));
        return patch;
    }

    public Optional<UiNode> badge(UserId user, Collection<String> toolNames) {
        String connectHref = chatConnectionSource.connectHref();
        if (connectHref == null || user == null || toolNames == null) return Optional.empty();
        var providerSetsTheToolsNeed = new LinkedHashSet<Set<String>>();
        toolNames.forEach(name -> {
            Set<String> providers = toolRegistry.connectionProvidersOf(name);
            if (!providers.isEmpty()) providerSetsTheToolsNeed.add(new TreeSet<>(providers));
        });
        if (providerSetsTheToolsNeed.isEmpty()) return Optional.empty();
        var accounts = chatConnectionSource.of(user, union(providerSetsTheToolsNeed));
        var titleByProvider = providerTitles();
        var problems = new LinkedHashSet<Status>();
        providerSetsTheToolsNeed.forEach(providers -> statusPerAccountOrNotConnected(providers, accounts, titleByProvider)
                .stream()
                .filter(status -> !status.usable())
                .forEach(problems::add));
        if (problems.isEmpty()) return Optional.empty();
        boolean noAccount = problems.stream().allMatch(Status::missing);
        return Optional.of(UiStack.of(BADGE_ID).direction(UiStack.Direction.HORIZONTAL).gap(8)
                .child(UiText.of(BADGE_ID + "-text", "⚠ " + problems.stream().map(ConnectionChipComponent::badgeProblemText)
                        .distinct().collect(Collectors.joining(", ")) + " ·"))
                .child(UiLink.of(BADGE_ID + "-link", connectHref, noAccount ? "Connect" : "Reconnect"))
                .withCssClass("chat-connection-badge"));
    }

    public static String chipsId(String group) {
        return "chat-tool-group-" + ToolPickerComponent.slug(group) + "-conn";
    }

    private Map<String, List<Status>> statusesByGroup(UserId user, Map<String, ? extends Collection<String>> toolNamesByGroup,
                                               boolean tryAccountsFirst) {
        if (chatConnectionSource.connectHref() == null || user == null || toolNamesByGroup == null) return Map.of();
        var providersByGroup = new LinkedHashMap<String, Set<String>>();
        toolNamesByGroup.forEach((group, names) -> {
            var providers = new TreeSet<String>();
            names.forEach(name -> providers.addAll(toolRegistry.connectionProvidersOf(name)));
            if (!providers.isEmpty()) providersByGroup.put(group, providers);
        });
        if (providersByGroup.isEmpty()) return Map.of();
        Set<String> all = union(providersByGroup.values());
        var accounts = tryAccountsFirst ? chatConnectionSource.checked(user, all) : chatConnectionSource.of(user, all);
        var titleByProvider = providerTitles();
        var statuses = new LinkedHashMap<String, List<Status>>();
        providersByGroup.forEach((group, providers) ->
                statuses.put(group, statusPerAccountOrNotConnected(providers, accounts, titleByProvider)));
        return statuses;
    }

    private static List<Status> statusPerAccountOrNotConnected(Set<String> providers, List<Account> accounts,
                                                               Map<String, String> titleByProvider) {
        var statuses = new ArrayList<Status>();
        for (Account account : accounts) {
            if (providers.contains(account.provider())) {
                statuses.add(new Status(titleByProvider.getOrDefault(account.provider(), account.provider()),
                        account.label(), account.state()));
            }
        }
        if (statuses.isEmpty()) {
            String theOnlyProvider = providers.size() == 1 ? providers.iterator().next() : null;
            statuses.add(new Status(theOnlyProvider == null ? null : titleByProvider.getOrDefault(theOnlyProvider,
                    theOnlyProvider), null, null));
        }
        return statuses;
    }

    private Map<String, String> providerTitles() {
        var titleByProvider = new LinkedHashMap<String, String>();
        for (ConnectionSpec spec : toolRegistry.connectionSpecs()) titleByProvider.put(spec.provider(), spec.title());
        return titleByProvider;
    }

    private static Set<String> union(Collection<? extends Set<String>> sets) {
        var all = new TreeSet<String>();
        sets.forEach(all::addAll);
        return all;
    }

    private UiNode chipRow(String group, List<Status> statuses) {
        String id = chipsId(group);
        var row = UiStack.of(id).direction(UiStack.Direction.HORIZONTAL).gap(6);
        for (int i = 0; i < statuses.size(); i++) {
            row.child(chip(id + "-" + i, statuses.get(i), chatConnectionSource.connectHref()));
        }
        return row.withCssClass("chat-conn-chips");
    }

    private static UiNode chip(String id, Status status, String href) {
        var chip = UiStack.of(id).direction(UiStack.Direction.HORIZONTAL).gap(4)
                .child(UiText.of(id + "-text", chipText(status)));
        if (!status.usable()) {
            chip.child(UiLink.of(id + "-link", href, status.missing() ? "Connect" : "Reconnect"));
        }
        return chip.withCssClass("chat-conn-chip chat-conn-chip--" + (status.usable() ? "ok"
                : status.missing() ? "missing" : "warn"));
    }

    private static String chipText(Status status) {
        if (status.usable()) {
            return "✓ " + status.title()
                    + (status.label() == null || status.label().isBlank() ? "" : " · " + status.label());
        }
        if (status.missing()) return "Not connected ·";
        return "⚠ " + status.title() + ": " + (status.state() == State.EXPIRED ? "expired" : "error") + " ·";
    }

    private static String badgeProblemText(Status status) {
        if (status.missing()) {
            return status.title() == null ? "No account connected" : status.title() + " not connected";
        }
        return status.title() + (status.state() == State.EXPIRED ? " expired" : " not usable");
    }
}
