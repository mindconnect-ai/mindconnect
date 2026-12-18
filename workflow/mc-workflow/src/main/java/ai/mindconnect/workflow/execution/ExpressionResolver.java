package ai.mindconnect.workflow.execution;

/**
 * Strategy for evaluating expressions against the current variable scope, so the
 * engine has no hard dependency on any expression language.
 */
public interface ExpressionResolver {

    Object eval(VariableScope variableScope, String expression);

    /** Tells plain strings from expressions this resolver handles, before {@link #eval}. */
    boolean containsExpression(Object value);

    /** Strips the resolver-specific prefix or markers. */
    String extractExpression(String expression);
}
