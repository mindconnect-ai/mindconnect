package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.workflow.admin.run.ParamCoercion;
import ai.mindconnect.workflow.domain.WorkflowData;

import java.util.LinkedHashMap;
import java.util.Map;

/** Workflow admin UI: reads a submitted run form: takes the keep-the-run switch out, remembers what was typed for the next form, and gives the declared parameters their types. */
final class SubmittedRunInputReader {

    private final ParamCoercion paramCoercion;
    private final RememberedRunInput rememberedRunInput;

    SubmittedRunInputReader(ParamCoercion paramCoercion, RememberedRunInput rememberedRunInput) {
        this.paramCoercion = paramCoercion;
        this.rememberedRunInput = rememberedRunInput;
    }

    SubmittedRunInput read(String wf, WorkflowData data, Map<String, Object> submitted) {
        Map<String, Object> params = new LinkedHashMap<>(submitted);
        boolean persist = Boolean.parseBoolean(String.valueOf(params.remove(RunFormPage.PERSIST_FIELD)));
        rememberedRunInput.remember(wf, params);
        return new SubmittedRunInput(paramCoercion.coerce(data.getParams(), params), persist);
    }
}
