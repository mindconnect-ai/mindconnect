package ai.mindconnect.workflow.execution;

import ai.mindconnect.workflow.util.StringVariableReplacer;

import java.util.*;

/**
 * Delegates to the first of several resolvers that claims the expression, so
 * independent resolvers (JSON, script engines) combine without knowing each other.
 */
public class CompositeExpressionResolver implements ExpressionResolver {

    private final Set<ExpressionResolver> resolvers = new LinkedHashSet<>();
    private final StringVariableReplacer stringVariableReplacer;

    public CompositeExpressionResolver(StringVariableReplacer replacer, ExpressionResolver... resolvers) {
        this.stringVariableReplacer = replacer;
        this.resolvers.addAll(Arrays.asList(resolvers));
    }

    public CompositeExpressionResolver(StringVariableReplacer stringVariableReplacer, List<ExpressionResolver> resolvers) {
        this.stringVariableReplacer = stringVariableReplacer;
        this.resolvers.addAll(resolvers);
    }

    public void add(ExpressionResolver resolver) {
        resolvers.add(resolver);
    }

    @Override
    public boolean containsExpression(Object value) {
        if (value instanceof String expression) {
            if (expression.contains("${") && expression.contains("}")) {
                return true;
            }
        }
        return resolvers.stream().anyMatch(r -> r.containsExpression(value));
    }

    @Override
    public String extractExpression(String expression) {
        for (ExpressionResolver r : resolvers) {
            if (r.containsExpression(expression)) {
                return r.extractExpression(expression);
            }
        }
        return expression;
    }

    /**
     * Evaluates with the first resolver that claims the expression, or else
     * substitutes {@code ${…}} placeholders. A claimed expression is handed over
     * as written: pasting variable values into its text would turn a value that
     * closes a string literal into code — the resolver reads variables through
     * the scope instead.
     */
    @Override
    public Object eval(VariableScope variableScope, String expressionString) {
        for (ExpressionResolver r : resolvers) {
            if (r.containsExpression(expressionString)) {
                return r.eval(variableScope, expressionString);
            }
        }
        return stringVariableReplacer.replaceVars(expressionString, variableScope::getVariableValue);
    }
}
