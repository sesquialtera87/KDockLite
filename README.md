# KDockLite

[![Kotlin Version](https://img.shields.io/badge/kotlin-2.x-purple?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Java Compatibility](https://img.shields.io/badge/java-17%2B-orange?logo=openjdk&logoColor=white)](https://openjdk.org/)
[![UI Style](https://img.shields.io/badge/L%26F-FlatLaf-blue?style=flat)](https://www.formdev.com/flatlaf/)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)
[![](https://jitpack.io/v/sesquialtera87/KDockLite.svg)](https://jitpack.io/#sesquialtera87/KDockLite)
[![GitHub repo size](https://img.shields.io/github/repo-size/sesquialtera87/KDockLite?color=blueviolet)](https://github.com/sesquialtera87/KDockLite)

A lightweight, high-performance, and fully customizable docking layout system for
Java and Kotlin desktop applications built on top of [FlatLaf](https://www.formdev.com/flatlaf/).

This framework allows developers to build flexible IDE-like user interfaces with collapsible sidebars,
tear-out floating utility windows, and robust layout persistence.

## Installation

KDockLite is distributed through [JitPack](https://jitpack.io/#sesquialtera87/KDockLite).

**Maven**

```xml
<repositories>
    <repository>
        <id>jitpack.io</id>
        <url>https://jitpack.io</url>
    </repository>
</repositories>

<dependency>
    <groupId>com.github.sesquialtera87</groupId>
    <artifactId>KDockLite</artifactId>
    <version>2.0.2</version>
</dependency>
```

**Gradle (Kotlin DSL)**

```kotlin
repositories {
    maven("https://jitpack.io")
}

dependencies {
    implementation("com.github.sesquialtera87:KDockLite:2.0.2")
}
```

See the [CHANGELOG](CHANGELOG.md) for the release notes.

## Key Features

- **Tri-Sidebar Anchor Topology**: Seamlessly dock panels to the `WEST`, `EAST`, or `SOUTH` regions of your application.
- **Floating Windows (Detachment)**: Context-click any dock to detach it into an autonomous floating `JDialog` utility
  window that remembers its dimensions and coordinates.
- **Dynamic Layout**: Advanced routing of the central canvas component using `COMPRESSED` or `EXTENDED` horizontal
  bounding modes for the southern dock layout.
- **State Persistence**: Capture, serialize, and fully restore complex workspace topologies, divider locations, and
  floating window bounds using standard JVM `.properties` files.
- **FlatLaf Native Look & Feel**: Built from the ground up utilizing `FlatSplitPane`, `FlatToolBar`, and
  `FlatToggleButton` for a modern, sleek interface.

## Workspace Setup & Initialization

The framework leverages a fluent `WorkspaceBuilder` pattern to construct and assemble the structural topography of your
user interface.

```kotlin
val centralCanvas = JPanel()

// Assemble the workspace topology using the Builder
val workspace = Workspace.builder()
    .southLayoutMode(Workspace.SouthLayoutMode.EXTENDED)
    .setCentralComponent(centralCanvas)
    // Register a factory to resolve components on-demand (essential for state restoration)
    .setSingleDockFactory { id ->
        when (id) {
            "project-view" -> ProjectViewDock() at SwingConstants.WEST
            "console-log" -> ConsoleDock() at SwingConstants.SOUTH
            else -> null
        }
    }
    // Pre-dock default components at startup
    .dock("project-view", SwingConstants.WEST)
    .dock("console-log", SwingConstants.SOUTH)
    .build()

// Mount onto a standard JFrame
JFrame("My App IDE").apply {
    defaultCloseOperation = JFrame.EXIT_ON_CLOSE
    contentPane = workspace
    setSize(1024, 768)
    setLocationRelativeTo(null)
    isVisible = true
}
```

### Java

The same API is comfortable from Java: `DockFactory` and `DockListener` are functional interfaces,
`DockInfo` is a plain class and methods with optional parameters have Java overloads.

```java
public class ConsoleDock extends AbstractDock {
    private final JTextArea area = new JTextArea();

    public ConsoleDock() { setTitle("Console"); }

    @Override public String getId() { return "console-log"; }
    @Override public JComponent getContent() { return area; }
    @Override public KeyStroke getAccelerator() { return KeyStroke.getKeyStroke("alt 1"); }
}

Workspace workspace = Workspace.builder()
    .setCentralComponent(centralCanvas)
    .dockFactory(id -> switch (id) {
        case "console-log" -> new DockInfo(new ConsoleDock(), SwingConstants.SOUTH);
        default -> null;
    })
    .dock("console-log", SwingConstants.SOUTH)
    .build();

workspace.addDockListener(e -> System.out.println(e.getType() + " " + e.getDock().getId()));
PersistenceManager.restoreState(workspace, state);
```

## Layout Topologies (`SouthLayoutMode`)

The framework offers two structural layout hierarchy options via `.southLayoutMode(...)`. 
You can visualize how the workspace area is divided into geometric rectangular regions below:

1. `COMPRESSED` mode: The southern panel is constrained strictly in the middle, 
sitting rectangularly between the `WEST` and `EAST` sidebar columns.
    ```
    +--------------------------------------------------------+
    |                     North Toolbars                     |
    +--------------------------------------------------------+
    |          |                                  |          |
    |          |        Central Component         |          |
    |          |                                  |          |
    |   WEST   |----------------------------------|   EAST   |
    | Sidebar  |                                  | Sidebar  |
    |          |           SOUTH Panel            |          |
    |          |           (Compressed)           |          |
    |          |                                  |          |
    +--------------------------------------------------------+
    ```

2. `EXTENDED` mode: The southern panel spans across the entire horizontal footprint of the window, 
sitting completely underneath both the `WEST` and `EAST` columns.
    ```
    +--------------------------------------------------------+
    |                     North Toolbars                     |
    +--------------------------------------------------------+
    |          |                                  |          |
    |   WEST   |        Central Component         |   EAST   |
    | Sidebar  |                                  | Sidebar  |
    |          |                                  |          |
    +--------------------------------------------------------+
    |                      SOUTH Panel                       |
    |                       (Extended)                       |
    +--------------------------------------------------------+
    ```

## UI Customization via UIManager

The look and feel of the docking framework is fully decoupled from the core logic and can be stylized globally using
`UIManager` look-and-feel tokens.

By targeting the custom `"kdock.*"` property keys before building your UI, you can fully match your application's active
`FlatLaf` dark or light theme.

| Key Property              | Type    | Description                                                                         |
|:--------------------------|:--------|:------------------------------------------------------------------------------------|
| `kdock.header.background` | `Color` | The background color of the title bar (`AbstractDockHeader`) for each docked panel. |
| `kdock.header.foreground` | `Color` | The foreground (text) color of the dock title.                                      |
| `kdock.header.font`       | `Font`  | The typography font applied to the title text label inside the header.              |
| `kdock.divider.size`      | `Int`   | The divider size of the component splitter (`FlatSplitPane`).                       |
| `kdock.icon.minimize`     | `Icon`  | The icon of the header button which minimizes the dock.                             |
| `kdock.icon.close`        | `Icon`  | The icon of the header button which closes the dock.                                |
| `kdock.header.activeBackground` | `Color` | Header background of the dock owning the keyboard focus (defaults to a tint of the accent color). |
| `kdock.header.separatorColor`   | `Color` | Color of the line between header and content (defaults to `Component.borderColor`).            |
| `kdock.header.showSeparator`    | `Boolean` | Set to `false` to remove the header separator line.                                          |
| `kdock.badge.background`       | `Color` | Badge color of the toolbar buttons (defaults to `Actions.Red`).                                |
| `kdock.badge.foreground`       | `Color` | Badge text color (defaults to white).                                                          |

Icons and colors are re-read when the Look-and-Feel changes (e.g. after `FlatLaf.updateUI()`),
so switching between light and dark themes at runtime is fully supported.

## Interaction

- **Toolbar buttons** toggle their dock: a click shows (and focuses) a hidden dock, hides a visible one,
  or brings a floating window to front. Docks without icons get a letter icon built from their title.
- **Context menu** (right click on a toolbar button or on a dock header): *Minimize*, *Float* / *Dock*,
  *Move to* (left, right, bottom) and *Hide*. Menu labels are localized (English and Italian are bundled).
- **Drag & drop**: drag a toolbar button to reorder the docks of a side, or drop it on another toolbar
  to move the dock there; an insertion line shows the drop position and `Esc` cancels. Disable it with
  `toolbarDragEnabled(false)`; the color of the line is `kdock.dropIndicator.color`.
- **Toolbar icons**: buttons show the dock `smallIcon` (falling back to `largeIcon`); use
  `toolbarIconStyle(ToolbarIconStyle.LARGE)` in the builder, or `workspace.toolbarIconStyle` at runtime,
  to show the larger header icon instead.
- **Badges**: `dock.badge = "3"` paints a small label on the toolbar button of the dock, `dock.badge = ""`
  a dot, `null` removes it; `dock.setBadgeCount(n)` shows a counter (`0` removes it, above 99 shows `99+`)
  and `dock.badgeColor` overrides the theme color. Badges can be set from any thread, e.g.:

  ```kotlin
  workspace.addDockListener { e ->
      if (e.type == DockEventType.SHOWN && e.dock === console) console.badge = null // seen
  }
  // from a background task
  if (!console.visibleOnScreen) console.setBadgeCount(++unread)
  ```
- **Keyboard shortcuts**: override `AbstractDock.accelerator` to toggle a dock from anywhere in its window.
- **Active dock**: the header of the dock containing the keyboard focus is highlighted;
  double-clicking a header collapses its side.
- **Disabled sides**: `westDockVisible(false)` (and the east/south counterparts) remove a side entirely:
  its toolbar is not shown and no dock can be attached or moved there.

## Lifecycle and threading

`onDock`/`onUndock` are invoked when a dock enters/leaves the workspace (moving it to another side counts
as an undock followed by a dock), `onShow`/`onHide` when it becomes visible/hidden, inside its side or as a
floating window.

To observe the layout from the outside, register a `DockListener` on the workspace:

```kotlin
workspace.addDockListener { e ->
    when (e.type) {
        DockEventType.SHOWN -> statusBar.text = "${e.dock.title} opened"
        DockEventType.MOVED -> println("${e.dock.id}: ${e.oldLocation} -> ${e.newLocation}")
        else -> {}
    }
}
```

Event types: `DOCKED`, `UNDOCKED`, `MOVED`, `REORDERED`, `SHOWN`, `HIDDEN`, `FLOATED`, `ATTACHED`,
`ACTIVATED`, `DEACTIVATED`. Events are delivered on the EDT after the change has been applied; an exception
thrown by a listener is logged and does not affect the other listeners.

Like any Swing component, the workspace must be used on the Event Dispatch Thread. Operations invoked on
the EDT are applied synchronously; calls coming from other threads are queued on the EDT.
`saveLayoutConfiguration` and `loadLayoutConfiguration` can be called from any thread: the layout is
captured/applied on the EDT, while the file is accessed on the calling thread.

## State Persistence

Saving and loading the user's customized sidebar state layout requires just a simple method invoke target.
Files are written atomically, and floating windows saved on a monitor that is no longer available are
re-centered on the main window.

Docks closed by the user (*Hide*) are remembered in the layout (`workspace.closedDockIds`): restoring it
does not bring them back, even if the builder docks them at startup. Docks that are neither in the saved
layout nor closed (e.g. added by a newer version of the application) are docked at their preferred side.
`workspace.dock(id)` reopens a closed dock.

```kotlin
val configFile = File("user-layout.properties")

// Save current topology state layout configuration
workspace.saveLayoutConfiguration(configFile)

// Load and restore layout configuration on next startup
workspace.loadLayoutConfiguration(configFile)
```

### Custom Layout Persisters

By default, `Workspace` serializes the layout topology into a flat standard `.properties`
file through an internal implementation.
However, the architecture is fully decoupled from any specific storage format.

If you prefer to store the layout configuration using other formats (such as `JSON`, `XML`, or `INI`)
you can implement your own custom serialization logic by implementing the `LayoutPersister` interface
and registering it into the `PersistenceManager`.

1. **Implement the Interface**
   Create a class that implements `LayoutPersister` and handle the serialization/deserialization logic
   using your library of choice (e.g., Jackson, Gson, or kotlinx.serialization for JSON):

    ```kotlin
    class JsonLayoutPersister : LayoutPersister {
        override fun save(state: WorkspaceState, output: File) {
            // Your custom logic to convert WorkspaceState to JSON string 
            // and write it down to the output file
            val jsonString = customJsonSerializer.encodeToString(state)
            output.writeText(jsonString)
        }
    
        override fun load(output: File): WorkspaceState? {
            // Your custom logic to read the file and map it back 
            // to a valid WorkspaceState instance topology tree
            if (!output.exists()) return null
            return try {
                customJsonSerializer.decodeFromString<WorkspaceState>(output.readText())
            } catch (e: Exception) {
                null
            }
        }
    }
    ```

2. **Register Your Custom Engine**
   Before triggering any save or load operation (typically during your application bootstrap sequence),
   swap the default engine in the global configuration instance:

```kotlin
// Register your custom persistence layout strategy
PersistenceManager.layoutPersister = JsonLayoutPersister()
```

Once registered, all subsequent invocations of `workspace.saveLayoutConfiguration(file)` and
`workspace.loadLayoutConfiguration(file)` will seamlessly delegate processing to your custom engine
behind the scenes.