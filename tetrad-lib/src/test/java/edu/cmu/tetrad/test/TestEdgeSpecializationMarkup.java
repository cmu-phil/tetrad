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

import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Checks that marking up a graph with PAG edge specializations changes only the properties of its edges: the graph
 * keeps its nodes and edges, and its listeners hear nothing. A workbench showing the graph answers every edge event
 * by saving a copy of the whole graph for Undo, so events sent while marking up made reopening a search box on a
 * large PAG very slow.
 *
 * @author Claude
 */
public class TestEdgeSpecializationMarkup {

    @Test
    public void testMarkupLeavesGraphAlone() {
        RandomUtil.getInstance().setSeed(4829103L);

        for (int rep = 0; rep < 10; rep++) {
            Graph dag = RandomGraph.randomGraph(20, 3, 40, 100, 100, 100, false);
            Graph pag = GraphTransforms.dagToPag(dag, false);

            List<Node> nodes = new ArrayList<>(pag.getNodes());
            Set<Edge> edges = new HashSet<>(pag.getEdges());
            int[] events = {0};
            pag.addPropertyChangeListener(evt -> events[0]++);

            GraphUtils.addEdgeSpecializationMarkup(pag);

            assertEquals("Marking up a graph should send no events to its listeners.", 0, events[0]);
            assertEquals(nodes, pag.getNodes());
            assertEquals(edges, pag.getEdges());

            for (Edge edge : pag.getEdges()) {
                List<Edge.Property> properties = edge.getProperties();

                if (Edges.isDirectedEdge(edge)) {
                    assertEquals(2, properties.size());
                    assertTrue(properties.contains(Edge.Property.dd) != properties.contains(Edge.Property.pd));
                    assertTrue(properties.contains(Edge.Property.nl) != properties.contains(Edge.Property.pl));
                } else {
                    assertTrue(properties.isEmpty());
                }
            }
        }
    }

    /**
     * X --&gt; Y with a second route X --&gt; M --&gt; Y. The edge X --&gt; Y is only possibly direct, since X may reach
     * Y through M alone; the other two edges have no second route and are definitely direct.
     */
    @Test
    public void testDefinitelyDirectMeansNoOtherRoute() {
        Node x = new GraphNode("X");
        Node m = new GraphNode("M");
        Node y = new GraphNode("Y");

        Graph graph = new EdgeListGraph(List.of(x, m, y));
        graph.addDirectedEdge(x, y);
        graph.addDirectedEdge(x, m);
        graph.addDirectedEdge(m, y);

        GraphUtils.addEdgeSpecializationMarkup(graph);

        assertTrue(graph.getEdge(x, y).getProperties().contains(Edge.Property.pd));
        assertTrue(graph.getEdge(x, m).getProperties().contains(Edge.Property.dd));
        assertTrue(graph.getEdge(m, y).getProperties().contains(Edge.Property.dd));
    }

    /**
     * In the true PAG of a DAG with latents, an edge X --&gt; Y marked definitely direct has a directed path from X to
     * Y in the DAG whose interior is all latent: X is a direct cause of Y relative to the measured variables. Some
     * edges marked possibly direct are not direct in that sense.
     */
    @Test
    public void testDefinitelyDirectEdgesOfTruePagAreDirect() {
        RandomUtil.getInstance().setSeed(20261210L);

        int definitelyDirect = 0;
        int possiblyDirectNotDirect = 0;

        for (int rep = 0; rep < 100; rep++) {
            Graph dag = RandomGraph.randomGraph(12, 3, 22, 100, 100, 100, false);
            Graph pag = GraphTransforms.dagToPag(dag, true);
            GraphUtils.addEdgeSpecializationMarkup(pag);

            for (Edge edge : pag.getEdges()) {
                if (!Edges.isDirectedEdge(edge)) continue;

                Node x = dag.getNode(Edges.getDirectedEdgeTail(edge).getName());
                Node y = dag.getNode(Edges.getDirectedEdgeHead(edge).getName());
                boolean direct = existsDirectedPathThroughLatentsOnly(dag, x, y);

                if (edge.getProperties().contains(Edge.Property.dd)) {
                    definitelyDirect++;
                    assertTrue(edge + " is marked definitely direct but is not direct in\n" + dag, direct);
                } else if (!direct) {
                    possiblyDirectNotDirect++;
                }
            }
        }

        assertTrue("Expected some definitely direct edges in the sample", definitelyDirect > 0);
        assertTrue("Expected some possibly direct edges that are not direct", possiblyDirectNotDirect > 0);
    }

    private static boolean existsDirectedPathThroughLatentsOnly(Graph dag, Node x, Node y) {
        List<Node> queue = new ArrayList<>(List.of(x));
        Set<Node> seen = new HashSet<>(queue);

        for (int i = 0; i < queue.size(); i++) {
            for (Node child : dag.getChildren(queue.get(i))) {
                if (child == y) return true;

                if (child.getNodeType() == NodeType.LATENT && seen.add(child)) {
                    queue.add(child);
                }
            }
        }

        return false;
    }
}
