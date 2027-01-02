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

package edu.cmu.tetradapp.editor;

import edu.cmu.tetradapp.ThemeUtils;

import edu.cmu.tetrad.algcomparison.CompareTwoGraphs;
import edu.cmu.tetrad.algcomparison.statistic.NumberEdgesTrue;
import edu.cmu.tetrad.algcomparison.statistic.NumberOfEdgesTrue;
import edu.cmu.tetrad.algcomparison.statistic.Statistic;
import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.TetradLogger;
import edu.cmu.tetradapp.model.GraphComparisonUtils;
import edu.cmu.tetradapp.model.TabularComparison;
import edu.cmu.tetradapp.util.WatchedProcess;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.Serial;
import java.util.ArrayList;
import java.util.List;

import static edu.cmu.tetrad.graph.GraphUtils.getComparisonGraph;

/**
 * The StatsListEditor class is a JPanel that displays statistics for a tabular comparison.
 */
public class StatsListEditor extends JPanel {

    @Serial
    private static final long serialVersionUID = 8455624852328328919L;

    /**
     * The comparison being edited.
     */
    private final TabularComparison comparison;

    /**
     * The parameters for the comparison.
     */
    private final Parameters params;

    /**
     * The data model for the comparison.
     */
    private final DataModel dataModel;

    /**
     * The target graph for the comparison.
     */
    private final Graph targetGraph;

    /**
     * The reference graph for the comparison.
     */
    private Graph referenceGraph;

    /**
     * The text area for the table.
     */
    private JTextArea area;

    /**
     * The "Compare To..." menu and its items.
     */
    private JMenu compareMenu;
    private JMenuItem truthItem;
    private JMenuItem cpdagItem;
    private JMenuItem pagItem;

    /**
     * <p>Constructor for StatsListEditor.</p>
     *
     * @param comparison a {@link edu.cmu.tetradapp.model.TabularComparison} object
     */
    public StatsListEditor(TabularComparison comparison) {
        this.comparison = comparison;
        this.params = comparison.getParams();
        this.targetGraph = comparison.getTargetGraph();
        this.referenceGraph = comparison.getReferenceGraph();
        this.dataModel = comparison.getDataModel();

        // For a comparison just made, choose "Compare to Truth/CPDAG/PAG" from the target graphs, so the user does
        // not have to remember to. Their endpoint marks usually settle it at once; where they do not, the display is
        // set up comparing to the truth, and the checks that remain are run in a process the user can stop.
        List<Graph> unsettled = new ArrayList<>();
        String type = null;

        if (comparison.isComparisonTypePending()) {
            comparison.setComparisonTypePending(false);
            type = GraphComparisonUtils.comparisonTypeFromMarks(comparison.getTargetGraphs(), unsettled);

            if (!unsettled.isEmpty() && !GraphComparisonUtils.TRUTH.equals(type)) {
                this.params.set("graphComparisonType", GraphComparisonUtils.TRUTH);
            } else if (type != null) {
                unsettled.clear();
                this.params.set("graphComparisonType", type);
                TetradLogger.getInstance().log("Comparing to " + type + ", going by the edges of the target graph"
                                               + (comparison.getTargetGraphs().size() > 1 ? "s." : "."));
            }
        }

        setup();
        recalculate(type, unsettled);
    }

    /**
     * Works out the comparison graph and the table and puts the table on display. Converting the true graph to its
     * PAG can take minutes for a large graph, and some statistics are slow as well, so none of this is done on the
     * event dispatch thread: it is done in a watched process, which the user can stop. If it is stopped, the display
     * says so, and the user can pick an item from the "Compare To..." menu to try again.
     * <p>
     * For a comparison just made, this first finishes choosing the type of graph to compare to for target graphs
     * whose endpoint marks do not settle it (graphs with directed and bidirected edges only), by checking whether
     * they are legal CPDAGs or PAGs. If the check finds them to be neither, the comparison is to the truth.
     * <p>
     * Must be called on the event dispatch thread.
     *
     * @param type      the choice so far, from the endpoint marks of the other target graphs; may be null.
     * @param unsettled the target graphs still to check; empty if the type of comparison is settled.
     */
    private void recalculate(String type, List<Graph> unsettled) {
        this.area.setText("Calculating...");

        try {
            new WatchedProcess() {
                @Override
                public void watch() throws InterruptedException {
                    calculate(type, unsettled, this::isInterrupted);
                }
            };
        } catch (RuntimeException e) {

            // There is no Tetrad frame for the stop dialog to go on (a test, say); calculate here instead.
            try {
                calculate(type, unsettled, () -> false);
            } catch (InterruptedException e1) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * The work of {@link #recalculate(String, List)}; may be run off the event dispatch thread.
     *
     * @param stopped says whether the user has asked for the calculation to stop.
     * @throws InterruptedException if the calculation was stopped; the display then says so.
     */
    private void calculate(String type, List<Graph> unsettled, java.util.function.BooleanSupplier stopped)
            throws InterruptedException {
        try {
            if (!unsettled.isEmpty()) {
                String choice = GraphComparisonUtils.comparisonTypeFromChecks(type, unsettled);
                checkStopped(stopped);

                if (choice != null && !GraphComparisonUtils.TRUTH.equals(choice)) {
                    TetradLogger.getInstance().log("Comparing to " + choice + ", the target graph"
                                                   + (this.comparison.getTargetGraphs().size() > 1 ? "s" : "")
                                                   + " having been checked.");
                    this.params.set("graphComparisonType", choice);
                    onEdt(() -> markComparisonType(choice));
                }
            }

            // The PAG conversion does not throw when its thread is interrupted; it returns early with a graph that
            // is not the PAG. So the check afterward is what keeps a wrong comparison graph off the display.
            Graph reference = getComparisonGraph(this.comparison.getReferenceGraph(), this.params);
            String comparisonType = this.params.getString("graphComparisonType");
            checkStopped(stopped);

            String text = tableTextWithHeader(reference, comparisonType);
            checkStopped(stopped);

            onEdt(() -> {
                this.referenceGraph = reference;
                this.area.setText(text);
                this.area.setCaretPosition(0);
                this.area.repaint();
            });
        } catch (InterruptedException e) {
            showStopped();
            throw e;
        } catch (RuntimeException e) {
            if (stopped.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                showStopped();
                throw new InterruptedException();
            }

            onEdt(() -> this.area.setText("The table could not be calculated: " + e.getMessage()));
            throw e;
        }
    }

    private static void checkStopped(java.util.function.BooleanSupplier stopped) throws InterruptedException {
        if (stopped.getAsBoolean() || Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }

    private void showStopped() {
        onEdt(() -> this.area.setText("Calculation stopped.\n\nChoose an item from the \"Compare To...\" menu to "
                                      + "calculate the table again.\nComparing to the truth does not need the PAG or "
                                      + "CPDAG of the true graph."));
    }

    private static void onEdt(Runnable runnable) {
        if (SwingUtilities.isEventDispatchThread()) {
            runnable.run();
        } else {
            SwingUtilities.invokeLater(runnable);
        }
    }

    /**
     * Sets the type of graph to compare to, marks it in the "Compare To..." menu, and redoes the table. Must be
     * called on the event dispatch thread.
     *
     * @param type "Truth", "CPDAG", or "PAG".
     */
    private void compareTo(String type) {
        this.params.set("graphComparisonType", type);
        this.comparison.setComparisonTypePending(false);
        markComparisonType(type);
        recalculate(type, new ArrayList<>());
    }

    /**
     * Marks the type of graph compared to in the "Compare To..." menu. Must be called on the event dispatch thread.
     */
    private void markComparisonType(String type) {
        switch (type) {
            case GraphComparisonUtils.CPDAG -> {
                this.compareMenu.setText("Compare to CPDAG...");
                this.compareMenu.setBackground(Color.YELLOW);
                this.cpdagItem.setSelected(true);
            }
            case GraphComparisonUtils.PAG -> {
                this.compareMenu.setText("Compare to PAG...");
                this.compareMenu.setBackground(Color.GREEN.brighter().brighter());
                this.pagItem.setSelected(true);
            }
            default -> {
                this.compareMenu.setText("Compare to Truth...");
                this.compareMenu.setBackground(Color.WHITE);
                this.truthItem.setSelected(true);
            }
        }
    }

    private void setup() {
        JMenuBar menubar = menubar();
        show(menubar);
    }

    private void show(JMenuBar menubar) {
        setLayout(new BorderLayout());
        add(menubar, BorderLayout.NORTH);
        add(getTableDisplay(), BorderLayout.CENTER);
        revalidate();
        repaint();
    }

    private JComponent getTableDisplay() {
        this.area = new JTextArea();
        this.area.setText("Calculating...");

        this.area.setBorder(new EmptyBorder(5, 5, 5, 5));

        this.area.setFont(ThemeUtils.monospaced(14, Font.BOLD));
//        this.area.setPreferredSize(new Dimension(1200, 1800));

        JScrollPane pane = new JScrollPane(this.area);
        pane.setPreferredSize(new Dimension(700, 700));

        Box b = Box.createVerticalBox();
        b.add(pane);

        return b;
    }

    /**
     * Returns the given statistics with the rows that count the edges of the true graph described by the graph
     * actually counted. Those statistics (EdgesT, #EdgesTrue) count the edges of the comparison graph, so under
     * "Compare to CPDAG" or "Compare to PAG" the count is already of the true CPDAG or the true PAG; but their fixed
     * description, "Number of Edges in the True Graph", reads as the true DAG whatever is being compared to. Only
     * the description shown changes: the statistic, its abbreviation (by which a choice of statistics is stored),
     * and its value are as before.
     *
     * @param statistics     the statistics to show.
     * @param comparisonType "Truth", "CPDAG", or "PAG".
     * @return the statistics, in the same order.
     */
    static List<Statistic> namingComparisonGraph(List<Statistic> statistics, String comparisonType) {
        String graph;

        if (GraphComparisonUtils.CPDAG.equals(comparisonType)) {
            graph = "True CPDAG";
        } else if (GraphComparisonUtils.PAG.equals(comparisonType)) {
            graph = "True PAG";
        } else {
            return statistics;
        }

        List<Statistic> named = new ArrayList<>(statistics.size());

        for (Statistic statistic : statistics) {
            boolean countsTrueEdges = statistic instanceof NumberOfEdgesTrue || statistic instanceof NumberEdgesTrue;
            named.add(countsTrueEdges ? new Redescribed(statistic, "Number of Edges in the " + graph) : statistic);
        }

        return named;
    }

    @NotNull
    private String tableTextWithHeader(Graph referenceGraph, String comparisonType) {
        java.util.List<Graph> targetGraphs = this.comparison.getTargetGraphs();
        java.util.List<String> targetNames = this.comparison.getTargetNames();

        if (targetGraphs.isEmpty()) {
            return "True graph from " + this.comparison.getReferenceName()
                   + "\n\nNo target graphs to compare to it.";
        }

        // Null means no choice stored (e.g., old sessions): the default statistics.
        java.util.List<Statistic> chosen = StatsListStatisticsChooser.selected(this.params);
        java.util.List<Statistic> statistics = namingComparisonGraph(
                chosen == null ? CompareTwoGraphs.defaultStatistics() : chosen, comparisonType);

        // The reference graph as wired in (normally the true DAG, with latents) goes down as the true DAG; the
        // graph it was converted to under "Compare to..." goes down as the comparison graph. Statistics about
        // ancestry or latent confounding use the former, adjacency and endpoint statistics the latter.
        Graph trueDag = this.comparison.getReferenceGraph();

        if (targetGraphs.size() == 1) {
            String table = CompareTwoGraphs.getStatsListTable(trueDag, referenceGraph, targetGraphs.getFirst(),
                    this.dataModel, this.comparison.getElapsedTime(), statistics);
            return "True graph from " + this.comparison.getReferenceName() + "\nTarget graph from "
                   + targetNames.getFirst() + "\n\n" + table;
        }

        String table = CompareTwoGraphs.getStatsListTable(trueDag, referenceGraph, targetGraphs, targetNames,
                this.dataModel, this.comparison.getElapsedTimes(), statistics);
        return "True graph from " + this.comparison.getReferenceName() + "\nTarget graphs from "
               + String.join(", ", targetNames) + "\n\n" + table;
    }

    @NotNull
    private JMenuBar menubar() {
        JMenuBar menubar = new JMenuBar();
        JMenu menu = new JMenu("Compare To...");
        JMenuItem graph = new JCheckBoxMenuItem("Truth");
        graph.setBackground(Color.WHITE);
        JMenuItem cpdag = new JCheckBoxMenuItem("CPDAG");
        cpdag.setBackground(Color.YELLOW);
        JMenuItem pag = new JCheckBoxMenuItem("PAG");
        pag.setBackground(Color.GREEN.brighter().brighter());

        ButtonGroup group = new ButtonGroup();
        group.add(graph);
        group.add(cpdag);
        group.add(pag);

        menu.add(graph);
        menu.add(cpdag);
        menu.add(pag);

        menubar.add(menu);

        this.compareMenu = menu;
        this.truthItem = graph;
        this.cpdagItem = cpdag;
        this.pagItem = pag;

        JMenu statisticsMenu = new JMenu("Statistics");
        JMenuItem chooseStatistics = new JMenuItem("Choose Statistics...");
        statisticsMenu.add(chooseStatistics);
        menubar.add(statisticsMenu);

        chooseStatistics.addActionListener(e -> {
            if (StatsListStatisticsChooser.show(this, this.params)) {
                recalculate(this.params.getString("graphComparisonType"), new ArrayList<>());
            }
        });

        switch (this.params.getString("graphComparisonType")) {
            case "CPDAG":
                menu.setText("Compare to CPDAG...");
                cpdag.setSelected(true);
                break;
            case "PAG":
                menu.setText("Compare to PAG...");
                pag.setSelected(true);
                break;
            default:
                menu.setText("Compare to Truth...");
                graph.setSelected(true);
                break;
        }

        graph.addActionListener(e -> compareTo(GraphComparisonUtils.TRUTH));
        cpdag.addActionListener(e -> compareTo(GraphComparisonUtils.CPDAG));
        pag.addActionListener(e -> compareTo(GraphComparisonUtils.PAG));

        return menubar;
    }

    /**
     * A statistic shown under another description; see {@link #namingComparisonGraph(List, String)}. Made for one
     * table and never stored.
     */
    private static final class Redescribed implements Statistic {
        @Serial
        private static final long serialVersionUID = 23L;

        private final Statistic statistic;
        private final String description;

        private Redescribed(Statistic statistic, String description) {
            this.statistic = statistic;
            this.description = description;
        }

        @Override
        public String getAbbreviation() {
            return this.statistic.getAbbreviation();
        }

        @Override
        public String getDescription() {
            return this.description;
        }

        @Override
        public double getValue(Graph trueDag, Graph trueGraph, Graph estGraph, DataModel dataModel,
                               Parameters parameters) {
            return this.statistic.getValue(trueDag, trueGraph, estGraph, dataModel, parameters);
        }

        @Override
        public double getNormValue(double value) {
            return this.statistic.getNormValue(value);
        }

        @Override
        public boolean usesTruth() {
            return this.statistic.usesTruth();
        }
    }
}
