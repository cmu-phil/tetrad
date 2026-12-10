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

package edu.cmu.tetrad.test;

import edu.cmu.tetrad.algcomparison.statistic.ImpliesLegalMag;
import edu.cmu.tetrad.algcomparison.statistic.Maximal;
import edu.cmu.tetrad.algcomparison.statistic.MaximalityCondition;
import edu.cmu.tetrad.algcomparison.statistic.NumCompatibleEdges;
import edu.cmu.tetrad.algcomparison.statistic.NumCompatibleVisibleNonancestors;
import edu.cmu.tetrad.algcomparison.statistic.NumCorrectVisibleEdges;
import edu.cmu.tetrad.algcomparison.statistic.NumDefinitelyDirected;
import edu.cmu.tetrad.algcomparison.statistic.NumDefinitelyNotDirectedPaths;
import edu.cmu.tetrad.algcomparison.statistic.NumDirectedPathsEst;
import edu.cmu.tetrad.algcomparison.statistic.NumPotentiallyDirected;
import edu.cmu.tetrad.algcomparison.statistic.NumVisibleEdges;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphNode;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Checks corrections made to several PAG and MAG statistics in December 2026: a statistic that threw where it should
 * have returned 0, two that read an edge mark nobody had computed, one that checked the wrong graph, one that counted
 * edges the truth lacks, and several that misreported whether they need a true graph.
 */
public class TestPagMagStatisticCorrections {

    private final Parameters parameters = new Parameters();

    /**
     * W --&gt; X &lt;-- V, X --&gt; Y. The true PAG is W o-&gt; X &lt;-o V, X --&gt; Y, and X --&gt; Y is visible.
     */
    private static Graph colliderWithChild(boolean yIsChildOfX) {
        Node w = new GraphNode("W");
        Node v = new GraphNode("V");
        Node x = new GraphNode("X");
        Node y = new GraphNode("Y");

        Graph dag = new EdgeListGraph(List.of(w, v, x, y));
        dag.addDirectedEdge(w, x);
        dag.addDirectedEdge(v, x);

        if (yIsChildOfX) {
            dag.addDirectedEdge(x, y);
        }

        return dag;
    }

    /**
     * Returns a copy of the graph whose edges carry no marks, as a search would hand it over.
     */
    private static Graph unmarked(Graph graph) {
        Graph copy = new EdgeListGraph(graph);

        for (Edge edge : copy.getEdges()) {
            edge.getProperties().clear();
        }

        return copy;
    }

    /**
     * X &lt;-&gt; A &lt;-&gt; B &lt;-&gt; Y with A --&gt; Y and B --&gt; X is ancestral but not maximal: X and Y are not
     * adjacent, yet the path through A and B is an inducing path. The statistic used to throw here.
     */
    @Test
    public void maximalReturnsZeroForANonMaximalGraph() {
        Node x = new GraphNode("X");
        Node a = new GraphNode("A");
        Node b = new GraphNode("B");
        Node y = new GraphNode("Y");

        Graph graph = new EdgeListGraph(List.of(x, a, b, y));
        graph.addBidirectedEdge(x, a);
        graph.addBidirectedEdge(a, b);
        graph.addBidirectedEdge(b, y);
        graph.addDirectedEdge(a, y);
        graph.addDirectedEdge(b, x);

        assertFalse(graph.paths().isMaximal());
        assertEquals(0.0, new Maximal().getValue(null, null, graph, null, parameters), 0.0);

        Graph pag = GraphTransforms.dagToPag(colliderWithChild(true), true);
        assertEquals(1.0, new Maximal().getValue(null, null, pag, null, parameters), 0.0);
    }

    /**
     * The two statistics that read the visible mark give the same answer whether or not another statistic has marked
     * up the graph first.
     */
    @Test
    public void visibleStatisticsComputeTheirOwnMarkup() {
        Graph dag = colliderWithChild(true);
        Graph pag = GraphTransforms.dagToPag(dag, true);

        // The one directed edge, X --> Y, is visible and has no latent common parent.
        assertEquals(1.0, new NumCorrectVisibleEdges().getValue(dag, pag, unmarked(pag), null, parameters), 0.0);

        // Same estimated graph, but in the truth Y is not a child of X and not adjacent to it. The estimated
        // X --> Y is visible and X is not an ancestor of Y. The compatibility filter passes an edge the true PAG
        // lacks, so the edge is counted.
        Graph dagWithoutEdge = colliderWithChild(false);
        Graph truePag = GraphTransforms.dagToPag(dagWithoutEdge, true);
        assertEquals(1.0, new NumCompatibleVisibleNonancestors().getValue(dagWithoutEdge, truePag,
                GraphUtils.replaceNodes(unmarked(pag), truePag.getNodes()), null, parameters), 0.0);

        // And the same answers after another statistic has marked up the graph.
        Graph marked = unmarked(pag);
        assertEquals(1.0, new NumVisibleEdges().getValue(dag, pag, marked, null, parameters), 0.0);
        assertEquals(1.0, new NumCorrectVisibleEdges().getValue(dag, pag, marked, null, parameters), 0.0);
    }

    /**
     * The legal-MAG statistic checks the MAG implied by the estimated PAG, so a true PAG scores 1 even though it has
     * circle endpoints. It used to check the PAG itself and score 0 whenever there was a circle.
     */
    @Test
    public void legalMagChecksTheImpliedMag() {
        RandomUtil.getInstance().setSeed(20261210L);

        for (int i = 0; i < 25; i++) {
            Graph dag = RandomGraph.randomGraph(10, 3, 18, 100, 100, 100, false);
            Graph pag = new EdgeListGraph(GraphTransforms.dagToPag(dag, true));

            assertEquals("True PAG should imply a legal MAG:\n" + pag, 1.0,
                    new ImpliesLegalMag().getValue(dag, pag, pag, null, parameters), 0.0);
            assertEquals(1.0, new MaximalityCondition().getValue(dag, pag, pag, null, parameters), 0.0);
        }
    }

    /**
     * An estimated edge that the true PAG lacks is not counted as compatible with it.
     */
    @Test
    public void compatibleEdgesAreEdgesOfTheTruePag() {
        Graph dagWithoutEdge = colliderWithChild(false);
        Graph truePag = GraphTransforms.dagToPag(dagWithoutEdge, true);

        // The estimated graph is put on the true graph's node objects, as the comparison tools do.
        Graph est = GraphUtils.replaceNodes(unmarked(GraphTransforms.dagToPag(colliderWithChild(true), true)),
                truePag.getNodes());

        assertEquals(3, est.getNumEdges());
        assertEquals(2.0, new NumCompatibleEdges().getValue(dagWithoutEdge, truePag, est, null, parameters), 0.0);
        assertEquals(2.0, new NumCompatibleEdges().getValue(dagWithoutEdge, truePag, unmarked(truePag), null,
                parameters), 0.0);
    }

    /**
     * Statistics of the estimated graph alone say so and work with no true graph, as for empirical data. Statistics
     * that read the true graph say that they do.
     */
    @Test
    public void usesTruthMatchesWhatIsRead() {
        Graph pag = new EdgeListGraph(GraphTransforms.dagToPag(colliderWithChild(true), true));

        assertFalse(new Maximal().usesTruth());
        assertFalse(new MaximalityCondition().usesTruth());
        assertFalse(new ImpliesLegalMag().usesTruth());
        assertFalse(new NumDirectedPathsEst().usesTruth());

        assertEquals(1.0, new MaximalityCondition().getValue(null, null, pag, null, parameters), 0.0);
        assertEquals(1.0, new ImpliesLegalMag().getValue(null, null, pag, null, parameters), 0.0);

        // Directed paths in the estimated PAG: X to Y only.
        assertEquals(1.0, new NumDirectedPathsEst().getValue(null, null, pag, null, parameters), 0.0);

        assertTrue(new NumDefinitelyDirected().usesTruth());
        assertTrue(new NumPotentiallyDirected().usesTruth());
        assertTrue(new NumDefinitelyNotDirectedPaths().usesTruth());
    }
}
