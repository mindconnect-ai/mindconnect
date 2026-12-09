package ai.mindconnect.workflow.domain;

import ai.mindconnect.workflow.execution.HttpStepException;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.ArrayList;
import java.util.List;

/**
 * Configuration for an HTTP call step. The URL, headers and body take
 * {@code ${var}} substitution so they can be built from workflow variables.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class HttpCallData extends BaseStepData {

    /** The type id the step is stored and shown under; it stays when the class is renamed. */
    public static final String TYPE = "httpcall";

    @Override
    public String getType() {
        return TYPE;
    }

    /** May contain {@code ${var}} placeholders. */
    private String url;

    private String method = "GET";

    /**
     * Request headers as name/value pairs.
     * The {@code expressionOrVarName} field holds the header value (may contain {@code ${var}}).
     * The {@code varName} field holds the header name.
     */
    private List<VariableAssignment> headers = new ArrayList<>();

    /**
     * Request body as a plain string or {@code ${var}} expression.
     * Ignored for GET/DELETE unless explicitly set.
     */
    private String body;

    /**
     * Content-Type header value.  Set as a shorthand — equivalent to adding
     * a header entry named {@code Content-Type}.  Defaults to
     * {@code application/json} when a body is present.
     */
    private String contentType;

    /** When {@code true} the step throws {@link HttpStepException} for any non-2xx response code. */
    private boolean failOnError = true;

    /** Timeout in milliseconds; {@code 0} means "use the client default". */
    private int timeoutMs = 0;

    /** Variable for the HTTP status code; when null only the body is assigned to {@code assignResultToVar}. */
    private String statusCodeVar;

    /** Variable for the response headers as a {@code Map<String, String>}. */
    private String responseHeadersVar;
}
