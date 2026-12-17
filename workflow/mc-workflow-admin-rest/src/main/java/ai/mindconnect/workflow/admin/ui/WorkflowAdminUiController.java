package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiColumn;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiSection;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.ui.model.UiTree;
import ai.mindconnect.ui.model.UiTreeNode;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.workflow.admin.run.RunStore;
import ai.mindconnect.workflow.admin.run.WorkflowRunService;
import ai.mindconnect.workflow.admin.ui.ParamCoercion;
import ai.mindconnect.workflow.step.form.ParamFormFields;
import ai.mindconnect.workflow.admin.ui.StepFormBuilder;
import ai.mindconnect.workflow.admin.ui.StepJsonMapper;
import ai.mindconnect.workflow.admin.ui.StepMapper;
import ai.mindconnect.workflow.admin.ui.WorkflowUiBuilder;
import ai.mindconnect.workflow.domain.HaltData;
import ai.mindconnect.workflow.domain.StepData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.edit.StepNames;
import ai.mindconnect.workflow.edit.WorkflowMutator;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.ui.diagram.WorkflowDiagramBuilder;
import ai.mindconnect.workflow.step.form.FormStepData;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshots;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiIcon;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.execution.StepContainerInstance;
import ai.mindconnect.workflow.execution.StepInstance;
import ai.mindconnect.workflow.execution.WorkflowEventListener;
import ai.mindconnect.workflow.execution.WorkflowInstance;
import ai.mindconnect.workflow.spi.SpiWorkflowContextFactory;
import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * REST + semantic-ui front end for editing and running workflows. Returns
 * {@link UiPage} trees; the SUI message converter renders them as SSR HTML or
 * SPA JSON per the request's Accept header. Where the host serves the access
 * dialog ({@link WorkflowAccessDialog}), the list and a workflow's page open it.
 */
@RestController
@RequestMapping(WorkflowAdminUiController.BASE)
public class WorkflowAdminUiController {

    /** Base path for the data API and the bookmarkable user URLs; a host serves
     *  the SPA shell on the same paths for {@code Accept: text/html}. */
    public static final String BASE = "/workflow-admin";

    /** Body-level host the renderers paint open dialogs into. */
    private static final String DIALOG_HOST = "sui-dialogs";

    /** Id of the admin's single dialog: the admin never stacks modals, so a
     *  dialog-opening patch first removes the previous one. */
    private static final String DIALOG_ID = "wf-dialog";

    /** Form field that carries the "persist this run" choice, kept out of params. */
    private static final String PERSIST_FIELD = "__persist";

    private final WorkflowAdminService service;
    private final RunStore runStore = new RunStore();
    private final StepFormBuilder formBuilder;
    /** Shared with the diagram editor: one name-addressed mutation layer. */
    private final WorkflowMutator mutator = new WorkflowMutator();

    /** Base directory the run form's file chooser browses. */
    private final Path browseBase;

    /** Serialises UiPatch frames for the SSE run stream. */
    private final ObjectMapper objectMapper;

    /** Runs streamed workflow executions off the request thread. */
    private final ExecutorService runStreamExecutor =
            Executors.newVirtualThreadPerTaskExecutor();

    /** What a run carries onto its worker thread: the host's, or nothing. */
    private final RunThreadContext runContext;

    /** A step as the raw editor shows it, written as the workflow store writes it. */
    private final StepJsonMapper stepJsonMapper;

    /** The host's mapper factory: a restored run's context gets its JSON support from it. */
    private final JsonMapperFactory json;

    /** Types the strings a run or resume form submits. */
    private final ParamCoercion paramCoercion;

    /** Where the host opens who may use a workflow; null where it serves no such dialog. */
    private final WorkflowAccessDialog accessDialog;

    public WorkflowAdminUiController(WorkflowAdminService service,
                                   ObjectMapper objectMapper,
                                   JsonMapperFactory json,
                                   @org.springframework.beans.factory.annotation.Value(
                                           "${mindconnect.workflow-admin.browse-dir:${mindconnect.tools.base-dir:}}")
                                   String browseDir,
                                   ObjectProvider<RunThreadContext> runContext,
                                   ObjectProvider<WorkflowAccessDialog> accessDialog) {
        this.runContext = runContext.getIfAvailable(() -> RunThreadContext.NONE);
        this.accessDialog = accessDialog.getIfAvailable();
        this.service = service;
        this.objectMapper = objectMapper;
        this.stepJsonMapper = new StepJsonMapper(json);
        this.formBuilder = new StepFormBuilder(stepJsonMapper);
        this.json = json;
        this.paramCoercion = new ParamCoercion(json);
        String dir = browseDir == null || browseDir.isBlank() ? System.getProperty("user.home") : browseDir;
        this.browseBase = Path.of(dir).toAbsolutePath().normalize();
    }

    @GetMapping
    public UiPage list(@RequestParam(required = false) String q) {
        UiTable table = UiTable.of("wf-table", "Workflows")
                .icon("branch")
                .action(UiAction.primary("new", "New Workflow").icon("add")
                        .dispatch("GET", BASE + "/new"))
                // The name is the way in, the same convention as the agent list.
                .column(UiColumn.of("id", "Workflow").asSortable()
                        .withCellTemplate(UiLink.of("wf-open", BASE + "/{id}", "{id}")))
                .column(UiColumn.number("steps", "Steps"))
                .rowAction(UiAction.primary("run", "Run").icon("flash")
                        .onClick(UiTrigger.go(BASE + "/{id}/run")));
        if (accessDialog != null) {
            table.rowAction(accessAction("{id}"));
        }
        table.rowAction(UiAction.danger("delete", "Delete").icon("delete")
                .confirm("Delete this workflow?")
                .dispatch("POST", BASE + "/{id}/delete"));

        for (var info : service.list(q)) {
            table.row(Map.of("id", info.id(), "name", info.name(), "steps", info.steps()));
        }

        String searchFormId = "wf-search";
        UiForm search = UiForm.of(searchFormId, null);
        search.field(UiField.text("q", "", q)
                .asEditable()
                .icon("search")
                .placeholder("Search id or name…")
                .onChange(UiTrigger.api("POST", BASE + "/search", searchFormId)));
        table.headerExtra(search);

        return UiPage.of(BASE, table);
    }

    /** The search field posts its form here; the response is the filtered list. */
    @PostMapping("/search")
    public UiPage search(@RequestBody Map<String, Object> form) {
        Object q = form.get("q");
        return list(q == null ? null : String.valueOf(q));
    }

    /** Workflow ids double as file names and URL segments, so keep them tame. */
    private static final Pattern WORKFLOW_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");

    /** Path segments the controller claims for itself — a workflow must not shadow them. */
    private static final Set<String> RESERVED_NAMES =
            Set.of("new", "create", "search", "close-dialog");

    @GetMapping("/new")
    public UiPatch newWorkflowDialog() {
        return openDialog("New workflow", newWorkflowForm(null));
    }

    /**
     * A rejected name returns the dialog again as a {@link UiPatch} with an error
     * toast, keeping the user's input.
     */
    @PostMapping("/create")
    public Object createWorkflow(@RequestBody Map<String, Object> form) {
        String name = String.valueOf(form.getOrDefault("name", "")).trim();
        String rejection = null;
        if (name.isBlank()) {
            rejection = "The workflow needs a name.";
        } else if (!WORKFLOW_NAME.matcher(name).matches()) {
            rejection = "Use letters, digits, dot, dash or underscore (starting with a letter or digit).";
        } else if (RESERVED_NAMES.contains(name)) {
            rejection = "'" + name + "' is a reserved name.";
        } else if (service.exists(name)) {
            rejection = "A workflow named '" + name + "' already exists.";
        }
        if (rejection != null) {
            return openDialog("New workflow", newWorkflowForm(name))
                    .toast(UiToast.error(rejection).title("Cannot create workflow"));
        }
        WorkflowData wf = new WorkflowData();
        wf.setName(name);
        service.save(name, wf);
        return view(name);
    }

    private UiForm newWorkflowForm(String name) {
        String formId = "wf-new-form";
        UiForm form = UiForm.of(formId, null);
        form.field(UiField.text("name", "Name", name)
                .asEditable().asRequired()
                .hint("Letters, digits, dot, dash, underscore — the name is also the file and URL id"));
        form.action(UiAction.primary("create", "Create").icon("add").dispatch("POST", BASE + "/create", formId));
        form.action(UiAction.secondary("cancel", "Cancel").icon("cancel").dispatch("POST", BASE + "/close-dialog"));
        return form;
    }

    @PostMapping("/{wf}/delete")
    public UiPage deleteWorkflow(@PathVariable String wf) {
        service.delete(wf);
        return list(null);
    }

    @GetMapping("/{wf}")
    public UiPage view(@PathVariable String wf) {
        WorkflowData data = require(wf);
        // A header-only UiList renders the same header bar as every other screen.
        UiList header = UiList.of("wf-view:" + wf + ":header", wf).icon("workflow");
        header.action(UiAction.secondary("back", "All workflows").icon("back")
                .onClick(UiTrigger.go(BASE)));
        header.action(UiAction.primary("run", "Run").icon("flash")
                .onClick(UiTrigger.go(BASE + "/" + wf + "/run")));
        if (accessDialog != null) {
            header.action(accessAction(wf));
        }

        UiStack page = UiStack.of("wf-view:" + wf).child(header).child(tabsFor(wf, data, "editor"));
        return UiPage.of(BASE + "/" + wf, page);
    }

    /** Opens who may use the workflow: in a chat its tool {@code workflow_<id>}; starting it here stays the admins'. */
    private UiAction accessAction(String wf) {
        return UiAction.secondary("access", "Access").icon("lock").dispatch("GET", accessDialog.path() + "/" + wf);
    }

    /** The workflow detail tabs; {@code initialSection} picks the tab shown after a re-render. */
    private UiSection tabsFor(String wf, WorkflowData data, String initialSection) {
        List<WorkflowInstanceSnapshot> runs = service.instancesOf(wf);
        String runsLabel = runs.isEmpty() ? "Runs" : "Runs (" + runs.size() + ")";
        int paramCount = data.getParams() == null || data.getParams().getProperties() == null
                ? 0 : data.getParams().getProperties().size();
        String paramsLabel = paramCount == 0 ? "Parameters" : "Parameters (" + paramCount + ")";
        UiSection tabSection = new UiSection();
        tabSection.setId("wf-tabs:" + wf);
        tabSection.section("editor", "Editor", new WorkflowUiBuilder(wf).render(data));
        tabSection.section("params", paramsLabel, paramsTab(wf, data));
        tabSection.section("diagram", "Diagram", new WorkflowDiagramBuilder().build(data));
        tabSection.section("runs", runsLabel, runsTab(wf, runs));
        tabSection.initialSection(initialSection);
        return tabSection;
    }

    /** The workflow's run history: every kept instance, newest first; the instance is the record. */
    private UiNode runsTab(String wf, List<WorkflowInstanceSnapshot> runs) {
        UiStack box = UiStack.of("wf-runs:" + wf).gap(6);
        if (runs.isEmpty()) {
            box.child(UiText.of("wf-runs:" + wf + ":empty",
                    "No kept runs yet. Tick \"keep this run\" when running, or run a workflow "
                    + "that halts — those are always kept.").withCssClass("wf-run-meta"));
            return box;
        }
        for (WorkflowInstanceSnapshot r : runs) {
            box.child(runRow(wf, r));
        }
        return box;
    }

    private static WorkflowInstanceSnapshot.Status statusOf(WorkflowInstanceSnapshot r) {
        return WorkflowAdminService.statusOf(r);
    }

    private UiNode runRow(String wf, WorkflowInstanceSnapshot r) {
        String id = "wf-run:" + wf + ":" + r.getInstanceId();
        WorkflowInstanceSnapshot.Status status = statusOf(r);
        String state = switch (status) {
            case FINISHED -> "✓ success";
            case HALTED -> "⏸ halted";
            case ERROR -> "✗ failed";
        };
        String css = switch (status) {
            case FINISHED -> "success";
            case HALTED -> "halted";
            case ERROR -> "error";
        };
        long when = r.getStartedAt() > 0 ? r.getStartedAt() : r.getSuspendedAt();

        UiStack row = UiStack.of(id).direction(UiStack.Direction.HORIZONTAL).gap(12)
                .child(UiText.of(id + ":when", stamp(when)).withCssClass("wf-run-meta"))
                .child(UiText.of(id + ":state", state)
                        .withCssClass("wf-run-state wf-run-state--" + css))
                .child(UiAction.secondary(id + ":view", "View")
                        .onClick(UiTrigger.api("GET", BASE + "/" + wf + "/instance/"
                                + enc(r.getInstanceId()) + "/view")));
        if (status == WorkflowInstanceSnapshot.Status.HALTED) {
            row.child(UiAction.primary(id + ":resume", "Resume")
                    .dispatch("POST", BASE + "/" + wf + "/instance/"
                            + enc(r.getInstanceId()) + "/continue"));
        }
        row.child(UiAction.danger(id + ":delete", "Delete")
                .confirm(status == WorkflowInstanceSnapshot.Status.HALTED
                        ? "Delete this run? A halted run can no longer be resumed once deleted."
                        : "Delete this run from history?")
                .dispatch("POST", BASE + "/" + wf + "/instance/" + enc(r.getInstanceId()) + "/delete"));
        row.withCssClass("wf-run-step");
        return row;
    }

    /** Reopen a kept run — renders the trace stored on the instance exactly as when it ran. */
    @GetMapping("/{wf}/instance/{id}/view")
    public UiPage viewInstance(@PathVariable String wf, @PathVariable String id) {
        return renderRun(wf, service.traceReport(requireInstance(wf, id)));
    }

    /** Delete a kept run — history and, when it was still halted, the resume state with it. */
    @PostMapping("/{wf}/instance/{id}/delete")
    public UiPage deleteInstance(@PathVariable String wf, @PathVariable String id) {
        service.deleteInstance(wf, id);
        return view(wf);
    }

    /** Step properties the dialog renders itself (or that are children). */
    private static final Set<String> STEP_DETAIL_SKIP =
            Set.of("name", "type", "steps", "conditions", "elseBlock");

    @GetMapping("/{wf}/step/{ref}")
    public UiPatch stepDetails(@PathVariable String wf, @PathVariable String ref) {
        WorkflowData data = require(wf);
        StepData step = requireStep(data, ref);

        // The kind, drawn and named — same icon as the step's row in the list.
        UiStack head = UiStack.of("step-detail-head")
                .direction(UiStack.Direction.HORIZONTAL).gap(10)
                .child(UiIcon.of("step-detail-icon",
                        WorkflowUiBuilder.iconFor(step.getType())))
                .child(UiText.of("step-detail-type", step.getType()));
        head.withCssClass("wf-detail-head");
        String var = step.getAssignResultToVar();
        if (var != null && !var.isBlank()) {
            head.child(UiText.of("step-detail-var", "→ " + var).withCssClass("wf-step-var"));
        }

        // Walking the step's JSON shape covers every type, plugins included,
        // without a hand-written view per type.
        UiDetail detail = UiDetail.of("step-detail", null);
        List<UiNode> blocks = new ArrayList<>();
        for (var entry : stepJsonMapper.toMap(step).entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value == null || STEP_DETAIL_SKIP.contains(key)) continue;
            if (value instanceof Map<?, ?> map) {
                if (!map.isEmpty()) addDetailBlock(blocks, key, stepJsonMapper.prettyValue(value));
            } else if (value instanceof List<?> list) {
                if (!list.isEmpty()) addDetailBlock(blocks, key, stepJsonMapper.prettyValue(value));
            } else {
                String text = String.valueOf(value);
                if (text.isBlank()) continue;
                if (text.contains("\n") || text.length() > 80) {
                    addDetailBlock(blocks, key, text);
                } else {
                    detail.field(UiField.text(key, humanize(key), text));
                }
            }
        }

        UiStack body = UiStack.of("step-detail-page").child(head);
        if (!detail.getFields().isEmpty()) body.child(detail);
        blocks.forEach(body::child);
        UiStack actionStack = UiStack.of("step-detail-actions")
                .direction(UiStack.Direction.HORIZONTAL).gap(8)
                .child(UiAction.primary("edit", "Edit").icon("edit")
                        .onClick(UiTrigger.api("GET", stepUrl(wf, ref, "edit"))))
                .child(UiAction.secondary("json", "JSON").icon("code")
                        .onClick(UiTrigger.api("GET", stepUrl(wf, ref, "json"))));
        body.child(actionStack);
        return openDialog(step.getName(), body);
    }

    /** A labelled mono block for a property too big for a detail row. */
    private static void addDetailBlock(List<UiNode> blocks, String key, String text) {
        blocks.add(UiText.of("step-detail-label:" + key, humanize(key))
                .withCssClass("wf-detail-label"));
        blocks.add(UiText.of("step-detail-block:" + key, text)
                .withCssClass("wf-detail-block"));
    }

    /** {@code "assignResultToVar"} → {@code "Assign result to var"}. */
    private static String humanize(String key) {
        String spaced = key.replaceAll("([a-z0-9])([A-Z])", "$1 $2").toLowerCase();
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }

    @GetMapping("/{wf}/step/{ref}/edit")
    public UiPatch stepEdit(@PathVariable String wf, @PathVariable String ref) {
        WorkflowData data = require(wf);
        StepData step = requireStep(data, ref);
        UiForm form = formBuilder.build(step, stepUrl(wf, ref, "save"), stepUrl(wf, ref, "json"));
        return openDialog("Edit " + step.getType() + " step", form);
    }

    // Raw JSON editing: the escape hatch for anything the typed form omits.

    @GetMapping("/{wf}/step/{ref}/json")
    public UiPatch stepJson(@PathVariable String wf, @PathVariable String ref) {
        WorkflowData data = require(wf);
        StepData step = requireStep(data, ref);
        return openJsonDialog(wf, ref, step, stepJsonMapper.toJson(step));
    }

    /**
     * Replaces the step named {@code ref} with the submitted JSON. The step is
     * swapped wholesale rather than field-patched, so the JSON may change the
     * step's type (via {@code type}) and its children.
     */
    @PostMapping("/{wf}/step/{ref}/json")
    public UiPatch stepJsonSave(@PathVariable String wf, @PathVariable String ref,
                                @RequestBody Map<String, Object> form) {
        WorkflowData data = require(wf);
        WorkflowMutator.StepLocation loc = requireLocation(data, ref);
        String json = String.valueOf(form.get("json"));

        StepData replacement;
        try {
            replacement = stepJsonMapper.fromJson(json);
        } catch (StepJsonMapper.InvalidStepJsonException ex) {
            // Keep the user's text: a stray comma must not lose a hand-written step.
            return openJsonDialog(wf, ref, loc.step(), json)
                    .toast(UiToast.error(ex.getMessage()).title("Invalid step JSON"));
        }

        loc.siblings().set(loc.index(), replacement);
        return saveAndRefresh(wf, data, UiToast.success("Step saved."));
    }

    private UiPatch openJsonDialog(String wf, String ref, StepData step, String json) {
        UiForm form = formBuilder.buildJson(
                step, json, stepUrl(wf, ref, "json"), stepUrl(wf, ref, "edit"));
        return openDialog(step.getType() + " step — JSON", form);
    }

    @PostMapping("/{wf}/step/{ref}/save")
    public UiPatch stepSave(@PathVariable String wf, @PathVariable String ref,
                            @RequestBody Map<String, Object> form) {
        WorkflowData data = require(wf);
        StepData step = requireStep(data, ref);

        // A duplicate name would silently bind jumpTo/resultFrom to whichever
        // step came first.
        Object submitted = form.get("name");
        if (submitted != null) {
            String newName = String.valueOf(submitted).trim();
            String rejection = rejectName(data, ref, newName);
            if (rejection != null) {
                return openDialog("Edit " + step.getType() + " step",
                        formBuilder.build(step, stepUrl(wf, ref, "save"), stepUrl(wf, ref, "json")))
                        .toast(UiToast.error(rejection).title("Cannot rename step"));
            }
        }

        try {
            StepMapper.apply(step, form, stepJsonMapper);
        } catch (StepJsonMapper.InvalidStepJsonException ex) {
            // Nothing was applied; reopen with the user's text and the parse error on the field.
            UiForm edit = formBuilder.build(step, stepUrl(wf, ref, "save"), stepUrl(wf, ref, "json"));
            edit.getFields().stream().filter(field -> "variableAssignmentsJson".equals(field.getId()))
                    .forEach(field -> {
                        field.setValue(form.get("variableAssignmentsJson"));
                        field.error("Invalid JSON: " + ex.getMessage());
                    });
            return openDialog("Edit " + step.getType() + " step", edit);
        }
        return saveAndRefresh(wf, data, UiToast.success("Step saved."));
    }

    @PostMapping("/{wf}/step/{ref}/delete")
    public UiPatch stepDelete(@PathVariable String wf, @PathVariable String ref) {
        WorkflowData data = require(wf);
        if (!mutator.delete(data, ref)) {
            throw new NoSuchStepException(ref);
        }
        return saveAndRefresh(wf, data, null);
    }

    /**
     * @param container {@link WorkflowUiBuilder#ROOT}, {@code after:<name>}
     *                  (insert below that step, same list), or the mutator's
     *                  container DSL ({@code block:<name>}, {@code foreach:<name>},
     *                  {@code if:<name>:then:<i>}, {@code if:<name>:else})
     */
    @GetMapping("/{wf}/add/{container}")
    public UiPatch addPicker(@PathVariable String wf, @PathVariable String container) {
        UiForm form = UiForm.of("add-step", "Add step")
                .field(UiField.select("type", "Step type", "assignvariables",
                        StepMapper.typeOptions()).asEditable().asRequired())
                .field(UiField.text("name", "Name", null).asEditable()
                        .hint("Optional — a unique name is generated if you leave this empty."))
                .action(UiAction.primary("create", "Create").icon("add")
                        .dispatch("POST", addUrl(wf, container), "add-step"))
                .action(UiAction.secondary("cancel", "Cancel").icon("cancel")
                        .onClick(UiTrigger.api("POST", BASE + "/" + wf + "/close-dialog")));
        return openDialog("Add step", form);
    }

    @PostMapping("/{wf}/add/{container}")
    public UiPatch addStep(@PathVariable String wf, @PathVariable String container,
                           @RequestBody Map<String, Object> form) {
        WorkflowData data = require(wf);
        String type = String.valueOf(form.get("type"));
        StepData step = StepMapper.create(type);

        Object submitted = form.get("name");
        String wanted = submitted == null ? "" : String.valueOf(submitted).trim();
        if (!wanted.isEmpty()) {
            String rejection = rejectName(data, null, wanted);
            if (rejection != null) {
                return addPicker(wf, container)
                        .toast(UiToast.error(rejection).title("Cannot name step"));
            }
            step.setName(wanted);
        } else {
            // The name is the step's address; a user needs something readable, not a UUID.
            step.setName(StepNames.uniqueName(data, type));
        }

        if (WorkflowUiBuilder.ROOT.equals(container)) {
            data.getSteps().add(step);
        } else if (container.startsWith("after:")) {
            mutator.insertAfter(data, container.substring("after:".length()), step);
        } else {
            // Creates a missing then/else block, which makes an if with empty branches fillable.
            mutator.insertIntoContainer(data, container, WorkflowMutator.Position.LAST, step);
        }
        return saveAndRefresh(wf, data, UiToast.success("Step added."));
    }

    @PostMapping({"/close-dialog", "/{wf}/close-dialog"})
    public UiPatch closeDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID));
    }

    private UiPatch closeDialogAndRefresh(String wf, WorkflowData data) {
        return closeDialog()
                .patch(UiPatch.Operation.replace(
                        "wf-body:" + wf, new WorkflowUiBuilder(wf).render(data)));
    }

    /** The leading remove swaps an open modal instead of stacking a second one; a no-op when none is open. */
    private UiPatch openDialog(String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.append(DIALOG_HOST, dialog));
    }

    @GetMapping("/{wf}/run")
    public UiPage runForm(@PathVariable String wf) {
        WorkflowData data = require(wf);
        UiForm form = UiForm.of("run-form", "Run " + wf);
        ParamFormFields.addTo(form, data.getParams(),
                name -> BASE + "/" + wf + "/browse/" + enc(name),
                lastParams(wf, data));
        form.field(UiField.bool(PERSIST_FIELD, "Keep this run in history", false).asEditable()
                .hint("A run that halts is always kept, so it can be resumed."));
        // Two hops: the POST answers with the live-run page, then the event bus
        // opens the GET stream that starts the execution.
        form.action(UiAction.primary("run", "Run").icon("flash")
                .onClick(UiTrigger.api("POST", BASE + "/" + wf + "/run/start", "run-form")));
        form.action(UiAction.secondary("back", "Back").icon("back")
                .onClick(UiTrigger.go(BASE + "/" + wf)));
        return UiPage.of(BASE + "/" + wf + "/run", form);
    }

    /** Last submitted run inputs per workflow — this app run only; kept runs fill the gap after a restart. */
    private final Map<String, Map<String, String>> lastRunInputs = new ConcurrentHashMap<>();

    /** What the user submitted last, else the newest kept run's values for the declared params. */
    private Map<String, String> lastParams(String wf, WorkflowData data) {
        Map<String, String> remembered = lastRunInputs.get(wf);
        if (remembered != null) {
            return remembered;
        }
        Schema params = data.getParams();
        if (params == null || params.getProperties() == null || params.getProperties().isEmpty()) {
            return Map.of();
        }
        Map<String, String> fromRecord = new LinkedHashMap<>();
        List<WorkflowInstanceSnapshot> records = service.instancesOf(wf);
        if (!records.isEmpty()) {
            WorkflowRunService.RunReport report = service.traceReport(records.get(0));
            if (report.scope() != null && report.scope().variables() != null) {
                for (WorkflowRunService.VarSnapshot var : report.scope().variables()) {
                    if (params.getProperties().containsKey(var.name()) && var.value() != null) {
                        fromRecord.put(var.name(), var.value());
                    }
                }
            }
        }
        return fromRecord;
    }

    /** Browse dialog: directories navigate, files pick, the current directory is pickable too. */
    @GetMapping("/{wf}/browse/{param}")
    public UiPatch browse(@PathVariable String wf, @PathVariable String param,
                          @RequestParam(required = false) String dir) throws IOException {
        require(wf);
        Path current = resolveBrowseDir(dir);
        String rel = relativize(current);

        UiList list = UiList.of("browse-list", rel.isEmpty() ? "(base directory)" : rel);
        if (!current.equals(browseBase)) {
            String parent = relativize(current.getParent());
            list.item(UiList.Item.of("up", "⬆️  ..")
                    .onClick(UiTrigger.api("GET", browseUrl(wf, param, parent))));
        }
        List<Path> entries;
        try (var stream = Files.list(current)) {
            entries = stream.filter(p -> !p.getFileName().toString().startsWith("."))
                    .sorted(Comparator
                            .comparing((Path p) -> !Files.isDirectory(p))
                            .thenComparing(p -> p.getFileName().toString().toLowerCase()))
                    .toList();
        }
        for (Path entry : entries) {
            String name = entry.getFileName().toString();
            String entryRel = relativize(entry);
            boolean isDir = Files.isDirectory(entry);
            list.item(UiList.Item.of("e-" + name, (isDir ? "📁 " : "📄 ") + name)
                    .onClick(isDir
                            ? UiTrigger.api("GET", browseUrl(wf, param, entryRel))
                            : UiTrigger.api("GET", pickUrl(wf, param, entryRel))));
        }

        UiStack body = UiStack.of("browse-body").gap(8)
                .child(list)
                .child(UiAction.primary("pick-dir", "Use this directory").icon("check")
                        .dispatch("GET", pickUrl(wf, param, rel)))
                .child(UiAction.secondary("cancel-browse", "Cancel").icon("cancel")
                        .dispatch("POST", BASE + "/close-dialog"));
        return openDialog("Choose — " + param, body);
    }

    /** Closes the chooser and re-renders the run form's field with the picked path. */
    @GetMapping("/{wf}/browse/{param}/pick")
    public UiPatch pick(@PathVariable String wf, @PathVariable String param,
                        @RequestParam String path) {
        WorkflowData data = require(wf);
        Schema prop = requireParam(data, param);
        // Round-trip through the resolver to reject anything outside the base.
        String rel = relativize(resolveBrowseDirOrFile(path));
        UiField field = ParamFormFields.field(param, prop, data.getParams().isRequired(param), rel,
                BASE + "/" + wf + "/browse/" + enc(param));
        return closeDialog().patch(UiPatch.Operation.replace(param, field));
    }

    private String browseUrl(String wf, String param, String dir) {
        String url = BASE + "/" + wf + "/browse/" + enc(param);
        return dir == null || dir.isEmpty()
                ? url
                : url + "?dir=" + UriUtils.encodeQueryParam(dir, StandardCharsets.UTF_8);
    }

    private String pickUrl(String wf, String param, String path) {
        return BASE + "/" + wf + "/browse/" + enc(param) + "/pick?path="
                + UriUtils.encodeQueryParam(path == null ? "" : path, StandardCharsets.UTF_8);
    }

    /** Resolves a relative directory inside the browse base; anything else lands back at the base. */
    private Path resolveBrowseDir(String dir) {
        Path resolved = resolveBrowseDirOrFile(dir);
        return Files.isDirectory(resolved) ? resolved : browseBase;
    }

    private Path resolveBrowseDirOrFile(String rel) {
        if (rel == null || rel.isBlank()) {
            return browseBase;
        }
        Path resolved = browseBase.resolve(rel).normalize();
        return resolved.startsWith(browseBase) ? resolved : browseBase;
    }

    private String relativize(Path path) {
        return browseBase.relativize(path.toAbsolutePath().normalize()).toString();
    }

    /**
     * Streaming run, hop 1: parks the params as a pending {@link LiveRun} and
     * answers with the live-run page; the bus renders it before opening the
     * stream, so every patch finds its target already in the DOM.
     */
    @PostMapping("/{wf}/run/start")
    public UiPage startRun(@PathVariable String wf, @RequestBody Map<String, Object> params) {
        WorkflowData data = require(wf);
        boolean persist = Boolean.parseBoolean(String.valueOf(params.remove(PERSIST_FIELD)));
        Map<String, String> remembered = new LinkedHashMap<>();
        params.forEach((k, v) -> { if (v != null) remembered.put(k, String.valueOf(v)); });
        lastRunInputs.put(wf, remembered);
        Map<String, Object> typed = paramCoercion.coerce(data.getParams(), params);

        String runId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        liveRuns.put(runId, new LiveRun(wf, data, typed, persist, null, "wf-run-live-" + runId));
        evictFinishedLiveRuns();
        return liveRunPage(wf, runId, liveRuns.get(runId));
    }

    /**
     * F5 / bookmark target for a streamed run, so a reloaded tab re-attaches;
     * unknown ids (app restart, evicted) fall back to the run form.
     */
    @GetMapping("/{wf}/run/live/{runId}")
    public UiPage liveRun(@PathVariable String wf, @PathVariable String runId) {
        LiveRun run = liveRuns.get(runId);
        if (run == null) {
            return runForm(wf);
        }
        if (run.report != null) {
            return renderRun(wf, run.report);
        }
        return liveRunPage(wf, runId, run);
    }

    /**
     * Streaming run, hop 2: the first connect starts the execution, later ones
     * re-attach and get the current state as the first frame. {@code lastSeq} is
     * ignored: every frame replaces the whole panel, so nothing incremental is missed.
     */
    @GetMapping(value = "/{wf}/run/live/{runId}/stream",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter>
            liveRunStream(@PathVariable String wf, @PathVariable String runId,
                          @RequestParam(required = false) Long lastSeq) {
        LiveRun run = liveRuns.get(runId);
        if (run == null) {
            return ResponseEntity.notFound().build();
        }

        var emitter = new SseEmitter(0L);
        run.view.attach(emitter);

        if (run.report != null || run.failure != null) {
            // Finished between page render and connect: replay the outcome, close.
            if (run.report != null) {
                run.view.finish(renderRun(wf, run.report).getNode());
            } else {
                run.view.fail(run.failure);
            }
            run.view.complete();
        } else if (run.started.compareAndSet(false, true)) {
            runStreamExecutor.submit(runContext.carry(() -> {
                try {
                    WorkflowRunService.RunReport report;
                    if (run.snapshot != null) {
                        report = service.resume(run.wf, run.data, run.snapshot, run.typed, run.view);
                    } else {
                        report = service.run(run.wf, run.data, run.typed, run.view, run.persist);
                    }
                    run.report = report;
                    run.view.finish(renderRun(wf, report).getNode());
                } catch (Exception e) {
                    run.failure = e;
                    run.view.fail(e);
                } finally {
                    run.view.complete();
                }
            }));
        }
        return ResponseEntity.ok().body(emitter);
    }

    /** In-flight and recently finished streamed runs, keyed by generated run id. */
    private final Map<String, LiveRun> liveRuns = new ConcurrentHashMap<>();

    /** One streamed run; the report is kept so F5 on the live URL still renders the outcome. */
    private final class LiveRun {
        /** The id the workflow is stored under. */
        final String wf;
        final WorkflowData data;
        final Map<String, Object> typed;
        final boolean persist;
        final LiveRunView view;
        /** Non-null when this live run RESUMES a suspended instance. */
        final WorkflowInstanceSnapshot snapshot;
        final AtomicBoolean started =
                new AtomicBoolean();
        volatile WorkflowRunService.RunReport report;
        volatile Exception failure;

        LiveRun(String wf, WorkflowData data, Map<String, Object> typed, boolean persist) {
            this(wf, data, typed, persist, null);
        }

        LiveRun(String wf, WorkflowData data, Map<String, Object> typed, boolean persist,
                WorkflowInstanceSnapshot snapshot) {
            this(wf, data, typed, persist, snapshot, "wf-run-live");
        }

        LiveRun(String wf, WorkflowData data, Map<String, Object> typed, boolean persist,
                WorkflowInstanceSnapshot snapshot, String channelId) {
            this.wf = wf;
            this.data = data;
            this.typed = typed;
            this.persist = persist;
            this.snapshot = snapshot;
            this.view = new LiveRunView(wf, channelId);
        }
    }

    /** The live-run page: current progress panel + the resume-stream entry. */
    private UiPage liveRunPage(String wf, String runId, LiveRun run) {
        String href = BASE + "/" + wf + "/run/live/" + runId;
        UiPage page = UiPage.of(href, run.view.progressNode());
        page.setActiveStreams(List.of(UiPage.ActiveStream.of(
                run.view.channelId, href + "/stream", "Workflow " + wf, href)));
        return page;
    }

    /** Bounded memory: once the map grows, drop everything already finished. */
    private void evictFinishedLiveRuns() {
        if (liveRuns.size() > 50) {
            liveRuns.entrySet().removeIf(e ->
                    e.getValue().report != null || e.getValue().failure != null);
        }
    }

    /**
     * The live progress view pushed over the run stream: one row per executed
     * leaf step, since containers would sit "running" for the whole loop.
     */
    private final class LiveRunView implements WorkflowEventListener {

        /**
         * Unique per live run: the SPA's event bus skips reconnecting a channel it
         * has already seen, so a fixed id would break streaming after the first run.
         */
        final String channelId;

        private final class Row {
            final Object key;
            final String name;
            final String type;
            String state = "running";
            final long startMs = System.currentTimeMillis();
            long endMs;
            String error;

            Row(Object key, String name, String type) {
                this.key = key;
                this.name = name;
                this.type = type;
            }
        }

        private final String wf;
        /** The currently attached client, if any — replaced on reconnect (F5). */
        private SseEmitter emitter;
        private final List<Row> rows = new ArrayList<>();

        LiveRunView(String wf, String channelId) {
            this.wf = wf;
            this.channelId = channelId;
        }

        /** Points live patches at (a new) client and replays the current state. */
        synchronized void attach(SseEmitter next) {
            var previous = this.emitter;
            this.emitter = next;
            if (previous != null && previous != next) {
                try { previous.complete(); } catch (Exception ignored) { }
            }
            push();
        }

        /** Closes the attached client's stream, if one is still connected. */
        synchronized void complete() {
            if (emitter != null) {
                try { emitter.complete(); } catch (Exception ignored) { }
            }
        }

        @Override
        public synchronized void beforeStepExecute(StepInstance<?> step) {
            if (step instanceof StepContainerInstance) return;
            var cfg = step.getConfig();
            rows.add(new Row(step,
                    cfg.getName() != null ? cfg.getName() : "(unnamed)", cfg.getType()));
            push();
        }

        @Override
        public synchronized void afterStepExecute(StepInstance<?> step) {
            closeRow(step, "done", null);
        }

        @Override
        public synchronized void onStepExecuteError(StepInstance<?> step, Exception e) {
            closeRow(step, "error", e.getMessage());
        }

        synchronized void finish(UiNode finalView) {
            sendPatch(UiPatch.of().patch(UiPatch.Operation.replace(channelId, finalView)));
        }

        synchronized void fail(Exception e) {
            sendPatch(UiPatch.of()
                    .patch(UiPatch.Operation.replace(channelId, progressNode()))
                    .toast(UiToast.error(String.valueOf(e.getMessage())).title("Workflow run failed")));
        }

        private void closeRow(Object key, String state, String error) {
            for (int i = rows.size() - 1; i >= 0; i--) {
                Row row = rows.get(i);
                if (row.key == key && "running".equals(row.state)) {
                    row.state = state;
                    row.endMs = System.currentTimeMillis();
                    row.error = error;
                    break;
                }
            }
            push();
        }

        private void push() {
            sendPatch(UiPatch.of().patch(UiPatch.Operation.replace(channelId, progressNode())));
        }

        private UiNode progressNode() {
            UiStack panel = UiStack.of(channelId).gap(6);
            // The header lives inside the streamed node, so the finished view
            // (with its own header) replaces it instead of stacking a second bar.
            UiList header = UiList.of(channelId + ":header", wf).icon("workflow");
            header.action(UiAction.secondary(channelId + ":back", "Back to workflow").icon("back")
                    .onClick(UiTrigger.go(BASE + "/" + wf)));
            panel.child(header);
            panel.child(UiText.of(channelId + ":status", "Running…").withCssClass("wf-run-meta"));
            // The same row grammar as the editor and the finished trace:
            // icon, type, name — joined rows, the state at the row's end.
            UiStack list = UiStack.of(channelId + ":rows");
            list.withCssClass("wf-body");
            for (int i = 0; i < rows.size(); i++) {
                Row row = rows.get(i);
                String rid = channelId + ":row:" + i;
                UiStack line = UiStack.of(rid)
                        .direction(UiStack.Direction.HORIZONTAL).gap(10)
                        .child(UiIcon.of(rid + ":icon",
                                        WorkflowUiBuilder.iconFor(row.type))
                                .withCssClass("wf-step-icon"))
                        .child(UiText.of(rid + ":type", row.type).withCssClass("wf-step-type"))
                        .child(UiText.of(rid + ":name", row.name).withCssClass("wf-step-name"));
                if (row.endMs > 0) {
                    line.child(UiText.of(rid + ":duration", (row.endMs - row.startMs) + " ms")
                            .withCssClass("wf-run-meta"));
                }
                switch (row.state) {
                    case "running" -> line.child(UiText.of(rid + ":state", "RUNNING")
                            .withCssClass("wf-run-state"));
                    case "error" -> line.child(UiText.of(rid + ":state", "ERROR")
                            .withCssClass("wf-run-state wf-run-state--error"));
                    default -> { }
                }
                if (row.error != null) {
                    line.child(UiText.of(rid + ":error", row.error)
                            .withCssClass("wf-run-error-text"));
                }
                line.withCssClass("wf-step");
                list.child(line);
            }
            if (rows.isEmpty()) {
                list.child(UiText.of(channelId + ":empty", "Starting…"));
            }
            panel.child(list);
            return panel;
        }

        private void sendPatch(UiPatch patch) {
            if (emitter == null) {
                return;     // no client yet — state accumulates in the rows
            }
            try {
                emitter.send(SseEmitter.event()
                        .name("patch")
                        .data(objectMapper.writeValueAsString(patch)));
            } catch (Exception e) {
                // Client went away; the run continues.
            }
        }
    }

    /** Non-streaming run: renders the finished run, step trace first and outcome last. */
    @PostMapping("/{wf}/run")
    public UiPage run(@PathVariable String wf, @RequestBody Map<String, Object> params) {
        WorkflowData data = require(wf);
        boolean persist = Boolean.parseBoolean(String.valueOf(params.remove(PERSIST_FIELD)));
        Map<String, String> remembered = new LinkedHashMap<>();
        params.forEach((k, v) -> { if (v != null) remembered.put(k, String.valueOf(v)); });
        lastRunInputs.put(wf, remembered);
        // The form submits strings; the params schema says which are really arrays, numbers, booleans.
        Map<String, Object> typed = paramCoercion.coerce(data.getParams(), params);

        // Runs in the host's context, so its steps act for the signed-in user.
        WorkflowRunService.RunReport report = runContext.call(() -> service.run(wf, data, typed, null, persist));
        return renderRun(wf, report);
    }

    /** Asks for what the suspension is waiting on (its {@code resumeParams}), then continues. */
    @PostMapping("/{wf}/instance/{instanceId}/continue")
    public UiPatch continuePicker(@PathVariable String wf, @PathVariable String instanceId) {
        WorkflowData data = require(wf);
        WorkflowInstanceSnapshot snapshot = requireHalted(wf, instanceId);
        HaltData halt = WorkflowInstanceSnapshots.pendingHalt(data, snapshot).orElse(null);

        String url = BASE + "/" + wf + "/instance/" + enc(instanceId) + "/resume";
        UiForm form = resumeForm(halt, data, snapshot, url);
        form.action(UiAction.secondary("cancel", "Cancel").icon("cancel")
                .onClick(UiTrigger.api("POST", BASE + "/" + wf + "/close-dialog")));
        return openDialog("Continue this run", form);
    }

    /**
     * A {@link FormStepData} brings its own form; any other halt gets fields from
     * its {@code resumeParams}. The fields' ids become the params the run resumes with.
     */
    private UiForm resumeForm(HaltData halt, WorkflowData data,
                              WorkflowInstanceSnapshot snapshot, String url) {
        // formFrom names a scope variable holding a form whose fields depend on runtime data.
        if (halt instanceof FormStepData fs && fs.getFormFrom() != null && !fs.getFormFrom().isBlank()) {
            UiForm dynamic = dynamicForm(fs.getFormFrom(), data, snapshot);
            if (dynamic != null) {
                dynamic.action(UiAction.primary("go", "Continue").icon("forward")
                        .dispatch("POST", url, dynamic.getId()));
                return dynamic;
            }
        }
        if (halt instanceof FormStepData fs && fs.getForm() instanceof UiForm authored) {
            authored.action(UiAction.primary("go", "Continue").icon("forward")
                    .dispatch("POST", url, authored.getId()));
            return authored;
        }
        Schema expected = halt == null ? Schema.object() : halt.getResumeParams();
        UiForm form = UiForm.of("resume-form", ParamFormFields.isEmpty(expected)
                ? "Nothing is expected — continue where it stopped."
                : "This run is waiting for:");
        ParamFormFields.addTo(form, expected);
        form.action(UiAction.primary("go", "Continue").icon("forward").dispatch("POST", url, "resume-form"));
        return form;
    }

    /**
     * The instance is restored for the lookup, so variable resolution uses the
     * engine's own scope semantics and fingerprint check, not a reimplementation.
     */
    private UiForm dynamicForm(String variable, WorkflowData data, WorkflowInstanceSnapshot snapshot) {
        WorkflowInstance instance =
                WorkflowInstanceSnapshots.restore(
                        data, snapshot, SpiWorkflowContextFactory.create(json).instantiate(data.getName()));
        Object value = instance.getVariableScope().getVariableValue(variable);
        if (value == null) {
            return null;
        }
        try {
            if (value instanceof String json) {
                return (UiForm) objectMapper.readValue(json, UiNode.class);
            }
            return (UiForm) objectMapper.convertValue(value, UiNode.class);
        } catch (RuntimeException | JacksonException e) {
            throw new IllegalStateException("formFrom variable '" + variable
                    + "' does not hold a valid form: " + e.getMessage(), e);
        }
    }

    /** Streaming resume, hop 1, the same two-hop pattern as {@code /run/start}. */
    @PostMapping("/{wf}/instance/{instanceId}/resume/start")
    public UiPage startResume(@PathVariable String wf, @PathVariable String instanceId,
                              @RequestBody Map<String, Object> params) {
        WorkflowData data = require(wf);
        WorkflowInstanceSnapshot snapshot = requireHalted(wf, instanceId);
        Schema expected = WorkflowInstanceSnapshots.pendingHalt(data, snapshot)
                .map(HaltData::getResumeParams).orElse(null);
        Map<String, Object> typed = paramCoercion.coerce(expected, params);

        String runId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        liveRuns.put(runId, new LiveRun(wf, data, typed, true, snapshot, "wf-run-live-" + runId));
        evictFinishedLiveRuns();
        return liveRunPage(wf, runId, liveRuns.get(runId));
    }

    /** Continues a suspended run with the values the halt was waiting for. */
    @PostMapping("/{wf}/instance/{instanceId}/resume")
    public UiPage resumeInstance(@PathVariable String wf, @PathVariable String instanceId,
                                 @RequestBody Map<String, Object> params) {
        WorkflowData data = require(wf);
        WorkflowInstanceSnapshot snapshot = requireHalted(wf, instanceId);
        Schema expected = WorkflowInstanceSnapshots.pendingHalt(data, snapshot)
                .map(HaltData::getResumeParams).orElse(null);
        return resumeAndRender(wf, data, snapshot, paramCoercion.coerce(expected, params));
    }

    private UiPage resumeAndRender(String wf, WorkflowData data,
                                   WorkflowInstanceSnapshot snapshot, Map<String, Object> params) {
        WorkflowRunService.RunReport report = runContext.call(() -> service.resume(wf, data, snapshot, params));
        return renderRun(wf, report);
    }

    private WorkflowInstanceSnapshot requireInstance(String wf, String instanceId) {
        return service.requireInstance(wf, instanceId);
    }

    private WorkflowInstanceSnapshot requireHalted(String wf, String instanceId) {
        return service.requireHalted(wf, instanceId);
    }

    private UiPage renderRun(String wf, WorkflowRunService.RunReport report) {
        // Parked so the per-step dialogs have something to fetch after the run is over.
        String runId = runStore.put(report);

        String base = "run:" + wf;
        UiList header = UiList.of(base + ":header", wf).icon("workflow");
        header.action(UiAction.secondary(base + ":back", "Back to workflow").icon("back")
                .onClick(UiTrigger.go(BASE + "/" + wf)));
        header.action(UiAction.secondary(base + ":scope", "Variable scope")
                .onClick(UiTrigger.api("GET", runUrl(wf, runId, "scope"))));
        header.action(UiAction.primary(base + ":rerun", "Run again").icon("refresh")
                .onClick(UiTrigger.go(BASE + "/" + wf + "/run")));

        UiStack page = UiStack.of(base + ":trace");
        page.withCssClass("wf-body");

        // The root's Input shows only the declared params, not the scope's end state.
        Set<String> declaredParams = declaredParams(wf);
        for (WorkflowRunService.RunEntry e : report.roots()) {
            page.child(runStepNode(wf, runId, base, e, declaredParams));
        }

        page.child(outcomeBanner(base, report));

        UiStack actionStack = UiStack.of(base + ":actions")
                .direction(UiStack.Direction.HORIZONTAL).gap(8);
        // Finished kept runs carry an instanceId too, so the outcome decides.
        if (report.outcome() == WorkflowRunService.Outcome.HALTED && report.instanceId() != null) {
            // Suspended: Resume/Log tabs; a Continue button if the snapshot is unreadable.
            try {
                WorkflowData data = require(wf);
                WorkflowInstanceSnapshot snapshot = requireInstance(wf, report.instanceId());
                HaltData halt = WorkflowInstanceSnapshots.pendingHalt(data, snapshot).orElse(null);
                String resumeUrl = BASE + "/" + wf + "/instance/"
                        + enc(report.instanceId()) + "/resume/start";
                UiForm form = resumeForm(halt, data, snapshot, resumeUrl);
                var tabs = UiSection.of(base + ":halt-tabs", null)
                        .section("resume", "Resume", form)
                        .section("log", "Log", page);
                UiStack halted = UiStack.of(base + ":halted").gap(8).child(header).child(tabs);
                return UiPage.of(BASE + "/" + wf + "/run", halted);
            } catch (RuntimeException e) {
                actionStack.child(UiAction.primary("continue", "Continue this run").icon("forward")
                        .dispatch("POST", BASE + "/" + wf + "/instance/"
                                + enc(report.instanceId()) + "/continue"));
            }
        }
        if (!actionStack.getChildren().isEmpty()) {
            page.child(actionStack);
        }

        return UiPage.of(BASE + "/" + wf + "/run",
                UiStack.of(base).gap(8).child(header).child(page));
    }

    /**
     * One executed step with what it ran inside itself indented beneath, so a run
     * reads as the workflow it came from rather than as a flat log.
     */
    private UiNode runStepNode(String wf, String runId, String base,
                               WorkflowRunService.RunEntry e,
                               Set<String> declaredParams) {
        String rid = base + ":" + e.index();
        UiNode card = runStepCard(wf, runId, rid, e.index(), e, declaredParams);

        if (e.children().isEmpty()) {
            return card;
        }
        UiStack inner = UiStack.of(rid + ":children");
        inner.withCssClass("wf-nested");
        for (WorkflowRunService.RunEntry child : e.children()) {
            inner.child(runStepNode(wf, runId, base, child, declaredParams));
        }
        UiStack group = UiStack.of(rid + ":group").child(card).child(inner);
        group.withCssClass("wf-step-group");
        return group;
    }

    /**
     * One executed step as one line; the state shows only when it is not plain
     * success, because a log where every row says FINISHED says nothing.
     */
    private UiNode runStepCard(String wf, String runId, String rid, int index,
                               WorkflowRunService.RunEntry e,
                               Set<String> declaredParams) {
        UiStack row = UiStack.of(rid)
                .direction(UiStack.Direction.HORIZONTAL).gap(10)
                .child(UiIcon.of(rid + ":icon",
                                WorkflowUiBuilder.iconFor(e.type()))
                        .withCssClass("wf-step-icon"))
                .child(UiText.of(rid + ":type", e.type()).withCssClass("wf-step-type"))
                .child(UiAction.link(rid + ":open", e.name())
                        .onClick(UiTrigger.api("GET", runStepUrl(wf, runId, index, "details")))
                        .withCssClass("wf-step-name"))
                .child(UiText.of(rid + ":duration", e.durationInMs() + " ms")
                        .withCssClass("wf-run-meta"));
        if (!"FINISHED".equals(e.state())) {
            row.child(UiText.of(rid + ":state", e.state())
                    .withCssClass("wf-run-state wf-run-state--" + e.state().toLowerCase(Locale.ROOT)));
        }
        // A failed step assigned nothing, so no arrow on an error row.
        if (e.error() == null && e.assignedVar() != null && !e.assignedVar().isBlank()) {
            String assigned = valueOrDash(e.result());
            if (assigned.length() > 60) {
                assigned = assigned.substring(0, 60) + "…";
            }
            row.child(UiText.of(rid + ":assign", "→ " + e.assignedVar() + " = " + assigned)
                    .withCssClass("wf-step-var"));
        }
        row.withCssClass("wf-step");
        return row;
    }

    /** Everything about one executed step, as one dialog with tabs. */
    @GetMapping("/{wf}/run/{runId}/step/{index}/details")
    public UiPatch runStepDetails(@PathVariable String wf, @PathVariable String runId,
                                  @PathVariable int index) {
        WorkflowRunService.RunEntry e = runEntry(runId, index);
        String id = "run-details";

        UiStack general = UiStack.of(id + ":general").gap(6);
        general.child(UiStack.of(id + ":head")
                .direction(UiStack.Direction.HORIZONTAL).gap(8)
                .child(UiText.of(id + ":type", e.type()).withCssClass("wf-step-type"))
                .child(UiText.of(id + ":state", e.state())
                        .withCssClass("wf-run-state wf-run-state--" + e.state().toLowerCase(Locale.ROOT)))
                .child(UiText.of(id + ":timing", timing(e)).withCssClass("wf-run-meta")));

        // The root's scope is the run's whole end state, so only the declared params are its Input.
        String input = "workflow".equals(e.type())
                ? ownVarsFiltered(e.scope(), declaredParams(wf))
                : ownVarsFull(e.scope());
        if (input != null) {
            general.child(labelledCollapsible(id + ":input", "Input", input, "wf-run-result"));
        }
        if (e.error() != null) {
            general.child(labelledCollapsible(id + ":output", "Error", e.error(), "wf-run-error-text"));
        } else {
            general.child(labelledCollapsible(id + ":output", "Output", valueOrDash(e.result()), "wf-run-result"));
        }
        if (e.assignedVar() != null && !e.assignedVar().isBlank()) {
            general.child(labelled(id + ":assigned", "Assigned to", e.assignedVar()));
        }
        if (e.ref() != null) {
            // The editor's own step-detail dialog, so the definition looks the same from a run.
            general.child(UiAction.secondary(id + ":definition", "Step Definition")
                    .onClick(UiTrigger.api("GET", stepUrl(wf, e.ref(), ""))));
        }

        var tabs = UiSection.of(id + ":tabs", null)
                .section("details", "Details", general)
                .section("log", "Log", logBody(e))
                .section("scope", "Variable scope",
                        scopeTree("step-scope", e.name() + "  (" + e.type() + ")", e.scope()))
                .section("instance", "StepInstance",
                        UiText.of(id + ":instance", e.instanceJson()).withCssClass("wf-run-json"));
        return openDialog(e.type() + " — " + e.name(), tabs);
    }

    private Set<String> declaredParams(String wf) {
        try {
            Schema params = require(wf).getParams();
            return params != null && params.getProperties() != null
                    ? params.getProperties().keySet() : Set.of();
        } catch (RuntimeException ignored) {
            return Set.of();
        }
    }

    private UiNode logBody(WorkflowRunService.RunEntry entry) {
        UiStack body = UiStack.of("run-log").gap(2);
        if (entry.logs().isEmpty()) {
            body.child(UiText.of("run-log:empty", "This step logged nothing.")
                    .withCssClass("wf-run-result"));
        } else {
            int i = 0;
            for (WorkflowRunService.LogLine line : entry.logs()) {
                body.child(UiText.of("run-log:" + (i++), line.level() + "  " + line.message())
                        .withCssClass("wf-run-log-line"));
            }
        }
        return body;
    }

    /** The step's log lines, in the order the engine emitted them. */
    @GetMapping("/{wf}/run/{runId}/step/{index}/log")
    public UiPatch runStepLog(@PathVariable String wf, @PathVariable String runId,
                              @PathVariable int index) {
        WorkflowRunService.RunEntry entry = runEntry(runId, index);
        return openDialog("Log — " + entry.name(), logBody(entry));
    }

    /** The step instance's own state as JSON (definition, timings, result). */
    @GetMapping("/{wf}/run/{runId}/step/{index}/instance")
    public UiPatch runStepInstance(@PathVariable String wf, @PathVariable String runId,
                                   @PathVariable int index) {
        WorkflowRunService.RunEntry entry = runEntry(runId, index);
        UiNode body = UiText.of("run-instance", entry.instanceJson())
                .withCssClass("wf-run-json");
        return openDialog("StepInstance — " + entry.name(), body);
    }

    /** The run's own variable scope as the run left it, not any step's. */
    @GetMapping("/{wf}/run/{runId}/scope")
    public UiPatch runScope(@PathVariable String wf, @PathVariable String runId) {
        WorkflowRunService.RunReport report = runStore.find(runId)
                .orElseThrow(() -> new IllegalArgumentException("This run is no longer available."));
        return openDialog("Variable scope — " + wf,
                scopeTree("run-scope", "Workflow instance", report.scope()));
    }

    /** The scope of one step as it stood when that step finished. */
    @GetMapping("/{wf}/run/{runId}/step/{index}/scope")
    public UiPatch runStepScope(@PathVariable String wf, @PathVariable String runId,
                                @PathVariable int index) {
        WorkflowRunService.RunEntry entry = runEntry(runId, index);
        return openDialog("Variable scope — " + entry.name(),
                scopeTree("step-scope", entry.name() + "  (" + entry.type() + ")", entry.scope()));
    }

    /**
     * A scope as a tree, shaped the way a lookup walks it; the inner scope is open
     * and the parents collapsed, since what the step declared is usually the answer.
     */
    private UiTree scopeTree(String id, String title, WorkflowRunService.ScopeSnapshot scope) {
        UiTree tree = UiTree.of(id, title);
        if (scope == null) {
            tree.node(UiTreeNode.of(id + ":empty", "(no scope recorded)"));
            return tree;
        }
        tree.node(scopeNode(id, scope, true));
        return tree;
    }

    private UiTreeNode scopeNode(String id, WorkflowRunService.ScopeSnapshot scope, boolean open) {
        UiTreeNode node = UiTreeNode.of(id, scope.name()).icon("◻").open(open);

        if (scope.variables().isEmpty()) {
            node.child(UiTreeNode.of(id + ":empty", "(no variables)"));
        } else {
            int v = 0;
            for (WorkflowRunService.VarSnapshot var : scope.variables()) {
                node.child(variableNode(id + ":" + (v++), var));
            }
        }

        if (scope.parentScope() != null) {
            UiTreeNode parent = UiTreeNode.of(id + ":parent", "parentScope").open(false);
            parent.child(scopeNode(id + ":parent:scope", scope.parentScope(), false));
            node.child(parent);
        }
        return node;
    }

    /**
     * Maps and collections become collapsed branches: {@code env} printed inline
     * would drown out every variable the workflow set.
     */
    private UiTreeNode variableNode(String id, WorkflowRunService.VarSnapshot var) {
        if (!var.hasEntries()) {
            return UiTreeNode.of(id, var.name() + " = " + var.value() + "   [" + var.type() + "]");
        }
        UiTreeNode node = UiTreeNode.of(id, var.name() + "   [" + var.type()
                + ", " + var.value() + "]").open(false);
        int i = 0;
        for (WorkflowRunService.VarSnapshot entry : var.entries()) {
            node.child(variableNode(id + ":" + (i++), entry));
        }
        return node;
    }

    private WorkflowRunService.RunEntry runEntry(String runId, int index) {
        WorkflowRunService.RunReport report = runStore.find(runId)
                .orElseThrow(() -> new IllegalArgumentException("This run is no longer available."));
        List<WorkflowRunService.RunEntry> steps = report.steps();
        if (index < 0 || index >= steps.size()) {
            throw new IllegalArgumentException("No step " + index + " in this run.");
        }
        return steps.get(index);
    }

    private static String runUrl(String wf, String runId, String op) {
        return BASE + "/" + wf + "/run/" + runId + "/" + op;
    }

    private static String runStepUrl(String wf, String runId, int index, String op) {
        return BASE + "/" + wf + "/run/" + runId + "/step/" + index + "/" + op;
    }

    /** A "Label: value" line — label muted, value in the given (monospace) class. */
    private UiNode labelled(String id, String label, String value) {
        return labelled(id, label, value, "wf-run-result");
    }

    /** Values above this length collapse behind a summary line in the run view. */
    private static final int INLINE_VALUE_LIMIT = 160;

    /**
     * Long values collapse behind a summary line so step cards stay scannable;
     * the collapse is client-side, so the user's toggle survives re-renders.
     */
    private UiNode labelledCollapsible(String id, String label, String value, String valueClass) {
        if (value == null || (value.length() <= INLINE_VALUE_LIMIT && !value.contains("\n"))) {
            return labelled(id, label, value, valueClass);
        }
        String firstLine = value.strip();
        int newline = firstLine.indexOf('\n');
        if (newline >= 0) firstLine = firstLine.substring(0, newline);
        if (firstLine.length() > 90) firstLine = firstLine.substring(0, 90);
        String summary = label + " (" + readableSize(value.length()) + ")  " + firstLine + "…";
        UiList list = UiList.of(id, null).withCssClass("wf-run-collapsible");
        list.item(UiList.Item.of(id + ":item", label)
                .content(UiText.of(id + ":v", value).withCssClass(valueClass))
                .collapsibleClient(summary, id + ":sum"));
        return list;
    }

    private static String readableSize(int chars) {
        return chars < 1024 ? chars + " chars" : String.format("%.1f KB", chars / 1024.0);
    }

    private UiNode labelled(String id, String label, String value, String valueClass) {
        return UiStack.of(id).direction(UiStack.Direction.HORIZONTAL).gap(6)
                .child(UiText.of(id + ":k", label).withCssClass("wf-run-label"))
                .child(UiText.of(id + ":v", value).withCssClass(valueClass));
    }

    /** Only the given variable names (the declared params), one per line; null when none present. */
    private static String ownVarsFiltered(WorkflowRunService.ScopeSnapshot scope,
                                          Set<String> names) {
        if (scope == null || scope.variables().isEmpty() || names.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (WorkflowRunService.VarSnapshot var : scope.variables()) {
            if (var.name() == null || !names.contains(var.name())) continue;
            String value = var.hasEntries() ? "[" + var.value() + "]" : var.value();
            if (sb.length() > 0) sb.append('\n');
            sb.append(var.name()).append(" = ").append(value);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** Like {@link #ownVars} but uncut, one variable per line — for collapsibles. */
    private static String ownVarsFull(WorkflowRunService.ScopeSnapshot scope) {
        if (scope == null || scope.variables().isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (WorkflowRunService.VarSnapshot var : scope.variables()) {
            if (var.name() == null || var.name().isBlank() || "env".equals(var.name())) continue;
            String value = var.hasEntries() ? "[" + var.value() + "]" : var.value();
            if (sb.length() > 0) sb.append('\n');
            sb.append(var.name()).append(" = ").append(value);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /**
     * The variables of a step's own scope as one compact {@code name=value} line;
     * {@code env} is skipped because it is the whole process environment.
     */
    private static String ownVars(WorkflowRunService.ScopeSnapshot scope) {
        if (scope == null || scope.variables().isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (WorkflowRunService.VarSnapshot var : scope.variables()) {
            if (var.name() == null || var.name().isBlank() || "env".equals(var.name())) continue;
            String value = var.hasEntries() ? "[" + var.value() + "]" : var.value();
            if (value != null && value.length() > 80) {
                value = value.substring(0, 80) + "…";
            }
            if (sb.length() > 0) sb.append(",  ");
            sb.append(var.name()).append('=').append(value);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** The closing banner: what the run produced, colour-coded by outcome. */
    private UiNode outcomeBanner(String base, WorkflowRunService.RunReport report) {
        String headline;
        String detail;
        String modifier;
        switch (report.outcome()) {
            case SUCCESS -> {
                headline = "✓ Success";
                detail = "Result: " + valueOrDash(report.result());
                modifier = "success";
            }
            case HALTED -> {
                headline = "⏸ Halted";
                detail = "The workflow suspended at a halt step and can be continued."
                        + (report.result() == null ? "" : " Result so far: " + report.result());
                modifier = "halted";
            }
            default -> {
                headline = "✗ Failed";
                detail = report.error();
                modifier = "error";
            }
        }
        UiStack banner = UiStack.of(base + ":outcome").gap(4)
                .child(UiText.of(base + ":outcome:headline", headline)
                        .withCssClass("wf-run-outcome-headline"))
                .child(UiText.of(base + ":outcome:detail", detail)
                        .withCssClass("wf-run-outcome-detail"));
        banner.withCssClass("wf-run-outcome wf-run-outcome--" + modifier);
        return banner;
    }

    private static String valueOrDash(String value) {
        return value == null || value.isBlank() || "null".equals(value) ? "—" : value;
    }

    /** Millisecond precision: most steps finish inside one millisecond, and a
     *  second-resolution stamp would render every one of them as "0s". */
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    /** "started → ended · duration" for one step. */
    private static String timing(WorkflowRunService.RunEntry e) {
        return stamp(e.startTime()) + "  →  " + stamp(e.endTime())
                + "   ·   " + e.durationInMs() + " ms";
    }

    private static String stamp(long epochMillis) {
        return epochMillis <= 0 ? "—" : STAMP.format(Instant.ofEpochMilli(epochMillis));
    }

    /** A step's name doubles as a URL segment; a slash would split the path. */
    private static final Pattern ILLEGAL_IN_NAME = Pattern.compile("[/\\\\]");

    private WorkflowData require(String wf) {
        return service.require(wf);
    }

    private WorkflowMutator.StepLocation requireLocation(WorkflowData data, String ref) {
        WorkflowMutator.StepLocation loc = mutator.find(data, ref);
        if (loc == null) {
            throw new NoSuchStepException(ref);
        }
        return loc;
    }

    private StepData requireStep(WorkflowData data, String ref) {
        return requireLocation(data, ref).step();
    }

    /**
     * Why {@code name} cannot be used, or null if it can. {@code currentRef} is the
     * step being renamed, which may keep its own name, or null for a new step.
     */
    private String rejectName(WorkflowData data, String currentRef, String name) {
        if (name.isBlank()) {
            return "A step needs a name — it is how the editor and jumpTo address it.";
        }
        if (ILLEGAL_IN_NAME.matcher(name).find()) {
            return "A step name cannot contain '/' or '\\'.";
        }
        if (!name.equals(currentRef) && StepNames.isTaken(data, name)) {
            return "Another step is already called '" + name + "'.";
        }
        return null;
    }

    // Parameters: the workflow's typed input schema, which is also the tool
    // signature an agent's LLM sees when the workflow is exposed as a tool.

    /** The Parameters tab: one card per declared input, plus an add control. */
    private UiNode paramsTab(String wf, WorkflowData data) {
        UiStack box = UiStack.of("wf-params:" + wf).gap(6);
        Schema params = data.getParams();
        Map<String, Schema> props = params == null ? Map.of() : params.getProperties();
        if (props.isEmpty()) {
            box.child(UiText.of("wf-params:" + wf + ":empty",
                    "No parameters declared — this workflow runs without inputs."));
        } else {
            props.forEach((name, prop) -> {
                String meta = paramTypeLabel(prop)
                        + (params.isRequired(name) ? ", required" : "")
                        + (prop.getDefaultValue() != null ? ", default: " + prop.getDefaultValue() : "");
                String desc = prop.getDescription() == null || prop.getDescription().isBlank()
                        ? "" : " — " + prop.getDescription();
                UiStack row = UiStack.of("wf-param:" + wf + ":" + name)
                        .direction(UiStack.Direction.HORIZONTAL).gap(12)
                        .child(UiText.of("wf-param:" + wf + ":" + name + ":text",
                                name + "  (" + meta + ")" + desc))
                        .child(UiAction.secondary("edit-param-" + name, "Edit")
                                .dispatch("GET", BASE + "/" + wf + "/params/" + enc(name) + "/edit"))
                        .child(UiAction.danger("delete-param-" + name, "Delete")
                                .confirm("Delete parameter '" + name + "'?")
                                .dispatch("POST", BASE + "/" + wf + "/params/" + enc(name) + "/delete"));
                box.child(row);
            });
        }
        box.child(UiAction.primary("add-param", "Add parameter").icon("add")
                .dispatch("GET", BASE + "/" + wf + "/params/new"));
        return box;
    }

    @GetMapping("/{wf}/params/new")
    public UiPatch paramNew(@PathVariable String wf) {
        require(wf);
        return openDialog("Add parameter", paramForm(wf, null, null, false));
    }

    @GetMapping("/{wf}/params/{name}/edit")
    public UiPatch paramEdit(@PathVariable String wf, @PathVariable String name) {
        WorkflowData data = require(wf);
        Schema prop = requireParam(data, name);
        return openDialog("Edit parameter '" + name + "'",
                paramForm(wf, name, prop, data.getParams().isRequired(name)));
    }

    @PostMapping("/{wf}/params/create")
    public UiPatch paramCreate(@PathVariable String wf, @RequestBody Map<String, Object> form) {
        return paramUpsert(wf, null, form);
    }

    @PostMapping("/{wf}/params/{name}/save")
    public UiPatch paramSave(@PathVariable String wf, @PathVariable String name,
                             @RequestBody Map<String, Object> form) {
        return paramUpsert(wf, name, form);
    }

    @PostMapping("/{wf}/params/{name}/delete")
    public UiPatch paramDelete(@PathVariable String wf, @PathVariable String name) {
        WorkflowData data = require(wf);
        requireParam(data, name);
        data.getParams().getProperties().remove(name);
        data.getParams().getRequired().remove(name);
        return paramsSaveAndRefresh(wf, data, UiToast.success("Parameter '" + name + "' deleted."));
    }

    /** Shared create/edit path: validate the name, build the property schema, replace or append. */
    private UiPatch paramUpsert(String wf, String originalName, Map<String, Object> form) {
        WorkflowData data = require(wf);
        Schema params = data.getParams();

        String name = String.valueOf(form.getOrDefault("name", "")).trim();
        String dialogTitle = originalName == null ? "Add parameter" : "Edit parameter '" + originalName + "'";
        if (name.isBlank()) {
            return openDialog(dialogTitle, paramFormFrom(wf, originalName, form))
                    .toast(UiToast.error("The parameter needs a name.").title("Cannot save parameter"));
        }
        boolean rename = originalName == null || !originalName.equals(name);
        if (rename && params.getProperties().containsKey(name)) {
            return openDialog(dialogTitle, paramFormFrom(wf, originalName, form))
                    .toast(UiToast.error("A parameter named '" + name + "' already exists.")
                            .title("Cannot save parameter"));
        }
        if (originalName != null) {
            requireParam(data, originalName);
        }

        Schema prop = paramSchemaFrom(form);
        boolean required = Boolean.parseBoolean(String.valueOf(form.get("required")));

        if (originalName == null || originalName.equals(name)) {
            params.getProperties().put(name, prop);
        } else {
            // Rename in place, preserving declaration order (it is also the form order).
            Map<String, Schema> rebuilt = new LinkedHashMap<>();
            params.getProperties().forEach((key, value) ->
                    rebuilt.put(key.equals(originalName) ? name : key, key.equals(originalName) ? prop : value));
            params.getProperties().clear();
            params.getProperties().putAll(rebuilt);
            params.getRequired().remove(originalName);
        }
        params.getRequired().remove(name);
        if (required) {
            params.getRequired().add(name);
        }
        return paramsSaveAndRefresh(wf, data, UiToast.success("Parameter '" + name + "' saved."));
    }

    /**
     * {@code originalName == null} means "add". The type select re-submits the
     * whole form on change, so the dialog shows the new type's fields and keeps
     * the user's values.
     */
    private UiForm paramForm(String wf, String originalName, Schema prop, boolean required) {
        return paramForm(wf, originalName, originalName, prop, required);
    }

    private UiForm paramForm(String wf, String originalName, String nameValue, Schema prop, boolean required) {
        boolean isNew = originalName == null;
        String formId = "param-form:" + wf;
        String type = prop == null ? "string" : paramTypeValue(prop);
        String refreshUrl = isNew ? BASE + "/" + wf + "/params/form"
                                  : BASE + "/" + wf + "/params/" + enc(originalName) + "/form";

        UiForm form = UiForm.of(formId, isNew ? "Add parameter" : "Edit parameter");
        form.field(UiField.text("name", "Name", nameValue)
                .asEditable().asRequired()
                .hint("The input's key — also the argument name an agent's LLM uses"));
        form.field(UiField.select("type", "Type", type, paramTypeOptions())
                .asEditable().asRequired()
                .onChange(UiTrigger.api("POST", refreshUrl, formId)));
        if ("enum".equals(type)) {
            form.field(UiField.text("enumValues", "Enum values",
                            prop != null && prop.getType() == Schema.Type.ENUM
                                    ? String.join(", ", prop.getEnumValues()) : null)
                    .asEditable().asRequired()
                    .hint("Comma-separated list of the allowed values"));
        }
        if ("array".equals(type)) {
            String itemType = prop != null && prop.getItems() != null
                    ? prop.getItems().getType().name().toLowerCase(Locale.ROOT) : "string";
            form.field(UiField.select("itemType", "Item type", itemType, itemTypeOptions())
                    .asEditable()
                    .hint("The type of each array element"));
        }
        form.field(UiField.text("description", "Description",
                        prop == null ? null : prop.getDescription())
                .asEditable()
                .hint("Shown in run forms and in the LLM tool schema"));
        if (!"array".equals(type) && !"object".equals(type)) {
            form.field(UiField.text("defaultValue", "Default value",
                            prop == null || prop.getDefaultValue() == null
                                    ? null : String.valueOf(prop.getDefaultValue()))
                    .asEditable());
        }
        form.field(UiField.bool("required", "Required", required).asEditable());
        String saveUrl = isNew ? BASE + "/" + wf + "/params/create"
                               : BASE + "/" + wf + "/params/" + enc(originalName) + "/save";
        form.action(UiAction.primary("save", "Save").icon("save").dispatch("POST", saveUrl, formId));
        form.action(UiAction.secondary("cancel", "Cancel").icon("cancel")
                .dispatch("POST", BASE + "/" + wf + "/close-dialog"));
        return form;
    }

    /** Re-renders the add dialog for the submitted values (type change swaps the visible fields). */
    @PostMapping("/{wf}/params/form")
    public UiPatch paramFormRefresh(@PathVariable String wf, @RequestBody Map<String, Object> form) {
        require(wf);
        return openDialog("Add parameter", paramFormFrom(wf, null, form));
    }

    /** Same as {@link #paramFormRefresh}, for the edit dialog of {@code name}. */
    @PostMapping("/{wf}/params/{name}/form")
    public UiPatch paramFormRefreshEdit(@PathVariable String wf, @PathVariable String name,
                                        @RequestBody Map<String, Object> form) {
        WorkflowData data = require(wf);
        requireParam(data, name);
        return openDialog("Edit parameter '" + name + "'", paramFormFrom(wf, name, form));
    }

    /** Rebuilds the dialog from a submission (type change, rejection) so the user's input survives. */
    private UiForm paramFormFrom(String wf, String originalName, Map<String, Object> form) {
        Schema prop = paramSchemaFrom(form);
        boolean required = Boolean.parseBoolean(String.valueOf(form.get("required")));
        Object typedName = form.get("name");
        String nameValue = typedName == null || String.valueOf(typedName).isBlank()
                ? originalName : String.valueOf(typedName).trim();
        return paramForm(wf, originalName, nameValue, prop, required);
    }

    /**
     * Not {@code getOrDefault}: the SPA posts untouched fields as JSON {@code null},
     * and {@code String.valueOf} would mint the literal string {@code "null"}.
     */
    private static String formText(Map<String, Object> form, String key, String fallback) {
        Object value = form.get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    /** Builds the property {@link Schema} from the submitted form fields. */
    private static Schema paramSchemaFrom(Map<String, Object> form) {
        String type = formText(form, "type", "string");
        String enumValues = formText(form, "enumValues", "");
        Schema prop = switch (type) {
            case "multiline" -> Schema.string().multiline();
            case "path" -> Schema.string().path();
            case "integer" -> Schema.integer();
            case "number" -> Schema.number();
            case "boolean" -> Schema.bool();
            case "enum" -> Schema.enumOf(Arrays.stream(enumValues.split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new));
            case "array" -> Schema.array(itemSchemaFor(
                    String.valueOf(form.getOrDefault("itemType", "string"))));
            case "object" -> Schema.object();
            default -> Schema.string();
        };
        String description = formText(form, "description", "").trim();
        if (!description.isEmpty()) {
            prop.description(description);
        }
        String defaultValue = formText(form, "defaultValue", "").trim();
        if (!defaultValue.isEmpty()) {
            prop.defaultValue(switch (prop.getType()) {
                case INTEGER -> parseOr(defaultValue, () -> Long.parseLong(defaultValue));
                case NUMBER -> parseOr(defaultValue, () -> Double.parseDouble(defaultValue));
                case BOOLEAN -> Boolean.parseBoolean(defaultValue);
                default -> defaultValue;
            });
        }
        return prop;
    }

    /** Parses via {@code parser}, falling back to the raw string so the engine reports the real error. */
    private static Object parseOr(String raw, Supplier<Object> parser) {
        try {
            return parser.get();
        } catch (NumberFormatException e) {
            return raw;
        }
    }

    /** The form's type value for an existing property (inverse of {@link #paramSchemaFrom}). */
    private static String paramTypeValue(Schema prop) {
        if (prop.getType() == Schema.Type.STRING && prop.getFormat() == Schema.Format.MULTILINE) {
            return "multiline";
        }
        if (prop.getType() == Schema.Type.STRING && prop.getFormat() == Schema.Format.PATH) {
            return "path";
        }
        return prop.getType().name().toLowerCase(Locale.ROOT);
    }

    private static String paramTypeLabel(Schema prop) {
        if (prop.getType() == Schema.Type.ENUM) {
            return "enum: " + String.join(" | ", prop.getEnumValues());
        }
        return paramTypeValue(prop);
    }

    private static List<UiField.Option> paramTypeOptions() {
        return List.of(
                UiField.Option.of("string", "string"),
                UiField.Option.of("multiline", "string (multiline)"),
                UiField.Option.of("path", "file path (with chooser)"),
                UiField.Option.of("integer", "integer"),
                UiField.Option.of("number", "number"),
                UiField.Option.of("boolean", "boolean"),
                UiField.Option.of("enum", "enum"),
                UiField.Option.of("array", "array (JSON)"),
                UiField.Option.of("object", "object (JSON)"));
    }

    /** The element schema for an array parameter's chosen item type. */
    private static Schema itemSchemaFor(String itemType) {
        return switch (itemType) {
            case "integer" -> Schema.integer();
            case "number" -> Schema.number();
            case "boolean" -> Schema.bool();
            case "object" -> Schema.object();
            default -> Schema.string();
        };
    }

    private static List<UiField.Option> itemTypeOptions() {
        return List.of(
                UiField.Option.of("string", "string"),
                UiField.Option.of("integer", "integer"),
                UiField.Option.of("number", "number"),
                UiField.Option.of("boolean", "boolean"),
                UiField.Option.of("object", "object (JSON)"));
    }

    private static Schema requireParam(WorkflowData data, String name) {
        Schema prop = data.getParams() == null ? null : data.getParams().getProperties().get(name);
        if (prop == null) {
            throw new NoSuchStepException("parameter '" + name + "'");
        }
        return prop;
    }

    /** Re-renders the whole tab section so the "Parameters (n)" label stays correct. */
    private UiPatch paramsSaveAndRefresh(String wf, WorkflowData data, UiToast toast) {
        service.save(wf, data);
        UiPatch patch = closeDialog()
                .patch(UiPatch.Operation.replace("wf-tabs:" + wf, tabsFor(wf, data, "params")));
        return toast == null ? patch : patch.toast(toast);
    }

    /** Persist, then repaint the step list in place and close any open dialog. */
    private UiPatch saveAndRefresh(String wf, WorkflowData data, UiToast toast) {
        service.save(wf, data);
        UiPatch patch = closeDialogAndRefresh(wf, data);
        return toast == null ? patch : patch.toast(toast);
    }

    private static String stepUrl(String wf, String ref, String op) {
        String base = BASE + "/" + wf + "/step/" + enc(ref);
        return op.isEmpty() ? base : base + "/" + op;
    }

    private static String addUrl(String wf, String container) {
        return BASE + "/" + wf + "/add/" + enc(container);
    }

    private static String enc(String segment) {
        return UriUtils.encodePathSegment(segment, StandardCharsets.UTF_8);
    }

    /** The step a button pointed at is gone: a 404, not a stack trace. */
    @ResponseStatus(HttpStatus.NOT_FOUND)
    static class NoSuchStepException extends RuntimeException {
        NoSuchStepException(String ref) {
            super("No step named '" + ref + "' — it may have been deleted or renamed.");
        }
    }

}
