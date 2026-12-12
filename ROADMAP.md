# KDockLite Roadmap

Candidate features, ordered by value/effort within each group.
Effort: **S** small, **M** medium, **L** large.

## Interaction

- [x] **Toolbar drag & drop** (M) — drag a button to reorder docks, or onto another toolbar to move the dock to
  that side. Builds on the ordered dock set and the `MOVED` event.
- [ ] **Rotated titles on side buttons** (S) — vertical text next to the icon, as in IDE tool window stripes;
  optional through `kdock.toolbar.showTitles`.
- [ ] **Several visible docks per side** (L) — split each side into two areas (top/bottom), each with its own
  active dock. Changes the internal model (`activeDock` per area): candidate for 2.0.
- [ ] **Sliding / overlay mode** (M) — the dock opens above the central component without resizing it and closes
  when it loses focus (`JLayeredPane` of the root pane).
- [ ] **Maximize dock** (S–M) — temporarily expand a dock over the whole area, then restore.

## Layout and persistence

- [x] **Hidden docks persistence** (S) — save the docks closed by the user, so that restoring a layout can tell
  "closed by the user" from "new in this application version" (today both are docked again).
- [ ] **Named layouts / perspectives** (S) — `saveLayout("debug")` / `restoreLayout("debug")` in memory and on file.
- [ ] **Proportional divider locations** (S) — store ratios instead of pixels, so layouts adapt to a different
  window size.
- [ ] **NORTH side** (M) — optional fourth side with its own split.

## Graphics

- [ ] **Open/close animation** (S) — short, optional divider animation through `javax.swing.Timer`.
- [x] **Badges on buttons** — `dock.badge = "3"`, `""` for a dot, `setBadgeCount(n)`, `badgeColor`.
- [ ] **Header options menu** (S) — a ⋮ button exposing the context menu actions (Float, Move to, ...).
- [ ] **Drop indicators while dragging** (M–L) — highlight the target zones; pairs with toolbar drag & drop.

## API and integration

- [x] **Dock event listener API** — `DockListener`, `DockEvent`, `DockEventType`.
- [ ] **Ready-made workspace actions** (S) — "Hide all sides", "Restore default layout", auto-generated
  "Windows" menu listing the docks.
- [x] **Java-friendly builder** (S) — `java.util.function.Function` overloads and a real `DockInfo` class
  instead of `Pair`.
- [ ] **Kotlin DSL** (S) — `workspace { west { dock("project") }; south { ... } }`.
- [ ] **Publishing and CI** (S) — Maven Central / JitPack artifacts with sources and Dokka javadoc,
  GitHub Actions running the tests under Xvfb.

## Suggested order

1. ~~Hidden docks persistence~~ (done), rotated titles, named layouts.
2. Workspace actions, ~~Java-friendly builder~~ (done).
3. ~~Toolbar drag & drop~~ (done).
4. Several visible docks per side (2.0).
