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

import com.formdev.flatlaf.FlatDarculaLaf
import com.formdev.flatlaf.FlatDarkLaf
import com.formdev.flatlaf.FlatLaf
import com.formdev.flatlaf.FlatLightLaf
import com.formdev.flatlaf.util.UIScale
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Font
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.logging.Level
import java.util.logging.Logger
import javax.swing.*
import javax.swing.SwingConstants.*
import javax.swing.event.MenuEvent
import javax.swing.event.MenuListener

/*
 * Demo di KDockLite: mostra tutte le funzionalità del framework.
 *
 * - Pulsanti della toolbar: clic per aprire/chiudere, trascinamento per riordinare o cambiare lato (Esc annulla),
 *   clic destro per il menu contestuale (Riduci, Finestra mobile, Sposta a, Nascondi).
 * - Scorciatoie Alt+1 ... Alt+5 per aprire/chiudere i dock.
 * - Header: evidenziato quando il dock ha il focus, doppio clic per ridurre, clic destro per il menu.
 * - Dock senza icona ("Structure"): icona con la lettera iniziale.
 * - Il dock "Event Log" riceve tutti i DockEvent e aggiorna il proprio titolo (proprietà reattive);
 *   quando è nascosto, il suo pulsante mostra un badge con il numero di eventi non visti.
 * - Menu Finestre > "Badge su Properties": badge a punto sul pulsante di Properties.
 * - Menu Finestre: apre i dock chiusi, anche quelli non agganciati all'avvio ("Notes").
 * - Menu Layout: salva, ripristina, layout predefinito. I dock chiusi restano chiusi dopo il ripristino.
 * - Menu Aspetto: cambio di tema a runtime, drag & drop attivabile/disattivabile, icone piccole/grandi nelle toolbar.
 * - Il layout viene salvato alla chiusura e ripristinato all'avvio (anche le finestre mobili).
 */

/** Dock di esempio con un'area di testo come contenuto. */
class DemoTool(
    override val id: String,
    title: String,
    val preferredLocation: Int,
    icon: Icon? = null,
    override val accelerator: KeyStroke? = null,
    text: String = "Contenuto del dock \"$title\".\n\nTrascina il pulsante nella toolbar, usa il clic destro\n" +
            "o fai doppio clic su questo header.",
) : AbstractDock() {

    val textArea = JTextArea(text).apply {
        margin = java.awt.Insets(6, 8, 6, 8)
    }

    override val content: JComponent = JScrollPane(textArea).apply {
        border = BorderFactory.createEmptyBorder()
    }

    init {
        this.title = title
        this.tooltip = "$title — clic destro per altre opzioni"
        // due dimensioni: la toolbar usa smallIcon o largeIcon secondo toolbarIconStyle (menu Aspetto)
        this.smallIcon = icon?.let { ScaledIcon(it, 13) }
        this.largeIcon = icon?.let { ScaledIcon(it, 20) }
    }

    override fun onShow() {
        log.fine { "Dock $id mostrato" }
    }

    override fun onHide() {
        log.fine { "Dock $id nascosto" }
    }
}

/** Ridimensiona un'icona (le icone di FlatLaf sono vettoriali, quindi restano nitide). */
class ScaledIcon(private val icon: Icon, private val size: Int) : Icon {
    override fun getIconWidth() = UIScale.scale(size)
    override fun getIconHeight() = UIScale.scale(size)

    override fun paintIcon(c: java.awt.Component?, g: java.awt.Graphics, x: Int, y: Int) {
        val g2 = g.create() as java.awt.Graphics2D
        try {
            g2.translate(x, y)
            g2.scale(iconWidth / icon.iconWidth.toDouble(), iconHeight / icon.iconHeight.toDouble())
            icon.paintIcon(c, g2, 0, 0)
        } finally {
            g2.dispose()
        }
    }
}

val log: Logger = Logger.getLogger("DemoTool")

/** Dock disponibili nella demo: id -> costruttore. */
private val dockCatalog: Map<String, () -> DemoTool> = linkedMapOf(
    "project.view" to {
        DemoTool("project.view", "Project Explorer", WEST, UIManager.getIcon("Tree.closedIcon"), KeyStroke.getKeyStroke("alt 1"))
    },
    // senza icona: la toolbar mostra la lettera iniziale del titolo
    "structure.view" to {
        DemoTool("structure.view", "Structure", WEST, accelerator = KeyStroke.getKeyStroke("alt 2"))
    },
    "events.view" to {
        DemoTool("events.view", "Event Log", SOUTH, UIManager.getIcon("FileView.fileIcon"), KeyStroke.getKeyStroke("alt 3"), text = "")
            .apply { textArea.isEditable = false; textArea.font = Font(Font.MONOSPACED, Font.PLAIN, textArea.font.size) }
    },
    "properties.view" to {
        DemoTool("properties.view", "Properties", EAST, UIManager.getIcon("Tree.leafIcon"), KeyStroke.getKeyStroke("alt 4"))
    },
    // non agganciato all'avvio: si apre dal menu Finestre
    "notes.view" to {
        DemoTool("notes.view", "Notes", EAST, UIManager.getIcon("FileView.hardDriveIcon"), KeyStroke.getKeyStroke("alt 5"),
            text = "Questo dock non è agganciato all'avvio:\nè stato aperto dal menu Finestre.")
    },
)

/** Layout predefinito, costruito direttamente con le classi di persistenza. */
private val defaultLayout = WorkspaceState(
    leftSide = SideState(listOf("project.view", "structure.view"), "project.view", false, -1),
    rightSide = SideState(listOf("properties.view"), null, true, -1),
    southSide = SideState(listOf("events.view"), "events.view", false, -1),
    leftDividerLocation = -1,
    rightDividerLocation = -1,
    southDividerLocation = -1,
    hiddenDockIds = listOf("notes.view"),
)

fun main() {
    Logger.getLogger("").handlers.forEach { handler ->
        if (handler is java.util.logging.ConsoleHandler) {
            handler.level = Level.FINE
        }
    }
    log.level = Level.ALL

    SwingUtilities.invokeLater {
        FlatDarculaLaf.setup()

        // Ottimizzazioni grafiche consigliate per un look minimale stile IDE
        UIManager.put("ScrollPane.border", BorderFactory.createEmptyBorder())
        UIManager.put("Component.focusWidth", 0)
        UIManager.put("Component.innerFocusWidth", 0)

        createAndShowDemo()
    }
}

private fun createAndShowDemo() {
    val frame = JFrame("KDockLite - Framework Demo App")
    val configFile = File("kdock_layout_demo.properties")

    // La factory crea ogni dock una sola volta e lo riusa nei ripristini del layout
    val registry = mutableMapOf<String, DemoTool>()
    val factory = DockFactory { id ->
        dockCatalog[id]?.let { create -> registry.getOrPut(id, create).let { it at it.preferredLocation } }
    }

    val editor = JTextArea(
        """
        |AREA CENTRALE (Editor principale)
        |
        |Clicca qui per togliere il focus ai dock: l'header attivo perde l'evidenziazione.
        |
        |Prova:
        |  • Alt+1 ... Alt+5 per aprire/chiudere i dock
        |  • trascina i pulsanti delle toolbar (Esc annulla)
        |  • clic destro su un pulsante o su un header
        |  • doppio clic su un header per ridurre il lato
        |  • menu Aspetto > Chiaro / Scuro per cambiare tema al volo
        |  • chiudi la finestra e riaprila: il layout viene ripristinato
        """.trimMargin()
    ).apply { margin = java.awt.Insets(12, 14, 12, 14) }

    val workspace = Workspace.builder()
        .setCentralComponent(JScrollPane(editor))
        .southDockVisible(true)
        .southDockLocation(SOUTH_WEST)
        .southLayoutMode(Workspace.SouthLayoutMode.COMPRESSED)
        .dock("project.view", WEST)
        .dock("structure.view", WEST)
        .dock("events.view", SOUTH)
        .dock("properties.view", EAST)
        .dockFactory(factory)
        .build()

    // ---------------------------------------------------------------- eventi
    val statusBar = JLabel(" ").apply { border = BorderFactory.createEmptyBorder(3, 8, 3, 8) }
    val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss")
    var eventCount = 0
    var unseenEvents = 0

    workspace.addDockListener { e ->
        val description = buildString {
            append(e.type).append("  ").append(e.dock.id)
            when {
                e.type == DockEventType.MOVED ->
                    append("  [").append(sideName(e.oldLocation)).append(" → ").append(sideName(e.newLocation)).append("]")

                else -> (e.newLocation ?: e.oldLocation)?.let { append("  [").append(sideName(it)).append("]") }
            }
        }

        statusBar.text = description

        registry["events.view"]?.let { log ->
            eventCount++
            log.textArea.append("${LocalTime.now().format(timeFormat)}  $description\n")
            log.textArea.caretPosition = log.textArea.document.length
            log.title = "Event Log ($eventCount)" // il titolo è reattivo: header, tooltip e finestra mobile si aggiornano

            // badge sul pulsante: eventi non ancora visti, azzerato quando il log viene mostrato
            if (log.visibleOnScreen) {
                unseenEvents = 0
            } else {
                unseenEvents++
            }
            log.setBadgeCount(unseenEvents)
        }
    }

    // ---------------------------------------------------------------- menu
    frame.jMenuBar = JMenuBar().apply {
        add(windowsMenu(workspace, registry))
        add(layoutMenu(workspace, configFile, statusBar))
        add(lookAndFeelMenu(workspace))
    }

    frame.contentPane = JPanel(BorderLayout()).apply {
        add(workspace, BorderLayout.CENTER)
        add(statusBar, BorderLayout.SOUTH)
    }

    // Salva il layout alla chiusura
    frame.defaultCloseOperation = WindowConstants.EXIT_ON_CLOSE
    frame.addWindowListener(object : WindowAdapter() {
        override fun windowClosing(e: WindowEvent) {
            log.fine { "Salvataggio del layout in corso: ${configFile.absolutePath}" }
            workspace.saveLayoutConfiguration(configFile)
        }
    })

    frame.preferredSize = Dimension(1200, 800)
    frame.pack()

    // Ripristina il layout precedente; al primo avvio apre il layout predefinito
    if (configFile.exists()) {
        workspace.loadLayoutConfiguration(configFile)
    } else {
        PersistenceManager.restoreState(workspace, defaultLayout)
    }

    frame.setLocationRelativeTo(null)
    frame.isVisible = true
}

/** Menu che elenca tutti i dock del catalogo: spunta = agganciato. */
private fun windowsMenu(workspace: Workspace, registry: Map<String, DemoTool>) = JMenu("Finestre").apply {
    // ricostruito a ogni apertura per riflettere lo stato attuale
    addMenuListener(object : MenuListener {
        override fun menuSelected(e: MenuEvent) {
            removeAll()

            dockCatalog.keys.forEach { id ->
                val docked = workspace.isAlreadyDocked(id)
                val title = registry[id]?.title ?: id

                add(JCheckBoxMenuItem(title, docked).apply {
                    addActionListener {
                        if (docked) {
                            workspace.getDock(id)?.undock()
                        } else {
                            workspace.dock(id)
                            workspace.showDock(id)
                        }
                    }
                })
            }

            addSeparator()

            add(JMenuItem("Properties in finestra mobile").apply {
                isEnabled = workspace.getDock("properties.view")?.floating == false
                addActionListener { workspace.getDock("properties.view")?.makeFloat() }
            })

            workspace.getDock("properties.view")?.let { properties ->
                add(JCheckBoxMenuItem("Badge su Properties", properties.badge != null).apply {
                    addActionListener { properties.badge = if (isSelected) "" else null } // "" = punto
                })
            }

            add(JMenuItem("Riduci tutti i lati").apply {
                addActionListener {
                    listOf(workspace.leftSide, workspace.rightSide, workspace.southSide).forEach { it.hideSideComponent() }
                }
            })

            val closed = workspace.closedDockIds
            add(JMenuItem("Dock chiusi: ${if (closed.isEmpty()) "nessuno" else closed.joinToString()}").apply {
                isEnabled = false
            })
        }

        override fun menuDeselected(e: MenuEvent) {}
        override fun menuCanceled(e: MenuEvent) {}
    })
}

/** Salvataggio, ripristino e reset del layout. */
private fun layoutMenu(workspace: Workspace, configFile: File, statusBar: JLabel) = JMenu("Layout").apply {
    add(JMenuItem("Salva layout").apply {
        addActionListener {
            workspace.saveLayoutConfiguration(configFile)
            statusBar.text = "Layout salvato in ${configFile.absolutePath}"
        }
    })

    add(JMenuItem("Ripristina layout salvato").apply {
        addActionListener {
            if (configFile.exists()) workspace.loadLayoutConfiguration(configFile)
            else statusBar.text = "Nessun layout salvato"
        }
    })

    add(JMenuItem("Layout predefinito").apply {
        addActionListener { PersistenceManager.restoreState(workspace, defaultLayout) }
    })
}

/** Cambio di tema a runtime e opzioni del drag & drop. */
private fun lookAndFeelMenu(workspace: Workspace) = JMenu("Aspetto").apply {
    val group = ButtonGroup()

    listOf(
        "Chiaro" to { FlatLightLaf.setup() },
        "Scuro" to { FlatDarkLaf.setup() },
        "Darcula" to { FlatDarculaLaf.setup() },
    ).forEach { (name, setup) ->
        val item = JRadioButtonMenuItem(name, name == "Darcula").apply {
            addActionListener {
                setup()
                FlatLaf.updateUI() // aggiorna tutte le finestre, comprese quelle mobili
            }
        }
        group.add(item)
        add(item)
    }

    addSeparator()

    add(JCheckBoxMenuItem("Drag & drop nelle toolbar", workspace.toolbarDragEnabled).apply {
        addActionListener { workspace.toolbarDragEnabled = isSelected }
    })

    add(JCheckBoxMenuItem("Icone grandi nelle toolbar", workspace.toolbarIconStyle == ToolbarIconStyle.LARGE).apply {
        addActionListener {
            workspace.toolbarIconStyle = if (isSelected) ToolbarIconStyle.LARGE else ToolbarIconStyle.SMALL
        }
    })
}

private fun sideName(location: Int?) = when (location) {
    WEST -> "sinistra"
    EAST -> "destra"
    SOUTH -> "basso"
    null -> "—"
    else -> location.toString()
}
