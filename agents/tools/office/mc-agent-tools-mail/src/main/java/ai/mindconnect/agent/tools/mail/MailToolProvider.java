package ai.mindconnect.agent.tools.mail;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.port.out.ConnectionResolver;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.mail.MailAccounts;
import ai.mindconnect.mail.index.MailIndex;
import ai.mindconnect.mail.view.CurrentView;
import ai.mindconnect.mail.view.MailListViews;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * The mail tools: one set for every mailbox a user connected, whatever kind
 * it is — {@code mail_folders}, {@code mail_list}, {@code mail_read},
 * {@code mail_mark_read}, {@code mail_move}, {@code mail_delete},
 * {@code mail_send}, {@code mail_draft}, for attachments {@code mail_attachment_read} and
 * {@code mail_attachment_fetch}, and with a host that keeps views
 * {@code mail_list_add}, {@code mail_list_remove}, {@code mail_list_show} and
 * {@code mail_view_current}.
 *
 * <p>A call names its mailbox as {@code provider.key} ({@code email.work}),
 * or asks {@code all} where a listing can span them. Which kinds exist is
 * {@link MailAccounts}' business: IMAP with this module's neighbour on the
 * classpath, and whatever other {@link ai.mindconnect.mail.port.out.MailProvider}s a
 * distribution adds — the tools, their names and their arguments stay the
 * same.
 *
 * <p>Not {@code ConnectedTool}s: a connection parameter belongs to one
 * provider and these span every kind. Each tool resolves the account among
 * the calling user's own connections, so a call can reach nothing else.
 *
 * <p>Changing has tool names of its own, so {@code mail_send} asks first while
 * {@code mail_list} runs freely: the tools that change a mailbox or send from
 * it, and {@code mail_attachment_fetch}, which writes into the working directory
 * and replaces a file there, say they need approval ({@link #CHANGING}); the
 * list tools keep views of this installation and run.
 */
public class MailToolProvider implements ToolProvider {

    /** The tools that change a mailbox, send from it or write a file. */
    static final Set<String> CHANGING = Set.of(MailTools.MARK_READ, MailTools.MOVE, MailTools.DELETE,
            MailSendingTools.SEND, MailSendingTools.DRAFT, MailAttachmentTools.FETCH);

    private MailTools mail;
    /** mail_send and mail_draft, beside the mail tools whenever those are there. */
    private MailSendingTools sending;
    /** The attachment tools, beside the mail tools whenever those are there. */
    private MailAttachmentTools attachments;
    /** The list tools — only with a host that keeps views; a bare runtime has the mail tools alone. */
    private MailListTools lists;
    /** Where the host shows one mail; null when it has no screen for it, and the tools list no links. */
    private MailLink link;
    /** The session's working directory as the file tools find it: where attachments are read and fetched to. */
    private Workspace workspace = Workspace.local();
    /** The kinds of mailbox the tools reach; empty until bound. */
    private Set<String> providers = Set.of();

    @Override
    public Set<String> toolNames() {
        Set<String> all = new java.util.LinkedHashSet<>(MailTools.NAMES);
        all.addAll(MailSendingTools.NAMES);
        all.addAll(MailAttachmentTools.NAMES);
        if (lists != null) all.addAll(MailListTools.NAMES);
        return all;
    }

    @Override
    public String group() {
        return "office";
    }

    @Override
    public Optional<String> subgroup(String toolName) { return Optional.of("Mail"); }

    /**
     * The host's own {@link MailAccounts} when it has one, else one on the runtime's connections;
     * the attachment tools read with the host's {@link DocumentTextReader} and put files into the
     * session's workspace as the file tools find it.
     */
    @Override
    public void bind(ToolEnvironment env) {
        link = env.find(MailLink.class).orElse(null);
        workspace = Workspace.of(env);
        MailAccounts accounts = env.find(MailAccounts.class)
                .orElseGet(() -> env.find(ConnectionResolver.class).map(MailAccounts::new).orElse(null));
        bind(accounts, env.find(MailListViews.class).orElse(null),
                env.find(CurrentView.class).orElseGet(CurrentView.Memory::new),
                env.find(MailIndex.class).orElse(null), UserTimeZone.of(env));
        if (accounts != null) {
            attachments = new MailAttachmentTools(accounts, reader(env.find(DocumentTextReader.class)), workspace);
        }
    }

    /**
     * The chain an attachment is read with, as {@code web_read} has it: the host's reader, then
     * the readers registered on the classpath (with mc-agent-tools-document, Tika's for documents).
     */
    static DocumentTextReader reader(Optional<DocumentTextReader> host) {
        List<DocumentTextReader> chain = new ArrayList<>();
        host.ifPresent(chain::add);
        ServiceLoader.load(DocumentTextReader.class).forEach(chain::add);
        return DocumentTextReader.combined(chain);
    }

    /** The registry directly — for a host without an environment, and for tests. */
    public MailToolProvider bind(MailAccounts accounts) {
        return bind(accounts, null, null);
    }

    /** With the views as well: the list tools appear beside the mail tools. */
    public MailToolProvider bind(MailAccounts accounts, MailListViews views, CurrentView current) {
        return bind(accounts, views, current, null);
    }

    /** With the window index: {@code mail_list} searches it and says how far that reached. */
    public MailToolProvider bind(MailAccounts accounts, MailListViews views, CurrentView current, MailIndex index) {
        return bind(accounts, views, current, index, UserTimeZone.system());
    }

    /**
     * With the zone each user lives in: a date the model writes is a day in
     * the calling user's zone, asked on every call, and the times the tools
     * show are in it too.
     */
    public MailToolProvider bind(MailAccounts accounts, MailListViews views, CurrentView current, MailIndex index,
                                 UserTimeZone userTimeZone) {
        this.mail = accounts == null ? null
                : new MailTools(accounts, userTimeZone == null ? UserTimeZone.system() : userTimeZone, index, link);
        this.sending = accounts == null ? null : new MailSendingTools(accounts, index, workspace);
        this.attachments = accounts == null ? null
                : new MailAttachmentTools(accounts, reader(Optional.empty()), workspace);
        this.lists = accounts == null || views == null ? null
                : new MailListTools(accounts, views, current == null ? new CurrentView.Memory() : current, index, link);
        this.providers = accounts == null ? Set.of() : Set.copyOf(accounts.providers());
        return this;
    }

    /** Every tool runs on any mailbox the user connected. */
    @Override
    public Set<String> connectionProviders(String toolName) {
        return providers;
    }

    @Override
    public boolean isAvailable() {
        return mail != null;
    }

    @Override
    public Optional<Tool> create(ToolRequest request) {
        UserId user = request.caller().flatMap(ToolCallScope::userId).orElse(null);
        if (mail == null || (user == null && request.caller().isPresent())) return Optional.empty();
        Optional<Tool> made = (lists != null && MailListTools.NAMES.contains(request.toolName())
                ? lists.create(request.toolName(), user, request.caller().flatMap(ToolCallScope::sessionId).map(SessionId::value).orElse(null))
                : MailAttachmentTools.NAMES.contains(request.toolName()) ? attachments.create(request.toolName(), user, request.binding(), request.caller())
                : MailSendingTools.NAMES.contains(request.toolName()) ? sending.create(request.toolName(), user, request.binding(), request.caller())
                : mail.create(request.toolName(), user))
                .map(tool -> CHANGING.contains(request.toolName()) ? Tool.needingApproval(tool) : tool);
        // Asked by nobody in particular, a catalog wants to look at the tool: it runs for a user only.
        return user == null ? made.map(OfficeTool::toLookAt) : made;
    }
}
