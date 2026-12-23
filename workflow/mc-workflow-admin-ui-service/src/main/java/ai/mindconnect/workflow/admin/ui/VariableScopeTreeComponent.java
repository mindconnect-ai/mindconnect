package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiTree;
import ai.mindconnect.ui.model.UiTreeNode;
import ai.mindconnect.workflow.run.WorkflowRunner;

/** Workflow admin UI: a variable scope as a tree shaped the way a lookup walks it; the inner scope is open and the parents collapsed, and maps and collections are collapsed branches so that env does not drown out what the workflow set. */
final class VariableScopeTreeComponent {

    private VariableScopeTreeComponent() {
    }

    static UiTree render(String id, String title, WorkflowRunner.ScopeSnapshot scope) {
        UiTree tree = UiTree.of(id, title);
        if (scope == null) {
            tree.node(UiTreeNode.of(id + ":empty", "(no scope recorded)"));
            return tree;
        }
        tree.node(scopeNode(id, scope, true));
        return tree;
    }

    private static UiTreeNode scopeNode(String id, WorkflowRunner.ScopeSnapshot scope, boolean open) {
        UiTreeNode node = UiTreeNode.of(id, scope.name()).icon("◻").open(open);

        if (scope.variables().isEmpty()) {
            node.child(UiTreeNode.of(id + ":empty", "(no variables)"));
        } else {
            int v = 0;
            for (WorkflowRunner.VarSnapshot var : scope.variables()) {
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

    private static UiTreeNode variableNode(String id, WorkflowRunner.VarSnapshot var) {
        if (!var.hasEntries()) {
            return UiTreeNode.of(id, var.name() + " = " + var.value() + "   [" + var.type() + "]");
        }
        UiTreeNode node = UiTreeNode.of(id, var.name() + "   [" + var.type()
                + ", " + var.value() + "]").open(false);
        int i = 0;
        for (WorkflowRunner.VarSnapshot entry : var.entries()) {
            node.child(variableNode(id + ":" + (i++), entry));
        }
        return node;
    }
}
