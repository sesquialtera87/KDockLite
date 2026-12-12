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

import com.formdev.flatlaf.extras.components.FlatButton
import com.formdev.flatlaf.extras.components.FlatSplitPane
import com.formdev.flatlaf.extras.components.FlatToggleButton
import com.formdev.flatlaf.extras.components.FlatToolBar
import com.formdev.flatlaf.util.UIScale
import java.awt.*
import java.awt.event.*
import java.beans.PropertyChangeListener
import java.util.*
import java.util.logging.Logger
import javax.swing.*

/**
 * Represents a sidebar anchor region (West, East, or South) within the workspace container hierarchy.
 * It owns the toolbar buttons of its docks, displays at most one dock at a time ([activeDock]) and
 * collapses/expands its split pane accordingly.
 *
 * All the mutating operations are executed on the Event Dispatch Thread: synchronously when invoked
 * from the EDT, otherwise they are queued with [SwingUtilities.invokeLater].
 *
 * @property workspace The root workspace container manager owning this side panel.
 * @property split The split pane hosting this side panel.
 * @property sideLocation Alignment parameter matching [SwingConstants] coordinates (WEST, EAST, SOUTH).
 * @author Mattia Marelli
 * @since 2026
 */
class DockSide(val workspace: Workspace, val split: FlatSplitPane, val sideLocation: Int) : JPanel() {

    private val dockSet = LinkedHashSet<AbstractDock>()
    private val buttons = HashMap<AbstractDock, FlatToggleButton>()

    /** Read-only view of the docks registered to this side, in registration order. */
    val docks: Set<AbstractDock> = Collections.unmodifiableSet(dockSet)

    /** The toolbar hosting the toggle buttons of the docks. */
    val toolBar: FlatToolBar = object : FlatToolBar() {
        override fun getPreferredSize(): Dimension = super.getPreferredSize().also(::ensureDropArea)

        override fun getMinimumSize(): Dimension = super.getMinimumSize().also(::ensureDropArea)

        override fun paintChildren(g: Graphics) {
            super.paintChildren(g)
            paintDropIndicator(g)
        }
    }.apply {
        setOrientation(FlatToolBar.VERTICAL)
        setLayout(BoxLayout(this, BoxLayout.Y_AXIS))
    }

    /**
     * Insertion index highlighted while a toolbar button is dragged over this side (`-1` when none).
     * It refers to the dock order, the dragged dock included.
     */
    internal var dropIndex: Int = -1
        set(value) {
            if (field != value) {
                field = value
                toolBar.repaint()
            }
        }

    /** The dock currently displayed inside this side panel, if any. */
    var activeDock: AbstractDock? = null
        private set

    /** Divider location before the last collapse (or as restored from a saved layout), `-1` if unknown. */
    var lastDividerLocation: Int = -1
        internal set(value) {
            field = value
            lastExtent = -1
        }

    /** Divider size before the last collapse. */
    var lastDividerSize: Int = defaultDividerSize
        internal set

    /**
     * Size of the side panel (width for WEST/EAST, height for SOUTH) before the last collapse.
     * Preferred to [lastDividerLocation] when re-expanding, because it does not depend on the window size.
     */
    private var lastExtent: Int = -1

    init {
        require(isDockLocation(sideLocation)) { "Invalid side location: $sideLocation" }

        split.dividerSize = 0
        layout = BorderLayout()
    }

    /** The actions bound to the toolbar buttons, in registration order. */
    val dockActions: Collection<Action>
        get() = dockSet.mapNotNull { buttons[it]?.action }

    /** Whether no dock is currently displayed inside this side. */
    val isCollapsed: Boolean get() = activeDock == null

    /**
     * Changes the toolbar orientation.
     * @param orientation [SwingConstants.HORIZONTAL] or [SwingConstants.VERTICAL].
     */
    fun setOrientation(orientation: Int) {
        require(orientation == SwingConstants.VERTICAL || orientation == SwingConstants.HORIZONTAL)

        if (toolBar.orientation == orientation) {
            return
        }

        toolBar.orientation = orientation

        when (orientation) {
            SwingConstants.HORIZONTAL -> toolBar.layout = BoxLayout(toolBar, BoxLayout.X_AXIS)
            SwingConstants.VERTICAL -> toolBar.layout = BoxLayout(toolBar, BoxLayout.Y_AXIS)
        }

        toolBar.revalidate()
        toolBar.repaint()
    }

    /**
     * Registers a dock into this side, creating its toolbar button. If the dock belongs to another
     * side it is moved here. Docks whose id is already used by another dock of the workspace are refused.
     * @param dock The dock to mount.
     * @param fire Whether the [AbstractDock.onDock] (and possibly [AbstractDock.onUndock]) hooks are invoked.
     * @param index Position of the dock inside the toolbar; a negative or too large value appends it.
     */
    @JvmOverloads
    fun addDock(dock: AbstractDock, fire: Boolean = true, index: Int = -1) = onEdt {
        if (dock.side === this) return@onEdt

        if (workspace.docks.any { it.id == dock.id && it !== dock }) {
            log.warning { "A different dock with id '${dock.id}' is already registered: ignoring it" }
            return@onEdt
        }

        dock.side?.removeDock(dock, fire)

        dock.side = this
        insertOrdered(dock, index)
        dock.setUpDock()
        buttons[dock] = createDockButton(dock, this)
        workspace.registerAccelerator(dock)
        workspace.markDocked(dock.id)
        rebuildToolbar()

        if (fire) dock.onDock()
        workspace.fireDockEvent(DockEventType.DOCKED, dock, newLocation = sideLocation)
    }

    /**
     * Unregisters a dock, removing its toolbar button and closing its floating window if needed.
     * Calling it for a dock not belonging to this side does nothing.
     * @param dock The dock to remove.
     * @param fire Whether the lifecycle hooks are invoked.
     */
    @JvmOverloads
    fun removeDock(dock: AbstractDock, fire: Boolean = true) = onEdt {
        if (dock.side !== this) return@onEdt

        if (dock.floating) closeFloatingWindow(dock, fire)
        if (activeDock === dock) hideSideComponent(fire)

        dockSet.remove(dock)
        buttons.remove(dock)?.let { (it.action as? DockToolAction)?.dispose() }
        workspace.unregisterAccelerator(dock)
        workspace.markClosed(dock.id)
        val wasActive = dock.isActive
        dock.isActive = false
        dock.side = null
        rebuildToolbar()

        if (wasActive) workspace.fireDockEvent(DockEventType.DEACTIVATED, dock, newLocation = null)
        if (fire) dock.onUndock()
        workspace.fireDockEvent(DockEventType.UNDOCKED, dock, oldLocation = sideLocation, newLocation = null)
    }

    /**
     * Displays a dock of this side, expanding the split pane if needed.
     * A floating dock is brought to front instead.
     * @param dock The registered dock to show.
     */
    fun showComponent(dock: AbstractDock) = onEdt {
        if (dock.side !== this) {
            log.warning { "Dock '${dock.id}' does not belong to this side" }
            return@onEdt
        }

        if (dock.floating) {
            dock.floatingWindow?.toFront()
            return@onEdt
        }

        if (activeDock === dock) {
            log.fine { "Dock already opened" }
            return@onEdt
        }

        activeDock?.let { previous ->
            remove(previous)
            activeDock = null
            previous.onHide()
            workspace.fireDockEvent(DockEventType.HIDDEN, previous)
        }

        refreshUIIfNeeded(dock)
        ensureInSplit()
        add(dock, BorderLayout.CENTER)
        activeDock = dock
        expandSplit()
        updateButtons()

        revalidate()
        repaint()

        dock.onShow()
        workspace.fireDockEvent(DockEventType.SHOWN, dock)
    }

    /**
     * Collapses this side, hiding the displayed dock (if any).
     * @param fire Whether the [AbstractDock.onHide] hook is invoked.
     */
    fun hideSideComponent(fire: Boolean = true) = onEdt {
        val dock = activeDock

        if (dock == null) {
            updateButtons()
            return@onEdt
        }

        remove(dock)
        activeDock = null
        collapseSplit()
        updateButtons()

        revalidate()
        repaint()

        if (fire) dock.onHide()
        workspace.fireDockEvent(DockEventType.HIDDEN, dock)
    }

    /** Collapses this side only if [dock] is the one currently displayed. */
    fun hideDock(dock: AbstractDock) = onEdt {
        if (activeDock === dock) hideSideComponent()
    }

    /**
     * Toggles a dock in response to a user gesture (toolbar button, accelerator):
     * shows and focuses it if hidden, hides it if displayed, brings it to front if floating.
     */
    internal fun toggle(dock: AbstractDock) {
        when {
            dock.side !== this -> return
            dock.floating -> dock.floatingWindow?.toFront()
            activeDock === dock -> hideSideComponent()
            else -> {
                showComponent(dock)
                SwingUtilities.invokeLater { if (activeDock === dock) dock.focusContent() }
            }
        }
    }

    /**
     * Detaches a dock into a floating utility window. The dock stays registered to this side
     * (its toolbar button is kept and selected), so it can be docked back here.
     * @param dock The dock to detach.
     */
    fun detach(dock: AbstractDock) = onEdt {
        if (dock.side !== this || dock.floating) return@onEdt

        if (activeDock === dock) hideSideComponent()

        refreshUIIfNeeded(dock)
        dock.header.isVisible = false

        val owner = SwingUtilities.getWindowAncestor(workspace)

        val dialog = JDialog(owner, Dialog.ModalityType.MODELESS).apply {
            defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
            type = Window.Type.UTILITY
            title = dock.title
            contentPane = dock

            (dock.smallIcon ?: dock.largeIcon)?.let { setIconImage(it.toImage()) }

            addWindowListener(object : WindowAdapter() {
                override fun windowClosing(e: WindowEvent) = attach(dock, show = false)
            })
        }

        dialog.size = dock.floatDimension ?: defaultFloatingSize()

        val position = dock.lastFloatPosition
        if (position != null && isReachableOnScreen(Rectangle(position, dialog.size))) {
            dialog.location = position
        } else {
            dialog.setLocationRelativeTo(owner)
        }

        dock.floatingWindow = dialog
        updateButtons()

        if (owner == null || owner.isShowing) {
            dialog.isVisible = true
        } else {
            // the main window is not visible yet (e.g. layout restored at startup): wait for it
            owner.addWindowListener(object : WindowAdapter() {
                override fun windowOpened(e: WindowEvent) {
                    owner.removeWindowListener(this)
                    if (dock.floatingWindow === dialog) dialog.isVisible = true
                }
            })
        }

        dock.onShow()
        workspace.fireDockEvent(DockEventType.FLOATED, dock)
    }

    /**
     * Closes the floating window of a dock, putting it back into this side.
     * @param dock The floating dock.
     * @param show Whether the dock is displayed inside the side after being docked.
     */
    fun attach(dock: AbstractDock, show: Boolean = true) = onEdt {
        if (dock.side !== this || !dock.floating) return@onEdt

        closeFloatingWindow(dock, fire = true)
        workspace.fireDockEvent(DockEventType.ATTACHED, dock)
        if (show) showComponent(dock)
    }

    /**
     * Moves a dock of this side to another side of the workspace. If the dock was displayed,
     * it is displayed on the new side too.
     * @param dock The dock to move.
     * @param location Target side (WEST, EAST, SOUTH).
     * @param index Position of the dock inside the target toolbar; a negative value appends it.
     */
    @JvmOverloads
    fun move(dock: AbstractDock, location: Int, index: Int = -1) {
        require(isDockLocation(location)) { "Invalid side location: $location" }

        onEdt {
            if (dock.side !== this || location == sideLocation) return@onEdt

            if (!workspace.isSideEnabled(location)) {
                log.warning { "Cannot move dock '${dock.id}': side $location is disabled" }
                return@onEdt
            }

            val wasVisible = activeDock === dock || dock.floating
            val target = workspace.sideAt(location)

            removeDock(dock)
            target.addDock(dock, index = index)
            workspace.fireDockEvent(DockEventType.MOVED, dock, oldLocation = sideLocation, newLocation = location)

            if (wasVisible) target.showComponent(dock)
        }
    }

    /**
     * Changes the position of a dock inside this side (and its toolbar).
     * @param dock A dock of this side.
     * @param index The new position, clamped to the valid range.
     */
    fun reorderDock(dock: AbstractDock, index: Int) = onEdt {
        if (dock.side !== this) return@onEdt

        val order = dockSet.toMutableList()
        val from = order.indexOf(dock)
        val to = index.coerceIn(0, order.size - 1)
        if (from == to) return@onEdt

        order.removeAt(from)
        order.add(to, dock)
        dockSet.clear()
        dockSet.addAll(order)
        rebuildToolbar()

        workspace.fireDockEvent(DockEventType.REORDERED, dock, oldLocation = sideLocation, newLocation = sideLocation)
    }

    // ---------------------------------------------------------------------------------------------

    private fun insertOrdered(dock: AbstractDock, index: Int) {
        if (index < 0 || index >= dockSet.size) {
            dockSet.add(dock)
            return
        }

        val order = dockSet.toMutableList().apply { add(index, dock) }
        dockSet.clear()
        dockSet.addAll(order)
    }

    /** The toolbar buttons, in dock order. */
    internal val orderedButtons: List<FlatToggleButton>
        get() = dockSet.mapNotNull { buttons[it] }

    /** Position of a dock inside this side, `-1` if it does not belong to it. */
    internal fun indexOf(dock: AbstractDock): Int = dockSet.indexOf(dock)

    private val verticalToolbar: Boolean
        get() = toolBar.orientation == SwingConstants.VERTICAL

    /**
     * Computes the insertion index (dock order, dragged dock included) for a point
     * expressed in toolbar coordinates.
     */
    internal fun dropIndexAt(point: Point): Int {
        val coordinate = if (verticalToolbar) point.y else point.x
        val index = orderedButtons.indexOfFirst { button ->
            val center = if (verticalToolbar) button.y + button.height / 2 else button.x + button.width / 2
            coordinate < center
        }
        return if (index < 0) orderedButtons.size else index
    }

    /** While a drag is in progress, empty toolbars keep some room to accept drops. */
    private fun ensureDropArea(size: Dimension) {
        if (!workspace.toolbarDragActive || !workspace.isSideEnabled(sideLocation)) return

        val minimum = UIScale.scale(26)
        size.width = maxOf(size.width, minimum)
        size.height = maxOf(size.height, minimum)
    }

    private fun paintDropIndicator(g: Graphics) {
        val index = dropIndex
        if (index < 0) return

        val buttons = orderedButtons
        val gap = UIScale.scale(3)
        val thickness = UIScale.scale(2)
        val insets = toolBar.insets

        // position of the indicator along the toolbar axis
        val position = when {
            buttons.isEmpty() -> if (verticalToolbar) insets.top + gap else insets.left + gap
            index == 0 -> if (verticalToolbar) buttons[0].y - gap else buttons[0].x - gap
            index >= buttons.size -> buttons.last().let { if (verticalToolbar) it.y + it.height + gap else it.x + it.width + gap }
            else -> {
                val before = buttons[index - 1]
                val after = buttons[index]
                if (verticalToolbar) (before.y + before.height + after.y) / 2 else (before.x + before.width + after.x) / 2
            }
        }

        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.color = dropIndicatorColor

            val margin = UIScale.scale(2)
            val arc = thickness
            if (verticalToolbar) {
                val y = (position - thickness / 2).coerceIn(0, maxOf(0, toolBar.height - thickness))
                g2.fillRoundRect(margin, y, toolBar.width - 2 * margin, thickness, arc, arc)
            } else {
                val x = (position - thickness / 2).coerceIn(0, maxOf(0, toolBar.width - thickness))
                g2.fillRoundRect(x, margin, thickness, toolBar.height - 2 * margin, arc, arc)
            }
        } finally {
            g2.dispose()
        }
    }

    private fun closeFloatingWindow(dock: AbstractDock, fire: Boolean) {
        val dialog = dock.floatingWindow ?: return

        dock.floatDimension = dialog.size
        dock.lastFloatPosition = dialog.location
        dock.floatingWindow = null

        // releases the dock from the dialog hierarchy before disposing it
        dialog.contentPane = JPanel()
        dialog.dispose()

        dock.header.isVisible = true
        updateButtons()

        if (fire) dock.onHide()
    }

    private fun defaultFloatingSize(): Dimension {
        val reference = workspace.size.takeIf { it.width > 0 && it.height > 0 }
            ?: Toolkit.getDefaultToolkit().screenSize

        return when (sideLocation) {
            SwingConstants.SOUTH -> Dimension(reference.width * 3 / 4, maxOf(250, reference.height / 3))
            else -> Dimension(maxOf(300, reference.width / 4), reference.height * 3 / 4)
        }
    }

    /** Re-applies the Look-and-Feel to docks that were outside the component tree when it changed. */
    private fun refreshUIIfNeeded(dock: AbstractDock) {
        if (dock.lafStamp !== UIManager.getLookAndFeel()) {
            SwingUtilities.updateComponentTreeUI(dock)
        }
    }

    private fun ensureInSplit() {
        when (sideLocation) {
            SwingConstants.WEST -> if (split.leftComponent == null) split.leftComponent = this
            else -> if (split.rightComponent == null) split.rightComponent = this
        }
    }

    private val splitExtent: Int
        get() = if (split.orientation == JSplitPane.HORIZONTAL_SPLIT) split.width else split.height

    private fun expandSplit() {
        if (split.dividerSize != 0) return

        split.dividerSize = lastDividerSize.takeIf { it > 0 } ?: defaultDividerSize

        // other splits may have changed in the same event: get up-to-date sizes before computing positions
        validateLayout()

        val total = splitExtent
        if (total <= 0) {
            // not laid out yet: wait for the first valid size
            split.addComponentListener(object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) {
                    if (splitExtent <= 0) return
                    split.removeComponentListener(this)
                    if (activeDock != null) applyExpandedPosition()
                }
            })
            return
        }

        applyExpandedPosition()
    }

    private fun applyExpandedPosition() {
        val total = splitExtent
        val dividerSize = split.dividerSize

        when {
            lastExtent > 0 -> {
                val extent = lastExtent.coerceAtMost(total - dividerSize)
                split.dividerLocation = when (sideLocation) {
                    SwingConstants.WEST -> extent
                    else -> total - extent - dividerSize
                }
            }

            lastDividerLocation in 1 until total -> split.dividerLocation = lastDividerLocation

            else -> when (sideLocation) {
                SwingConstants.WEST -> split.setDividerLocation(0.25)
                else -> split.setDividerLocation(if (sideLocation == SwingConstants.SOUTH) 0.7 else 0.75)
            }
        }
    }

    private fun collapseSplit() {
        if (split.dividerSize == 0) return

        val total = splitExtent
        val location = split.dividerLocation

        if (total > 0 && location >= 0) {
            lastDividerLocation = location
            lastExtent = when (sideLocation) {
                SwingConstants.WEST -> location
                else -> total - location - split.dividerSize
            }
        }

        lastDividerSize = split.dividerSize
        split.dividerSize = 0
        validateLayout()
        applyCollapsedPosition()
    }

    private fun validateLayout() {
        if (workspace.isShowing) workspace.validate()
    }

    /** Moves the divider so that the (empty) side panel takes no space. */
    internal fun applyCollapsedPosition() {
        if (!isCollapsed) return

        when {
            sideLocation == SwingConstants.WEST -> split.dividerLocation = 0
            splitExtent > 0 -> split.setDividerLocation(1.0)
            // unknown size: let the split pane use the preferred sizes (the empty side has none)
            else -> split.dividerLocation = -1
        }
    }

    /** Re-applies a divider location coming from a saved layout, only if this side is expanded. */
    internal fun applyRestoredDividerLocation(location: Int) {
        if (isCollapsed) applyCollapsedPosition() else if (location >= 0) split.dividerLocation = location
    }

    private fun rebuildToolbar() {
        toolBar.removeAll()

        dockSet.mapNotNull { buttons[it] }.forEachIndexed { index, button ->
            if (index > 0) toolBar.add(Box.createRigidArea(Dimension(10, 5)))
            toolBar.add(button)
        }

        updateButtons()
        toolBar.revalidate()
        toolBar.repaint()
    }

    /** Re-reads titles, tooltips and icons of the toolbar buttons. */
    internal fun refreshButtons() {
        buttons.values.forEach { (it.action as? DockToolAction)?.refresh() }
        toolBar.revalidate()
        toolBar.repaint()
    }

    private fun updateButtons() {
        buttons.forEach { (dock, button) -> button.isSelected = dock.visibleOnScreen }
    }

    /**
     * Swing [AbstractAction] bridging a dock with its toolbar button. It follows the changes of the
     * dock title, tooltip and icons until [dispose] is called.
     */
    internal class DockToolAction(val dock: AbstractDock, val side: DockSide) : AbstractAction() {

        private val fallbackIcon = LetterIcon { dock.title ?: dock.id }

        private val listener = PropertyChangeListener { e ->
            if (e.propertyName in OBSERVED_PROPERTIES) refresh()
        }

        init {
            refresh()
            dock.addPropertyChangeListener(listener)
        }

        fun refresh() {
            val accelerator = dock.accelerator
            val description = dock.tooltip ?: dock.title ?: dock.id

            putValue(NAME, dock.title ?: dock.id)
            putValue(SHORT_DESCRIPTION, accelerator?.let { "$description (${it.toDisplayString()})" } ?: description)
            val icon = when (side.workspace.toolbarIconStyle) {
                ToolbarIconStyle.SMALL -> dock.smallIcon ?: dock.largeIcon
                ToolbarIconStyle.LARGE -> dock.largeIcon ?: dock.smallIcon
            }
            putValue(SMALL_ICON, icon ?: fallbackIcon)
            putValue(ACCELERATOR_KEY, accelerator)
            putValue(BADGE_KEY, dock.badge)
            putValue(BADGE_COLOR_KEY, dock.badgeColor)
        }

        fun dispose() = dock.removePropertyChangeListener(listener)

        override fun actionPerformed(e: ActionEvent) = side.toggle(dock)

        companion object {
            /** Action keys carrying the dock badge to [DockButton]. */
            const val BADGE_KEY = "kdock.badge"
            const val BADGE_COLOR_KEY = "kdock.badgeColor"

            private val OBSERVED_PROPERTIES = setOf("title", "tooltip", "smallIcon", "largeIcon", "badge", "badgeColor")
        }
    }

    /** Opens the dock context menu on the platform popup trigger (right click, Ctrl+click on macOS). */
    private object DockButtonListener : MouseAdapter() {
        override fun mousePressed(e: MouseEvent) = maybeShowPopup(e)

        override fun mouseReleased(e: MouseEvent) = maybeShowPopup(e)

        private fun maybeShowPopup(e: MouseEvent) {
            if (!e.isPopupTrigger) return
            val button = e.component as? FlatToggleButton ?: return
            val dock = (button.action as? DockToolAction)?.dock ?: return
            createDockContextMenu(dock).show(e.component, e.x, e.y)
        }
    }

    companion object {

        private val log = Logger.getLogger(DockSide::class.java.name)

        /** Color of the insertion line shown while dragging toolbar buttons (`kdock.dropIndicator.color`). */
        private val dropIndicatorColor: Color
            get() = UIManager.getColor("kdock.dropIndicator.color")
                ?: UIManager.getColor("Component.accentColor")
                ?: UIManager.getColor("Component.focusColor")
                ?: Color(0x3574F0)

        private val defaultDividerSize: Int
            get() = UIManager.getInt("kdock.divider.size").takeIf { it > 0 } ?: 8

        /**
         * Creates the theme-aware toggle button representing a dock inside a side toolbar.
         */
        internal fun createDockButton(dock: AbstractDock, parent: DockSide) = DockButton().apply {
            action = DockToolAction(dock, parent)
            hideActionText = true
            alignmentX = 0.5f
            alignmentY = 0.5f
            isFocusable = false
            buttonType = FlatButton.ButtonType.toolBarButton
            addMouseListener(DockButtonListener)
            addMouseListener(ToolbarDragHandler)
            addMouseMotionListener(ToolbarDragHandler)
        }
    }
}

/**
 * Builds the context menu of a dock, shared by its toolbar button and its header.
 */
internal fun createDockContextMenu(dock: AbstractDock): JPopupMenu {
    val bundle = AbstractDock.bundle
    val side = dock.side
    val workspace = side?.workspace

    return JPopupMenu().apply {
        if (!dock.floating) {
            add(JMenuItem(bundle.getString("menu.minimize")).apply {
                isEnabled = side?.activeDock === dock
                addActionListener { dock.minimize() }
            })

            add(JMenuItem(bundle.getString("menu.float")).apply {
                isEnabled = side != null
                addActionListener { dock.makeFloat() }
            })
        } else {
            add(JMenuItem(bundle.getString("menu.dock")).apply {
                addActionListener { dock.dockBack() }
            })
        }

        add(JMenu(bundle.getString("menu.moveTo")).apply {
            isEnabled = workspace != null

            listOf(
                SwingConstants.WEST to "menu.left",
                SwingConstants.EAST to "menu.right",
                SwingConstants.SOUTH to "menu.bottom",
            ).forEach { (location, key) ->
                add(JMenuItem(bundle.getString(key)).apply {
                    isEnabled = workspace != null && workspace.isSideEnabled(location) && dock.sideLocation != location
                    addActionListener { dock.moveToSide(location) }
                })
            }
        })

        addSeparator()

        add(JMenuItem(bundle.getString("menu.hide")).apply {
            addActionListener { dock.undock() }
        })
    }
}
