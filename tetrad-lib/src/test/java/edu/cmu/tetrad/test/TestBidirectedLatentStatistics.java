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

import edu.cmu.tetrad.algcomparison.statistic.BidirectedLatentExistsLatentCommonCause;
import edu.cmu.tetrad.algcomparison.statistic.LatentCommonAncestorTruePositiveBidirected;
import edu.cmu.tetrad.algcomparison.statistic.NumBidirectedBothNonancestorAncestor;
import edu.cmu.tetrad.algcomparison.statistic.NumCorrectBidirected;
import edu.cmu.tetrad.algcomparison.statistic.NumLatentCommonAncestorBidirected;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Edges;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphNode;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.NodeType;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pins down what a bidirected edge of the true MAG or PAG says about the true DAG, and which of the bidirected-edge
 * statistics are expected to count every bidirected edge when the estimated graph is correct.
 *
 * <p>A bidirected edge X &lt;-&gt; Y (no selection bias) says that neither of X and Y is an ancestor of the other and
 * that no measured set separates them. It follows that the DAG has a trek between X and Y whose source is latent. It
 * does not follow that X and Y have a latent common parent, nor even that some trek between them has only latent
 * nodes in its interior.
 */
public class TestBidirectedLatentStatistics {

    /**
     * X &lt;- L1 -&gt; A &lt;- L2 -&gt; Y, A -&gt; Y, with L1 and L2 latent. The true MAG is X &lt;-&gt; A, A -&gt; Y,
     * X &lt;-&gt; Y. The edge X &lt;-&gt; Y has no direct latent common parent; its latent-source trek is X &lt;- L1
     * -&gt; A -&gt; Y, through the measured node A.
     */
    @Test
    public void bidirectedEdgeWithoutDirectLatentCommonParent() {
        Node x = new GraphNode("X");
        Node a = new GraphNode("A");
        Node y = new GraphNode("Y");
        Node l1 = new GraphNode("L1");
        Node l2 = new GraphNode("L2");
        l1.setNodeType(NodeType.LATENT);
        l2.setNodeType(NodeType.LATENT);

        Graph dag = new EdgeListGraph();
        dag.addNode(x);
        dag.addNode(a);
        dag.addNode(y);
        dag.addNode(l1);
        dag.addNode(l2);
        dag.addDirectedEdge(l1, x);
        dag.addDirectedEdge(l1, a);
        dag.addDirectedEdge(l2, a);
        dag.addDirectedEdge(l2, y);
        dag.addDirectedEdge(a, y);

        Graph mag = GraphTransforms.dagToMag(dag);

        Edge xy = mag.getEdge(mag.getNode("X"), mag.getNode("Y"));
        assertTrue("X <-> Y should be in the true MAG", xy != null && Edges.isBidirectedEdge(xy));
        Edge xa = mag.getEdge(mag.getNode("X"), mag.getNode("A"));
        assertTrue("X <-> A should be in the true MAG", xa != null && Edges.isBidirectedEdge(xa));

        Edge dagXy = Edges.bidirectedEdge(x, y);
        assertFalse(GraphUtils.bidirectedExistsLatentConfounder(dagXy, dag));
        assertTrue(GraphUtils.bidirectedExistsLatentCommonCause(dagXy, dag));

        Parameters parameters = new Parameters();

        // Two bidirected edges; only X <-> A has a direct latent common parent.
        assertEquals(1.0, new NumCorrectBidirected().getValue(dag, mag, mag, null, parameters), 0.0);

        // The three that must count every bidirected edge of a correct graph.
        assertEquals(2.0, new NumLatentCommonAncestorBidirected().getValue(dag, mag, mag, null, parameters), 0.0);
        assertEquals(2.0, new NumBidirectedBothNonancestorAncestor().getValue(dag, mag, mag, null, parameters), 0.0);
        assertEquals(1.0, new BidirectedLatentExistsLatentCommonCause().getValue(dag, mag, mag, null, parameters), 0.0);
    }

    /**
     * L -&gt; M -&gt; X, M -&gt; Y, with L latent and M measured. L is a latent ancestor of both X and Y, but the only
     * trek between X and Y has the measured source M, so there is no latent confounding and M separates X from Y. An
     * estimated X &lt;-&gt; Y is wrong here, and the latent-source trek count must not credit it; the weaker
     * latent-common-ancestor count does.
     */
    @Test
    public void latentAncestorThroughMeasuredForkIsNotLatentConfounding() {
        Node x = new GraphNode("X");
        Node y = new GraphNode("Y");
        Node m = new GraphNode("M");
        Node l = new GraphNode("L");
        l.setNodeType(NodeType.LATENT);

        Graph dag = new EdgeListGraph();
        dag.addNode(x);
        dag.addNode(y);
        dag.addNode(m);
        dag.addNode(l);
        dag.addDirectedEdge(l, m);
        dag.addDirectedEdge(m, x);
        dag.addDirectedEdge(m, y);

        Graph mag = GraphTransforms.dagToMag(dag);
        assertFalse("X and Y should not be adjacent in the true MAG",
                mag.isAdjacentTo(mag.getNode("X"), mag.getNode("Y")));

        Graph est = new EdgeListGraph(mag.getNodes());
        est.addBidirectedEdge(est.getNode("X"), est.getNode("Y"));

        Parameters parameters = new Parameters();

        assertEquals(0.0, new NumLatentCommonAncestorBidirected().getValue(dag, mag, est, null, parameters), 0.0);
        assertEquals(1.0, new LatentCommonAncestorTruePositiveBidirected().getValue(dag, mag,
                GraphUtils.replaceNodes(est, dag.getNodes()), null, parameters), 0.0);
    }

    /**
     * Over random DAGs with latents, every bidirected edge of the true PAG has a trek with a latent source in the DAG,
     * and neither endpoint is an ancestor of the other; some have no direct latent common parent.
     */
    @Test
    public void bidirectedEdgesOfTruePagHaveLatentSourceTrek() {
        RandomUtil.getInstance().setSeed(20261210L);

        int bidirected = 0;
        int withoutDirectLatentParent = 0;

        for (int i = 0; i < 300; i++) {
            Graph dag = RandomGraph.randomGraph(8, 2, 13, 100, 100, 100, false);
            Graph pag = GraphTransforms.dagToPag(dag, true);

            for (Edge e : pag.getEdges()) {
                if (!Edges.isBidirectedEdge(e)) continue;

                Node x = dag.getNode(e.getNode1().getName());
                Node y = dag.getNode(e.getNode2().getName());
                Edge edge = Edges.bidirectedEdge(x, y);

                bidirected++;
                assertTrue("No latent-source trek for " + e + " in\n" + dag,
                        GraphUtils.bidirectedExistsLatentCommonCause(edge, dag));
                assertFalse(dag.paths().isAncestorOf(x, y));
                assertFalse(dag.paths().isAncestorOf(y, x));

                if (!GraphUtils.bidirectedExistsLatentConfounder(edge, dag)) {
                    withoutDirectLatentParent++;
                }
            }
        }

        assertTrue("Expected bidirected edges in the sample", bidirected > 0);
        assertTrue("Expected some bidirected edges with no direct latent common parent",
                withoutDirectLatentParent > 0);
    }
}
