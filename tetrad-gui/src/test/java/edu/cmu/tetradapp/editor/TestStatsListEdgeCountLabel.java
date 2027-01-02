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

import edu.cmu.tetrad.algcomparison.CompareTwoGraphs;
import edu.cmu.tetrad.algcomparison.statistic.NumberOfEdgesTrue;
import edu.cmu.tetrad.algcomparison.statistic.Statistic;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphNode;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.NodeType;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/**
 * Pins the rule, added 2027-1-1, that the Stats List row counting the edges of the true graph says which graph was
 * counted: the true graph, the true CPDAG, or the true PAG, following "Compare To...". The count was always of the
 * comparison graph; the description used to say "True Graph" for all three.
 */
public class TestStatsListEdgeCountLabel {

    /**
     * X1 &lt;- L -&gt; X2, X1 -&gt; X3, X2 -&gt; X3, with L latent: four edges in the DAG and in its CPDAG, three
     * in its PAG over X1, X2, X3.
     */
    private static Graph dagWithLatent() {
        Node l = new GraphNode("L");
        l.setNodeType(NodeType.LATENT);
        Node x1 = new GraphNode("X1");
        Node x2 = new GraphNode("X2");
        Node x3 = new GraphNode("X3");

        Graph dag = new EdgeListGraph(List.of(l, x1, x2, x3));
        dag.addDirectedEdge(l, x1);
        dag.addDirectedEdge(l, x2);
        dag.addDirectedEdge(x1, x3);
        dag.addDirectedEdge(x2, x3);
        return dag;
    }

    private static Statistic edgesTrue(List<Statistic> statistics) {
        for (Statistic statistic : statistics) {
            if ("EdgesT".equals(statistic.getAbbreviation())) {
                return statistic;
            }
        }

        throw new AssertionError("EdgesT is not among the default statistics.");
    }

    @Test
    public void rowNamesTheGraphComparedToAndCountsItsEdges() {
        Graph dag = dagWithLatent();
        String[] types = {"Truth", "CPDAG", "PAG"};
        String[] descriptions = {"Number of Edges in the True Graph", "Number of Edges in the True CPDAG",
                "Number of Edges in the True PAG"};
        double[] counts = {4, 4, 3};

        for (int i = 0; i < types.length; i++) {
            Parameters params = new Parameters();
            params.set("graphComparisonType", types[i]);
            params.set(Params.EXCLUDE_SELECTION_BIAS, true);
            Graph comparison = GraphUtils.getComparisonGraph(dag, params);

            List<Statistic> statistics = StatsListEditor.namingComparisonGraph(
                    CompareTwoGraphs.defaultStatistics(), types[i]);
            Statistic edgesTrue = edgesTrue(statistics);

            assertEquals(types[i], descriptions[i], edgesTrue.getDescription());
            assertEquals(types[i], counts[i],
                    edgesTrue.getValue(dag, comparison, comparison, null, new Parameters()), 0.0);

            // The table the editor shows carries the same description and count.
            String table = CompareTwoGraphs.getStatsListTable(dag, comparison, comparison, null, -1, statistics);
            String row = "\\s*EdgesT\\s+" + (int) counts[i] + "\\s+" + descriptions[i] + "\\s*";
            assertTrue(types[i] + "\n" + table, table.lines().anyMatch(line -> line.matches(row)));
        }
    }

    @Test
    public void onlyTheDescriptionChanges() {
        List<Statistic> defaults = CompareTwoGraphs.defaultStatistics();

        // Comparing to the truth, the statistics are handed back as they came.
        assertSame(defaults, StatsListEditor.namingComparisonGraph(defaults, "Truth"));

        for (String type : List.of("CPDAG", "PAG")) {
            List<Statistic> named = StatsListEditor.namingComparisonGraph(defaults, type);
            assertEquals(defaults.size(), named.size());

            for (int i = 0; i < defaults.size(); i++) {
                assertEquals(defaults.get(i).getAbbreviation(), named.get(i).getAbbreviation());

                if (defaults.get(i) instanceof NumberOfEdgesTrue) {
                    assertNotEquals(defaults.get(i).getDescription(), named.get(i).getDescription());
                } else {
                    assertSame(defaults.get(i), named.get(i));
                }
            }
        }
    }
}
