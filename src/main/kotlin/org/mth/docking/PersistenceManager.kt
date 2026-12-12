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

import java.awt.Dimension
import java.awt.Point
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.logging.Level
import java.util.logging.Logger
import javax.swing.SwingConstants
import javax.swing.SwingUtilities

/**
 * Utility manager responsible for capturing, serializing, and restoring the structural
 * layout configuration states of a [Workspace].
 *
 * @author Mattia Marelli
 * @since 2026
 */
object PersistenceManager {

    /**
     * Default [LayoutPersister] storing the layout inside a `.properties` file.
     * The file is written atomically (through a temporary file), so that a crash during the
     * save never leaves a truncated layout behind.
     */
    class PropertiesLayoutPersister : LayoutPersister {
        override fun save(state: WorkspaceState, output: File) {
            try {
                val target = output.absoluteFile
                target.parentFile?.mkdirs()

                val temp = File.createTempFile(".${target.name}", ".tmp", target.parentFile)

                try {
                    temp.outputStream().buffered().use { stream ->
                        state.toProperties().store(stream, "KDockLite workspace layout")
                    }
                    moveReplacing(temp, target)
                } finally {
                    temp.delete()
                }

                log.info { "Workspace layout configuration stored inside [${output.name}]" }
            } catch (ex: Exception) {
                log.log(Level.SEVERE, "Failed to write workspace layout persistence state", ex)
            }
        }

        override fun load(output: File): WorkspaceState? {
            // a missing layout is not an error (e.g. first start of the application)
            if (!output.isFile) {
                log.fine { "Layout file [${output.name}] not found" }
                return null
            }

            try {
                val props = Properties().apply {
                    output.inputStream().buffered().use { stream -> load(stream) }
                }

                val version = props.getProperty(FORMAT_VERSION_KEY)?.toIntOrNull()
                if (version != null && version > FORMAT_VERSION) {
                    log.warning { "Layout [${output.name}] has a newer format ($version): restoring it on a best-effort basis" }
                }

                val state = props.toWorkspaceState()
                log.info { "Workspace layout successfully restored from [${output.name}]" }
                return state
            } catch (e: Exception) {
                log.log(Level.SEVERE, "Unable to restore saved layout configuration framework state", e)
                return null
            }
        }

        private fun moveReplacing(source: File, target: File) {
            try {
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (e: IOException) {
                // some platforms refuse an atomic replace of an existing file
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }

    private val log = Logger.getLogger(PersistenceManager.javaClass.name)

    /**
     * The active persistence engine.
     * Can be replaced to support alternative serialization formats (JSON, XML).
     */
    @Volatile
    @JvmStatic
    var layoutPersister: LayoutPersister = PropertiesLayoutPersister()

    /**
     * Captures the current layout of the [Workspace]. Must be invoked on the EDT.
     * @param workspace The workspace to inspect.
     * @return A snapshot of the layout.
     */
    @JvmStatic
    fun captureState(workspace: Workspace): WorkspaceState {
        log.fine { "Capturing workspace layout state" }

        val floatingDocks = workspace.docks
            .filter { it.floating }
            .mapNotNull { dock ->
                val dialog = dock.floatingWindow ?: return@mapNotNull null
                val location = dock.sideLocation ?: return@mapNotNull null
                FloatingDockState(
                    id = dock.id,
                    x = dialog.x,
                    y = dialog.y,
                    width = dialog.width,
                    height = dialog.height,
                    sideLocation = location
                )
            }

        return WorkspaceState(
            leftSide = captureSideState(workspace.leftSide),
            rightSide = captureSideState(workspace.rightSide),
            southSide = captureSideState(workspace.southSide),
            leftDividerLocation = workspace.leftSplit.dividerLocation,
            rightDividerLocation = workspace.rightSplit.dividerLocation,
            southDividerLocation = workspace.southSplit.dividerLocation,
            floatingDocks = floatingDocks,
            hiddenDockIds = workspace.closedDockIds.toList()
        )
    }

    /**
     * Captures the state of a single side. Floating docks are excluded from the side ids,
     * because they are stored (with their side) among the floating docks.
     */
    private fun captureSideState(side: DockSide): SideState {
        return SideState(
            dockIds = side.docks.filterNot { it.floating }.map { it.id },
            activeDockId = side.activeDock?.id,
            isCollapsed = side.isCollapsed,
            lastDividerLocation = side.lastDividerLocation
        )
    }

    /**
     * Restores a previously captured [WorkspaceState] into a [Workspace], creating the docks through
     * the workspace factory. Docks that were registered before the restoration and that do not appear
     * in the saved state are docked again at their preferred location.
     *
     * The restoration is performed on the EDT.
     * @param workspace The target workspace.
     * @param state The layout to apply.
     */
    @JvmStatic
    fun restoreState(workspace: Workspace, state: WorkspaceState) = onEdt {
        log.fine { "Restoring workspace layout from saved state" }

        // 1. Remove the current docks (closing their floating windows)
        val previousIds = workspace.docks.map { it.id }
        workspace.docks.forEach { it.undock() }

        // the closed docks are the saved ones: docking a dock below removes it from the set
        workspace.resetClosedDocks(state.hiddenDockIds)

        // 2. Re-dock components to their saved sides using the factory
        restoreSideDocks(workspace, state.leftSide, SwingConstants.WEST)
        restoreSideDocks(workspace, state.rightSide, SwingConstants.EAST)
        restoreSideDocks(workspace, state.southSide, SwingConstants.SOUTH)

        // 3. Re-create the floating docks
        state.floatingDocks.forEach { floatState ->
            val dock = placeDock(workspace, floatState.id, floatState.sideLocation) ?: return@forEach

            dock.floatDimension = Dimension(floatState.width, floatState.height)
            dock.lastFloatPosition = Point(floatState.x, floatState.y)
            dock.makeFloat()
        }

        // 4. Restore the divider memories and the displayed docks
        workspace.leftSide.lastDividerLocation = state.leftSide.lastDividerLocation
        workspace.rightSide.lastDividerLocation = state.rightSide.lastDividerLocation
        workspace.southSide.lastDividerLocation = state.southSide.lastDividerLocation

        listOf(
            state.leftSide to workspace.leftSide,
            state.rightSide to workspace.rightSide,
            state.southSide to workspace.southSide
        ).forEach { (sideState, side) ->
            sideState.activeDockId
                ?.let { workspace.getDock(it) }
                ?.takeIf { it.side === side && !it.floating }
                ?.let { side.showComponent(it) }
        }

        // 5. Docks unknown to the saved layout (e.g. added by a newer version of the application);
        //    the ones closed by the user stay closed
        val savedIds = buildSet {
            addAll(state.leftSide.dockIds)
            addAll(state.rightSide.dockIds)
            addAll(state.southSide.dockIds)
            state.floatingDocks.forEach { add(it.id) }
            addAll(state.hiddenDockIds)
        }
        previousIds.filterNot { it in savedIds }.forEach { workspace.dock(it) }

        workspace.revalidate()
        workspace.repaint()

        // 6. Apply the precise divider locations once the layout has been computed
        SwingUtilities.invokeLater {
            workspace.validate()

            workspace.leftSide.applyRestoredDividerLocation(state.leftDividerLocation)
            workspace.rightSide.applyRestoredDividerLocation(state.rightDividerLocation)
            workspace.southSide.applyRestoredDividerLocation(state.southDividerLocation)

            workspace.revalidate()
            workspace.repaint()
        }
    }

    /**
     * Re-creates the docks of a side, in the saved order.
     */
    private fun restoreSideDocks(workspace: Workspace, sideState: SideState, location: Int) {
        sideState.dockIds.forEach { id -> placeDock(workspace, id, location) }
    }

    /**
     * Creates a dock through the factory and attaches it to [location] (or to its preferred side,
     * if [location] is disabled).
     * @return The attached dock, or `null` if the id is already docked, unknown or cannot be placed.
     */
    private fun placeDock(workspace: Workspace, id: String, location: Int): AbstractDock? {
        if (workspace.isAlreadyDocked(id)) {
            log.fine { "Dock $id already docked" }
            return null
        }

        val (dock, preferred) = workspace.dockFactory.create(id) ?: run {
            log.fine { "Dock $id unknown to the factory: skipped" }
            return null
        }

        val target = workspace.resolveLocation(location, preferred) ?: run {
            log.warning { "No enabled side available for dock $id" }
            return null
        }

        workspace.addDock(dock, target)
        return dock.takeIf { it.side != null }
    }
}
