package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.adminui.ui.controller.AgentToolPickerUiController;
import ai.mindconnect.adminui.ui.controller.AgentToolUiController;
import ai.mindconnect.adminui.ui.controller.MemoryAdminUiController;
import ai.mindconnect.adminui.ui.controller.SessionUiController;
import ai.mindconnect.adminui.ui.controller.SessionUsageUiController;
import ai.mindconnect.adminui.ui.controller.SkillUiController;
import ai.mindconnect.adminui.ui.controller.StoredFileUiController;
import ai.mindconnect.adminui.ui.controller.ToolCatalogUiController;
import ai.mindconnect.adminui.ui.controller.VectorIndexUiController;
import ai.mindconnect.adminui.ui.controller.VectorStoreTemplateUiController;
import ai.mindconnect.adminui.ui.controller.VectorStoreUiController;
import ai.mindconnect.chatui.ui.component.ToolPickerComponent.ToolState;
import ai.mindconnect.chatui.ui.controller.ChatUiController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static ai.mindconnect.ui.mvc.UiActions.ROW_ID;
import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

/**
 * The routes the screens call give the verb and the URL that a trigger derived from the controller method gives,
 * for a plain id, one that needs encoding, and the table row's id.
 */
class ControllerRoutesTest {

    private static final String ROW = ROW_ID.toString();

    @ParameterizedTest
    @ValueSource(strings = {"a1", "a b/c?d&é"})
    void agentTools(String id) {
        assertThat(AgentToolRoutes.newToolForm(id)).isEqualTo(trigger(on(AgentToolUiController.class).newToolForm(id)));
        assertThat(AgentToolRoutes.newToolBundleForm(id))
                .isEqualTo(trigger(on(AgentToolUiController.class).newToolBundleForm(id)));
        assertThat(AgentToolRoutes.addToolBundle(id, "f"))
                .isEqualTo(trigger(on(AgentToolUiController.class).addToolBundle(id, null, null), "f"));
        assertThat(AgentToolRoutes.addTool(id, "f"))
                .isEqualTo(trigger(on(AgentToolUiController.class).addTool(id, null, null), "f"));
        assertThat(AgentToolRoutes.viewTool(id, RoutePath.ROW_ID))
                .isEqualTo(trigger(on(AgentToolUiController.class).viewTool(id, ROW)));
        assertThat(AgentToolRoutes.editToolForm(id, RoutePath.ROW_ID))
                .isEqualTo(trigger(on(AgentToolUiController.class).editToolForm(id, ROW)));
        assertThat(AgentToolRoutes.editToolForm(id, id))
                .isEqualTo(trigger(on(AgentToolUiController.class).editToolForm(id, id)));
        assertThat(AgentToolRoutes.deleteTool(id, RoutePath.ROW_ID))
                .isEqualTo(trigger(on(AgentToolUiController.class).deleteTool(id, ROW, null)));
        assertThat(AgentToolRoutes.updateTool(id, id, "f"))
                .isEqualTo(trigger(on(AgentToolUiController.class).updateTool(id, id, null, null), "f"));
        assertThat(AgentToolRoutes.testToolDialog(id, id))
                .isEqualTo(trigger(on(AgentToolUiController.class).testToolDialog(id, id)));
        assertThat(AgentToolRoutes.runToolTest(id, id, "f"))
                .isEqualTo(trigger(on(AgentToolUiController.class).runToolTest(id, id, null), "f"));
        assertThat(AgentToolPickerRoutes.toolPickerDialog(id))
                .isEqualTo(trigger(on(AgentToolPickerUiController.class).toolPickerDialog(id, null)));
    }

    /** Tool and group names in the query, odd ones too: blanks, {@code &}, {@code =}, {@code +}, an arrow. */
    @ParameterizedTest
    @ValueSource(strings = {"web_search", "mcp__a b&c=d+e/f?g:h@i!j$k'l(m)n*o,p;q~r", "Data → Memory%"})
    void agentToolPicker(String name) {
        for (ToolState state : ToolState.values()) {
            assertThat(AgentToolPickerRoutes.setTool("a b", name, state.name()))
                    .isEqualTo(trigger(on(AgentToolPickerUiController.class).setTool("a b", name, state, null)));
            assertThat(AgentToolPickerRoutes.setToolGroup("a1", name, state.name()))
                    .isEqualTo(trigger(on(AgentToolPickerUiController.class).setToolGroup("a1", name, state, null)));
        }
    }

    @Test
    void memoryAdmin() {
        assertThat(MemoryAdminRoutes.search("f")).isEqualTo(trigger(on(MemoryAdminUiController.class).search(null), "f"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"s1", "a b/c?d&é"})
    void skills(String id) {
        assertThat(SkillRoutes.list()).isEqualTo(trigger(on(SkillUiController.class).list(null)));
        assertThat(SkillRoutes.search("f")).isEqualTo(trigger(on(SkillUiController.class).search(null, null), "f"));
        assertThat(SkillRoutes.create("f")).isEqualTo(trigger(on(SkillUiController.class).create(null, null), "f"));
        assertThat(SkillRoutes.detail(id)).isEqualTo(trigger(on(SkillUiController.class).detail(id, null)));
        assertThat(SkillRoutes.editForm(id)).isEqualTo(trigger(on(SkillUiController.class).editForm(id)));
        assertThat(SkillRoutes.update(id, "f")).isEqualTo(trigger(on(SkillUiController.class).update(id, null, null), "f"));
        assertThat(SkillRoutes.delete(id)).isEqualTo(trigger(on(SkillUiController.class).delete(id, null)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"v1", "a b/c?d&é"})
    void vectorStores(String name) throws Exception {
        assertThat(VectorStoreRoutes.list()).isEqualTo(trigger(on(VectorStoreUiController.class).list()));
        assertThat(VectorStoreRoutes.header("stores"))
                .isEqualTo(trigger(on(VectorStoreUiController.class).headerPatch("stores")));
        assertThat(VectorStoreRoutes.newStore()).isEqualTo(trigger(on(VectorStoreUiController.class).newStore()));
        assertThat(VectorStoreRoutes.createStore("f"))
                .isEqualTo(trigger(on(VectorStoreUiController.class).createStore(null), "f"));
        assertThat(VectorStoreRoutes.store(RoutePath.ROW_ID))
                .isEqualTo(trigger(on(VectorStoreUiController.class).storeDetail(ROW, null, null)));
        assertThat(VectorStoreRoutes.store(name))
                .isEqualTo(trigger(on(VectorStoreUiController.class).storeDetail(name, null, null)));
        assertThat(VectorStoreRoutes.deleteStore(name))
                .isEqualTo(trigger(on(VectorStoreUiController.class).deleteStore(name)));
        assertThat(VectorStoreRoutes.newTemplate())
                .isEqualTo(trigger(on(VectorStoreTemplateUiController.class).newTemplate()));
        assertThat(VectorStoreRoutes.editTemplate(name))
                .isEqualTo(trigger(on(VectorStoreTemplateUiController.class).editTemplate(name)));
        assertThat(VectorStoreRoutes.saveTemplate("f"))
                .isEqualTo(trigger(on(VectorStoreTemplateUiController.class).saveTemplate(null), "f"));
        assertThat(VectorStoreRoutes.deleteTemplate(RoutePath.ROW_ID))
                .isEqualTo(trigger(on(VectorStoreTemplateUiController.class).deleteTemplate(ROW)));
        assertThat(VectorStoreRoutes.newIndex()).isEqualTo(trigger(on(VectorIndexUiController.class).newIndex()));
        assertThat(VectorStoreRoutes.editIndex(name))
                .isEqualTo(trigger(on(VectorIndexUiController.class).editIndex(name)));
        assertThat(VectorStoreRoutes.saveIndex("f"))
                .isEqualTo(trigger(on(VectorIndexUiController.class).saveIndex(null), "f"));
        assertThat(VectorStoreRoutes.indexKindFields("f"))
                .isEqualTo(trigger(on(VectorIndexUiController.class).indexKindFields(null), "f"));
        assertThat(VectorStoreRoutes.deleteIndex(RoutePath.ROW_ID))
                .isEqualTo(trigger(on(VectorIndexUiController.class).deleteIndex(ROW)));
        assertThat(VectorStoreRoutes.fileUsage(name))
                .isEqualTo(trigger(on(StoredFileUiController.class).fileUsage(name, null)));
        assertThat(VectorStoreRoutes.deleteFile(RoutePath.ROW_ID))
                .isEqualTo(trigger(on(StoredFileUiController.class).deleteStoredFile(ROW, null)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"s1", "a b/c?d&é"})
    void sessions(String id) {
        assertThat(SessionRoutes.trace(id, RoutePath.ROW_ID))
                .isEqualTo(trigger(on(SessionUiController.class).getTrace(id, ROW)));
        assertThat(SessionRoutes.searchTraces(id, "f"))
                .isEqualTo(trigger(on(SessionUiController.class).searchTraces(id, null), "f"));
        assertThat(SessionUsageRoutes.agentUsage(id))
                .isEqualTo(trigger(on(SessionUsageUiController.class).agentUsage(id, null)));
        assertThat(SessionUsageRoutes.sessionUsage(RoutePath.ROW_ID, true))
                .isEqualTo(trigger(on(SessionUsageUiController.class).sessionUsage(ROW, true)));
        assertThat(SessionUsageRoutes.sessionUsage(id, false))
                .isEqualTo(trigger(on(SessionUsageUiController.class).sessionUsage(id, false)));
        assertThat(ChatRoutes.startSession(id)).isEqualTo(trigger(on(ChatUiController.class).startSession(id, null)));
        assertThat(ChatRoutes.session(RoutePath.ROW_ID)).isEqualTo(trigger(on(ChatUiController.class).getSession(ROW, null)));
        assertThat(ChatRoutes.session(id)).isEqualTo(trigger(on(ChatUiController.class).getSession(id, null)));
        assertThat(ToolCatalogRoutes.closeTestDialog())
                .isEqualTo(trigger(on(ToolCatalogUiController.class).closeTestDialog()));
    }
}
