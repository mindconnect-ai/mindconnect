package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.plugin.filestore.FileStorePlugin;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.RequestRefusedAdvice;
import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.service.file.FileApiService;
import ai.mindconnect.agent.api.service.file.ReadableFileService;
import ai.mindconnect.agent.api.service.session.RunningTurnApiService;
import ai.mindconnect.agent.api.service.session.SessionApiService;
import ai.mindconnect.agent.api.service.session.SessionDirectoryApiService;
import ai.mindconnect.agent.api.service.session.SessionFileApiService;
import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService;
import ai.mindconnect.agent.api.service.session.attachment.SessionChatStoreService;
import ai.mindconnect.agent.api.service.session.attachment.SessionFileIngestionService;
import ai.mindconnect.agent.api.service.vectorstore.IngestionWorkflowService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreUploadSpool;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * A management runtime as an installation runs it, the access plugin included, with the REST controllers on it
 * behind what the host puts in front of them: the caller's scope bound, the sign-in required, the error advices.
 * Carol administers acme; alice and bob are its users and share the agent helper.
 */
final class ApiRuntime implements AutoCloseable {

    static final Namespace ACME = new Namespace("acme");
    static final UserId CAROL = UserId.of("carol@acme.example");
    static final UserId ALICE = UserId.of("alice@acme.example");
    static final UserId BOB = UserId.of("bob@acme.example");

    final TestCallers callers = new TestCallers();
    final PluginRegistry registry = new DefaultPluginRegistry();
    final LocalManagementRuntime runtime;
    final ManagedAgent helper;
    private final Path dir;

    ApiRuntime(Path dir, Plugin... plugins) {
        this.dir = dir;
        runtime = new ManagementRuntimeBuilder().registry(registry).dataDirectory(dir.resolve("data"))
                .modelGateway(org.mockito.Mockito.mock(ModelGateway.class)).plugin(new FileStorePlugin())
                .plugin(plugins).build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        for (UserId user : List.of(ALICE, BOB)) {
            namespaces.invite(ACME, CAROL, namespaces.actor(user).address().orElseThrow(), NamespaceRole.USER);
        }
        helper = runtime.in(Scope.of(ACME, CAROL)).agentManagement().create(ManagedAgent.of(
                AgentDefinition.of("helper", "any").withDescription("An agent.").withInstructions("Work.")));
    }

    void actAs(UserId user) {
        callers.actAs(user == null ? null : user.value());
    }

    /** A session of {@code user} on the helper, opened by the system. */
    ManagedSession sessionOf(UserId user) {
        return sessionOf(user, helper);
    }

    ManagedSession sessionOf(UserId user, ManagedAgent agent) {
        return runtime.in(Scope.system(ACME)).sessionManagement().createSession(agent.sessionSpec(user));
    }

    <T> T as(UserId user, java.util.concurrent.Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(Scope.of(ACME, user), body);
    }

    MockMvc mvc(Object... controllers) {
        return MockMvcBuilders.standaloneSetup(controllers)
                .addFilters(callers.binding(runtime.scopeSupplier(), ACME))
                .addInterceptors(callers.signedIn())
                .setCustomArgumentResolvers(callers.resolver())
                .setMessageConverters(HostJson.converters())
                .setControllerAdvice(new RequestRefusedAdvice(), new ApiErrorAdvice())
                .build();
    }

    FileStore fileStore() {
        return runtime.get(FileStore.class);
    }

    ReadableFileService readableFileService() {
        return new ReadableFileService(fileStore(), runtime.scopeSupplier());
    }

    SessionApiController sessionController() {
        return new SessionApiController(new SessionApiService(runtime, runtime.scopeSupplier(), readableFileService()),
                new RunningTurnApiService(runtime), new SessionSse(runtime, new TurnFrameStream(registry), HostJson.MAPPER));
    }

    RunningTurnApiController runningTurnController() {
        return new RunningTurnApiController(new RunningTurnApiService(runtime));
    }

    SessionDirectoryApiController directoryController() {
        return new SessionDirectoryApiController(new SessionDirectoryApiService(runtime));
    }

    FileApiController fileController() {
        return new FileApiController(new FileApiService(fileStore(), readableFileService()));
    }

    SessionFileApiController sessionFileController() {
        VectorStoreUploadSpool spool = new VectorStoreUploadSpool(dir.resolve("tools").toString());
        SessionChatStoreService chatStore = new SessionChatStoreService(runtime, spool);
        SessionAttachmentService attachmentService = new SessionAttachmentService(fileStore(), runtime,
                new SessionFileIngestionService(fileStore(), new IngestionWorkflowService(runtime, Optional.empty()),
                        spool), chatStore);
        return new SessionFileApiController(new SessionFileApiService(runtime, runtime.scopeSupplier(), attachmentService,
                chatStore, readableFileService()));
    }

    MemoryApiController memoryController() {
        return new MemoryApiController(runtime);
    }

    @Override
    public void close() {
        runtime.close();
    }
}
