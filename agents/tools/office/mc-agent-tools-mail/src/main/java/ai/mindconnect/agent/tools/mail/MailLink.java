package ai.mindconnect.agent.tools.mail;

/**
 * Where the host shows one mail: the link the mail tools put beside every
 * message they list, so the agent can hand the person a link that opens it.
 *
 * <p>A host with a mail screen provides one in the {@code ToolEnvironment};
 * without one the tools list no links.
 */
@FunctionalInterface
public interface MailLink {

    /**
     * The link that opens the message.
     *
     * @param mailbox   the mailbox as the tools name it, {@code provider.key}
     * @param folder    the folder id the message is in
     * @param messageId the message id the tools gave
     */
    String open(String mailbox, String folder, String messageId);
}
