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
/// ////////////////////////////////////////////////////////////////////////////

package edu.cmu.tetradapp.editor;

import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.EffectComparisons;
import edu.cmu.tetrad.search.EffectComparisons.EffectType;
import edu.cmu.tetrad.search.EffectComparisons.Interval;
import edu.cmu.tetrad.search.EffectComparisons.Reference;
import edu.cmu.tetrad.search.EffectComparisons.Row;
import edu.cmu.tetrad.search.EffectComparisons.Source;
import edu.cmu.tetrad.search.EffectComparisons.Stat;
import edu.cmu.tetrad.search.EffectComparisons.Summary;
import edu.cmu.tetrad.util.NumberFormatUtil;
import edu.cmu.tetradapp.model.EffectComparisonsModel;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.NumberFormat;
import java.util.List;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

/**
 * The editor for the Effect Comparisons tool of the Compare box. For every ordered pair of variables (X, Y) it shows
 * two rows, the total effect of X on Y and then the direct effect, comparing what the estimated graph implies with the
 * truth of the simulation. The two rows of a pair always stay together; the "Sort by" choice says which of the two
 * rows ranks the pairs when a column header is clicked. Summary statistics are shown above the table and can be copied
 * to the clipboard as text.
 *
 * @author josephramsey
 * @see EffectComparisons
 */
public class EffectComparisonsEditor extends JPanel {

    private static final int COL_X = 0;
    private static final int COL_Y = 1;
    private static final int COL_TYPE = 2;
    private static final int COL_TRUE_EDGE = 3;
    private static final int COL_EST_EDGE = 4;
    private static final int COL_THETA = 5;
    private static final int COL_T = 6;
    private static final int COL_E = 7;
    private static final int COL_HAUSDORFF = 8;
    private static final int COL_UNDER = 9;
    private static final int COL_OVER = 10;
    private static final int COL_COVERS = 11;
    private static final int COL_SCORE = 12;

    private static final String THETA = "θ";

    private static final String[] COLUMN_NAMES = {"X", "Y", "Effect", "True Edge", "Estimated Edge", THETA, "T", "E",
            "Hausdorff", "Under", "Over", "Covers " + THETA, "Interval Score"};

    private static final String REFERENCE_DAG = "True DAG";
    private static final String REFERENCE_CPDAG = "True CPDAG";
    private static final String SOURCE_COVARIANCE = "True covariance";
    private static final String SOURCE_DATA = "Simulated data";
    private static final String SORT_TOTAL = "Total effect";
    private static final String SORT_DIRECT = "Direct effect";

    private final EffectComparisonsModel model;
    private final NumberFormat numberFormat = NumberFormatUtil.getInstance().getNumberFormat();

    private final JTextField xField = new JTextField(10);
    private final JTextField yField = new JTextField(10);
    private final JTextField lambdaField = new JTextField(5);
    private final JTextField maxRowsField = new JTextField(5);
    private final JComboBox<String> referenceBox = new JComboBox<>(new String[]{REFERENCE_DAG, REFERENCE_CPDAG});
    private final JComboBox<String> sourceBox = new JComboBox<>();
    private final JComboBox<String> sortByBox = new JComboBox<>(new String[]{SORT_TOTAL, SORT_DIRECT});
    private final JCheckBox includeZeroBox = new JCheckBox("Include pairs that are all zero");
    private final JButton runButton = new JButton("Run");
    private final JButton stopButton = new JButton("Stop");
    private final JButton copyButton = new JButton("Copy Summary");
    private final JLabel countsLabel = new JLabel(" ");
    private final JLabel statusLabel = new JLabel(" ");

    private final RowTableModel tableModel = new RowTableModel();
    private final SummaryTableModel summaryModel = new SummaryTableModel();
    private final JTable table = new JTable(this.tableModel);

    /**
     * All rows of the last run, two for each pair: total effect, then direct effect.
     */
    private List<Row> rows = new ArrayList<>();
    private final Map<Node, Integer> nodeOrder = new HashMap<>();
    private String runDescription = "";
    private int sortColumn = COL_SCORE;
    private boolean ascending = false;
    private boolean updating = false;
    private SwingWorker<List<Row>, Void> worker;

    /**
     * Constructs the editor.
     *
     * @param model the model.
     */
    public EffectComparisonsEditor(EffectComparisonsModel model) {
        this.model = Objects.requireNonNull(model);

        this.xField.setText(model.getTreatmentsText());
        this.yField.setText(model.getOutcomesText());
        this.lambdaField.setText(trim(model.getLambda()));
        this.maxRowsField.setText(Integer.toString(model.getMaxRows()));
        this.referenceBox.setSelectedItem(model.getReference() == Reference.TRUE_DAG ? REFERENCE_DAG
                : REFERENCE_CPDAG);
        this.sourceBox.addItem(SOURCE_COVARIANCE);

        if (model.hasData()) {
            this.sourceBox.addItem(SOURCE_DATA);
            this.sourceBox.setSelectedItem(model.getSource() == Source.DATA ? SOURCE_DATA : SOURCE_COVARIANCE);
        }

        this.sortByBox.setSelectedItem(model.isSortByDirect() ? SORT_DIRECT : SORT_TOTAL);
        this.includeZeroBox.setSelected(model.isIncludeAllZero());

        this.xField.setToolTipText("Variable names, separated by commas or spaces; * and ? are wildcards.");
        this.yField.setToolTipText(this.xField.getToolTipText());
        this.referenceBox.setToolTipText("With the true DAG the truth is a point; with the true CPDAG it is a range.");
        this.sourceBox.setToolTipText("What the estimated graph's effects are computed from. The truth always "
                                      + "comes from the true model.");
        this.lambdaField.setToolTipText("The weight of a miss in the interval score.");
        this.sortByBox.setToolTipText("Which of a pair's two rows ranks the pairs when a column header is clicked.");

        // A change to what is computed runs again; a change to what is shown only redraws.
        this.xField.addActionListener(e -> run());
        this.yField.addActionListener(e -> run());
        this.lambdaField.addActionListener(e -> run());
        this.referenceBox.addActionListener(e -> run());
        this.sourceBox.addActionListener(e -> run());
        this.runButton.addActionListener(e -> run());
        this.stopButton.addActionListener(e -> stop());
        this.maxRowsField.addActionListener(e -> redraw());
        this.sortByBox.addActionListener(e -> redraw());
        this.includeZeroBox.addActionListener(e -> redraw());
        this.copyButton.addActionListener(e -> copySummary());
        this.stopButton.setEnabled(false);

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        row1.add(new JLabel("X:"));
        row1.add(this.xField);
        row1.add(new JLabel("Y:"));
        row1.add(this.yField);
        row1.add(new JLabel("Compare to:"));
        row1.add(this.referenceBox);
        row1.add(new JLabel("Effects from:"));
        row1.add(this.sourceBox);
        row1.add(new JLabel("Lambda:"));
        row1.add(this.lambdaField);
        row1.add(this.runButton);
        row1.add(this.stopButton);

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        row2.add(new JLabel("Sort by:"));
        row2.add(this.sortByBox);
        row2.add(new JLabel("Max rows:"));
        row2.add(this.maxRowsField);
        row2.add(this.includeZeroBox);

        JTable summaryTable = new JTable(this.summaryModel);
        summaryTable.setEnabled(false);
        summaryTable.setDefaultRenderer(Object.class, rightAligned(null));
        JScrollPane summaryScroll = new JScrollPane(summaryTable);
        summaryScroll.setPreferredSize(new Dimension(700,
                summaryTable.getRowHeight() * 4 + summaryTable.getTableHeader().getPreferredSize().height + 4));

        JPanel countsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        countsRow.add(this.countsLabel);
        countsRow.add(this.copyButton);

        JPanel summaryPanel = new JPanel(new BorderLayout());
        summaryPanel.setBorder(BorderFactory.createTitledBorder("Summary, over all pairs that match X and Y"));
        summaryPanel.add(summaryScroll, BorderLayout.CENTER);
        summaryPanel.add(countsRow, BorderLayout.SOUTH);

        Box north = Box.createVerticalBox();
        north.add(row1);
        north.add(row2);
        north.add(summaryPanel);

        this.table.setDefaultRenderer(Object.class, rightAligned(this.table));

        int[] widths = {60, 60, 55, 100, 105, 65, 135, 135, 75, 65, 65, 70, 110};

        for (int i = 0; i < widths.length; i++) {
            this.table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }

        this.table.getTableHeader().setReorderingAllowed(false);
        this.table.getTableHeader().setToolTipText("Click a column to sort the pairs by it; click again to reverse.");
        this.table.getTableHeader().addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int view = EffectComparisonsEditor.this.table.columnAtPoint(e.getPoint());
                if (view == -1) return;
                int column = EffectComparisonsEditor.this.table.convertColumnIndexToModel(view);
                if (column == COL_TYPE) return;

                if (column == EffectComparisonsEditor.this.sortColumn) {
                    EffectComparisonsEditor.this.ascending = !EffectComparisonsEditor.this.ascending;
                } else {
                    EffectComparisonsEditor.this.sortColumn = column;

                    // Names and edges start in ascending order, numbers with the largest first.
                    EffectComparisonsEditor.this.ascending = column == COL_X || column == COL_Y
                                                             || column == COL_TRUE_EDGE || column == COL_EST_EDGE;
                }

                redraw();
            }
        });

        setLayout(new BorderLayout());
        add(north, BorderLayout.NORTH);
        add(new JScrollPane(this.table), BorderLayout.CENTER);
        add(this.statusLabel, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(1150, 650));

        redraw();
        run();
    }

    //============================== Running ==============================//

    private void run() {
        if (this.updating) return;

        if (this.worker != null && !this.worker.isDone()) {
            this.worker.cancel(true);
        }

        EffectComparisons comparison;
        List<Node> treatments;
        List<Node> outcomes;

        try {
            double lambda = Double.parseDouble(this.lambdaField.getText().trim());
            this.model.setLambda(lambda);
            this.model.setTreatmentsText(this.xField.getText());
            this.model.setOutcomesText(this.yField.getText());
            this.model.setReference(REFERENCE_DAG.equals(this.referenceBox.getSelectedItem()) ? Reference.TRUE_DAG
                    : Reference.TRUE_CPDAG);
            this.model.setSource(SOURCE_DATA.equals(this.sourceBox.getSelectedItem()) ? Source.DATA
                    : Source.TRUE_COVARIANCE);

            comparison = this.model.newComparison();
            treatments = EffectComparisons.matchNodes(this.model.getTreatmentsText(), comparison.getNodes());
            outcomes = EffectComparisons.matchNodes(this.model.getOutcomesText(), comparison.getNodes());
        } catch (NumberFormatException e) {
            complain("Lambda must be a number.");
            return;
        } catch (IllegalArgumentException e) {
            complain(e.getMessage());
            return;
        }

        this.nodeOrder.clear();
        for (Node node : comparison.getNodes()) this.nodeOrder.put(node, this.nodeOrder.size());

        String description = "Simulation: " + this.model.getSimulationName() + ". Estimated graph: "
                             + this.model.getGraphName() + ".\n"
                             + "Compare to: " + (comparison.getReference() == Reference.TRUE_DAG ? "true DAG"
                : "true CPDAG") + ". Effects from: " + (comparison.getSource() == Source.DATA ? "simulated data"
                : "true covariance") + ". Lambda: " + trim(comparison.getLambda()) + ".\n"
                             + "X: " + this.model.getTreatmentsText().trim() + ". Y: "
                             + this.model.getOutcomesText().trim() + ".";

        this.runButton.setEnabled(false);
        this.stopButton.setEnabled(true);
        this.statusLabel.setText(" Running...");

        SwingWorker<List<Row>, Void> newWorker = new SwingWorker<>() {
            @Override
            protected List<Row> doInBackground() {
                return comparison.compute(treatments, outcomes);
            }

            @Override
            protected void done() {
                if (EffectComparisonsEditor.this.worker != this) return;

                EffectComparisonsEditor.this.runButton.setEnabled(true);
                EffectComparisonsEditor.this.stopButton.setEnabled(false);

                try {
                    EffectComparisonsEditor.this.rows = get();
                    EffectComparisonsEditor.this.runDescription = description;
                    redraw();
                } catch (CancellationException | InterruptedException e) {
                    EffectComparisonsEditor.this.statusLabel.setText(" Stopped. The table shows the last "
                                                                     + "completed run.");
                } catch (ExecutionException e) {
                    if (e.getCause() instanceof CancellationException) {
                        EffectComparisonsEditor.this.statusLabel.setText(" Stopped. The table shows the last "
                                                                         + "completed run.");
                    } else {
                        complain(e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
                    }
                }
            }
        };

        this.worker = newWorker;
        newWorker.execute();
    }

    private void stop() {
        if (this.worker != null && !this.worker.isDone()) {
            this.worker.cancel(true);
            this.runButton.setEnabled(true);
            this.stopButton.setEnabled(false);
            this.statusLabel.setText(" Stopped. The table shows the last completed run.");
        }
    }

    private void complain(String message) {
        this.statusLabel.setText(" " + message);
        JOptionPane.showMessageDialog(this, message, "Effect Comparisons", JOptionPane.WARNING_MESSAGE);
    }

    //============================== Showing ==============================//

    /**
     * Rebuilds the table and the summary from the rows of the last run and the display settings.
     */
    private void redraw() {
        int maxRows;

        try {
            maxRows = Integer.parseInt(this.maxRowsField.getText().trim());
            this.model.setMaxRows(maxRows);
        } catch (IllegalArgumentException e) {
            maxRows = this.model.getMaxRows();
            this.updating = true;
            this.maxRowsField.setText(Integer.toString(maxRows));
            this.updating = false;
        }

        boolean includeZero = this.includeZeroBox.isSelected();
        boolean byDirect = SORT_DIRECT.equals(this.sortByBox.getSelectedItem());
        this.model.setIncludeAllZero(includeZero);
        this.model.setSortByDirect(byDirect);

        // The two rows of a pair are consecutive: total, then direct.
        List<Row[]> pairs = new ArrayList<>();
        int hidden = 0;

        for (int i = 0; i + 1 < this.rows.size(); i += 2) {
            Row total = this.rows.get(i);
            Row direct = this.rows.get(i + 1);

            if (!includeZero && total.allZero() && direct.allZero()) {
                hidden++;
                continue;
            }

            pairs.add(new Row[]{total, direct});
        }

        int key = byDirect ? 1 : 0;
        int column = this.sortColumn;
        int sign = this.ascending ? 1 : -1;

        pairs.sort((a, b) -> {
            int c = sign * compare(a[key], b[key], column);
            if (c != 0) return c;
            c = Integer.compare(order(a[0].x()), order(b[0].x()));
            if (c != 0) return c;
            return Integer.compare(order(a[0].y()), order(b[0].y()));
        });

        int maxPairs = Math.max(1, maxRows / 2);
        List<Row> shown = new ArrayList<>();

        for (int i = 0; i < Math.min(maxPairs, pairs.size()); i++) {
            shown.add(pairs.get(i)[0]);
            shown.add(pairs.get(i)[1]);
        }

        this.tableModel.setRows(shown);

        for (int i = 0; i < COLUMN_NAMES.length; i++) {
            String marker = i == this.sortColumn ? (this.ascending ? "  ▲" : "  ▼") : "";
            this.table.getColumnModel().getColumn(i).setHeaderValue(COLUMN_NAMES[i] + marker);
        }

        this.table.getTableHeader().repaint();

        Summary total = EffectComparisons.summarize(this.rows, EffectType.TOTAL, includeZero);
        Summary direct = EffectComparisons.summarize(this.rows, EffectType.DIRECT, includeZero);
        this.summaryModel.setSummaries(total, direct);
        this.countsLabel.setText(countsText(total) + "     " + countsText(direct));

        StringBuilder status = new StringBuilder(" Showing " + shown.size() + " of " + 2 * pairs.size() + " rows");
        if (hidden > 0) status.append("; ").append(hidden).append(" pairs that are all zero are hidden");
        status.append(". Pairs are sorted by their ").append(byDirect ? "direct" : "total").append(" effect row.");
        this.statusLabel.setText(status.toString());
    }

    private String countsText(Summary summary) {
        String label = summary.type() == EffectType.TOTAL ? "Total effects: " : "Direct effects: ";
        if (summary.numRows() == 0) return label + "0 rows.";
        return label + summary.numRows() + " rows, " + String.format("%.1f", 100.0 * summary.shareCovering())
               + "% cover " + THETA + ".";
    }

    private void copySummary() {
        boolean includeZero = this.includeZeroBox.isSelected();
        List<Summary> summaries = List.of(EffectComparisons.summarize(this.rows, EffectType.TOTAL, includeZero),
                EffectComparisons.summarize(this.rows, EffectType.DIRECT, includeZero));
        String text = "Effect Comparisons\n" + this.runDescription + "\n"
                      + "Rows that are all zero: " + (includeZero ? "included" : "left out") + ".\n\n"
                      + EffectComparisons.summaryText(summaries);

        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        this.statusLabel.setText(" The summary was copied to the clipboard.");
    }

    private int order(Node node) {
        Integer index = this.nodeOrder.get(node);
        return index == null ? Integer.MAX_VALUE : index;
    }

    private int compare(Row a, Row b, int column) {
        return switch (column) {
            case COL_X -> Integer.compare(order(a.x()), order(b.x()));
            case COL_Y -> Integer.compare(order(a.y()), order(b.y()));
            case COL_TRUE_EDGE -> a.trueEdge().compareTo(b.trueEdge());
            case COL_EST_EDGE -> a.estimatedEdge().compareTo(b.estimatedEdge());
            case COL_THETA -> Double.compare(a.theta(), b.theta());
            case COL_T -> compare(a.truth(), b.truth());
            case COL_E -> compare(a.estimate(), b.estimate());
            case COL_HAUSDORFF -> Double.compare(a.hausdorff(), b.hausdorff());
            case COL_UNDER -> Double.compare(a.under(), b.under());
            case COL_OVER -> Double.compare(a.over(), b.over());
            case COL_COVERS -> Boolean.compare(a.covers(), b.covers());
            case COL_SCORE -> Double.compare(a.intervalScore(), b.intervalScore());
            default -> 0;
        };
    }

    private static int compare(Interval a, Interval b) {
        int c = Double.compare(a.lo(), b.lo());
        return c != 0 ? c : Double.compare(a.hi(), b.hi());
    }

    private String format(double value) {
        return Double.isNaN(value) ? "n/a" : this.numberFormat.format(value);
    }

    private String format(Interval interval) {
        if (!interval.defined()) return "n/a";
        if (interval.isPoint()) return format(interval.lo());
        return "[" + format(interval.lo()) + ", " + format(interval.hi()) + "]";
    }

    private static String trim(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    /**
     * A renderer that right-aligns numbers and, for the main table, shades alternate pairs.
     */
    private static DefaultTableCellRenderer rightAligned(JTable shaded) {
        return new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                int modelColumn = table.convertColumnIndexToModel(column);
                boolean text = shaded == null ? modelColumn == 0 : modelColumn <= COL_EST_EDGE;
                setHorizontalAlignment(text ? SwingConstants.LEFT : SwingConstants.RIGHT);
                setToolTipText(value == null ? null : value.toString());

                if (shaded != null && !isSelected) {
                    c.setBackground((row / 2) % 2 == 0 ? table.getBackground() : new Color(240, 244, 250));
                }

                return c;
            }
        };
    }

    //============================== Table models ==============================//

    private final class RowTableModel extends AbstractTableModel {
        private List<Row> shown = new ArrayList<>();

        private void setRows(List<Row> shown) {
            this.shown = shown;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return this.shown.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMN_NAMES.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMN_NAMES[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int column) {
            Row row = this.shown.get(rowIndex);

            return switch (column) {
                case COL_X -> row.x().getName();
                case COL_Y -> row.y().getName();
                case COL_TYPE -> row.type() == EffectType.TOTAL ? "Total" : "Direct";
                case COL_TRUE_EDGE -> row.trueEdge();
                case COL_EST_EDGE -> row.estimatedEdge();
                case COL_THETA -> format(row.theta());
                case COL_T -> format(row.truth());
                case COL_E -> format(row.estimate());
                case COL_HAUSDORFF -> format(row.hausdorff());
                case COL_UNDER -> format(row.under());
                case COL_OVER -> format(row.over());
                case COL_COVERS -> row.defined() ? (row.covers() ? "yes" : "no") : "n/a";
                case COL_SCORE -> format(row.intervalScore());
                default -> "";
            };
        }
    }

    private final class SummaryTableModel extends AbstractTableModel {
        private final String[] names = {"Statistic", "Total: mean", "Total: median", "Total: max", "Direct: mean",
                "Direct: median", "Direct: max"};
        private final String[] statistics = {"Hausdorff", "Under", "Over", "Interval Score"};
        private Summary total;
        private Summary direct;

        private void setSummaries(Summary total, Summary direct) {
            this.total = total;
            this.direct = direct;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return this.statistics.length;
        }

        @Override
        public int getColumnCount() {
            return this.names.length;
        }

        @Override
        public String getColumnName(int column) {
            return this.names[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            if (column == 0) return this.statistics[row];
            Summary summary = column <= 3 ? this.total : this.direct;
            if (summary == null || summary.numRows() == 0) return "";

            Stat stat = switch (row) {
                case 0 -> summary.hausdorff();
                case 1 -> summary.under();
                case 2 -> summary.over();
                default -> summary.intervalScore();
            };

            return switch ((column - 1) % 3) {
                case 0 -> format(stat.mean());
                case 1 -> format(stat.median());
                default -> format(stat.max());
            };
        }
    }
}
