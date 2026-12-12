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

import com.formdev.flatlaf.extras.components.FlatToggleButton
import java.awt.*
import java.awt.dnd.DragSource
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.SwingUtilities

/**
 * Lets the user drag the toolbar buttons to reorder the docks of a side, or drop them on another
 * toolbar to move the dock to that side. While dragging, an insertion line is drawn inside the
 * target toolbar; pressing Escape cancels the operation.
 *
 * A single instance serves every button: only one drag can be in progress at a time.
 */
internal object ToolbarDragHandler : MouseAdapter() {

    /** Extra margin around the toolbars where a drop is still accepted. */
    private const val TOLERANCE = 16

    private var pressPoint: Point? = null
    private var button: FlatToggleButton? = null
    private var dragging = false
    private var target: DockSide? = null
    private val savedCursors = HashMap<Component, Cursor?>()

    private val escapeDispatcher = KeyEventDispatcher { e ->
        if (dragging && e.id == KeyEvent.KEY_PRESSED && e.keyCode == KeyEvent.VK_ESCAPE) {
            cancel()
            true
        } else {
            false
        }
    }

    private val MouseEvent.dock: AbstractDock?
        get() = ((component as? FlatToggleButton)?.action as? DockSide.DockToolAction)?.dock

    override fun mousePressed(e: MouseEvent) {
        reset()
        if (!SwingUtilities.isLeftMouseButton(e) || e.isPopupTrigger) return

        pressPoint = e.locationOnScreen
        button = e.component as? FlatToggleButton
    }

    override fun mouseDragged(e: MouseEvent) {
        val source = button ?: return
        val dock = e.dock ?: return
        val side = dock.side ?: return

        if (!dragging) {
            val start = pressPoint ?: return
            if (!side.workspace.toolbarDragEnabled) return
            if (start.distance(e.locationOnScreen) < DragSource.getDragThreshold()) return
            start(source, side.workspace)
        }

        // a drag must not toggle the dock when the button is released
        source.model.isArmed = false
        source.model.isPressed = false

        update(side.workspace, e.locationOnScreen)
    }

    override fun mouseReleased(e: MouseEvent) {
        if (dragging) {
            val dock = e.dock
            val side = dock?.side

            if (dock != null && side != null) {
                update(side.workspace, e.locationOnScreen)
                drop(dock, side)
            }
        }

        reset()
    }

    private fun start(source: FlatToggleButton, workspace: Workspace) {
        dragging = true
        workspace.toolbarDragActive = true
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(escapeDispatcher)

        val cursor = Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR)
        (listOf<Component>(source) + sidesOf(workspace).map { it.toolBar }).forEach { component ->
            savedCursors[component] = if (component.isCursorSet) component.cursor else null
            component.cursor = cursor
        }
    }

    /** Finds the toolbar under the pointer and updates the insertion indicator. */
    private fun update(workspace: Workspace, screenPoint: Point) {
        val newTarget = sidesOf(workspace).firstOrNull { side ->
            val toolBar = side.toolBar
            toolBar.isShowing && Rectangle(toolBar.locationOnScreen, toolBar.size)
                .apply { grow(TOLERANCE, TOLERANCE) }
                .contains(screenPoint)
        }

        sidesOf(workspace).filter { it !== newTarget }.forEach { it.dropIndex = -1 }
        target = newTarget

        if (newTarget != null) {
            val point = Point(screenPoint).also { SwingUtilities.convertPointFromScreen(it, newTarget.toolBar) }
            newTarget.dropIndex = newTarget.dropIndexAt(point)
        }
    }

    private fun drop(dock: AbstractDock, source: DockSide) {
        val destination = target ?: return
        val insertion = destination.dropIndex
        if (insertion < 0) return

        if (destination === source) {
            val from = source.indexOf(dock)
            // the insertion index counts the dragged dock too
            source.reorderDock(dock, if (insertion > from) insertion - 1 else insertion)
        } else {
            source.move(dock, destination.sideLocation, insertion)
        }
    }

    private fun cancel() {
        reset()
    }

    private fun reset() {
        val workspace = (button?.action as? DockSide.DockToolAction)?.side?.workspace

        if (workspace != null) {
            sidesOf(workspace).forEach { it.dropIndex = -1 }
            workspace.toolbarDragActive = false
        }

        if (dragging) {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(escapeDispatcher)
        }

        savedCursors.forEach { (component, cursor) -> component.cursor = cursor }
        savedCursors.clear()

        dragging = false
        pressPoint = null
        button = null
        target = null
    }

    private fun sidesOf(workspace: Workspace): List<DockSide> =
        listOf(workspace.leftSide, workspace.rightSide, workspace.southSide)
            .filter { workspace.isSideEnabled(it.sideLocation) }
}
