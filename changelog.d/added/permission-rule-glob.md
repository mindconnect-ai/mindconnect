- **agents:** **a `*` in a permission rule's name stands for any run of characters**, so
  `"allow": ["fs_*"]` in a `settings.json` (or `PermissionRule.allow("fs_*")`) covers every tool of the
  MCP server `fs` in one rule. A name without `*` still covers only the tool of that name.
