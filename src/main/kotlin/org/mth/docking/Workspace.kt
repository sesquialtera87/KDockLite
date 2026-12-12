/*
 * MIT License
 *
 * Copyright (c) 2026 Mattia Marelli
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.mth.docking

import com.formdev.flatlaf.extras.components.FlatSplitPane
import java.awt.BorderLayout
import java.awt.Component
import java.awt.KeyboardFocusManager
import java.awt.event.ActionEvent
import java.beans.PropertyChangeListener
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Level
import java.util.logging.Logger
import javax.swing.*
import javax.swing.SwingConstants.*

/**
 * A dock together with its preferred side location.
 *
 * Kotlin code can also use the [at] infix function: `MyDock() at SwingConstants.WEST`.
 *
 * @property dock The dock instance.
 * @property location The preferred side: [SwingConstants.WEST], [SwingConstants.EAST] or [SwingConstants.SOUTH].
 */
data class DockInfo(val dock: AbstractDock, val location: Int) {
    init {
        require(isDockLocation(location)) { "Invalid dock location: $location" }
    }
}

/** Creates a [DockInfo] pairing this dock with its preferred [location]. */
infix fun AbstractDock.at(location: Int): DockInfo = DockInfo(this, location)

/**
 * Resolves a dock id into a dock instance and its preferred location, or `null` for unknown ids.
 * Used when docks are created by id ([Workspace.dock]) and when a saved layout is restored.
 *
 * Java example: `id -> "console".equals(id) ? new DockInfo(new ConsoleDock(), SwingConstants.SOUTH) : null`.
 */
fun interface DockFactory {
    fun create(id: String): DockInfo?
}

/** Which icon of a dock is shown by its toolbar button. */
enum class ToolbarIconStyle {
    /** [AbstractDock.smallIcon], falling back to [AbstractDock.largeIcon] (default). */
    SMALL,

    /** [AbstractDock.largeIcon] (the one of the header), falling back to [AbstractDock.smallIcon]. */
    LARGE,
}

/**
 * Main workspace container component managing layout topology, docking sidebars, split panes,
 * and persistence configurations.
 *
 * Like any Swing component, the workspace must be manipulated on the Event Dispatch Thread.
 * Mutating methods invoked from other threads are re-scheduled on the EDT.
 *
 * @author Mattia Marelli
 * @since 2026
 */
class Workspace private constructor(builder: WorkspaceBuilder) : JPanel() {

    /** Defines how the southern docking panel extends horizontally across the layout. */
    enum class SouthLayoutMode {
        /** South panel is constrained in the middle between West and East sidebars. */
        COMPRESSED,

        /** South panel takes the full window width underneath West and East sidebars. */
        EXTENDED
    }

    /** Fluent builder class to assemble customized [Workspace] layout topographies. */
    class WorkspaceBuilder {
        internal var dockFactory: DockFactory = DockFactory { null }
        internal var southDockVisible = true
        internal var westDockVisible = true
        internal var eastDockVisible = true
        internal var southDockLocation = SOUTH
        internal var centralComponent: JComponent? = null
        internal var southLayoutMode = SouthLayoutMode.COMPRESSED
        internal var toolbarDragEnabled = true
        internal var toolbarIconStyle = ToolbarIconStyle.SMALL
        internal val docks = mapOf(
            WEST to mutableSetOf(),
            EAST to mutableSetOf(),
            SOUTH to mutableSetOf<String>(),
        )

        /**
         * Sets where the toolbar of the southern side is placed.
         * @param location SOUTH (bottom of the window), SOUTH_WEST (below the west toolbar)
         * or SOUTH_EAST (below the east toolbar).
         * @return This builder instance for method chaining.
         */
        fun southDockLocation(location: Int): WorkspaceBuilder {
            require(location == SOUTH_EAST || location == SOUTH_WEST || location == SOUTH) {
                "Invalid south dock location: $location"
            }
            this.southDockLocation = location
            return this
        }

        /**
         * Sets the layout stretching behavior for the southern sidebar panel.
         * @return This builder instance for method chaining.
         */
        fun southLayoutMode(mode: SouthLayoutMode): WorkspaceBuilder {
            this.southLayoutMode = mode
            return this
        }

        /** Enables or disables the southern side. A disabled side has no toolbar and accepts no docks. */
        fun southDockVisible(isVisible: Boolean): WorkspaceBuilder {
            this.southDockVisible = isVisible
            return this
        }

        /** Enables or disables the western side. A disabled side has no toolbar and accepts no docks. */
        fun westDockVisible(isVisible: Boolean): WorkspaceBuilder {
            this.westDockVisible = isVisible
            return this
        }

        /** Enables or disables the eastern side. A disabled side has no toolbar and accepts no docks. */
        fun eastDockVisible(isVisible: Boolean): WorkspaceBuilder {
            this.eastDockVisible = isVisible
            return this
        }

        /**
         * Sets the factory resolving a dock id into a dock instance and its preferred location.
         * The factory may return `null` for unknown ids. It is used both by [dock] and when restoring
         * a saved layout.
         * @return This builder instance for method chaining.
         */
        fun dockFactory(factory: DockFactory): WorkspaceBuilder {
            this.dockFactory = factory
            return this
        }

        /** Kotlin-friendly variant of [dockFactory]. */
        fun setSingleDockFactory(factory: (String) -> DockInfo?): WorkspaceBuilder =
            dockFactory(DockFactory(factory))

        /**
         * Enables or disables dragging the toolbar buttons to reorder docks or move them
         * to another side (enabled by default).
         */
        fun toolbarDragEnabled(enabled: Boolean): WorkspaceBuilder {
            this.toolbarDragEnabled = enabled
            return this
        }

        /** Chooses which icon of the docks is shown by the toolbar buttons (default [ToolbarIconStyle.SMALL]). */
        fun toolbarIconStyle(style: ToolbarIconStyle): WorkspaceBuilder {
            this.toolbarIconStyle = style
            return this
        }

        /** Sets the central component of the workspace. */
        fun setCentralComponent(component: JComponent): WorkspaceBuilder {
            this.centralComponent = component
            return this
        }

        /**
         * Registers a dock to be created (through the factory) and attached at startup.
         * @param dockId The dock id, resolved by the factory.
         * @param location WEST, EAST or SOUTH.
         * @return This builder instance for method chaining.
         */
        fun dock(dockId: String, location: Int): WorkspaceBuilder {
            require(isDockLocation(location)) { "Invalid dock location: $location" }
            docks[location]?.add(dockId)
            return this
        }

        /**
         * Validates the configuration and creates the [Workspace].
         * @throws IllegalStateException if a dock has been registered on a disabled side.
         */
        fun build(): Workspace {
            if (UIManager.getInt("kdock.divider.size") == 0) {
                UIManager.put("kdock.divider.size", 8)
            }

            val enabled = mapOf(WEST to westDockVisible, EAST to eastDockVisible, SOUTH to southDockVisible)
            docks.forEach { (location, ids) ->
                check(ids.isEmpty() || enabled[location] == true) {
                    "Docks $ids are registered on a disabled side ($location)"
                }
            }

            return Workspace(this)
        }
    }

    internal val dockFactory: DockFactory = builder.dockFactory
    internal val southLayoutMode = builder.southLayoutMode

    private val enabledSides: Set<Int> = buildSet {
        if (builder.westDockVisible) add(WEST)
        if (builder.eastDockVisible) add(EAST)
        if (builder.southDockVisible) add(SOUTH)
    }

    val leftDockToolArea = JPanel(BorderLayout())
    val rightDockToolArea = JPanel(BorderLayout())

    val leftSplit: FlatSplitPane = FlatSplitPane()
    val rightSplit: FlatSplitPane = FlatSplitPane()
    val southSplit: FlatSplitPane = FlatSplitPane()

    val leftSide = DockSide(this, leftSplit, WEST)
    val southSide = DockSide(this, southSplit, SOUTH)
    val rightSide = DockSide(this, rightSplit, EAST)

    /** All the docks registered into the workspace (floating ones included). */
    val docks: Set<AbstractDock> get() = leftSide.docks + rightSide.docks + southSide.docks

    private val dockListeners = CopyOnWriteArrayList<DockListener>()

    private val closedIds = LinkedHashSet<String>()

    /**
     * Ids of the docks removed from the workspace (e.g. closed by the user with *Hide*) and not docked
     * again since. They are saved with the layout, so that restoring it does not bring them back.
     */
    val closedDockIds: Set<String> get() = closedIds.toSet()

    internal fun markClosed(id: String) {
        closedIds += id
    }

    internal fun markDocked(id: String) {
        closedIds -= id
    }

    internal fun resetClosedDocks(ids: Collection<String>) {
        closedIds.clear()
        closedIds += ids
    }

    /** Whether toolbar buttons can be dragged to reorder docks or move them to another side. */
    var toolbarDragEnabled: Boolean = builder.toolbarDragEnabled

    /** Which icon of the docks is shown by the toolbar buttons. Can be changed at runtime. */
    var toolbarIconStyle: ToolbarIconStyle = builder.toolbarIconStyle
        set(value) {
            if (field != value) {
                field = value
                onEdt { listOf(leftSide, rightSide, southSide).forEach { it.refreshButtons() } }
            }
        }

    /** True while a toolbar button is being dragged: empty toolbars then expand to accept drops. */
    internal var toolbarDragActive: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                listOf(leftSide, rightSide, southSide).forEach { it.toolBar.revalidate() }
                revalidate()
                repaint()
            }
        }

    /** Tracks the focus owner to highlight the header of the dock containing it. */
    private val focusListener = PropertyChangeListener { e -> updateActiveDock(e.newValue as? Component) }

    init {
        layout = BorderLayout()

        if (builder.southDockVisible && builder.southDockLocation == SOUTH) {
            southSide.setOrientation(HORIZONTAL)
            add(southSide.toolBar, BorderLayout.SOUTH)
        }

        leftDockToolArea.run {
            border = BorderFactory.createEmptyBorder(0, 3, 5, 2)
            if (builder.westDockVisible) add(leftSide.toolBar, BorderLayout.NORTH)

            if (builder.southDockVisible && builder.southDockLocation == SOUTH_WEST) {
                add(southSide.toolBar, BorderLayout.SOUTH)
            }
        }

        rightDockToolArea.run {
            border = BorderFactory.createEmptyBorder(0, 2, 5, 3)
            if (builder.eastDockVisible) add(rightSide.toolBar, BorderLayout.NORTH)

            if (builder.southDockVisible && builder.southDockLocation == SOUTH_EAST) {
                add(southSide.toolBar, BorderLayout.SOUTH)
            }
        }

        leftSplit.run {
            leftComponent = leftSide
            resizeWeight = 0.0
        }

        rightSplit.run {
            rightComponent = rightSide
            resizeWeight = 1.0
        }

        southSplit.run {
            orientation = JSplitPane.VERTICAL_SPLIT
            bottomComponent = southSide
            resizeWeight = 1.0
        }

        when (southLayoutMode) {
            SouthLayoutMode.EXTENDED -> {
                rightSplit.leftComponent = builder.centralComponent
                leftSplit.rightComponent = rightSplit
                southSplit.topComponent = leftSplit
                add(southSplit, BorderLayout.CENTER)
            }

            SouthLayoutMode.COMPRESSED -> {
                southSplit.topComponent = builder.centralComponent
                rightSplit.leftComponent = southSplit
                leftSplit.rightComponent = rightSplit
                add(leftSplit, BorderLayout.CENTER)
            }
        }

        if (leftDockToolArea.componentCount > 0) add(leftDockToolArea, BorderLayout.WEST)
        if (rightDockToolArea.componentCount > 0) add(rightDockToolArea, BorderLayout.EAST)

        // docks are attached on the EDT, possibly later: duplicates are detected locally
        val registeredIds = mutableSetOf<String>()

        builder.docks.forEach { (location, ids) ->
            ids.forEach { id ->
                if (!registeredIds.add(id)) {
                    log.warning("Single dock with id $id already docked")
                } else {
                    dockFactory.create(id)?.let { (dock, _) -> addDock(dock, location) }
                }
            }
        }
    }

    /** Whether the side at [location] (WEST, EAST, SOUTH) is enabled. */
    fun isSideEnabled(location: Int): Boolean = location in enabledSides

    /** Returns the side at [location] (WEST, EAST, SOUTH). */
    fun sideAt(location: Int): DockSide = when (location) {
        WEST -> leftSide
        EAST -> rightSide
        SOUTH -> southSide
        else -> throw IllegalArgumentException("Invalid side location: $location")
    }

    /**
     * Checks if a dock with the given id is registered into the workspace.
     */
    fun isAlreadyDocked(id: String): Boolean = docks.any { it.id == id }

    /** Returns the registered dock with the given id, if any. */
    fun getDock(id: String): AbstractDock? = docks.firstOrNull { it.id == id }

    /** Displays the dock with the given id (or brings its floating window to front). */
    fun showDock(id: String) {
        onEdt { getDock(id)?.toFront() }
    }

    /** Hides the dock with the given id, collapsing its side, if it is the displayed one. */
    fun hideDock(id: String) {
        onEdt { getDock(id)?.minimize() }
    }

    /**
     * Creates the dock with the given id through the factory and attaches it to its preferred side.
     * Does nothing if the id is already docked or unknown to the factory.
     */
    fun dock(id: String) {
        onEdt {
            if (isAlreadyDocked(id)) {
                log.warning("Single dock with id $id already docked")
                return@onEdt
            }

            dockFactory.create(id)?.let { (dock, location) ->
                val target = resolveLocation(location)

                if (target == null) {
                    log.warning { "No enabled side available for dock $id" }
                } else {
                    addDock(dock, target)
                }
            }
        }
    }

    /**
     * Attaches a dock to a side.
     * @param tool The dock to attach.
     * @param location WEST, EAST or SOUTH.
     * @throws IllegalArgumentException if [location] is not valid or refers to a disabled side.
     */
    fun addDock(tool: AbstractDock, location: Int) {
        require(isDockLocation(location)) { "Invalid dock location: $location" }
        require(isSideEnabled(location)) { "Side $location is disabled" }

        sideAt(location).addDock(tool)
    }

    /**
     * Replaces the central component, routing it according to the [SouthLayoutMode].
     * @param component The new center component to draw.
     */
    fun setMainComponent(component: JComponent) {
        onEdt {
            when (southLayoutMode) {
                SouthLayoutMode.EXTENDED -> rightSplit.leftComponent = component
                SouthLayoutMode.COMPRESSED -> southSplit.topComponent = component
            }

            revalidate()
            repaint()
        }
    }

    /**
     * The [JFrame] hosting this workspace, if any.
     */
    val frame: JFrame?
        get() = SwingUtilities.getWindowAncestor(this) as? JFrame

    /**
     * Saves the current workspace layout into a file. The state is captured on the EDT,
     * while the file is written on the calling thread.
     * @param targetFile The destination file.
     */
    fun saveLayoutConfiguration(targetFile: File) {
        val state = onEdtAndWait { PersistenceManager.captureState(this) }
        PersistenceManager.layoutPersister.save(state, targetFile)
    }

    /**
     * Loads and restores a layout saved with [saveLayoutConfiguration]. The file is read on the calling
     * thread, while the layout is restored on the EDT. Missing or unreadable files are ignored.
     * @param sourceFile The layout file.
     */
    fun loadLayoutConfiguration(sourceFile: File) {
        if (!sourceFile.exists()) {
            log.info { "Configuration file not found. Skipping layout restoration." }
            return
        }

        val state = PersistenceManager.layoutPersister.load(sourceFile)

        if (state == null) {
            log.info { "Cannot load layout from file. Skipping layout restoration." }
            return
        }

        PersistenceManager.restoreState(this, state)
    }

    /**
     * Chooses the side where a dock should go: [preferred] if enabled, otherwise [fallback]
     * if enabled, otherwise the first enabled side (`null` if every side is disabled).
     */
    internal fun resolveLocation(preferred: Int, fallback: Int? = null): Int? = when {
        isSideEnabled(preferred) -> preferred
        fallback != null && isSideEnabled(fallback) -> fallback
        else -> listOf(WEST, EAST, SOUTH).firstOrNull { isSideEnabled(it) }
    }

    // ----------------------------------------------------------------------------- events

    /** Registers a listener notified of every change of the docking layout. */
    fun addDockListener(listener: DockListener) {
        dockListeners.addIfAbsent(listener)
    }

    /** Removes a listener registered with [addDockListener]. */
    fun removeDockListener(listener: DockListener) {
        dockListeners.remove(listener)
    }

    /** The registered dock listeners. */
    val dockListenerList: List<DockListener> get() = dockListeners.toList()

    internal fun fireDockEvent(
        type: DockEventType,
        dock: AbstractDock,
        oldLocation: Int? = null,
        newLocation: Int? = dock.sideLocation,
    ) {
        if (dockListeners.isEmpty()) return

        val event = DockEvent(this, type, dock, oldLocation, newLocation)

        dockListeners.forEach { listener ->
            try {
                listener.dockChanged(event)
            } catch (ex: Exception) {
                log.log(Level.WARNING, "Dock listener failed handling $event", ex)
            }
        }
    }

    // ----------------------------------------------------------------------------- accelerators

    private fun acceleratorKey(dock: AbstractDock) = "kdock.toggle.${dock.id}"

    internal fun registerAccelerator(dock: AbstractDock) {
        val keyStroke = dock.accelerator ?: return
        val key = acceleratorKey(dock)
        val inputMap = getInputMap(WHEN_IN_FOCUSED_WINDOW)

        inputMap.get(keyStroke)?.takeIf { it != key }?.let {
            log.warning { "Accelerator $keyStroke of dock '${dock.id}' overrides the binding '$it'" }
        }

        inputMap.put(keyStroke, key)
        actionMap.put(key, object : AbstractAction() {
            override fun actionPerformed(e: ActionEvent) {
                dock.side?.toggle(dock)
            }
        })
    }

    internal fun unregisterAccelerator(dock: AbstractDock) {
        val key = acceleratorKey(dock)
        val inputMap = getInputMap(WHEN_IN_FOCUSED_WINDOW)

        inputMap.keys()?.filter { inputMap.get(it) == key }?.forEach { inputMap.remove(it) }
        actionMap.remove(key)
    }

    // ----------------------------------------------------------------------------- focus tracking

    override fun addNotify() {
        super.addNotify()
        KeyboardFocusManager.getCurrentKeyboardFocusManager()
            .addPropertyChangeListener("permanentFocusOwner", focusListener)
    }

    override fun removeNotify() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager()
            .removePropertyChangeListener("permanentFocusOwner", focusListener)
        super.removeNotify()
    }

    private fun updateActiveDock(focusOwner: Component?) {
        // focus moved to another application: keep the current highlight
        if (focusOwner == null) return

        val dock = focusOwner as? AbstractDock
            ?: SwingUtilities.getAncestorOfClass(AbstractDock::class.java, focusOwner) as? AbstractDock
        val target = dock?.takeIf { it.side?.workspace === this }

        // deactivations first, so that listeners see at most one active dock at a time
        docks.sortedBy { it === target }.forEach { dock ->
            val active = dock === target
            if (dock.isActive != active) {
                dock.isActive = active
                fireDockEvent(if (active) DockEventType.ACTIVATED else DockEventType.DEACTIVATED, dock)
            }
        }
    }

    companion object {
        val log: Logger = Logger.getLogger(Workspace::class.java.name)

        /** Creates a new [WorkspaceBuilder] (handy from Java: `Workspace.builder()`). */
        @JvmStatic
        fun builder(): WorkspaceBuilder = WorkspaceBuilder()
    }
}
