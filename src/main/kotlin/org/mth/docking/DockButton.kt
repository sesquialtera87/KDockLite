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
import com.formdev.flatlaf.util.UIScale
import java.awt.*
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import javax.swing.Action
import javax.swing.UIManager
import kotlin.math.max

/**
 * Toolbar button of a dock. Besides the usual toggle button behaviour it paints the dock badge
 * ([AbstractDock.badge]) on its top-right corner.
 */
internal class DockButton : FlatToggleButton() {

    private val badgeText: String?
        get() = action?.getValue(DockSide.DockToolAction.BADGE_KEY) as String?

    private val badgeColor: Color?
        get() = action?.getValue(DockSide.DockToolAction.BADGE_COLOR_KEY) as Color?

    override fun actionPropertyChanged(action: Action, propertyName: String) {
        super.actionPropertyChanged(action, propertyName)

        if (propertyName == DockSide.DockToolAction.BADGE_KEY || propertyName == DockSide.DockToolAction.BADGE_COLOR_KEY) {
            repaint()
        }
    }

    override fun paint(g: Graphics) {
        super.paint(g)

        val text = badgeText ?: return
        val g2 = g.create() as Graphics2D

        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            paintBadge(g2, text)
        } finally {
            g2.dispose()
        }
    }

    private fun paintBadge(g: Graphics2D, text: String) {
        val margin = UIScale.scale(1f)

        val shape: Shape
        var label: (() -> Unit)? = null

        if (text.isEmpty()) {
            val diameter = UIScale.scale(6f)
            shape = Ellipse2D.Float(width - diameter - margin - UIScale.scale(1f), margin + UIScale.scale(1f), diameter, diameter)
        } else {
            val labelFont = font.deriveFont(Font.BOLD, max(font.size2D * 0.68f, UIScale.scale(7.5f)))
            val glyphs = labelFont.createGlyphVector(g.fontRenderContext, text)
            val bounds = glyphs.visualBounds
            val advance = glyphs.logicalBounds.width.toFloat()

            val h = max(bounds.height.toFloat() + UIScale.scale(4f), UIScale.scale(10f))
            val w = max(h, advance + UIScale.scale(5f))
            val x = max(0f, width - w - margin)
            val y = margin

            shape = RoundRectangle2D.Float(x, y, w, h, h, h)
            label = {
                g.color = badgeForeground
                // centered on the visual bounds of the glyphs, not on the font metrics
                g.drawGlyphVector(
                    glyphs,
                    x + (w - advance) / 2f,
                    y + (h - bounds.height.toFloat()) / 2f - bounds.y.toFloat()
                )
            }
        }

        // a ring of the toolbar color separates the badge from the icon below
        g.color = parent?.background ?: background
        g.stroke = BasicStroke(UIScale.scale(2f))
        g.draw(shape)

        g.color = badgeColor ?: badgeBackground
        g.fill(shape)

        label?.invoke()
    }

    companion object {
        /** Default badge color (`kdock.badge.background`, by default `Actions.Red`). */
        val badgeBackground: Color
            get() = UIManager.getColor("kdock.badge.background")
                ?: UIManager.getColor("Actions.Red")
                ?: Color(0xDB5860)

        /** Color of the badge text (`kdock.badge.foreground`). */
        val badgeForeground: Color
            get() = UIManager.getColor("kdock.badge.foreground") ?: Color.WHITE
    }
}
