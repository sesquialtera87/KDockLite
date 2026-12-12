package org.mth.docking

import com.formdev.flatlaf.FlatLightLaf
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.awt.GraphicsEnvironment
import java.awt.Window
import javax.swing.*
import javax.swing.SwingConstants.*

class WorkspaceTest {

    private class TestDock(
        override val id: String,
        override val accelerator: KeyStroke? = null,
    ) : AbstractDock() {
        override val content: JComponent = JTextArea()
        val events = mutableListOf<String>()

        init {
            title = "Dock $id"
        }

        override fun onDock() { events += "dock" }
        override fun onUndock() { events += "undock" }
        override fun onShow() { events += "show" }
        override fun onHide() { events += "hide" }
    }

    companion object {
        @BeforeAll
        @JvmStatic
        fun setupLaf() {
            FlatLightLaf.setup()
        }
    }

    private val registry = mutableMapOf<String, TestDock>()
    private val preferred = mapOf("a" to WEST, "b" to WEST, "c" to EAST, "d" to SOUTH, "k" to EAST)
    private val events = mutableListOf<DockEvent>()
    private lateinit var workspace: Workspace
    private var frame: JFrame? = null

    private fun dock(id: String) = registry.getValue(id)

    private fun factory(id: String): DockInfo? = preferred[id]?.let { location ->
        registry.getOrPut(id) {
            TestDock(id, if (id == "k") KeyStroke.getKeyStroke("alt K") else null)
        } to location
    }

    private fun builder() = Workspace.WorkspaceBuilder()
        .setCentralComponent(JPanel())
        .setSingleDockFactory(::factory)

    private fun edt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    @BeforeEach
    fun setUp() {
        edt {
            workspace = builder().dock("a", WEST).dock("b", WEST).dock("c", EAST).dock("d", SOUTH).build()
            workspace.addDockListener { events += it }
        }
    }

    @AfterEach
    fun tearDown() {
        edt {
            Window.getWindows().forEach { it.dispose() }
            frame = null
        }
    }

    /** Displays the workspace inside a real frame; skips the test on headless environments. */
    private fun showInFrame() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "requires a display")
        edt {
            frame = JFrame().apply {
                contentPane = workspace
                setSize(1000, 700)
                isVisible = true
            }
        }
        edt {}
    }

    private fun eventsOf(type: DockEventType) = events.filter { it.type == type }.map { it.dock.id }

    // ------------------------------------------------------------------------------- builder

    @Test
    fun `builder registers the docks on their sides in order`() {
        assertEquals(listOf("a", "b"), workspace.leftSide.docks.map { it.id })
        assertEquals(listOf("c"), workspace.rightSide.docks.map { it.id })
        assertEquals(listOf("d"), workspace.southSide.docks.map { it.id })
        assertEquals(2, workspace.leftSide.toolBar.components.count { it is JToggleButton })
        assertEquals(listOf("dock"), dock("a").events)
    }

    @Test
    fun `builder rejects docks on a disabled side`() {
        assertThrows(IllegalStateException::class.java) {
            builder().westDockVisible(false).dock("a", WEST).build()
        }
    }

    @Test
    fun `disabled sides refuse docks`() {
        edt {
            val ws = builder().eastDockVisible(false).build()

            assertFalse(ws.isSideEnabled(EAST))
            assertThrows(IllegalArgumentException::class.java) { ws.addDock(TestDock("x"), EAST) }

            // the factory location is disabled: the dock falls back to an enabled side
            ws.dock("c")
            assertNotNull(ws.getDock("c")?.side)
            assertNotEquals(EAST, ws.getDock("c")?.sideLocation)
        }
    }

    @Test
    fun `docks with an already registered id are refused`() {
        edt {
            workspace.dock("a")
            workspace.addDock(TestDock("a"), EAST)
        }

        assertEquals(1, workspace.docks.count { it.id == "a" })
        assertSame(dock("a"), workspace.getDock("a"))
    }

    // ------------------------------------------------------------------------------- show / hide

    @Test
    fun `showing a dock hides the previous one of the same side`() {
        edt {
            workspace.showDock("a")
            workspace.showDock("b")
        }

        assertSame(dock("b"), workspace.leftSide.activeDock)
        assertFalse(dock("a").visibleOnScreen)
        assertTrue(dock("b").visibleOnScreen)
        assertEquals(listOf("dock", "show", "hide"), dock("a").events)
        assertEquals(listOf("a", "b"), eventsOf(DockEventType.SHOWN))
        assertEquals(listOf("a"), eventsOf(DockEventType.HIDDEN))
    }

    @Test
    fun `toolbar buttons reflect the displayed dock`() {
        edt { workspace.showDock("b") }

        val selected = workspace.leftSide.dockActions.zip(
            workspace.leftSide.toolBar.components.filterIsInstance<JToggleButton>()
        ).map { (_, button) -> button.isSelected }

        assertEquals(listOf(false, true), selected)
    }

    @Test
    fun `collapsing twice does not lose the divider size`() {
        edt {
            workspace.showDock("a")
            workspace.leftSide.hideSideComponent()
            workspace.leftSide.hideSideComponent()
        }

        assertTrue(workspace.leftSide.isCollapsed)
        assertEquals(0, workspace.leftSplit.dividerSize)
        assertEquals(listOf("dock", "show", "hide"), dock("a").events)

        edt { workspace.showDock("a") }

        assertTrue(workspace.leftSplit.dividerSize > 0)
    }

    @Test
    fun `minimize only collapses the side of the displayed dock`() {
        edt {
            workspace.showDock("a")
            dock("b").minimize()
        }

        assertSame(dock("a"), workspace.leftSide.activeDock)

        edt { dock("a").minimize() }

        assertTrue(workspace.leftSide.isCollapsed)
    }

    @Test
    fun `divider position is remembered across collapse and expansion`() {
        showInFrame()

        edt { workspace.showDock("a") }
        edt { workspace.leftSplit.dividerLocation = 300 }
        edt { workspace.hideDock("a") }
        edt {} // let the pending revalidation run

        assertEquals(0, workspace.leftSide.width)

        edt { workspace.showDock("a") }

        assertEquals(300, workspace.leftSplit.dividerLocation)
    }

    @Test
    fun `collapsed east side takes no space`() {
        showInFrame()

        edt { workspace.showDock("c") }
        edt {}
        assertTrue(workspace.rightSide.width > 0)

        edt { workspace.hideDock("c") }
        edt {}
        assertEquals(0, workspace.rightSide.width)
    }

    // ------------------------------------------------------------------------------- move / undock

    @Test
    fun `moving a displayed dock displays it on the new side`() {
        edt {
            workspace.showDock("a")
            dock("a").moveToSide(EAST)
        }

        assertSame(workspace.rightSide, dock("a").side)
        assertSame(dock("a"), workspace.rightSide.activeDock)
        assertTrue(workspace.leftSide.isCollapsed)
        assertEquals(listOf("b"), workspace.leftSide.docks.map { it.id })

        val moved = events.single { it.type == DockEventType.MOVED }
        assertEquals(WEST, moved.oldLocation)
        assertEquals(EAST, moved.newLocation)
    }

    @Test
    fun `undock removes the dock and its button`() {
        edt {
            workspace.showDock("a")
            dock("a").undock()
        }

        assertNull(dock("a").side)
        assertFalse(workspace.isAlreadyDocked("a"))
        assertTrue(workspace.leftSide.isCollapsed)
        assertEquals(1, workspace.leftSide.toolBar.components.count { it is JToggleButton })
        assertEquals(listOf("dock", "show", "hide", "undock"), dock("a").events)
        assertEquals(WEST, events.last().oldLocation)
        assertEquals(DockEventType.UNDOCKED, events.last().type)
    }

    @Test
    fun `undocking twice is harmless`() {
        edt {
            dock("a").undock()
            dock("a").undock()
        }

        assertEquals(listOf("dock", "undock"), dock("a").events)
    }

    // ------------------------------------------------------------------------------- properties

    @Test
    fun `null title is shown as an empty header`() {
        edt { dock("a").title = null }

        assertNull(dock("a").header.title)
    }

    @Test
    fun `toolbar action follows the dock title and tooltip`() {
        val action = workspace.leftSide.dockActions.first()

        edt {
            dock("a").title = "Renamed"
            dock("a").tooltip = "Help"
        }

        assertEquals("Renamed", action.getValue(Action.NAME))
        assertEquals("Help", action.getValue(Action.SHORT_DESCRIPTION))
        assertNotNull(action.getValue(Action.SMALL_ICON), "a fallback icon is expected")
    }

    @Test
    fun `accelerators are registered while the dock is docked`() {
        val keyStroke = KeyStroke.getKeyStroke("alt K")
        val inputMap = workspace.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)

        edt { workspace.dock("k") }
        assertEquals("kdock.toggle.k", inputMap.get(keyStroke))

        edt { dock("k").undock() }
        assertNull(inputMap.get(keyStroke))
    }

    // ------------------------------------------------------------------------------- events

    @Test
    fun `a failing listener does not stop the others`() {
        val received = mutableListOf<DockEventType>()

        edt {
            workspace.addDockListener { error("listener failure") }
            workspace.addDockListener { received += it.type }
            workspace.showDock("a")
        }

        assertEquals(listOf(DockEventType.SHOWN), received)
        assertSame(dock("a"), workspace.leftSide.activeDock)
    }

    @Test
    fun `removed listeners are not notified`() {
        val received = mutableListOf<DockEvent>()
        val listener = DockListener { received += it }

        edt {
            workspace.addDockListener(listener)
            workspace.removeDockListener(listener)
            workspace.showDock("a")
        }

        assertTrue(received.isEmpty())
    }

    // ------------------------------------------------------------------------------- floating

    @Test
    fun `floating docks keep their button and close their window when undocked`() {
        showInFrame()

        edt { dock("c").makeFloat() }

        val window = dock("c").floatingWindow
        assertNotNull(window)
        assertTrue(dock("c").floating)
        assertTrue(dock("c").visibleOnScreen)
        assertEquals(1, workspace.rightSide.toolBar.components.count { it is JToggleButton })

        edt { dock("c").title = "Floating title" }
        assertEquals("Floating title", window!!.title)

        edt { dock("c").undock() }

        assertFalse(window.isDisplayable)
        assertFalse(dock("c").floating)
    }

    @Test
    fun `dock back puts the floating dock into its side`() {
        showInFrame()

        edt {
            dock("c").makeFloat()
            dock("c").dockBack()
        }

        assertFalse(dock("c").floating)
        assertSame(dock("c"), workspace.rightSide.activeDock)
        assertEquals(
            listOf(DockEventType.FLOATED, DockEventType.ATTACHED, DockEventType.SHOWN),
            events.filter { it.dock.id == "c" && it.type != DockEventType.DOCKED }.map { it.type }
        )
    }

    // ------------------------------------------------------------------------------- persistence

    @Test
    fun `restoring a layout keeps visible docks`() {
        lateinit var state: WorkspaceState

        edt {
            dock("a").moveToSide(SOUTH)
            workspace.showDock("a")
            workspace.showDock("c")
            state = PersistenceManager.captureState(workspace)

            // change the layout, keeping some docks visible
            dock("a").moveToSide(EAST)
            workspace.showDock("a")
            workspace.showDock("b")

            PersistenceManager.restoreState(workspace, state)
        }
        edt {}

        assertEquals(setOf("a", "b", "c", "d"), workspace.docks.map { it.id }.toSet())
        assertEquals(SOUTH, dock("a").sideLocation)
        assertEquals(WEST, dock("b").sideLocation)
        assertSame(dock("a"), workspace.southSide.activeDock)
        assertSame(dock("c"), workspace.rightSide.activeDock)
        assertTrue(workspace.leftSide.isCollapsed)
    }

    @Test
    fun `restoring drops ids unknown to the factory`() {
        val state = WorkspaceState(
            leftSide = SideState(listOf("a", "ghost"), "ghost", false, -1),
            rightSide = SideState(emptyList(), null, true, -1),
            southSide = SideState(emptyList(), null, true, -1),
            leftDividerLocation = -1,
            rightDividerLocation = -1,
            southDividerLocation = -1,
        )

        edt { PersistenceManager.restoreState(workspace, state) }
        edt {}

        assertFalse(workspace.isAlreadyDocked("ghost"))
        assertTrue(workspace.leftSide.isCollapsed)
        // docks missing from the saved layout are docked again at their preferred side
        assertEquals(setOf("a", "b", "c", "d"), workspace.docks.map { it.id }.toSet())
    }
}
