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
import javax.swing.border.Border;
import javax.swing.event.ChangeEvent;
import javax.swing.event.RowSorterEvent;
import javax.swing.event.TableModelEvent;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableModel;
import java.awt.*;
import java.util.Arrays;

/**
 * A table in which chosen columns wrap their text onto as many lines as it needs, with each row made tall enough to
 * show all of it, and with the contents of every cell starting at the top of its row. It is for tables that hold long
 * text, such as descriptions, so that the whole of the text can be read at any width instead of being cut off at the
 * edge of the cell.
 * <p>
 * Row heights depend on the widths of the wrapping columns and on which rows are showing, so they are set again
 * whenever a column is resized (resizing the window the table is in does this), the rows are sorted or filtered, or
 * the table's data changes.
 *
 * @author Claude
 */
public final class WrappingTable extends JTable {

    /**
     * The model indices of the columns that wrap.
     */
    private final int[] wrapColumns;

    private final TableCellRenderer wrappingRenderer = new WrappingRenderer();

    /**
     * True while the table is responding to a change in its data.
     */
    private boolean changingData;

    /**
     * True while a refit of the row heights is waiting to run, so that a burst of changes leads to one refit.
     */
    private boolean fitPending;

    /**
     * Constructs the table.
     *
     * @param model       the table model.
     * @param wrapColumns the model indices of the columns whose text should wrap.
     */
    public WrappingTable(TableModel model, int... wrapColumns) {
        super(model);
        this.wrapColumns = wrapColumns.clone();
        fitRowsLater();
    }

    /**
     * Returns the width a column needs to show its header and its widest cell on one line without cutting either off,
     * with a little room to spare. Rows hidden by a filter are not counted.
     *
     * @param column the model index of the column.
     * @return the width, in pixels.
     */
    public int widestCell(int column) {
        int viewColumn = convertColumnIndexToView(column);
        int width = getTableHeader().getDefaultRenderer().getTableCellRendererComponent(this,
                getModel().getColumnName(column), false, false, -1, viewColumn).getPreferredSize().width;

        // Measured with the ordinary renderer, which gives the width of the text on one line even for a wrapping column.
        for (int row = 0; row < getRowCount(); row++) {
            width = Math.max(width, prepareRenderer(super.getCellRenderer(row, viewColumn), row, viewColumn)
                    .getPreferredSize().width);
        }

        return width + 10;
    }

    /**
     * Makes a column just as wide as its header and its widest cell need, and keeps it from growing wider, so that
     * spare width goes to the other columns.
     *
     * @param column the model index of the column.
     * @return the width the column was given, in pixels.
     */
    public int fitColumnToWidestCell(int column) {
        int width = widestCell(column);
        getColumnModel().getColumn(convertColumnIndexToView(column)).setPreferredWidth(width);
        getColumnModel().getColumn(convertColumnIndexToView(column)).setMaxWidth(width);
        return width;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public TableCellRenderer getCellRenderer(int row, int column) {
        return wraps(convertColumnIndexToModel(column)) ? this.wrappingRenderer : super.getCellRenderer(row, column);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
        return alignedToTop(super.prepareRenderer(renderer, row, column));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Component prepareEditor(TableCellEditor editor, int row, int column) {
        return alignedToTop(super.prepareEditor(editor, row, column));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void columnMarginChanged(ChangeEvent e) {
        super.columnMarginChanged(e);
        fitRowsLater();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void sorterChanged(RowSorterEvent e) {
        super.sorterChanged(e);

        // A change to the data can re-sort the rows part way through; the heights are then set when it has finished.
        if (!this.changingData) {
            fitRowHeights();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void tableChanged(TableModelEvent e) {
        this.changingData = true;

        try {
            super.tableChanged(e);
        } finally {
            this.changingData = false;
        }

        // A change to cells in a column that does not wrap, such as a checkbox being clicked, leaves the heights as
        // they are.
        boolean heightsUnaffected = e != null && e.getType() == TableModelEvent.UPDATE
                                    && e.getFirstRow() != TableModelEvent.HEADER_ROW
                                    && e.getColumn() != TableModelEvent.ALL_COLUMNS && !wraps(e.getColumn());

        if (!heightsUnaffected) {
            fitRowHeights();
        }
    }

    /**
     * Puts the contents of a cell at the top of the cell. In a row made tall by wrapped text, the short cells (a
     * number, a name, a checkbox) then line up with the first line of the wrapped ones instead of floating half way
     * down the row.
     */
    private static Component alignedToTop(Component cell) {
        if (cell instanceof JLabel label) {
            label.setVerticalAlignment(SwingConstants.TOP);
        } else if (cell instanceof AbstractButton button) {
            button.setVerticalAlignment(SwingConstants.TOP);
        }

        return cell;
    }

    private boolean wraps(int modelColumn) {
        // Null while the JTable constructor is running.
        if (this.wrapColumns != null) {
            for (int wrapColumn : this.wrapColumns) {
                if (wrapColumn == modelColumn) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * Refits the row heights once the table has finished laying itself out. Laying out the table changes the width of
     * several columns one after another, and this leads to one refit for all of them.
     */
    private void fitRowsLater() {
        if (!this.fitPending) {
            this.fitPending = true;

            SwingUtilities.invokeLater(() -> {
                this.fitPending = false;
                fitRowHeights();
            });
        }
    }

    /**
     * Makes each row tall enough for the wrapped text in it, at the current widths of the wrapping columns.
     */
    private void fitRowHeights() {
        // Null while the JTable constructor is running.
        if (this.wrapColumns == null) {
            return;
        }

        int[] heights = new int[getRowCount()];
        Arrays.fill(heights, getRowHeight());

        for (int wrapColumn : this.wrapColumns) {
            int viewColumn = convertColumnIndexToView(wrapColumn);

            if (viewColumn < 0) {
                continue;
            }

            int width = getColumnModel().getColumn(viewColumn).getWidth() - getColumnModel().getColumnMargin();

            for (int row = 0; row < heights.length; row++) {
                Component cell = prepareRenderer(this.wrappingRenderer, row, viewColumn);
                cell.setSize(width, Short.MAX_VALUE);
                heights[row] = Math.max(heights[row], cell.getPreferredSize().height + getRowMargin());
            }
        }

        for (int row = 0; row < heights.length; row++) {
            if (getRowHeight(row) != heights[row]) {
                setRowHeight(row, heights[row]);
            }
        }
    }

    /**
     * Renders a cell's text wrapped onto as many lines as the width of its column calls for.
     */
    private static final class WrappingRenderer extends JTextArea implements TableCellRenderer {

        private WrappingRenderer() {
            setLineWrap(true);
            setWrapStyleWord(true);
            setOpaque(true);

            // The text starts as far from the top and the sides of the cell as the text of an ordinary cell does, so
            // that the first lines line up across a row.
            Border ordinary = UIManager.getBorder("Table.cellNoFocusBorder");
            Insets insets = ordinary == null ? new Insets(1, 1, 1, 1) : ordinary.getBorderInsets(this);
            setBorder(BorderFactory.createEmptyBorder(insets.top, insets.left, Math.max(0, 2 - insets.top),
                    insets.right));
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            setText(value == null ? "" : value.toString());
            setFont(table.getFont());
            setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
            setBackground(isSelected ? table.getSelectionBackground() : table.getBackground());
            return this;
        }
    }
}
