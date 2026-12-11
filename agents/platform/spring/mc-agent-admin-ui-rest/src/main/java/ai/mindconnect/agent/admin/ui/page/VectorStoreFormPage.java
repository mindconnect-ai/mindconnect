package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.admin.ui.route.VectorStoreUiServiceRoutes;
import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;

import java.util.List;

/** The form that creates a store from a template, at {@code /admin/vector-stores/stores/new}. */
public final class VectorStoreFormPage extends AdminPage {


    private final List<String> templates;

    /** @param templates the names of the templates a store can be created from */
    public VectorStoreFormPage(List<String> templates) {
        this.templates = templates;
    }

    @Override
    public UiPage render() {
        List<UiField.Option> templateOptions = templates.stream()
                .map(name -> UiField.Option.of(name, name)).toList();
        UiForm form = UiForm.of("vs-store-form", "New Store")
                .field(UiField.text("name", "Name", null).asEditable()
                        .hint("Store name, e.g. project-x-knowledge"))
                .field(UiField.select("template", "Template", VectorStoreTemplate.DEFAULT, templateOptions)
                        .asEditable()
                        .hint("The template's settings are copied onto the store at creation"));
        form.action(UiAction.primary("create", "Create").icon("add")
                        .onClick(VectorStoreUiServiceRoutes.createStore("vs-store-form")))
                .action(UiAction.secondary("cancel", "Cancel").icon("cancel").onClick(VectorStoreUiServiceRoutes.list()))
                .link(UiLink.of("back", VectorStoreUiServiceRoutes.LIST.url(), "← Back to Vector Stores"));
        return UiPage.of(VectorStoreUiServiceRoutes.NEW_STORE.url(), form);
    }
}
