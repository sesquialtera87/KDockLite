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

import com.formdev.flatlaf.FlatLaf
import com.formdev.flatlaf.extras.FlatSVGIcon
import com.formdev.flatlaf.extras.components.FlatButton
import com.formdev.flatlaf.util.ColorFunctions
import java.awt.*
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.util.*
import javax.swing.*

/**
 * Base abstract class representing a dockable tool window panel within the workspace hierarchy.
 * It encapsulates life-cycle events, floating states, layout positioning, and an integrated top header.
 *
 * Lifecycle hooks come in pairs:
 * - [onDock] / [onUndock]: the dock is registered into / removed from the workspace (moving it to
 *   another side counts as an undock followed by a dock);
 * - [onShow] / [onHide]: the dock becomes visible / hidden, either inside its side panel or as a floating window.
 *
 * All the operations of this class must be invoked on the Event Dispatch Thread; when invoked from
 * another thread they are re-scheduled on the EDT.
 *
 * @author Mattia Marelli
 * @since 2026
 */
abstract class AbstractDock : JPanel() {

    @Suppress("HardCodedStringLiteral")
    companion object {
        /**
         * Returns the minimize icon: the one registered in the [UIManager] under `kdock.icon.minimize`
         * if any, otherwise the built-in vector icon matching the current Look-and-Feel brightness.
         */
        fun getMinimizeIcon(): Icon = UIManager.getIcon("kdock.icon.minimize") ?: builtinIcon("minimize")

        /**
         * Returns the close/hide icon: the one registered in the [UIManager] under `kdock.icon.close`
         * if any, otherwise the built-in vector icon matching the current Look-and-Feel brightness.
         */
        val closeIcon: Icon
            get() = UIManager.getIcon("kdock.icon.close") ?: builtinIcon("close")

        private fun builtinIcon(name: String): Icon {
            val suffix = if (FlatLaf.isLafDark()) "_dark" else ""
            return FlatSVGIcon("org/mth/docking/$name$suffix.svg", 18, 18, Workspace::class.java.classLoader)
        }

        /** Font of the dock titles (`kdock.header.font`, falling back to `h4.font` and `Label.font`). */
        val headerFont: Font
            get() = UIManager.getFont("kdock.header.font")
                ?: UIManager.getFont("h4.font")
                ?: UIManager.getFont("Label.font")

        /** Background color of the dock header (`kdock.header.background`, falling back to the menu item background). */
        val headerBackground: Color
            get() = UIManager.getColor("kdock.header.background")
                ?: UIManager.getColor("MenuItem.background")
                ?: UIManager.getColor("Panel.background")

        /**
         * Background color of the header of the dock owning the keyboard focus
         * (`kdock.header.activeBackground`, by default a light tint of the accent color over [headerBackground]).
         */
        val headerActiveBackground: Color
            get() = UIManager.getColor("kdock.header.activeBackground") ?: run {
                val accent = UIManager.getColor("Component.accentColor")
                    ?: UIManager.getColor("Component.focusColor")
                    ?: return@run headerBackground
                ColorFunctions.mix(accent, headerBackground, if (FlatLaf.isLafDark()) 0.18f else 0.12f)
            }

        /** Color of the thin line separating the header from the content (`kdock.header.separatorColor`). */
        internal val headerSeparatorColor: Color?
            get() = UIManager.getColor("kdock.header.separatorColor")
                ?: UIManager.getColor("Component.borderColor")
                ?: UIManager.getColor("Separator.foreground")

        /**
         * Structural resource bundle containing internal localizations for tooltips and menus.
         */
        val bundle: ResourceBundle = ResourceBundle.getBundle("org.mth.docking.i18n")
    }

    /** Unique identifier assigned to this specific tool view component. */
    abstract val id: String

    /** The real working canvas component wrapped inside this container panel. */
    abstract val content: JComponent

    /**
     * Optional shortcut key toggling this dock's visibility. It is active while the focus is inside
     * the window hosting the workspace.
     */
    open val accelerator: KeyStroke? = null

    /** Icon used by the toolbar button of this dock. Falls back to [largeIcon], then to a letter icon. */
    open var smallIcon: Icon? by swingProperty(this, null)

    /** Icon shown inside the dock header, next to the title. */
    open var largeIcon: Icon? by swingProperty(this, null)

    @Volatile
    private var badgeValue: String? = null

    @Volatile
    private var badgeColorValue: Color? = null

    /**
     * Badge painted on the toolbar button of this dock, e.g. to signal new content while it is hidden:
     * `null` shows no badge, an empty string a dot, any other text a small label (keep it short, one to
     * three characters). See also [setBadgeCount].
     *
     * It can be set from any thread: the change is applied, and the `badge` property change fired, on the EDT.
     */
    var badge: String?
        get() = badgeValue
        set(value) = onEdt {
            val old = badgeValue
            if (old != value) {
                badgeValue = value
                firePropertyChange("badge", old, value)
            }
        }

    /**
     * Background color of the badge, or `null` for the theme color (`kdock.badge.background`, by default
     * `Actions.Red`). Like [badge], it can be set from any thread.
     */
    var badgeColor: Color?
        get() = badgeColorValue
        set(value) = onEdt {
            val old = badgeColorValue
            if (old != value) {
                badgeColorValue = value
                firePropertyChange("badgeColor", old, value)
            }
        }

    /**
     * Shows [count] as the badge: `0` or less removes it, values above [max] are shown as "[max]+".
     */
    @JvmOverloads
    fun setBadgeCount(count: Int, max: Int = 99) {
        badge = when {
            count <= 0 -> null
            count > max -> "$max+"
            else -> count.toString()
        }
    }

    /** The side currently hosting this dock, or `null` if the dock is not registered into a workspace. */
    var side: DockSide? = null
        internal set

    /** Whether this dock is currently displayed, either inside its side panel or as a floating window. */
    val visibleOnScreen: Boolean
        get() = floating || side?.activeDock === this

    /** Top title bar containing the caption and the control buttons. */
    open val header: AbstractDockHeader by lazy { DefaultHeader(this) }

    /** Size of the floating window, remembered between detachments. */
    var floatDimension: Dimension? = null

    /** Screen location of the floating window, remembered between detachments. */
    var lastFloatPosition: Point? = null

    /** The floating window hosting this dock, or `null` if the dock is not floating. */
    var floatingWindow: JDialog? = null
        internal set

    /** Reactive title property. Triggers [java.beans.PropertyChangeEvent] notifications. */
    var title: String? by swingProperty(this, null)

    /** Description used as tooltip of the toolbar button (falls back to [title]). */
    var tooltip: String? by swingProperty(this, null)

    /** Whether this dock is currently detached into a floating window. */
    val floating: Boolean
        get() = floatingWindow != null

    /** Whether the keyboard focus is currently inside this dock. */
    var isActive: Boolean = false
        internal set(value) {
            if (field != value) {
                field = value
                header.active = value
            }
        }

    private var assembled = false

    /** Look-and-Feel in use the last time [updateUI] was invoked on this dock. */
    internal var lafStamp: LookAndFeel? = UIManager.getLookAndFeel()
        private set

    init {
        addPropertyChangeListener("title") { e -> floatingWindow?.title = e.newValue as String? }
    }

    override fun updateUI() {
        super.updateUI()
        lafStamp = UIManager.getLookAndFeel()
    }

    /** Lifecycle hook executed right after the dock has been hidden. */
    open fun onHide() {}

    /** Lifecycle hook executed right after the dock has become visible. */
    open fun onShow() {}

    /** Lifecycle hook executed when this dock is removed from the workspace. */
    open fun onUndock() {}

    /** Lifecycle hook executed when this dock is attached to a side of the workspace. */
    open fun onDock() {}

    /**
     * Sets up the internal component hierarchy, pinning the header and the content.
     * The operation is idempotent and is performed on the EDT.
     */
    fun setUpDock() = onEdt {
        if (assembled) return@onEdt
        assembled = true

        layout = BorderLayout()
        header.title = title
        header.icon = largeIcon

        add(header, BorderLayout.NORTH)
        add(content, BorderLayout.CENTER)

        revalidate()
        repaint()
    }

    /** Shows this dock inside its side panel (or brings its floating window to front). */
    fun toFront() {
        side?.showComponent(this)
    }

    /** Collapses the side panel, if this dock is the one currently displayed. */
    fun minimize() {
        side?.hideDock(this)
    }

    /** Removes this dock from the workspace, closing its floating window if needed. */
    fun undock() {
        side?.removeDock(this)
    }

    /** Detaches this dock into a floating utility window. */
    fun makeFloat() {
        side?.detach(this)
    }

    /** Closes the floating window of this dock and puts it back into its side. */
    fun dockBack() {
        side?.attach(this)
    }

    /**
     * Moves this dock to another side of the workspace.
     * @param location One of [SwingConstants.WEST], [SwingConstants.EAST], [SwingConstants.SOUTH].
     */
    fun moveToSide(location: Int) {
        side?.move(this, location)
    }

    /** The location of the side hosting this dock. */
    val sideLocation: Int? get() = side?.sideLocation

    /**
     * Moves the keyboard focus to the first focusable component of [content].
     * @return `true` if a focus request has been issued.
     */
    fun focusContent(): Boolean {
        val target = findFocusableComponent(content) ?: content.takeIf { it.isFocusable && it.isShowing }
        return target?.requestFocusInWindow() ?: false
    }

    /**
     * Base contract representing the title bar pinned above a dock view.
     * Custom header designs must extend this class to bridge title and icon state assignments.
     */
    abstract class AbstractDockHeader(val dock: AbstractDock) : JPanel() {
        /** The main text title caption rendered inside the header layout area. */
        abstract var title: String?

        /** The icon pinned next to the header text caption. */
        abstract var icon: Icon?

        /** Whether the dock owns the keyboard focus. Implementations may override it to give visual feedback. */
        open var active: Boolean = false
    }

    /**
     * Standard header hosting the title label, the minimize and the hide buttons.
     * A right click on it opens the same context menu of the toolbar buttons.
     */
    class DefaultHeader(dock: AbstractDock) : AbstractDockHeader(dock) {

        // Must be declared before any other property: updateUI() is called by the JPanel
        // constructor, when the fields below are still uninitialized.
        private var ready = false

        /** Action button used to minimize the active dock sidebar panel container. */
        val minimizeButton = FlatButton().apply {
            buttonType = FlatButton.ButtonType.toolBarButton
            isFocusable = false
            toolTipText = bundle.getString("minimize.tooltip")
            name = "btn:minimize"
            addActionListener { dock.minimize() }
        }

        /** Action button used to completely close or hide the parent dock element. */
        val hideButton = FlatButton().apply {
            buttonType = FlatButton.ButtonType.toolBarButton
            isFocusable = false
            toolTipText = bundle.getString("hide.tooltip")
            name = "btn:hide"
            addActionListener { dock.undock() }
        }

        /** Label displaying the dock title. */
        internal val titleLabel = JLabel().apply {
            iconTextGap = 10
            isOpaque = false
        }

        /** Sub-panel grouping the header buttons. */
        val toolBar = JPanel().apply {
            layout = FlowLayout(FlowLayout.RIGHT, 0, 0)
            isOpaque = false
            add(minimizeButton)
            add(hideButton)
        }

        override var title: String?
            get() = titleLabel.text
            set(value) {
                titleLabel.text = value
            }

        override var icon: Icon?
            get() = titleLabel.icon
            set(value) {
                titleLabel.icon = value
            }

        override var active: Boolean = false
            set(value) {
                field = value
                if (ready) refreshStyle()
            }

        init {
            layout = BorderLayout()

            // CENTER lets long titles be truncated with an ellipsis instead of overlapping the buttons
            add(titleLabel, BorderLayout.CENTER)
            add(toolBar, BorderLayout.EAST)

            dock.addPropertyChangeListener("title") { titleLabel.text = it.newValue as String? }
            dock.addPropertyChangeListener("largeIcon") { titleLabel.icon = it.newValue as Icon? }

            val mouseHandler = object : MouseAdapter() {
                override fun mousePressed(e: MouseEvent) {
                    if (e.isPopupTrigger) showPopup(e) else if (SwingUtilities.isLeftMouseButton(e)) dock.focusContent()
                }

                override fun mouseReleased(e: MouseEvent) {
                    if (e.isPopupTrigger) showPopup(e)
                }

                override fun mouseClicked(e: MouseEvent) {
                    // double click on the title bar collapses the side, as in most IDEs
                    if (SwingUtilities.isLeftMouseButton(e) && e.clickCount == 2 && !dock.floating) dock.minimize()
                }

                private fun showPopup(e: MouseEvent) {
                    createDockContextMenu(dock).show(e.component, e.x, e.y)
                }
            }

            addMouseListener(mouseHandler)
            titleLabel.addMouseListener(mouseHandler)

            isOpaque = true
            ready = true
            refreshStyle()
        }

        override fun updateUI() {
            super.updateUI()
            if (ready) refreshStyle()
        }

        /** Re-reads colors, fonts and icons from the current Look-and-Feel. */
        private fun refreshStyle() {
            background = if (active) headerActiveBackground else headerBackground

            titleLabel.font = headerFont
            titleLabel.foreground = UIManager.getColor("kdock.header.foreground") ?: UIManager.getColor("Label.foreground")

            minimizeButton.icon = getMinimizeIcon()
            hideButton.icon = closeIcon

            val padding = BorderFactory.createEmptyBorder(5, 7, 5, 2)
            val separator = headerSeparatorColor
            border = if (separator != null && UIManager.get("kdock.header.showSeparator") != false) {
                BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, separator), padding)
            } else {
                padding
            }
        }
    }
}
