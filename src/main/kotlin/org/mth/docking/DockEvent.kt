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

import java.util.*

/**
 * Kinds of [DockEvent] fired by a [Workspace].
 */
enum class DockEventType {
    /** A dock has been attached to a side of the workspace. */
    DOCKED,

    /** A dock has been removed from the workspace. */
    UNDOCKED,

    /** A dock has been moved from a side to another (fired after the related [UNDOCKED]/[DOCKED] pair). */
    MOVED,

    /** A dock has changed position inside its side toolbar. */
    REORDERED,

    /** A dock has become visible inside its side panel. */
    SHOWN,

    /** A dock displayed inside its side panel has been hidden. */
    HIDDEN,

    /** A dock has been detached into a floating window (and is therefore visible). */
    FLOATED,

    /**
     * The floating window of a dock has been closed and the dock put back into its side, hidden.
     * A [SHOWN] event follows if the dock is displayed inside the side.
     */
    ATTACHED,

    /** The keyboard focus has entered a dock. */
    ACTIVATED,

    /** The keyboard focus has left a dock. */
    DEACTIVATED,
}

/**
 * Notification of a change in the docking layout.
 *
 * @property type What happened.
 * @property dock The dock involved.
 * @property oldLocation Side location (WEST, EAST, SOUTH) before the change, when meaningful
 * ([DockEventType.UNDOCKED], [DockEventType.MOVED]).
 * @property newLocation Side location after the change, when meaningful
 * ([DockEventType.DOCKED], [DockEventType.MOVED]); for the other types it is the current side of the dock.
 */
class DockEvent(
    source: Workspace,
    val type: DockEventType,
    val dock: AbstractDock,
    val oldLocation: Int? = null,
    val newLocation: Int? = null,
) : EventObject(source) {

    /** The workspace firing the event. */
    val workspace: Workspace get() = source as Workspace

    override fun toString(): String =
        "DockEvent[type=$type, dock=${dock.id}, oldLocation=$oldLocation, newLocation=$newLocation]"
}

/**
 * Listener of the [DockEvent]s fired by a [Workspace].
 * Events are always delivered on the Event Dispatch Thread, after the change has been applied.
 * Exceptions thrown by a listener are logged and do not prevent the other listeners from being notified.
 */
fun interface DockListener : EventListener {
    fun dockChanged(event: DockEvent)
}
