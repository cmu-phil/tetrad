///////////////////////////////////////////////////////////////////////////////
// For information as to what this class does, see the Javadoc, below.       //
//                                                                           //
// Copyright (C) 2025 by Joseph Ramsey, Peter Spirtes, Clark Glymour,        //
// and Richard Scheines.                                                     //
//                                                                           //
// This program is free software: you can redistribute it and/or modify      //
// it under the terms of the GNU General Public License as published by      //
// the Free Software Foundation, either version 3 of the License, or         //
// (at your option) any later version.                                       //
//                                                                           //
// This program is distributed in the hope that it will be useful,           //
// but WITHOUT ANY WARRANTY; without even the implied warranty of            //
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the             //
// GNU General Public License for more details.                              //
//                                                                           //
// You should have received a copy of the GNU General Public License         //
// along with this program.  If not, see <https://www.gnu.org/licenses/>.    //
///////////////////////////////////////////////////////////////////////////////

package edu.cmu.tetradapp.util;

import java.awt.*;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Keeps dialogs on the monitor the Tetrad window is on. With more than one monitor, Swing puts a dialog on the primary
 * monitor whenever the code that opens it names no parent, or names a parent that is not in a window yet, even when
 * the Tetrad window is on another monitor. Dialogs that name a parent inside the Tetrad window are already placed over
 * it and are left alone.
 * <p>
 * This is a catch-all, installed once at startup. It listens for dialogs being opened, and when one opens on a
 * different monitor from the window it belongs to, it moves the dialog to the center of that window. The window a
 * dialog belongs to is its nearest owner that is showing, or the main Tetrad window if it has none. A dialog that
 * opens on the right monitor is not touched, and neither is one the user later drags to another monitor.
 * <p>
 * The move happens just after the dialog appears, so a dialog caught here can be seen for an instant on the wrong
 * monitor. The remedy for a particular dialog is to give it a parent where it is opened; this class is for the ones
 * that have not been given one.
 *
 * @author Claude
 */
public final class DialogScreenGuard {

    /**
     * Where the bounds of the monitors come from. Tests replace this to stand in for a second monitor.
     */
    static Supplier<List<Rectangle>> screens = DialogScreenGuard::usableScreenBounds;

    private static boolean installed;

    private DialogScreenGuard() {
    }

    /**
     * Starts keeping dialogs on the monitor of the window they belong to. Calling this more than once has no further
     * effect.
     *
     * @param mainWindow the main Tetrad window, used for dialogs that have no showing owner of their own.
     */
    public static synchronized void install(Window mainWindow) {
        if (installed || mainWindow == null || GraphicsEnvironment.isHeadless()) {
            return;
        }

        installed = true;

        Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
            if (event.getID() == WindowEvent.WINDOW_OPENED && event.getSource() instanceof Dialog dialog
                && !(dialog instanceof FileDialog)) {
                moveToScreenOf(referenceFor(dialog, mainWindow), dialog);
            }
        }, AWTEvent.WINDOW_EVENT_MASK);
    }

    /**
     * Returns the window a dialog belongs to: its nearest owner that is showing, or else the main window.
     *
     * @param dialog     the dialog.
     * @param mainWindow the main Tetrad window.
     * @return the window whose monitor the dialog should be on.
     */
    static Window referenceFor(Window dialog, Window mainWindow) {
        for (Window owner = dialog.getOwner(); owner != null; owner = owner.getOwner()) {
            if (owner.isShowing()) {
                return owner;
            }
        }

        return mainWindow;
    }

    /**
     * Moves a dialog to the center of the reference window if the two are on different monitors.
     *
     * @param reference the window whose monitor the dialog should be on.
     * @param dialog    the dialog.
     * @return true if the dialog was moved.
     */
    static boolean moveToScreenOf(Window reference, Window dialog) {
        if (reference == null || reference == dialog || !reference.isShowing()) {
            return false;
        }

        Point location = relocation(reference.getBounds(), dialog.getBounds(), screens.get());

        if (location == null) {
            return false;
        }

        dialog.setLocation(location);
        return true;
    }

    /**
     * Says where a dialog should be moved to so as to be on the monitor of its reference window: centered over that
     * window, and kept within the monitor.
     *
     * @param reference the bounds of the reference window, in screen coordinates.
     * @param dialog    the bounds of the dialog, in screen coordinates.
     * @param screens   the usable bounds of the monitors.
     * @return the new location for the dialog, or null if it is already on the monitor of the reference window, or
     * the reference window is on no monitor.
     */
    static Point relocation(Rectangle reference, Rectangle dialog, List<Rectangle> screens) {
        Rectangle home = screenOf(reference, screens);

        if (home == null || home.equals(screenOf(dialog, screens))) {
            return null;
        }

        int x = reference.x + (reference.width - dialog.width) / 2;
        int y = reference.y + (reference.height - dialog.height) / 2;

        x = Math.max(home.x, Math.min(x, home.x + home.width - dialog.width));
        y = Math.max(home.y, Math.min(y, home.y + home.height - dialog.height));

        return new Point(x, y);
    }

    /**
     * Returns the monitor that most of the given rectangle is on, or null if it is on none.
     */
    private static Rectangle screenOf(Rectangle bounds, List<Rectangle> screens) {
        Rectangle best = null;
        long bestArea = 0;

        for (Rectangle screen : screens) {
            Rectangle overlap = screen.intersection(bounds);

            if (!overlap.isEmpty() && (long) overlap.width * overlap.height > bestArea) {
                bestArea = (long) overlap.width * overlap.height;
                best = screen;
            }
        }

        return best;
    }

    /**
     * Returns the usable bounds of each monitor, which is its bounds less the menu bar, task bar or Dock.
     */
    private static List<Rectangle> usableScreenBounds() {
        List<Rectangle> bounds = new ArrayList<>();

        for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            GraphicsConfiguration configuration = device.getDefaultConfiguration();
            Rectangle screen = configuration.getBounds();
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);

            bounds.add(new Rectangle(screen.x + insets.left, screen.y + insets.top,
                    screen.width - insets.left - insets.right, screen.height - insets.top - insets.bottom));
        }

        return bounds;
    }
}
