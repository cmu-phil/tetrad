/// ////////////////////////////////////////////////////////////////////////////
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


package edu.cmu.tetradapp.app;

import edu.cmu.tetrad.util.ParamDescription;
import edu.cmu.tetradapp.util.WrappingTable;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * The dialog of the Parameters for Selected item of the Edit menu. It lists every parameter that applies in at least
 * one of the selected boxes, with the number of boxes it applies in and its value now: the value, if those boxes
 * agree, and otherwise the different values. A value typed in the last column is set, on OK, in every box the
 * parameter applies in. Rows whose last column is left blank are not touched, whether or not their boxes agree.
 * <p>
 * The dialog changes nothing itself; it returns the values asked for, and the caller sets them.
 *
 * @author josephramsey
 * @author Claude
 * @see SelectedBoxParameters
 */
final class ParametersForSelectedDialog {

    private static final int PARAMETER = 0;
    private static final int APPLIES_IN = 1;
    private static final int VALUE_NOW = 2;
    private static final int SET_TO = 3;

    private final SelectedBoxParameters gathered;
    private final List<SelectedBoxParameters.Row> rows;

    /**
     * The value asked for in each row, as shown, or null where none has been given.
     */
    private final String[] asked;
    private final JPanel panel = new JPanel(new BorderLayout(5, 8));
    private final JLabel problem = new JLabel(" ");
    private final JTextArea details = new JTextArea(5, 60);
    private final WrappingTable table;
    private final RowsModel tableModel = new RowsModel();

    /**
     * Builds the contents of the dialog for the given boxes.
     *
     * @param gathered the parameters of the selected boxes.
     */
    ParametersForSelectedDialog(SelectedBoxParameters gathered) {
        this.gathered = gathered;
        this.rows = gathered.getRows();
        this.asked = new String[this.rows.size()];

        // The description wraps, so that the whole of a long one can be read at any width.
        this.table = new WrappingTable(this.tableModel, ParametersForSelectedDialog.PARAMETER);
        this.table.setFillsViewportHeight(true);
        this.table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        this.table.getTableHeader().setReorderingAllowed(false);
        this.table.setRowHeight(this.table.getRowHeight() + 4);

        this.table.getColumnModel().getColumn(ParametersForSelectedDialog.PARAMETER).setPreferredWidth(380);
        this.table.getColumnModel().getColumn(ParametersForSelectedDialog.APPLIES_IN).setPreferredWidth(80);
        this.table.getColumnModel().getColumn(ParametersForSelectedDialog.VALUE_NOW).setPreferredWidth(170);
        this.table.getColumnModel().getColumn(ParametersForSelectedDialog.SET_TO).setPreferredWidth(150);

        this.table.getColumnModel().getColumn(ParametersForSelectedDialog.APPLIES_IN)
                .setCellRenderer(new AppliesInRenderer());
        this.table.getColumnModel().getColumn(ParametersForSelectedDialog.VALUE_NOW)
                .setCellRenderer(new ValueNowRenderer());
        this.table.getColumnModel().getColumn(ParametersForSelectedDialog.SET_TO)
                .setCellRenderer(new SetToRenderer());
        this.table.getColumnModel().getColumn(ParametersForSelectedDialog.SET_TO)
                .setCellEditor(new SetToEditor());

        TableRowSorter<TableModel> sorter = new TableRowSorter<>(this.tableModel);
        this.table.setRowSorter(sorter);

        JTextField filterText = new JTextField(20);
        int numBoxes = gathered.getBoxes().size();
        JCheckBox sharedOnly = new JCheckBox("Only parameters that apply in all " + numBoxes + " boxes");
        sharedOnly.setVisible(numBoxes > 1);
        JCheckBox differingOnly = new JCheckBox("Only where the values differ");
        differingOnly.setVisible(numBoxes > 1);

        Runnable filter = () -> {
            if (this.table.isEditing()) {
                this.table.getCellEditor().cancelCellEditing();
            }

            sorter.setRowFilter(new RowsFilter(filterText.getText(), sharedOnly.isSelected(),
                    differingOnly.isSelected()));
        };

        filterText.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                filter.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                filter.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });

        sharedOnly.addActionListener(e -> filter.run());
        differingOnly.addActionListener(e -> filter.run());

        this.table.getSelectionModel().addListSelectionListener(e -> showDetails());

        Box filterBox = Box.createHorizontalBox();
        filterBox.add(new JLabel("Filter (regexes, semicolon separated): "));
        filterBox.add(filterText);

        Box onlyBox = Box.createHorizontalBox();
        onlyBox.add(sharedOnly);
        onlyBox.add(Box.createHorizontalStrut(10));
        onlyBox.add(differingOnly);
        onlyBox.add(Box.createHorizontalGlue());

        Box filters = Box.createVerticalBox();
        filters.add(filterBox);
        filters.add(onlyBox);

        JTextArea heading = new JTextArea(headingText());
        heading.setEditable(false);
        heading.setLineWrap(true);
        heading.setWrapStyleWord(true);
        heading.setOpaque(false);
        heading.setFont(UIManager.getFont("Label.font"));
        heading.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));

        JPanel north = new JPanel(new BorderLayout(5, 5));
        north.add(heading, BorderLayout.CENTER);
        north.add(filters, BorderLayout.SOUTH);

        JScrollPane scroll = new JScrollPane(this.table);
        scroll.setPreferredSize(new Dimension(800, 360));

        this.details.setEditable(false);
        this.details.setLineWrap(true);
        this.details.setWrapStyleWord(true);
        this.details.setFont(UIManager.getFont("Label.font"));
        this.details.setText("Click a row to see what the parameter does and its value in each box.");
        JScrollPane detailsScroll = new JScrollPane(this.details);
        detailsScroll.setBorder(BorderFactory.createTitledBorder("About the parameter"));

        this.problem.setForeground(new Color(180, 0, 0));

        JPanel south = new JPanel(new BorderLayout(5, 5));
        south.add(detailsScroll, BorderLayout.CENTER);
        south.add(this.problem, BorderLayout.SOUTH);

        this.panel.add(north, BorderLayout.NORTH);
        this.panel.add(scroll, BorderLayout.CENTER);
        this.panel.add(south, BorderLayout.SOUTH);
    }

    /**
     * Shows the dialog and waits for it to be closed.
     *
     * @param parent   the component to center the dialog on.
     * @param gathered the parameters of the selected boxes.
     * @return the values asked for, by parameter name, in the order of the rows; empty if OK was pressed with no
     * value given; null if the dialog was cancelled.
     */
    static Map<String, Object> show(Component parent, SelectedBoxParameters gathered) {
        ParametersForSelectedDialog contents = new ParametersForSelectedDialog(gathered);

        // The OK and Cancel of a JOptionPane, except that OK first finishes a value still being typed and stays
        // put if it is not one the parameter can take, and that the dialog can be resized.
        JButton ok = new JButton("OK");
        JButton cancel = new JButton("Cancel");
        JOptionPane pane = new JOptionPane(contents.panel, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION,
                null, new Object[]{ok, cancel}, ok);

        ok.addActionListener(e -> {
            if (contents.finishTyping()) {
                pane.setValue(ok);
            }
        });

        cancel.addActionListener(e -> pane.setValue(cancel));

        JDialog dialog = pane.createDialog(parent, "Parameters for Selected");
        dialog.setResizable(true);
        dialog.setVisible(true);
        dialog.dispose();

        return pane.getValue() == ok ? contents.getValues() : null;
    }

    /**
     * Returns the contents of the dialog, without its buttons.
     *
     * @return the panel.
     */
    JPanel getPanel() {
        return this.panel;
    }

    /**
     * Returns the table of parameters.
     *
     * @return the table.
     */
    JTable getTable() {
        return this.table;
    }

    /**
     * Finishes a value that is still being typed.
     *
     * @return false if the text is not a value the parameter can take, in which case the cell stays open and the
     * reason is shown.
     */
    boolean finishTyping() {
        return !this.table.isEditing() || this.table.getCellEditor().stopCellEditing();
    }

    /**
     * Returns the values asked for.
     *
     * @return the values by parameter name, in the order of the rows.
     */
    Map<String, Object> getValues() {
        Map<String, Object> values = new LinkedHashMap<>();

        for (int i = 0; i < this.rows.size(); i++) {
            if (this.asked[i] != null) {
                values.put(this.rows.get(i).getName(),
                        SelectedBoxParameters.parse(this.rows.get(i).getName(), this.asked[i]));
            }
        }

        return values;
    }

    private String headingText() {
        StringBuilder text = new StringBuilder();
        List<String> labels = new ArrayList<>();

        for (SelectedBoxParameters.Box box : this.gathered.getBoxes()) {
            labels.add(box.getLabel());
        }

        text.append(labels.size() == 1 ? "Box: " : "Boxes: ").append(String.join(", ", labels)).append(".\n");

        for (String line : this.gathered.skippedLines()) {
            text.append(line).append('\n');
        }

        text.append("\nType a value under \"Set to\" for each parameter to change. On OK it is set in every box the "
                    + "parameter applies in. Rows left blank are not touched.");
        return text.toString();
    }

    private String appliesIn(SelectedBoxParameters.Row row) {
        int total = this.gathered.getBoxes().size();
        int count = row.getBoxes().size();

        if (count == total) {
            return total == 1 ? "this box" : "all " + total;
        }

        return count + " of " + total;
    }

    private void showDetails() {
        int viewRow = this.table.getSelectedRow();

        if (viewRow < 0) {
            return;
        }

        SelectedBoxParameters.Row row = this.rows.get(this.table.convertRowIndexToModel(viewRow));
        ParamDescription description = row.getDescription();
        Object defaultValue = description.getDefaultValue();

        StringBuilder text = new StringBuilder();
        text.append(description.getShortDescription()).append("\nName: ").append(row.getName())
                .append(". Default: ").append(SelectedBoxParameters.text(defaultValue)).append('.');

        String range = SelectedBoxParameters.range(description);

        if (!range.isEmpty()) {
            text.append(" Takes a ").append(defaultValue instanceof Double ? "number" : "whole number").append(range)
                    .append('.');
        } else if (!description.getAllowedValues().isEmpty()) {
            text.append(" Takes one of: ").append(String.join(", ", description.getAllowedValues())).append('.');
        }

        String longDescription = description.getLongDescription();

        if (longDescription != null && !longDescription.isBlank()) {
            text.append("\n\n").append(longDescription.replaceAll("<[^>]+>", "").trim());
        }

        text.append("\n\nValue now:\n").append(row.valuesByBox());
        this.details.setText(text.toString());
        this.details.setCaretPosition(0);
    }

    private static String html(String lines) {
        return "<html>" + lines.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>") + "</html>";
    }

    //=============================== the table ===============================//

    private final class RowsModel extends AbstractTableModel {

        @Override
        public int getRowCount() {
            return ParametersForSelectedDialog.this.rows.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int column) {
            return switch (column) {
                case PARAMETER -> "Parameter";
                case APPLIES_IN -> "Applies in";
                case VALUE_NOW -> "Value now";
                default -> "Set to";
            };
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return String.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == ParametersForSelectedDialog.SET_TO;
        }

        @Override
        public Object getValueAt(int row, int column) {
            SelectedBoxParameters.Row parameter = ParametersForSelectedDialog.this.rows.get(row);

            return switch (column) {
                case PARAMETER -> parameter.getDescription().getShortDescription();
                case APPLIES_IN -> appliesIn(parameter);
                case VALUE_NOW -> parameter.currentText();
                default -> ParametersForSelectedDialog.this.asked[row] == null ? ""
                        : ParametersForSelectedDialog.this.asked[row];
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            if (column != ParametersForSelectedDialog.SET_TO) {
                return;
            }

            String text = value == null ? "" : value.toString().trim();

            if (text.isEmpty()) {
                ParametersForSelectedDialog.this.asked[row] = null;
            } else {
                // The editor has checked the text already; it is kept as the value reads back, so that 2 typed for
                // a decimal shows as 2.0.
                try {
                    ParametersForSelectedDialog.this.asked[row] = SelectedBoxParameters.text(
                            SelectedBoxParameters.parse(ParametersForSelectedDialog.this.rows.get(row).getName(), text));
                } catch (IllegalArgumentException e) {
                    return;
                }
            }

            fireTableCellUpdated(row, column);
        }
    }

    /**
     * Shows the rows whose description or name matches one of the given patterns; if asked, only those whose
     * parameter applies in every box; and, if asked, only those whose boxes do not all have the same value.
     */
    private final class RowsFilter extends RowFilter<TableModel, Integer> {
        private final List<Pattern> patterns = new ArrayList<>();
        private final boolean sharedOnly;
        private final boolean differingOnly;

        private RowsFilter(String text, boolean sharedOnly, boolean differingOnly) {
            this.sharedOnly = sharedOnly;
            this.differingOnly = differingOnly;

            for (String part : text.split(";")) {
                if (!part.trim().isEmpty()) {
                    try {
                        this.patterns.add(Pattern.compile(part.trim(), Pattern.CASE_INSENSITIVE));
                    } catch (PatternSyntaxException e) {
                        // A pattern still being typed; taken as plain text.
                        this.patterns.add(Pattern.compile(Pattern.quote(part.trim()), Pattern.CASE_INSENSITIVE));
                    }
                }
            }
        }

        @Override
        public boolean include(Entry<? extends TableModel, ? extends Integer> entry) {
            SelectedBoxParameters.Row row = ParametersForSelectedDialog.this.rows.get(entry.getIdentifier());

            // A row with a value asked for stays in view, so that nothing is set out of sight.
            if (ParametersForSelectedDialog.this.asked[entry.getIdentifier()] != null) {
                return true;
            }

            if (this.sharedOnly
                && row.getBoxes().size() < ParametersForSelectedDialog.this.gathered.getBoxes().size()) {
                return false;
            }

            if (this.differingOnly && row.isAgreed()) {
                return false;
            }

            if (this.patterns.isEmpty()) {
                return true;
            }

            String text = row.getDescription().getShortDescription() + " " + row.getName();

            for (Pattern pattern : this.patterns) {
                if (pattern.matcher(text).find()) {
                    return true;
                }
            }

            return false;
        }
    }

    private SelectedBoxParameters.Row rowAt(JTable table, int viewRow) {
        return this.rows.get(table.convertRowIndexToModel(viewRow));
    }

    private final class AppliesInRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            List<String> labels = new ArrayList<>();

            for (SelectedBoxParameters.Box box : rowAt(table, row).getBoxes()) {
                labels.add(box.getLabel());
            }

            setToolTipText(html(String.join("\n", labels)));
            return this;
        }
    }

    /**
     * Shows values that differ between boxes in italics, with the value in each box as the tool tip.
     */
    private final class ValueNowRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            SelectedBoxParameters.Row parameter = rowAt(table, row);
            setFont(table.getFont().deriveFont(parameter.isAgreed() ? Font.PLAIN : Font.ITALIC));
            setToolTipText(html(parameter.valuesByBox()));
            return this;
        }
    }

    /**
     * Shows a value asked for in bold.
     */
    private static final class SetToRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setFont(table.getFont().deriveFont(Font.BOLD));
            setToolTipText("Click to give a value; leave blank to leave the parameter as it is.");
            return this;
        }
    }

    /**
     * Edits the value asked for: a choice of blank, Yes and No for a parameter that is on or off, a choice of blank
     * and the allowed values for a parameter that has a list of them, and otherwise a text field. Text that is not
     * a value the parameter can take keeps the cell open, with the reason shown under the table.
     */
    private final class SetToEditor extends AbstractCellEditor implements TableCellEditor {
        private final JTextField field = new JTextField();
        private final JComboBox<String> choice = new JComboBox<>();
        private final javax.swing.border.Border ordinary = this.field.getBorder();
        private SelectedBoxParameters.Row editing;
        private boolean choosing;
        private boolean filling;

        private SetToEditor() {
            this.field.addActionListener(e -> stopCellEditing());

            this.choice.addActionListener(e -> {
                if (!this.filling) {
                    stopCellEditing();
                }
            });
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row,
                                                     int column) {
            this.editing = rowAt(table, row);
            ParamDescription description = this.editing.getDescription();
            String current = value == null ? "" : value.toString();
            List<String> choices = new ArrayList<>();

            if (description.getDefaultValue() instanceof Boolean) {
                choices.addAll(List.of("", "Yes", "No"));
            } else if (description.getDefaultValue() instanceof String && !description.getAllowedValues().isEmpty()) {
                choices.add("");
                choices.addAll(description.getAllowedValues());
            }

            this.choosing = !choices.isEmpty();

            if (this.choosing) {
                this.filling = true;

                try {
                    this.choice.setModel(new DefaultComboBoxModel<>(choices.toArray(new String[0])));
                    this.choice.setSelectedItem(current);
                } finally {
                    this.filling = false;
                }

                return this.choice;
            }

            this.field.setBorder(this.ordinary);
            this.field.setText(current);
            return this.field;
        }

        @Override
        public Object getCellEditorValue() {
            if (this.choosing) {
                return this.choice.getSelectedItem() == null ? "" : this.choice.getSelectedItem().toString();
            }

            return this.field.getText().trim();
        }

        @Override
        public boolean stopCellEditing() {
            if (!this.choosing && !this.field.getText().trim().isEmpty()) {
                try {
                    SelectedBoxParameters.parse(this.editing.getName(), this.field.getText());
                } catch (IllegalArgumentException e) {
                    this.field.setBorder(BorderFactory.createLineBorder(new Color(180, 0, 0)));
                    ParametersForSelectedDialog.this.problem.setText(this.editing.getName() + " " + e.getMessage()
                                                                    + ".");
                    return false;
                }
            }

            ParametersForSelectedDialog.this.problem.setText(" ");
            return super.stopCellEditing();
        }

        @Override
        public void cancelCellEditing() {
            ParametersForSelectedDialog.this.problem.setText(" ");
            super.cancelCellEditing();
        }
    }
}
