- **agents:** **`ManagementRuntimeBuilderCustomizer`** in the session starter: a
  bean that calls `preferPlugin` or `without` on the starter's builder before
  it installs the runtime, for what `Plugin` beans cannot decide — which of two
  plugins of one name is installed, which of the installation's own is left out.
