package org.mth.docking

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.awt.Dimension
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.SwingConstants.WEST
import javax.swing.SwingUtilities

/**
 * Regression test for the divider-location reset bug in [DockSide.showComponent]:
 * switching the active dock within an already-expanded side must NOT reset a
 * manually resized divider back to its last collapsed/default position.
 */
class DockSideDividerRegressionTest {

    private class TestDock(override val id: String) : AbstractDock() {
        override val content: JComponent = JPanel()
    }

    private lateinit var workspace: Workspace
    private lateinit var dock1: TestDock
    private lateinit var dock2: TestDock

    companion object {
        @JvmStatic
        @BeforeAll
        fun setHeadless() {
            System.setProperty("java.awt.headless", "true")
        }
    }

    @BeforeEach
    fun setUp() {
        dock1 = TestDock("dock1")
        dock2 = TestDock("dock2")

        val factory: (String) -> DockInfo = { id ->
            when (id) {
                "dock1" -> dock1 at  WEST
                "dock2" -> dock2 at WEST
                else -> throw IllegalArgumentException()
            }
        }

        workspace = Workspace.WorkspaceBuilder()
            .setCentralComponent(JPanel())
            .setSingleDockFactory(factory)
            .dock("dock1", WEST)
            .dock("dock2", WEST)
            .build()

        // JSplitPane needs a realized size before dividerLocation reads/writes are meaningful.
        workspace.size = Dimension(800, 600)
        workspace.doLayout()
        workspace.leftSplit.size = Dimension(800, 600)
        workspace.leftSplit.doLayout()
    }

    @Test
    fun `manual resize survives switching the active dock on the same side`() {
        runOnEdtAndWait { workspace.showDock("dock1") }
        assertEquals(true, dock1.visibleOnScreen, "dock1 should be visible after showDock")

        // Simulate the user manually dragging the divider to a custom position
        val customLocation = 250
        workspace.leftSplit.dividerLocation = customLocation

        // Switch to the second dock within the SAME side
        runOnEdtAndWait { workspace.showDock("dock2") }

        assertEquals(true, dock2.visibleOnScreen, "dock2 should be visible after showDock")
        assertEquals(false, dock1.visibleOnScreen, "dock1 should have been hidden")
        assertEquals(
            customLocation, workspace.leftSplit.dividerLocation,
            "Switching the active dock on an already-expanded side must not reset the divider position " +
                    "(regression: showComponent read the collapsed state AFTER selecting the new toggle)"
        )
    }

    /** Runs [block] on the EDT and drains the invokeLater queued by DockSide.showComponent. */
    private fun runOnEdtAndWait(block: () -> Unit) {
        SwingUtilities.invokeAndWait(block)
        SwingUtilities.invokeAndWait {} // flush pending invokeLater from showComponent
    }
}