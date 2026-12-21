- **agents:** **the bundled `coding-assistant` no longer marks `bash` as needing approval in its own
  binding.** `bash` still asks before it runs, because it says it changes things; but an `allow` rule
  for `bash` (in a `settings.json` or in code) now lets it run, where the binding used to outrank the
  rule. A namespace seeded before keeps its stored agent: remove `needsApproval` from its `bash`
  binding in the Admin UI or the agent's file to get the same.
