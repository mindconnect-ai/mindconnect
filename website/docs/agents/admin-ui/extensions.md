---
title: Extensions
sidebar_position: 6
---

# Extensions

An **extension** is a jar on the classpath that brings something of its own —
tools, agents, a screen in the sidebar, a decorator around a core port — and
says so in a **manifest**: `META-INF/mindconnect/extension.json` inside the
jar. The host reads every manifest at start, before anything is loaded from
the classpath, and the **Extensions** section (Install → Extensions) shows
what it found.

Per namespace, an admin can switch an extension **off** and back **on**. A
switched-off extension keeps running in the process — a jar cannot be
unloaded — but for that namespace its tools leave every catalog and never
resolve, and the sidebar entries it declared are left out. Nothing an agent
definition or a tool setting says brings them back; the decision is about the
whole extension.

Only decisions are stored (`<data.base-dir>/<namespace>/system/extensions/` on
files, `mc_extension_activation` in Postgres). A namespace that never decided
has the extension as its manifest says (`enabledByDefault`, true unless the
manifest says otherwise); **Back to default** forgets the decision.

## Three levels

Who decides, in order of precedence:

1. **The operator** — `mindconnect.extensions.disabled=acme-crm,other` (a
   property, `MC_EXTENSIONS_DISABLED` in the `server` profile) switches an
   extension off everywhere. Nobody below can switch it on; the screen says
   so and offers no switch.
2. **The brand**, when its decision is **locked** — holds in every namespace
   of the brand, whatever the namespace said.
3. **The namespace** — its own decision, as above.
4. **The brand**, unlocked — what the brand's namespaces have unless they
   decided for themselves.
5. **The manifest** — `enabledByDefault`.

A brand's decisions are taken from the brand's own namespace (the one whose
id is the brand, `erni` on `erni.mindconnect.ai`): there the screen offers
**Brand …: switch off / on**, **lock / unlock** and **back to default** beside
the namespace's own switches. They apply to every namespace that belongs to
the brand — its own and the personal ones its people made (`erni_david`).
Stored installation-wide, keyed by brand (`system/extension-brands/<brand>/`
on files, `mc_extension_brand_activation` in Postgres); deleting a namespace
of the brand leaves them alone.

Each extension's **About** table says where its state comes from: decided
here, as decided for the brand (overridable), locked for the brand, switched
off by the operator, or the manifest's default.

## What the screen shows

- **Extensions** — one entry per manifest: name, version and vendor, and,
  unfolded, two tables. **About** is what the extension is and how it stands
  in this namespace; **Brings** is everything the manifest declares (tools,
  agents, skills, workflows, menu entries, routes, assets, REST paths,
  decorated ports, replaced beans, persistence). Beside each tool pattern and
  provider class stands the classpath's verdict — `acme_* ✓ 3 tools`,
  `com.acme.Tools ✗ not on the classpath` — and the heading warns when not
  everything declared was found. The heading also says `(off)` for an
  extension that is off here. **Switch off** / **Switch on** decide for this
  namespace.
- **Problems** — what did not fit: a manifest that could not be read, two
  manifests with one id (the first is kept), two extensions replacing the
  same bean, a required extension that is not installed, a `remote` manifest
  found on the classpath.
- **Without a manifest** — jars that bring tools or runtime plugins through
  `ServiceLoader` without a manifest to answer for them. They are loaded
  exactly as before, but nothing here can switch them off. The host's own
  modules (Maven group `ai.mindconnect`) are not listed.

With `mindconnect.extensions.strict=true` a problem or an unmanaged jar
refuses the start instead — for an installation that wants nothing on its
classpath it has not been told about. The default is `false` while not every
module has a manifest yet.

## Writing an extension

The manifest, the routes an extension serves, the agents, skills and workflows it seeds per
namespace, and a worked example: [Extensions and plugins](../extensions.md).
