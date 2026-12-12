# Changelog

All notable changes to this project are documented in this file.
The project follows [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added
- **Badges on toolbar buttons**: `AbstractDock.badge` (text, or `""` for a dot), `setBadgeCount(n)` and
  `badgeColor`; theme colors `kdock.badge.background` and `kdock.badge.foreground`. Badges can be set
  from any thread.

## [2.0.2] - 2026-12-12

### Fixed
- JitPack build: added `jitpack.yml` to build with JDK 17 (JitPack defaults to JDK 8, which
  Kotlin 2.5 no longer supports and which cannot compile `--release 17`).

## [2.0.1] - 2026-12-12

### Fixed
- The 2.0.0 tag did not build: a regression test
  still used `Pair` instead of `DockInfo`.

## [2.0.0] - 2026-12-12

A robustness overhaul of the docking framework, plus new interaction features.

### Added
- **Toolbar drag & drop**: drag a button to reorder the docks of a side, or drop it on another
  toolbar to move the dock there. An insertion line shows the drop position, `Esc` cancels.
  Disable it with `toolbarDragEnabled(false)`.
- **Dock events**: `workspace.addDockListener { e -> ... }` with `DOCKED`, `UNDOCKED`, `MOVED`,
  `REORDERED`, `SHOWN`, `HIDDEN`, `FLOATED`, `ATTACHED`, `ACTIVATED`, `DEACTIVATED`.
- **Closed docks are remembered**: docks hidden by the user stay hidden when a layout is restored
  (`workspace.closedDockIds`); `workspace.dock(id)` reopens them.
- **Active dock highlight**: the header of the dock owning the keyboard focus is tinted with the accent color.
- **Keyboard shortcuts**: `AbstractDock.accelerator` now actually toggles the dock.
- **Context menu** on toolbar buttons and headers: Minimize, Float / Dock, Move to, Hide.
  Opened with the platform popup trigger (works on macOS too). Localized in English and Italian.
- Letter icon for docks without icons, ellipsis for long titles, header separator line,
  double click on a header to collapse its side.
- New API: `Workspace.getDock`, `hideDock`, `sideAt`, `isSideEnabled`, `DockSide.reorderDock`,
  `AbstractDock.dockBack`, `focusContent`.
- `toolbarIconStyle(ToolbarIconStyle.SMALL | LARGE)` (also `workspace.toolbarIconStyle` at runtime)
  chooses whether toolbar buttons show the dock `smallIcon` or `largeIcon`.
- Java-friendly API: `Workspace.builder()`, `DockFactory` functional interface with
  `WorkspaceBuilder.dockFactory(...)`, `DockInfo` class, static `PersistenceManager` methods,
  Java overloads for optional parameters (`DockSide.addDock`, `move`, `WorkspaceState` constructor).
- New UI keys: `kdock.header.activeBackground`, `kdock.header.separatorColor`,
  `kdock.header.showSeparator`, `kdock.dropIndicator.color`.
- Test suite covering the workspace behaviour and the layout persistence.
- Demo application (`MyDockingTest.kt`) showcasing every feature.

### Fixed
- Restoring a layout no longer loses the docks that were visible.
- Floating docks are now saved and restored; closing or undocking them disposes their window;
  floating windows saved on a disconnected monitor are re-centered.
- The divider no longer breaks after collapsing a side twice, and collapsed sides leave no empty sliver.
- Dividers are positioned correctly when several sides are opened in the same event.
- Switching Look-and-Feel at runtime updates icons and hidden docks (light/dark themes).
- `westDockVisible` / `eastDockVisible` are now honoured.
- A `null` title is no longer displayed as "null".
- Layout files are written atomically and the output stream is closed; ids containing commas are escaped.
- A missing layout file is no longer logged as an error.
- The original side is preserved when restoring floating docks; property change events are routed
  correctly; the divider is kept when switching docks on the same side; NPE fixed when saving `sideLocation`.

### Changed (breaking)
- `DockInfo` is now a class instead of an alias of `Pair`: in Kotlin replace `dock to WEST`
  with `dock at WEST` (or `DockInfo(dock, WEST)`).
- `DockSide.docks` is now a read-only `Set`; `DockSide.split` and `sideLocation` are `val`.
- `AbstractDock.visibleOnScreen` is read-only; `side` has an internal setter.
- `DockSide.createDockButton` is no longer public.
- Toolbar buttons use `smallIcon` (falling back to `largeIcon`), as documented; previously `largeIcon` won.
  Use `toolbarIconStyle(ToolbarIconStyle.LARGE)` to keep the previous look.
- While floating, a dock keeps its toolbar button.
- `WorkspaceState` has a new `hiddenDockIds` field (default empty): custom `LayoutPersister`s
  should store it. Java code calling its constructor directly must be recompiled.
- All operations run on the EDT: synchronously when called from it, queued otherwise.

### Build
- `maven-compiler-plugin` version pinned, compiled with `--release 17`.
- License declared in `pom.xml` aligned to MIT, as in `LICENSE`.

## [1.0.6]

Previous release.
