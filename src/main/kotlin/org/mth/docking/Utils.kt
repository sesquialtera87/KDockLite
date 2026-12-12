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

import com.formdev.flatlaf.util.UIScale
import java.awt.*
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.image.BufferedImage
import javax.swing.*
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/**
 * Converts any Swing [Icon] into an AWT [Image].
 * This extension function provides a polymorphic way to extract or render
 * an image from any [Icon] implementation (such as `ImageIcon`, vector-based `FontIcon`
 * from Ikonli, or FlatLaf SVG icons).
 *
 * ### Implementation Details
 * - **Fast Path:** If the icon is already an instance of [ImageIcon], it returns its underlying native [Image]
 * directly without triggering an expensive redraw operation.
 * - **Fallback Path:** For other icon types, it allocates a [BufferedImage] in memory with an alpha channel (`TYPE_INT_ARGB`)
 * matching the icon's dimensions (falling back to 16x16 pixels if dimensions are invalid) and paints the icon onto its graphics context.
 *
 * @return An [Image] representation of the icon, guaranteed to be compatible with AWT/Swing components
 * that require a bitmap image (e.g., [java.awt.Window.setIconImage]).
 * @see Icon
 * @see BufferedImage
 * @author Mattia Marelli
 * @since 2026
 */
internal fun Icon.toImage(): Image {
    // Fast path: if it's already an ImageIcon, extract the native image without redrawing
    if (this is ImageIcon) return this.image

    // Fallback path: create a BufferedImage with the exact dimensions of the icon
    val width = if (iconWidth > 0) iconWidth else 16
    val height = if (iconHeight > 0) iconHeight else 16

    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val g2d: Graphics2D = image.createGraphics()

    try {
        // Paint the icon (regardless of its type, including FontIcon) onto the graphics buffer
        this.paintIcon(null, g2d, 0, 0)
    } finally {
        g2d.dispose() // Always release graphics resources
    }

    return image
}

/**
 * A specialized Kotlin property delegate that automates Java Beans `PropertyChangeEvent` notifications
 * for Swing [JComponent] properties.
 *
 * This implementation accesses the public [JComponent.propertyChangeListeners] array to propagate
 * changes safely.
 *
 * @param T The type of the property being encapsulated.
 * @param comp The target [JComponent] host that will dispatch the property change notifications.
 * @param initialValue The default fallback baseline state assigned to the property wrapper.
 * @return A [ReadWriteProperty] instance capable of intercepting setter triggers.
 */
internal fun <T> swingProperty(comp: JComponent, initialValue: T): ReadWriteProperty<Any, T> =
    object : ReadWriteProperty<Any, T> {
        private var value = initialValue

        override fun getValue(thisRef: Any, property: KProperty<*>): T = value

        override fun setValue(thisRef: Any, property: KProperty<*>, value: T) {
            val oldValue = this.value
            if (oldValue != value) {
                this.value = value

                val event = java.beans.PropertyChangeEvent(comp, property.name, oldValue, value)

                // firePropertyChange is protected and cannot be called from here, so its filter
                // is replicated: plain listeners always get the event, listeners wrapped in a
                // PropertyChangeListenerProxy only when the property name matches.
                comp.propertyChangeListeners.forEach { listener ->
                    when (listener) {
                        is java.beans.PropertyChangeListenerProxy ->
                            if (listener.propertyName == property.name) {
                                listener.propertyChange(event)
                            }

                        else -> listener.propertyChange(event)
                    }
                }
            }
        }
    }

/**
 * Global fallback typography color token mapped directly from the active LookAndFeel [UIManager] context.
 * Resolves the primary foreground boundary color assigned to standard label component structures.
 */
internal val DEFAULT_COLOR get() = UIManager.getColor("Label.foreground")

/**
 * Runs [block] on the Event Dispatch Thread: immediately if the caller is already on the EDT,
 * otherwise asynchronously via [SwingUtilities.invokeLater].
 *
 * Every mutating operation of the framework goes through this helper, so that operations requested
 * from the EDT are applied synchronously (and in order), while calls from other threads are
 * serialized on the EDT queue.
 */
internal inline fun onEdt(crossinline block: () -> Unit) {
    if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeLater { block() }
}

/**
 * Runs [block] on the Event Dispatch Thread and waits for its result.
 * Must not be called while holding locks that the EDT may need.
 */
internal fun <T> onEdtAndWait(block: () -> T): T {
    if (SwingUtilities.isEventDispatchThread()) return block()

    var result: Result<T>? = null
    SwingUtilities.invokeAndWait { result = runCatching(block) }
    return result!!.getOrThrow()
}

/** Returns true if [location] is one of the three dockable sides (WEST, EAST, SOUTH). */
internal fun isDockLocation(location: Int): Boolean =
    location == SwingConstants.WEST || location == SwingConstants.EAST || location == SwingConstants.SOUTH

/**
 * Checks whether a window with the given bounds would be reachable by the user, i.e. whether
 * a reasonable portion of it intersects at least one of the available screens.
 * Useful when restoring windows saved on a monitor that is no longer connected.
 */
internal fun isReachableOnScreen(bounds: Rectangle): Boolean {
    if (GraphicsEnvironment.isHeadless()) return true

    return GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { device ->
        val visible = device.defaultConfiguration.bounds.intersection(bounds)
        !visible.isEmpty && visible.width >= 64 && visible.height >= 32
    }
}

/** Human-readable representation of a [KeyStroke], e.g. `Alt+1`. */
internal fun KeyStroke.toDisplayString(): String {
    val modifiers = InputEvent.getModifiersExText(modifiers)
    val key = KeyEvent.getKeyText(keyCode)
    return if (modifiers.isEmpty()) key else "$modifiers+$key"
}

/**
 * Returns the first component inside [root] able to receive the keyboard focus,
 * according to the standard Swing traversal policy.
 */
internal fun findFocusableComponent(root: Container): Component? =
    runCatching { LayoutFocusTraversalPolicy().getFirstComponent(root) }.getOrNull()

/**
 * Fallback icon used by toolbar buttons of docks that do not declare any icon:
 * draws the first letter of the dock title inside a rounded frame.
 * Colors are read from the [UIManager] at paint time, so the icon follows Look-and-Feel changes.
 */
internal class LetterIcon(private val textSupplier: () -> String?) : Icon {

    private val size get() = UIScale.scale(16)

    override fun getIconWidth() = size

    override fun getIconHeight() = size

    override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
        val letter = textSupplier()?.trim()?.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        val g2 = g.create() as Graphics2D

        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)

            val color = (c?.takeIf { it.isEnabled }?.foreground)
                ?: UIManager.getColor("Label.disabledForeground")
                ?: DEFAULT_COLOR
                ?: Color.GRAY

            val arc = UIScale.scale(5)
            g2.color = color
            g2.stroke = BasicStroke(UIScale.scale(1f))
            g2.drawRoundRect(x, y, size - 1, size - 1, arc, arc)

            g2.font = (c?.font ?: UIManager.getFont("Label.font")).deriveFont(Font.BOLD, size * 0.6f)
            val fm = g2.fontMetrics
            val tx = x + (size - fm.stringWidth(letter)) / 2f
            val ty = y + (size - fm.height) / 2f + fm.ascent
            g2.drawString(letter, tx, ty)
        } finally {
            g2.dispose()
        }
    }
}
