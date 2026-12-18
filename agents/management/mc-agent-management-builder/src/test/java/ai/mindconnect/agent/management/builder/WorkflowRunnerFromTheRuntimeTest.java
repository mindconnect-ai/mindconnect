package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.Set;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.domain.HaltData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import ai.mindconnect.workflow.run.WorkflowRunRequest;
import ai.mindconnect.workflow.run.WorkflowRunner;
import ai.mindconnect.workflow.run.WorkflowRunner.Outcome;
import ai.mindconnect.workflow.run.WorkflowRunner.RunReport;

/**
 * A host takes the workflow runner from the runtime: it keeps its runs in the runtime's run store and, with the
 * access policy installed, starts and resumes a stored workflow only for whoever may use it, and resumes only a
 * run one may see — what the admin UI and the REST API refuse, it refuses. Without a plugin that provides one
 * there is no runner.
 */
class WorkflowRunnerFromTheRuntimeTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId BOB = UserId.of("bob@acme.example");

    @TempDir
    Path dir;

    private final PluginRegistry registry = new DefaultPluginRegistry();
    private LocalManagementRuntime runtime;

    @AfterEach
    void tearDown() {
        if (runtime != null) runtime.close();
    }

    @Test
    void the_runner_runs_for_whoever_may_use_the_workflow_and_keeps_the_run_in_the_checked_store() {
        start(new WorkflowRepositoryPlugin());
        WorkflowRunner runner = registry.get(WorkflowRunner.class);

        RunReport carols = as(CAROL, () -> runner.run(WorkflowRunRequest.of("payroll", halting())
                .withStartedBy(CAROL.value())));

        assertThat(carols.outcome()).isEqualTo(Outcome.HALTED);
        WorkflowInstanceSnapshot kept = as(CAROL, () -> registry.get(WorkflowInstanceRepository.class)
                .findById(carols.instanceId()).orElseThrow());
        assertThat(kept.getStartedBy()).isEqualTo(CAROL.value());
        RunReport resumed = as(CAROL, () -> runner.resume(WorkflowRunRequest.of("payroll", halting()), kept));
        assertThat(resumed.outcome()).isNotEqualTo(Outcome.ERROR);
    }

    @Test
    void the_runner_refuses_what_the_rest_api_refuses() {
        start(new WorkflowRepositoryPlugin());
        WorkflowRunner runner = registry.get(WorkflowRunner.class);
        RunReport carols = as(CAROL, () -> runner.run(WorkflowRunRequest.of("payroll", halting())
                .withStartedBy(CAROL.value())));
        WorkflowInstanceSnapshot kept = as(null, () -> registry.get(WorkflowInstanceRepository.class)
                .findById(carols.instanceId()).orElseThrow());
        int runs = as(null, () -> registry.get(WorkflowInstanceRepository.class).findByWorkflow("payroll").size());

        // bob reads the namespace's workflows but may not use payroll: the REST API answers him 403.
        runtime.in(Scope.of(ACME, CAROL)).accessManagement().setGrants(AccessResource.Workflow.of("payroll"),
                Set.of(AccessGrant.user(runtime.namespaceService().actor(CAROL).email())), AccessAction.USE);
        as(BOB, () -> {
            assertThatThrownBy(() -> runner.run(WorkflowRunRequest.of("payroll", halting())))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> runner.resume(WorkflowRunRequest.of("payroll", halting()), kept))
                    .isInstanceOf(AccessDeniedException.class);
            return null;
        });
        // A run one may not see is not there to resume, even under a workflow one may use.
        WorkflowInstanceSnapshot unseen = new WorkflowInstanceSnapshot();
        unseen.setInstanceId("no-such-run");
        as(CAROL, () -> {
            assertThatThrownBy(() -> runner.resume(WorkflowRunRequest.of("payroll", halting()), unseen))
                    .isInstanceOf(NotFoundException.class);
            return null;
        });
        assertThat(as(null, () -> registry.get(WorkflowInstanceRepository.class).findByWorkflow("payroll")))
                .hasSize(runs);
    }

    @Test
    void without_workflow_persistence_there_is_no_runner() {
        // What the access plugin lays over a runner, where no plugin provides one.
        PluginRegistry bare = new DefaultPluginRegistry();
        bare.decorate(WorkflowRunner.class, runner -> runner);

        assertThat(bare.find(WorkflowRunner.class)).isEmpty();
        assertThatThrownBy(() -> bare.get(WorkflowRunner.class))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("No service provided: " + WorkflowRunner.class.getName());
    }

    private void start(ai.mindconnect.plugin.Plugin... plugins) {
        runtime = new ManagementRuntimeBuilder().registry(registry).dataDirectory(dir)
                .modelGateway(new ScriptedModel().alwaysAnswer("ok")).plugin(plugins).build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        namespaces.invite(ACME, CAROL, namespaces.actor(BOB).email(), NamespaceRole.USER);
        if (registry.find(WorkflowDataRepository.class).isPresent()) {
            as(null, () -> {
                registry.get(WorkflowDataRepository.class).save("payroll", halting());
                return null;
            });
        }
    }

    private static WorkflowData halting() {
        WorkflowData flow = new WorkflowData();
        flow.setName("Payroll");
        HaltData wait = new HaltData();
        wait.setName("wait");
        flow.getSteps().add(wait);
        return flow;
    }

    /** {@code body} in the namespace, for {@code user}, or for the system where it is null. */
    private <T> T as(UserId user, Supplier<T> body) {
        ThreadBoundScopeSupplier scope = (ThreadBoundScopeSupplier) registry.get(ScopeSupplier.class);
        return scope.runIn(user == null ? Scope.system(ACME) : Scope.of(ACME, user), body);
    }
}
