package ai.mindconnect.agent.tool.port.out;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ToolConnection;

/**
 * Base for the accounts of one kind a user has attached, such as mailboxes or calendars, and how to
 * open one. Every provider of the kind brings one sort of account; an account is named
 * {@code provider.key}, as screens and tools name it.
 *
 * @param <P> what opens an account of one provider
 * @param <S> an open account
 * @param <A> an attached account as a list shows it
 */
public abstract class AccountRegistry<P, S, A> {

    private final ConnectionResolver connectionResolver;
    private final Map<String, P> providers;
    private final String noun;

    /**
     * @param providers in the order a user's accounts are listed in; the first of a name wins
     * @param noun      what an account is called in a refusal: "mailbox", "calendar"
     */
    protected AccountRegistry(ConnectionResolver connectionResolver, List<P> providers, String noun) {
        this.connectionResolver = Objects.requireNonNull(connectionResolver, "connectionResolver");
        this.noun = noun;
        Map<String, P> known = new LinkedHashMap<>();
        for (P provider : providers) {
            if (provider != null && providerName(provider) != null) {
                known.putIfAbsent(providerName(provider), provider);
            }
        }
        this.providers = Collections.unmodifiableMap(known);
    }

    /** The name accounts of this provider are found under. */
    protected abstract String providerName(P provider);

    /** The account a connection of {@code provider} is. */
    protected abstract A account(String provider, ToolConnection connection);

    /** The {@code provider.key} id of an account. */
    protected abstract String idOf(A account);

    /** Opens the account the connection names. */
    protected abstract S open(P provider, ToolConnection connection);

    /** The exception of the kind, with a message for the person reading it. */
    protected abstract RuntimeException refused(String message);

    /** The provider names that are accounts of this kind here. */
    public List<String> providers() {
        return List.copyOf(providers.keySet());
    }

    /** What {@code user} has attached, one entry per connection. */
    public List<A> getAccounts(UserId user) {
        List<A> accounts = new ArrayList<>();
        for (String provider : providers.keySet()) {
            for (ToolConnection connection : connectionResolver.getConnections(user, provider)) {
                accounts.add(account(provider, connection));
            }
        }
        return accounts;
    }

    /** The one with this id, or empty when the user has no such account. */
    public Optional<A> find(UserId user, String accountId) {
        return getAccounts(user).stream().filter(account -> idOf(account).equals(accountId)).findFirst();
    }

    /**
     * The account {@code accountId} names, open. The caller closes it; nothing is pooled, because a
     * pool would have to stay honest across a password change and a server that drops idle connections.
     */
    public S open(UserId user, String accountId) {
        return opened(user, accountId, this::open);
    }

    /** As {@link #open(UserId, String)}, the provider and connection found handed to {@code opener}. */
    protected S opened(UserId user, String accountId, BiFunction<P, ToolConnection, S> opener) {
        int dot = accountId == null ? -1 : accountId.indexOf('.');
        if (dot <= 0 || dot == accountId.length() - 1) {
            throw refused("That is not a " + noun + " of yours.");
        }
        String provider = accountId.substring(0, dot);
        P found = providers.get(provider);
        if (found == null) {
            throw refused("\"" + provider + "\" is not a " + noun + " this installation can open.");
        }
        ToolConnection connection = connectionResolver.resolve(user, provider, accountId.substring(dot + 1))
                .orElseThrow(() -> refused("That " + noun + " is not connected any more. Attach it again under "
                        + "Connections in your profile."));
        return opener.apply(found, connection);
    }
}
