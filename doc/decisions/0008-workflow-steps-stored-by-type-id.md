# 0008: Workflow steps are stored by type id, not by class name

Status: accepted · 2026-12-01

## Context
A stored workflow named each step's Java class in `"@class"` (Jackson
`Id.CLASS`), so renaming a step class or its package made stored workflows,
seeds and registry packages unreadable.

## Decision
A step's type is its `StepData.getType()`, a fixed id each step class declares
(`TYPE` constant, e.g. `toolcall`, `foreach`), stored in `"type"` as the first
property. The ids are what the DSL, the admin and the definition fingerprint
already used. A stored step type lists its class in
`META-INF/services/ai.mindconnect.workflow.domain.StepData`;
`StepTypeRegistry` (`mc-workflow-jackson`) maps ids to classes from there. A
step type that is not listed is stored under its class name as its `"type"`.
Reading also takes the old form: `"@class"` wins over `"type"`, the class names
of the built-in steps are resolved through a fixed table, others by loading the
class. The migration `workflow-steps-by-type-id` rewrites stored definitions.

## Consequences
A step class or package can be renamed freely; its id never changes, because a
halted run's fingerprint and every stored workflow name it. A new step type
declares its id and adds its service entry. The table of old class names is
never edited.
