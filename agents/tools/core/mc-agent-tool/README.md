# mc-agent-tool

The implementation of the ports of [`mc-agent-tool-api`](../mc-agent-tool-api/README.md):
the registries that find and bind the tool plugins, the decorators around a
bound tool, and the local workspace. Whoever assembles tools into a runtime
depends on this module (the runtime and loop tool bridges, the starters, the
admin UI); a tool plugin depends on the API.

```
service   SpiToolRegistry         ServiceLoader-based registry over the factories and providers
          ConfiguredToolRegistry  without the tools the installation switches off
          OverlayToolRegistry     the operator's tool settings over another registry
          ToolRegistryRef         the registry, set once it exists
          AliasTool · DescribedTool · PinnedParamsTool · RequiredParamsTool · ConnectionBoundTool
                                  decorators around the loop's Tool
          ToolBundles             named groups of tools
          MapToolEnvironment      a ToolEnvironment over a map
          LocalWorkspaceFiles     WorkspaceFiles on this machine's file system
```

Dependencies: `mc-agent-tool-api`, `slf4j-api`.
