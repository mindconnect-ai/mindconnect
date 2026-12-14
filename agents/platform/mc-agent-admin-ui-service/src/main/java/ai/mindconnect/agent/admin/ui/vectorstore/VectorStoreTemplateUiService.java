package ai.mindconnect.agent.admin.ui.vectorstore;

import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreEditingService;
import ai.mindconnect.agent.admin.ui.common.VersionedForm;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

/** Vector stores screen, Templates tab: the endpoints of the templates stores are created from. */
@UiEndpoint(name = "VectorStoreTemplate", value = "/admin/vector-stores/templates",
        routes = "ai.mindconnect.agent.admin.ui.route")
public class VectorStoreTemplateUiService {

    private final VectorStoreEditingService editing;
    private final ManagementRuntime runtime;
    private final LlmConfigService llmConfigService;
    private final VectorStoreUiService overview;

    public VectorStoreTemplateUiService(VectorStoreEditingService editing, ManagementRuntime runtime,
                                        LlmConfigService llmConfigService,
                                        VectorStoreUiService overview) {
        this.editing = editing;
        this.runtime = runtime;
        this.llmConfigService = llmConfigService;
        this.overview = overview;
    }

    @UiGet("/new")
    public UiPage newForm() {
        return form(null, false);
    }

    @UiGet("/{name}/edit")
    public UiPage editForm(String name) {
        return form(vectorStoreService().findTemplate(name).orElse(null), VectorStoreTemplate.DEFAULT.equals(name));
    }

    @UiPost
    public UiResponse save(Map<String, Object> raw) {
        var body = new FormBody(raw);
        String name = body.str("name");
        String refusal = saveRefusal(name);
        if (refusal != null) {
            return UiResponse.page(overview.overview("templates").toast(UiToast.error(refusal)));
        }
        Map<String, String> metadata = new LinkedHashMap<>();
        String description = body.str("description");
        if (description != null && !description.isBlank()) {
            metadata.put("description", description);
        }
        String templateName = name.trim();
        VectorStoreTemplate template = VectorStoreTemplate.of(templateName,
                        body.str("embeddingConfig") == null ? "embeddings" : body.str("embeddingConfig"))
                .withIngestionWorkflow(body.str("ingestionWorkflow"))
                .withMetadata(metadata)
                .withIndex(body.str("index"));
        Long version = VersionedForm.version(body);
        if (version != null) {
            template = template.withVersion(version);
        }
        try {
            vectorStoreService().saveTemplate(template);
        } catch (StaleVersionException e) {
            if (e.expectedVersion() == 0) {
                return UiResponse.patch(UiPatch.of().toast(UiToast.error("A template named '"
                        + templateName + "' exists already — nothing was saved. Edit that one, or choose "
                        + "another name.").title("Not saved")));
            }
            if (e.storedVersion() != 0) {
                return UiResponse.patch(VersionedForm.changedMeanwhile("Template '" + templateName + "'"));
            }
            vectorStoreService().saveTemplate(template.withVersion(0L));
        }
        return UiResponse.page(overview.overview("templates")
                .toast(UiToast.success("Template '" + templateName + "' saved.")));
    }

    @UiDelete("/{name}")
    public UiPage delete(String name) {
        if (VectorStoreTemplate.DEFAULT.equals(name)) {
            return overview.overview("templates").toast(UiToast.error(VectorStoreTemplateFormPage.BUILT_IN_NOTE));
        }
        vectorStoreService().deleteTemplate(name);
        return overview.overview("templates");
    }

    static String saveRefusal(String name) {
        if (name == null || name.isBlank()) {
            return "The template needs a name — nothing was saved.";
        }
        if (VectorStoreTemplate.DEFAULT.equals(name.trim())) {
            return VectorStoreTemplateFormPage.BUILT_IN_NOTE + " Save the copy under another name — nothing was saved.";
        }
        return null;
    }

    private UiPage form(VectorStoreTemplate template, boolean builtIn) {
        return new VectorStoreTemplateFormPage(template, builtIn,
                llmConfigService.getConfigs().stream().map(config -> config.name()).toList(),
                editing.indexes().stream().map(i -> i.definition().name()).toList()).render();
    }

    /** @throws NotConfiguredException where the application has no vector stores */
    private VectorStoreService vectorStoreService() {
        return runtime.find(VectorStoreService.class).orElseThrow(() -> new NotConfiguredException("Vector stores"));
    }
}
