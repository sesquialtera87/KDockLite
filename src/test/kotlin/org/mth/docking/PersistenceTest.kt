package org.mth.docking

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.*
import javax.swing.SwingConstants.*

class PersistenceTest {

    @TempDir
    lateinit var tempDir: File

    private val sampleState = WorkspaceState(
        leftSide = SideState(listOf("project", "structure"), "project", false, 250),
        rightSide = SideState(emptyList(), null, true, -1),
        southSide = SideState(listOf("console"), null, true, 480),
        leftDividerLocation = 250,
        rightDividerLocation = 900,
        southDividerLocation = 600,
        floatingDocks = listOf(FloatingDockState("props", 10, 20, 300, 400, EAST))
    )

    @Test
    fun `state survives a properties round trip`() {
        assertEquals(sampleState, sampleState.toProperties().toWorkspaceState())
    }

    @Test
    fun `format version is written`() {
        assertEquals(FORMAT_VERSION.toString(), sampleState.toProperties().getProperty(FORMAT_VERSION_KEY))
    }

    @Test
    fun `ids containing separators and escape characters are preserved`() {
        val ids = listOf("a,b", "100%", "%2C", "plain.id", "x,%,y")
        val state = sampleState.copy(
            leftSide = sampleState.leftSide.copy(dockIds = ids),
            floatingDocks = listOf(FloatingDockState("f,1", 0, 0, 100, 100, SOUTH))
        )

        val restored = state.toProperties().toWorkspaceState()

        assertEquals(ids, restored.leftSide.dockIds)
        assertEquals(listOf("f,1"), restored.floatingDocks.map { it.id })
    }

    @Test
    fun `lists written by the previous format are still readable`() {
        val props = Properties().apply { setProperty("left.dockIds", "project-view,structure") }

        assertEquals(listOf("project-view", "structure"), props.toWorkspaceState().leftSide.dockIds)
    }

    @Test
    fun `missing keys fall back to defaults`() {
        val state = Properties().toWorkspaceState()

        assertEquals(emptyList<String>(), state.leftSide.dockIds)
        assertNull(state.leftSide.activeDockId)
        assertTrue(state.leftSide.isCollapsed)
        assertEquals(-1, state.leftDividerLocation)
        assertEquals(emptyList<FloatingDockState>(), state.floatingDocks)
    }

    @Test
    fun `blank and duplicated list entries are ignored`() {
        val props = Properties().apply { setProperty("south.dockIds", "a,,b,a,") }

        assertEquals(listOf("a", "b"), props.toWorkspaceState().southSide.dockIds)
    }

    @Test
    fun `incomplete floating entries are discarded`() {
        val props = sampleState.toProperties().apply { remove("floating.props.width") }

        assertEquals(emptyList<FloatingDockState>(), props.toWorkspaceState().floatingDocks)
    }

    @Test
    fun `persister saves and loads a file`() {
        val persister = PersistenceManager.PropertiesLayoutPersister()
        val file = File(tempDir, "nested/dir/layout.properties")

        persister.save(sampleState, file)

        assertTrue(file.exists())
        assertEquals(sampleState, persister.load(file))
    }

    @Test
    fun `saving replaces the previous file and leaves no temporary files`() {
        val persister = PersistenceManager.PropertiesLayoutPersister()
        val file = File(tempDir, "layout.properties")
        val updated = sampleState.copy(leftDividerLocation = 42)

        persister.save(sampleState, file)
        persister.save(updated, file)

        assertEquals(updated, persister.load(file))
        assertEquals(listOf("layout.properties"), tempDir.list()!!.toList())
    }

    @Test
    fun `loading a missing or malformed file returns null`() {
        val persister = PersistenceManager.PropertiesLayoutPersister()

        assertNull(persister.load(File(tempDir, "missing.properties")))

        val malformed = File(tempDir, "bad.properties").apply { writeText("left.dockIds=\\uZZZZ") }
        assertNull(persister.load(malformed))
    }
}
