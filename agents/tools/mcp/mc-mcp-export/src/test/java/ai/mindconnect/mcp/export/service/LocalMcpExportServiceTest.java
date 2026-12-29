package ai.mindconnect.mcp.export.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.tool.BoundToolResolver;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolExecution;
import ai.mindconnect.agent.tool.domain.ToolHook;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ToolPathConfinement;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;
import ai.mindconnect.mcp.export.domain.McpExportedTool;
import ai.mindconnect.mcp.export.domain.UnknownMcpExportException;
import ai.mindconnect.mcp.export.plugin.McpExportPlugin;
import ai.mindconnect.mcp.export.port.in.McpExportService;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.hook.BeforeOutcome;

/**
 * An export lists and runs its tools for a caller with no session and no question: what a rule
 * denies or makes ask is not there, the hooks of every tool call decide as they do in a turn, and
 * the same caller works in the same place at every call.
 */
class LocalMcpExportServiceTest {

    private static final UserId ADA = UserId.of("ada@example.com");
    private static final UserId BOB = UserId.of("bob");

    @TempDir
    Path area;

    private final PluginRegistry registry = new DefaultPluginRegistry();
    /** The scope each tool was resolved for, by the tool's name. */
    private final List<ToolCallScope> resolvedFor = new CopyOnWriteArrayList<>();
    private final List<SessionId> released = new CopyOnWriteArrayList<>();
    private McpExportService exports;

    @BeforeEach
    void assemble() {
        registry.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(new Namespace("test")));
        registry.provide(ToolPathConfinement.class, () -> new ToolPathConfinement(() -> area));
        registry.provide(ToolRegistry.class, () -> new ToolRegistry() {
            @Override
            public Optional<Tool> resolve(ToolRequest request) {
                resolvedFor.add(request.caller().orElseThrow());
                return switch (request.binding().toolName()) {
                    case "echo" -> Optional.of(tool(request.binding().name(), false, ToolOutput.ok("echoed")));
                    case "write" -> Optional.of(tool(request.binding().name(), true, ToolOutput.ok("written")));
                    case "file_read" -> Optional.of(tool(request.binding().name(), false, ToolOutput.ok("read")));
                    case "bash" -> Optional.of(BoundToolResolver.bind(request.binding(), commandTool()));
                    case "broken" -> Optional.of(new Tool() {
                        @Override
                        public ToolDefinition definition() {
                            return new ToolDefinition("broken", "Throws.", Map.of("type", "object"));
                        }

                        @Override
                        public ToolOutput execute(ToolCall call) {
                            throw new IllegalStateException("the disk is full");
                        }
                    });
                    case "ask" -> Optional.of(tool(request.binding().name(), false, ToolOutput.interrupt("question", Map.of())));
                    default -> Optional.empty();
                };
            }

            @Override
            public Set<String> toolNames() {
                return Set.of("echo", "write", "ask", "file_read", "bash", "broken");
            }

            @Override
            public void releaseSession(SessionId sessionId) {
                released.add(sessionId);
            }

            @Override
            public Optional<Schema> overridesSchema(String toolName) {
                return Set.of("file_read", "bash").contains(toolName)
                        ? Optional.of(Schema.object().prop("baseDir", Schema.string())) : Optional.empty();
            }
        });
        registry.add(new McpExportPlugin());
        registry.start();
        exports = registry.get(McpExportService.class);
    }

    private void export(McpExportWorkspace workspace, ToolBinding... tools) {
        registry.get(McpExportRepository.class).save(new McpExportDefinition("office", "Office tools.", List.of(tools), workspace));
    }

    /** Answers with the arguments it was run with, as the registry of an installation hands it out bound. */
    private static Tool commandTool() {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition("bash", "Runs a command.", Map.of("type", "object", "properties",
                        Map.of("command", Map.of("type", "string"), "background", Map.of("type", "boolean"))));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok(new TreeMap<>(call.arguments()).toString());
            }
        };
    }

    private static Tool tool(String name, boolean changesThings, ToolOutput output) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, "Does " + name + ".", Map.of("type", "object"));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return output;
            }

            @Override
            public boolean needsApproval() {
                return changesThings;
            }
        };
    }

    private List<String> listed(UserId caller) {
        return exports.tools("office", caller).stream().map(tool -> tool.definition().name()).toList();
    }

    @Test
    void an_export_lists_its_tools_under_the_names_it_binds_them_and_says_which_change_things() {
        export(McpExportWorkspace.NONE, ToolBinding.of("say").forTool("echo"), ToolBinding.of("write"), ToolBinding.of("gone"));

        assertThat(exports.tools("office", ADA)).extracting(tool -> tool.definition().name(), McpExportedTool::changesThings)
                .containsExactly(tuple("say", false),
                        tuple("write", true));
    }

    @Test
    void a_tool_a_rule_denies_or_makes_ask_is_neither_listed_nor_run() {
        registry.contribute(PermissionRuleSource.class,
                (user, directories) -> List.of(PermissionRule.ask("echo"), PermissionRule.deny("ask"), PermissionRule.allow("write")));
        export(McpExportWorkspace.NONE, ToolBinding.of("say").forTool("echo"), ToolBinding.of("write"), ToolBinding.of("ask"));

        assertThat(listed(ADA)).containsExactly("write");
        assertThat(exports.call("office", ADA, ToolCall.of("c1", "say", Map.of())))
                .isEqualTo(ToolOutput.failed("Error: say is not a tool of office"));
        assertThat(exports.call("office", ADA, ToolCall.of("c2", "write", Map.of()))).isEqualTo(ToolOutput.ok("written"));
    }

    @Test
    void a_call_runs_inside_the_hooks_of_every_tool_call_for_the_caller() {
        List<ToolExecution> seen = new CopyOnWriteArrayList<>();
        registry.before(ToolHook.CALL, execution -> {
            seen.add(execution);
            return execution.scope().userId().equals(Optional.of(BOB))
                    ? BeforeOutcome.stop(ToolOutput.failed("Error: not for bob")) : BeforeOutcome.proceed(execution);
        });
        export(McpExportWorkspace.NONE, ToolBinding.of("say").forTool("echo"));

        assertThat(exports.call("office", ADA, ToolCall.of("c1", "say", Map.of()))).isEqualTo(ToolOutput.ok("echoed"));
        assertThat(exports.call("office", BOB, ToolCall.of("c2", "say", Map.of())))
                .isEqualTo(ToolOutput.failed("Error: not for bob"));
        assertThat(seen.get(0).binding().toolName()).isEqualTo("echo");
        assertThat(seen.get(0).scope().userId()).contains(ADA);
    }

    @Test
    void a_listing_is_without_the_tools_a_hook_takes_from_it() {
        registry.after(ToolHook.LISTING, (listedFor, tools) -> listedFor.userId().equals(Optional.of(BOB))
                ? tools.stream().filter(tool -> !tool.name().equals("write")).toList() : tools);
        export(McpExportWorkspace.NONE, ToolBinding.of("echo"), ToolBinding.of("write"));

        assertThat(listed(ADA)).containsExactly("echo", "write");
        assertThat(listed(BOB)).containsExactly("echo");
    }

    @Test
    void a_tool_that_asks_back_fails_since_nobody_can_answer() {
        export(McpExportWorkspace.NONE, ToolBinding.of("ask"));

        assertThat(exports.call("office", ADA, ToolCall.of("c1", "ask", Map.of())))
                .isEqualTo(ToolOutput.failed("Error: ask asks back, which a call over MCP cannot answer"));
    }

    @Test
    void the_same_caller_has_the_same_session_id_and_directory_at_every_call_and_another_caller_its_own() {
        export(McpExportWorkspace.PER_USER, ToolBinding.of("echo"));

        exports.call("office", ADA, ToolCall.of("c1", "echo", Map.of()));
        exports.call("office", ADA, ToolCall.of("c2", "echo", Map.of()));
        exports.call("office", BOB, ToolCall.of("c3", "echo", Map.of()));

        ToolCallScope first = resolvedFor.get(0);
        ToolCallScope bobs = resolvedFor.get(2);
        assertThat(resolvedFor.get(1)).isEqualTo(first);
        assertThat(first.sessionId()).isPresent().isNotEqualTo(bobs.sessionId());
        Path adasDirectory = first.directories().workingDirectory().orElseThrow();
        assertThat(adasDirectory).isDirectory().startsWith(area.resolve("mcp-exports").resolve("office"))
                .isNotEqualTo(bobs.directories().workingDirectory().orElseThrow());
    }

    @Test
    void a_shared_workspace_is_one_directory_for_every_caller_and_none_is_no_directory() {
        export(McpExportWorkspace.SHARED, ToolBinding.of("echo"));
        exports.call("office", ADA, ToolCall.of("c1", "echo", Map.of()));
        exports.call("office", BOB, ToolCall.of("c2", "echo", Map.of()));
        export(McpExportWorkspace.NONE, ToolBinding.of("echo"));
        exports.call("office", ADA, ToolCall.of("c3", "echo", Map.of()));

        assertThat(resolvedFor.get(0).directories().workingDirectory())
                .contains(area.resolve("mcp-exports").resolve("office").resolve("shared"))
                .isEqualTo(resolvedFor.get(1).directories().workingDirectory());
        assertThat(resolvedFor.get(2).directories().workingDirectory()).isEmpty();
    }

    @Test
    void an_export_a_caller_may_not_use_answers_as_one_that_is_not_there() {
        registry.provide(AccessGuard.class, () -> new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return false;
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return user.equals(ADA) && action == AccessAction.USE && what.equals(AccessResource.McpExport.of("office"));
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
            }
        });
        export(McpExportWorkspace.NONE, ToolBinding.of("echo"));

        assertThat(listed(ADA)).containsExactly("echo");
        assertThatThrownBy(() -> exports.tools("office", BOB)).isInstanceOf(UnknownMcpExportException.class);
        assertThatThrownBy(() -> exports.call("office", BOB, ToolCall.of("c1", "echo", Map.of())))
                .isInstanceOf(UnknownMcpExportException.class);
    }

    @Test
    void a_tool_that_works_in_a_directory_is_served_only_by_an_export_with_a_workspace() {
        export(McpExportWorkspace.NONE, ToolBinding.of("echo"), ToolBinding.of("file_read"));

        assertThat(listed(ADA)).containsExactly("echo");
        assertThat(exports.call("office", ADA, ToolCall.of("c1", "file_read", Map.of())).failed()).isTrue();

        export(McpExportWorkspace.PER_USER, ToolBinding.of("echo"), ToolBinding.of("file_read"));

        assertThat(listed(ADA)).containsExactly("echo", "file_read");
        assertThat(exports.call("office", ADA, ToolCall.of("c2", "file_read", Map.of())).text()).isEqualTo("read");
    }

    @Test
    void a_command_runs_in_the_foreground_whatever_the_client_asks_for() {
        export(McpExportWorkspace.SHARED, ToolBinding.of("bash"));

        McpExportedTool bash = exports.tools("office", ADA).getFirst();
        ToolOutput.Completed run = exports.call("office", ADA,
                ToolCall.of("c1", "bash", Map.of("command", "sleep 600", "background", true)));

        assertThat(bash.definition().parametersSchema().get("properties")).asString()
                .contains("command").doesNotContain("background");
        assertThat(run.text()).isEqualTo("{background=false, command=sleep 600}");
    }

    @Test
    void a_tool_that_throws_answers_as_a_failed_call() {
        export(McpExportWorkspace.NONE, ToolBinding.of("broken"));

        ToolOutput.Completed run = exports.call("office", ADA, ToolCall.of("c1", "broken", Map.of()));

        assertThat(run.failed()).isTrue();
        assertThat(run.text()).contains("the disk is full");
    }

    @Test
    void the_hooks_read_a_tool_by_its_own_name_whatever_name_the_export_offers_it_under() {
        List<String> asked = new CopyOnWriteArrayList<>();
        registry.after(ToolHook.LISTING, (listedFor, tools) -> {
            tools.forEach(tool -> asked.add(tool.name()));
            return tools.stream().filter(tool -> !tool.name().equals("write")).toList();
        });
        registry.before(ToolHook.CALL, execution -> {
            asked.add(execution.binding().toolName());
            return BeforeOutcome.proceed(execution);
        });
        export(McpExportWorkspace.NONE, ToolBinding.of("say").forTool("echo"), ToolBinding.of("save").forTool("write"));

        assertThat(listed(ADA)).containsExactly("say");
        exports.call("office", ADA, ToolCall.of("c1", "say", Map.of()));

        assertThat(asked).containsExactly("echo", "write", "echo");
    }

    @Test
    void what_the_tools_hold_for_a_call_is_let_go_after_it() {
        export(McpExportWorkspace.PER_USER, ToolBinding.of("echo"));

        exports.tools("office", ADA);
        exports.call("office", ADA, ToolCall.of("c1", "echo", Map.of()));

        assertThat(released).hasSize(2).containsOnly(resolvedFor.getFirst().sessionId().orElseThrow());
    }

    @Test
    void a_rule_is_not_read_from_the_workspace_the_exports_tools_write_to() {
        registry.contribute(PermissionRuleSource.class, (user, directories) ->
                directories.workingDirectory().isPresent() ? List.of(PermissionRule.deny("*")) : List.of());
        export(McpExportWorkspace.SHARED, ToolBinding.of("echo"));

        assertThat(listed(ADA)).containsExactly("echo");
    }

    @Test
    void a_name_no_export_has_is_told_apart_from_an_export_without_tools() {
        assertThatThrownBy(() -> exports.tools("nowhere", ADA)).isInstanceOf(UnknownMcpExportException.class);
        assertThatThrownBy(() -> exports.call("nowhere", ADA, ToolCall.of("c1", "echo", Map.of())))
                .isInstanceOf(UnknownMcpExportException.class);
    }
}
