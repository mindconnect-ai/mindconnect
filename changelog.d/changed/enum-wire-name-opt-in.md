- **SDK:** **an enum is stored by its wire name only when it is marked `@JsonByWireName`** (`mc-common`).
  A public `wireName()` and static `fromWire(String)` alone no longer change its JSON spelling; without the
  mark it is its `name()`. The enums stored by wire name so far carry the mark, so nothing stored changes.
  Upgrade: an own enum that relied on the two methods adds the annotation.
