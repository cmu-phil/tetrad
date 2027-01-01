package edu.cmu.tetradapp.model;

import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Edges;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphNode;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.search.utils.PagLegalityCheck;
import edu.cmu.tetrad.util.Parameters;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Tests the automatic choice of "Compare to Truth/CPDAG/PAG" for the graph comparison boxes: the choice made from
 * the endpoint marks of the target graphs, the checks made where the marks do not settle it, and the flag on
 * TabularComparison that says the choice is still to be made.
 *
 * @author Claude
 */
public class TestComparisonTypeChoice {

    private static String choose(Graph... targets) throws InterruptedException {
        List<Graph> unsettled = new ArrayList<>();
        String type = GraphComparisonUtils.comparisonTypeFromMarks(List.of(targets), unsettled);
        return GraphComparisonUtils.comparisonTypeFromChecks(type, unsettled);
    }

    private static String fromMarks(Graph target, List<Graph> unsettled) {
        return GraphComparisonUtils.comparisonTypeFromMarks(List.of(target), unsettled);
    }

    /**
     * The exact condition used for a graph with only directed edges to be a legal CPDAG.
     */
    private static boolean isDagEqualToItsCpdag(Graph graph) {
        return graph.paths().isLegalDag() && GraphTransforms.dagToCpdag(graph).equals(graph);
    }

    /**
     * Circles settle "PAG" and undirected edges settle "CPDAG" from the marks alone, whether or not the graph is a
     * legal PAG or CPDAG, as with search output from a finite sample.
     */
    @Test
    public void marksSettleGraphsWithCirclesOrUndirectedEdges() {
        List<Graph> unsettled = new ArrayList<>();

        Graph pag = GraphUtils.convert("Ao->C, Bo->C, C-->D");
        assertTrue(pag.paths().isLegalPag());
        assertEquals("PAG", fromMarks(pag, unsettled));

        // Not a legal PAG: C --> D should have been C o-> D or the circles oriented. Still to be compared to a PAG.
        Graph notQuitePag = GraphUtils.convert("Ao-oC, C-->D, D<->A");
        assertFalse(notQuitePag.paths().isLegalPag());
        assertEquals("PAG", fromMarks(notQuitePag, unsettled));

        Graph cpdag = GraphUtils.convert("A---B, B---C, A-->D, C-->D");
        assertTrue(cpdag.paths().isLegalCpdag());
        assertEquals("CPDAG", fromMarks(cpdag, unsettled));

        // Not a legal CPDAG: a bidirected edge, as PC leaves for a collider conflict. Still to be compared to a CPDAG.
        Graph notQuiteCpdag = GraphUtils.convert("A-->C, B<->C, C---D");
        assertFalse(notQuiteCpdag.paths().isLegalCpdag());
        assertEquals("CPDAG", fromMarks(notQuiteCpdag, unsettled));

        assertTrue(unsettled.isEmpty());
    }

    /**
     * A graph with no edges does not vote, and graphs with directed and bidirected edges only are left for the
     * checks.
     */
    @Test
    public void marksLeaveTheRestUnsettled() throws InterruptedException {
        List<Graph> unsettled = new ArrayList<>();

        Graph empty = GraphUtils.convert("A, B, C");
        assertNull(fromMarks(empty, unsettled));
        assertTrue(unsettled.isEmpty());
        assertNull(choose(empty));

        Graph dag = GraphUtils.convert("A-->B, B-->C");
        assertNull(fromMarks(dag, unsettled));
        assertEquals(1, unsettled.size());

        Graph mag = GraphUtils.convert("A<->B, B-->C");
        assertNull(fromMarks(mag, unsettled));
        assertEquals(2, unsettled.size());
    }

    @Test
    public void checksSettleDirectedGraphs() throws InterruptedException {

        // Every edge compelled: the CPDAG of itself.
        assertEquals("CPDAG", choose(GraphUtils.convert("A-->C, B-->C, C-->D")));

        // A chain is a DAG but not a CPDAG.
        assertEquals("Truth", choose(GraphUtils.convert("A-->B, B-->C")));

        // A two-cycle, as FASK may return.
        Graph cyclic = GraphUtils.convert("A-->B, C-->B");
        cyclic.addDirectedEdge(cyclic.getNode("B"), cyclic.getNode("A"));
        assertEquals("Truth", choose(cyclic));
    }

    @Test
    public void checksSettleGraphsWithBidirectedEdges() throws InterruptedException {

        // Four unshielded colliders; every mark is invariant, so this is a PAG with no circles.
        Graph square = GraphUtils.convert("A<->B, B<->C, C<->D, D<->A");
        assertTrue(square.paths().isLegalPag());
        assertEquals("PAG", choose(square));

        // A MAG that is not a PAG.
        assertEquals("Truth", choose(GraphUtils.convert("A<->B, B-->C")));
    }

    /**
     * With several targets, a unanimous vote stands, a graph with no edges does not vote, and a split vote is
     * "Truth".
     */
    @Test
    public void severalTargetsVote() throws InterruptedException {
        Graph pag = GraphUtils.convert("Ao->C, Bo->C, C-->D");
        Graph cpdag = GraphUtils.convert("A---B, B---C, A-->D, C-->D");
        Graph directedCpdag = GraphUtils.convert("A-->C, B-->C, C-->D");
        Graph chain = GraphUtils.convert("A-->B, B-->C");
        Graph square = GraphUtils.convert("A<->B, B<->C, C<->D, D<->A");
        Graph empty = GraphUtils.convert("A, B, C, D");

        assertEquals("PAG", choose(pag, pag));
        assertEquals("PAG", choose(pag, empty));
        assertEquals("PAG", choose(pag, square));
        assertEquals("CPDAG", choose(cpdag, directedCpdag, empty));
        assertEquals("Truth", choose(cpdag, pag));
        assertEquals("Truth", choose(cpdag, chain));
        assertEquals("Truth", choose(pag, directedCpdag));
        assertEquals("Truth", choose(cpdag, square));
        assertNull(choose(empty, empty));
        assertNull(choose());
    }

    /**
     * For graphs with only directed edges, "is a DAG equal to its own CPDAG" agrees with Paths.isLegalCpdag(), for
     * every such graph over four nodes (acyclic or not) and for random DAGs.
     */
    @Test
    public void directedCpdagConditionAgreesWithIsLegalCpdag() {
        int legal = 0;

        for (Graph graph : allDirectedGraphs(4)) {
            boolean expected = graph.paths().isLegalCpdag();
            assertEquals(graph.toString(), expected, isDagEqualToItsCpdag(graph));
            if (expected) legal++;
        }

        assertTrue(legal > 1);

        for (int i = 0; i < 50; i++) {
            Graph dag = RandomGraph.randomGraph(8, 0, 4 + i % 12, 100, 100, 100, false);
            assertEquals(dag.toString(), dag.paths().isLegalCpdag(), isDagEqualToItsCpdag(dag));
        }
    }

    /**
     * No graph over four nodes with at least one edge and only directed edges is a legal PAG, which is why such
     * graphs are not put through the legal PAG check.
     */
    @Test
    public void noDirectedGraphIsALegalPag() {
        for (Graph graph : allDirectedGraphs(4)) {
            if (graph.getNumEdges() > 0) {
                assertFalse(graph.toString(), PagLegalityCheck.isLegalPagQuiet(graph, new HashSet<>()));
            }
        }
    }

    @Test
    public void checksCanBeInterrupted() {
        List<Graph> unsettled = new ArrayList<>();
        unsettled.add(GraphUtils.convert("A<->B, B<->C, C<->D, D<->A"));

        Thread.currentThread().interrupt();

        try {
            GraphComparisonUtils.comparisonTypeFromChecks(null, unsettled);
            fail("Expected an InterruptedException.");
        } catch (InterruptedException e) {
            // Expected.
        } finally {
            Thread.interrupted();
        }
    }

    /**
     * A comparison just made has its comparison type still to be chosen, and the flag survives serialization.
     */
    @Test
    public void newComparisonIsPending() throws Exception {
        Graph truth = GraphUtils.convert("A-->C, B-->C, C-->D");
        Graph estimate = GraphUtils.convert("Ao->C, Bo->C, C-->D");

        GraphWrapper reference = new GraphWrapper(truth);
        reference.setName("Simulation1");
        GraphWrapper target = new GraphWrapper(estimate);
        target.setName("Search1");

        TabularComparison comparison = new TabularComparison(reference, target, new Parameters());
        assertTrue(comparison.isComparisonTypePending());

        comparison.setComparisonTypePending(false);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(comparison);
        }

        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            TabularComparison copy = (TabularComparison) in.readObject();
            assertFalse(copy.isComparisonTypePending());
            assertEquals(1, copy.getTargetGraphs().size());
        }
    }

    /**
     * All graphs over the given number of nodes in which each pair of nodes has no edge or a directed edge one way
     * or the other.
     */
    private static List<Graph> allDirectedGraphs(int numNodes) {
        List<Node> nodes = new ArrayList<>();

        for (int i = 0; i < numNodes; i++) {
            nodes.add(new GraphNode("X" + (i + 1)));
        }

        List<Node[]> pairs = new ArrayList<>();

        for (int i = 0; i < numNodes; i++) {
            for (int j = i + 1; j < numNodes; j++) {
                pairs.add(new Node[]{nodes.get(i), nodes.get(j)});
            }
        }

        int count = (int) Math.pow(3, pairs.size());
        List<Graph> graphs = new ArrayList<>();

        for (int code = 0; code < count; code++) {
            Graph graph = new EdgeListGraph(nodes);
            int c = code;

            for (Node[] pair : pairs) {
                Edge edge = switch (c % 3) {
                    case 1 -> Edges.directedEdge(pair[0], pair[1]);
                    case 2 -> Edges.directedEdge(pair[1], pair[0]);
                    default -> null;
                };

                if (edge != null) {
                    graph.addEdge(edge);
                }

                c /= 3;
            }

            graphs.add(graph);
        }

        return graphs;
    }
}
