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

        if (!unsettled.isEmpty()) {
            chooseComparisonTypeFromChecks(type, unsettled);
        }
    }

    /**
     * Finishes choosing the type of graph to compare to for target graphs whose endpoint marks do not settle it
     * (graphs with directed and bidirected edges only), by checking whether they are legal CPDAGs or PAGs. That can
     * take a while for a large graph, so it is done in a watched process; if the user stops it, or the check finds
     * the graphs to be neither, the comparison to the truth already on display stands.
     *
     * @param type      the choice so far, from the endpoint marks of the other target graphs; may be null.
     * @param unsettled the target graphs to check.
     */
    private void chooseComparisonTypeFromChecks(String type, List<Graph> unsettled) {
        try {
            new WatchedProcess() {
                @Override
                public void watch() throws InterruptedException {
                    String choice = GraphComparisonUtils.comparisonTypeFromChecks(type, unsettled);

                    if (isInterrupted() || choice == null || GraphComparisonUtils.TRUTH.equals(choice)) {
                        return;
                    }

                    TetradLogger.getInstance().log("Comparing to " + choice + ", the target graph"
                                                   + (comparison.getTargetGraphs().size() > 1 ? "s" : "")
                                                   + " having been checked.");
                    SwingUtilities.invokeLater(() -> compareTo(choice));
                }
            };
        } catch (RuntimeException e) {

            // There is no Tetrad frame for the dialog to go on; the comparison to the truth stands.
            TetradLogger.getInstance().log("Could not check the target graphs: " + e.getMessage());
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

        new WatchedProcess() {
            @Override
            public void watch() {
                SwingUtilities.invokeLater(() -> {
                    referenceGraph = getComparisonGraph(comparison.getReferenceGraph(), params);
                    area.setText(tableTextWithHeader());
                    area.moveCaretPosition(0);
                    area.setSelectionStart(0);
                    area.setSelectionEnd(0);
                    area.repaint();
                });
            }
        };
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
        this.area.setText(tableTextWithHeader());
        this.area.moveCaretPosition(0);
        this.area.setSelectionStart(0);
        this.area.setSelectionEnd(0);

        this.area.setBorder(new EmptyBorder(5, 5, 5, 5));

        this.area.setFont(ThemeUtils.monospaced(14, Font.BOLD));
//        this.area.setPreferredSize(new Dimension(1200, 1800));

        JScrollPane pane = new JScrollPane(this.area);
        pane.setPreferredSize(new Dimension(700, 700));

        Box b = Box.createVerticalBox();
        b.add(pane);

        return b;
    }

    @NotNull
    private String tableTextWithHeader() {
        java.util.List<Graph> targetGraphs = this.comparison.getTargetGraphs();
        java.util.List<String> targetNames = this.comparison.getTargetNames();

        if (targetGraphs.isEmpty()) {
            return "True graph from " + this.comparison.getReferenceName()
                   + "\n\nNo target graphs to compare to it.";
        }

        // Null means no choice stored (e.g., old sessions): use the default table methods and default statistics.
        java.util.List<Statistic> statistics = StatsListStatisticsChooser.selected(this.params);

        // The reference graph as wired in (normally the true DAG, with latents) goes down as the true DAG; the
        // graph it was converted to under "Compare to..." goes down as the comparison graph. Statistics about
        // ancestry or latent confounding use the former, adjacency and endpoint statistics the latter.
        Graph trueDag = this.comparison.getReferenceGraph();

        if (targetGraphs.size() == 1) {
            String table = statistics == null
                    ? CompareTwoGraphs.getStatsListTable(trueDag, this.referenceGraph, targetGraphs.getFirst(),
                    this.dataModel, this.comparison.getElapsedTime())
                    : CompareTwoGraphs.getStatsListTable(trueDag, this.referenceGraph, targetGraphs.getFirst(),
                    this.dataModel, this.comparison.getElapsedTime(), statistics);
            return "True graph from " + this.comparison.getReferenceName() + "\nTarget graph from "
                   + targetNames.getFirst() + "\n\n" + table;
        }

        String table = statistics == null
                ? CompareTwoGraphs.getStatsListTable(trueDag, this.referenceGraph, targetGraphs, targetNames,
                this.dataModel, this.comparison.getElapsedTimes())
                : CompareTwoGraphs.getStatsListTable(trueDag, this.referenceGraph, targetGraphs, targetNames,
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
                this.area.setText(tableTextWithHeader());
                this.area.setCaretPosition(0);
                this.area.repaint();
            }
        });

        this.referenceGraph = getComparisonGraph(this.comparison.getReferenceGraph(), this.params);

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
}

