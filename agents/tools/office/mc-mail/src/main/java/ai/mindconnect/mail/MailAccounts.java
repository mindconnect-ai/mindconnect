package ai.mindconnect.mail;

import ai.mindconnect.mail.domain.ConnectedMailbox;
import ai.mindconnect.mail.domain.MailStoreException;
import ai.mindconnect.mail.port.out.MailProvider;
import ai.mindconnect.mail.port.out.MailStore;
import ai.mindconnect.agent.tool.domain.ToolConnection;
import ai.mindconnect.agent.tool.port.out.AccountRegistry;
import ai.mindconnect.agent.tool.port.out.ConnectionResolver;

import java.util.List;
import java.util.ServiceLoader;

/**
 * The mailboxes one user has attached, and how to open one.
 *
 * <p>Which kinds of mailbox exist is not decided here: every
 * {@link MailProvider} on the classpath brings one ({@code ServiceLoader}), and
 * a host may hand in its own. With the IMAP module alone that is IMAP and
 * POP3; with the Microsoft and Google modules beside it, Outlook and Gmail
 * appear under the same ids and the same tools.
 *
 * <p>A mailbox is named {@code provider.key} — {@code email.work},
 * {@code microsoft.office} — as the screens and the tools name it.
 */
public class MailAccounts extends AccountRegistry<MailProvider, MailStore, ConnectedMailbox> {

    /** Every provider the classpath brings. */
    public MailAccounts(ConnectionResolver connectionResolver) {
        this(connectionResolver, ServiceLoader.load(MailProvider.class).stream().map(ServiceLoader.Provider::get).toList());
    }

    /** The providers given — for a host that builds them itself, and for tests. */
    public MailAccounts(ConnectionResolver connectionResolver, List<MailProvider> providers) {
        super(connectionResolver, providers, "mailbox");
    }

    @Override
    protected String providerName(MailProvider provider) {
        return provider.provider();
    }

    @Override
    protected ConnectedMailbox account(String provider, ToolConnection connection) {
        return new ConnectedMailbox(provider, connection.key(), connection.label(), connection.usable());
    }

    @Override
    protected String idOf(ConnectedMailbox account) {
        return account.id();
    }

    @Override
    protected MailStore open(MailProvider provider, ToolConnection connection) {
        return provider.open(connection);
    }

    @Override
    protected RuntimeException refused(String message) {
        return new MailStoreException(message);
    }
}
