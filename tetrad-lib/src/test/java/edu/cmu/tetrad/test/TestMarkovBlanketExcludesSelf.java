package edu.cmu.tetrad.test;

import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphNode;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.IndependenceFact;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.search.ConditioningSetType;
import edu.cmu.tetrad.search.MarkovCheck;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A node is never in its own Markov blanket, and so no implied independence fact of the Markov checker may
 * condition on one of the two variables it tests.
 *
 * <p>Before the fix, {@link GraphUtils#markovBlanket(Node, Graph)} followed a collider path back to its starting
 * node (x &lt;-&gt; b &lt;-&gt; ... with a second arrowhead into x) and added x to the blanket. The ordered local
 * Markov facts and the Markov blanket facts of the Markov checker are built on that method, so for graphs with
 * bidirected edges they included facts such as {@code X5 _||_ X9 | X4, X6, X8, X9, X12}. A test given such a fact
 * reports dependence, and the checker reported violations of Markov for graphs that are Markov, the true PAG
 * included.</p>
 */
public class TestMarkovBlanketExcludesSelf {

    @Test
    public void blanketOfNodeOnAColliderPathBackToItself() {
        Node x = new GraphNode("X");
        Node b = new GraphNode("B");
        Node d = new GraphNode("D");
        Node p = new GraphNode("P");

        Graph g = new EdgeListGraph(java.util.List.of(x, b, d, p));
        g.addBidirectedEdge(x, b);
        g.addDirectedEdge(d, b);
        g.addDirectedEdge(p, x);

        // The district of X is {X, B}; its parents are P and D.
        assertEquals(Set.of(b, d, p), GraphUtils.markovBlanket(x, g));
        assertEquals(Set.of(x, d, p), GraphUtils.markovBlanket(b, g));
    }

    @Test
    public void noImpliedFactConditionsOnItsOwnVariables() {
        ConditioningSetType[] types = {
                ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY,
                ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY_SINK_ELIMINATION,
                ConditioningSetType.MARKOV_BLANKET
        };

        int withBidirected = 0;

        for (long seed = 101; seed < 121; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraphRandomForwardEdges(18, 3, 20, 100, 100, 100, false, seed);
            Graph pag = GraphTransforms.dagToPag(dag, true);
            Graph mag = GraphTransforms.zhangMagFromPag(pag);

            if (mag.getEdges().stream().anyMatch(edu.cmu.tetrad.graph.Edges::isBidirectedEdge)) withBidirected++;

            for (Graph graph : new Graph[]{pag, mag}) {
                for (Node v : graph.getNodes()) {
                    assertFalse("Seed " + seed + ": " + v + " is in its own Markov blanket.",
                            GraphUtils.markovBlanket(v, graph).contains(v));
                }

                for (ConditioningSetType type : types) {
                    for (IndependenceFact fact : MarkovCheck.computeAllImpliedFacts(graph, type)) {
                        assertFalse("Seed " + seed + ", " + type + ": " + fact + " conditions on one of its own "
                                    + "variables.",
                                fact.getZ().contains(fact.getX()) || fact.getZ().contains(fact.getY()));
                    }
                }
            }
        }

        // The defect needs bidirected edges; make sure the random models exercised it.
        assertTrue("Too few models with bidirected edges: " + withBidirected, withBidirected >= 10);
    }
}
