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

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;

/**
 * The mark that says "there is a note here": a small sheet of yellow paper with a turned-down corner and two lines of
 * writing. It is painted on a session box that has a note, and serves as the icon of the buttons that open a note, so
 * that the same mark means the same thing wherever it is seen. Its colors are fixed and do not follow the look and
 * feel, since yellow paper reads as a note on any background.
 * <p>
 * As an icon the mark can also be shown blank, for a button that opens a note not yet written: the same sheet in
 * outline only, in the color of the button's text.
 *
 * @author josephramsey
 * @author Claude
 */
public final class NoteMark implements Icon {

    /**
     * The width of the mark as painted on a session box.
     */
    public static final int WIDTH = 8;

    /**
     * The height of the mark as painted on a session box.
     */
    public static final int HEIGHT = 10;

    private static final Color PAPER = new Color(0xFF, 0xE0, 0x66);

    private static final Color INK = new Color(0x5C, 0x4A, 0x00);

    private final int width;

    private final int height;

    private final boolean written;

    /**
     * Constructs the mark at the size it has on a session box.
     */
    public NoteMark() {
        this(WIDTH, HEIGHT, true);
    }

    /**
     * Constructs the mark at the given size.
     *
     * @param width   the width.
     * @param height  the height.
     * @param written true for the mark of a note that has been written, false for the blank sheet that stands for a
     *                note not yet written.
     */
    public NoteMark(int width, int height, boolean written) {
        this.width = width;
        this.height = height;
        this.written = written;
    }

    /**
     * Paints the mark.
     *
     * @param g      the graphics to paint on.
     * @param x      the left of the mark.
     * @param y      the top of the mark.
     * @param width  the width of the mark.
     * @param height the height of the mark.
     */
    public static void paint(Graphics g, double x, double y, double width, double height) {
        paint(g, x, y, width, height, PAPER, INK);
    }

    /**
     * Paints the sheet: filled and written on if a paper color is given, and otherwise in outline only.
     */
    private static void paint(Graphics g, double x, double y, double width, double height, Color paper, Color ink) {
        Graphics2D g2 = (Graphics2D) g.create();

        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            // Half a pixel in, so that the one-pixel outline falls on whole pixels.
            double left = x + 0.5;
            double top = y + 0.5;
            double right = x + width - 0.5;
            double bottom = y + height - 0.5;
            double fold = Math.max(3, Math.round(width / 3.0));

            Path2D sheet = new Path2D.Double();
            sheet.moveTo(left, top);
            sheet.lineTo(right - fold, top);
            sheet.lineTo(right, top + fold);
            sheet.lineTo(right, bottom);
            sheet.lineTo(left, bottom);
            sheet.closePath();

            if (paper != null) {
                g2.setColor(paper);
                g2.fill(sheet);
            }

            g2.setColor(ink);
            g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g2.draw(sheet);

            // The turned-down corner.
            Path2D corner = new Path2D.Double();
            corner.moveTo(right - fold, top);
            corner.lineTo(right - fold, top + fold);
            corner.lineTo(right, top + fold);
            g2.draw(corner);

            if (paper == null) {
                return;
            }

            // Two lines of writing, each on a whole row of pixels so that at this size they stay two lines.
            double inset = Math.max(2, Math.round(width / 4.5));
            double first = Math.floor(top + fold + (bottom - top - fold) / 3.0) + 0.5;
            double second = Math.floor(top + fold + 2.0 * (bottom - top - fold) / 3.0) + 0.5;
            g2.draw(new Line2D.Double(x + inset, first, x + width - inset, first));
            g2.draw(new Line2D.Double(x + inset, second, x + width - inset, second));
        } finally {
            g2.dispose();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
        if (this.written) {
            paint(g, x, y, this.width, this.height, PAPER, INK);
        } else {
            Color foreground = c != null && c.getForeground() != null ? c.getForeground() : Color.GRAY;
            paint(g, x, y, this.width, this.height, null,
                    new Color(foreground.getRed(), foreground.getGreen(), foreground.getBlue(), 150));
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getIconWidth() {
        return this.width;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getIconHeight() {
        return this.height;
    }
}
