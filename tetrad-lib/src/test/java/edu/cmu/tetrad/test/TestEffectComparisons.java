package edu.cmu.tetrad.test;

import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.search.EffectComparisons;
import edu.cmu.tetrad.search.EffectComparisons.EffectType;
import edu.cmu.tetrad.search.EffectComparisons.Interval;
import edu.cmu.tetrad.search.EffectComparisons.Reference;
import edu.cmu.tetrad.search.EffectComparisons.Row;
import edu.cmu.tetrad.search.EffectComparisons.Source;
import edu.cmu.tetrad.search.EffectComparisons.Summary;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.Matrix;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Tests {@link EffectComparisons}.
 */
public class TestEffectComparisons {

    private static final double EPS = 1e-9;

    /**
     * The "An Example" table of the design discussion: theta 0.5, T from 0.2 to 0.8, lambda 20.
     */
    @Test
    public void testExampleTable() {
        Interval truth = new Interval(0.2, 0.8);
        double theta = 0.5;
        double lambda = 20;

        // "Can't estimate", as the interval from -2 to 2.
        Interval e1 = new Interval(-2, 2);
        assertEquals(2.2, EffectComparisons.hausdorff(truth, e1), EPS);
        assertEquals(0.0, EffectComparisons.under(truth, e1), EPS);
        assertEquals(3.4, EffectComparisons.over(truth, e1), EPS);
        assertTrue(EffectComparisons.covers(e1, theta));
        assertEquals(4.0, EffectComparisons.intervalScore(e1, theta, lambda), EPS);

        // The point 0.6.
        Interval e2 = Interval.point(0.6);
        assertEquals(0.4, EffectComparisons.hausdorff(truth, e2), EPS);
        assertEquals(0.6, EffectComparisons.under(truth, e2), EPS);
        assertEquals(0.0, EffectComparisons.over(truth, e2), EPS);
        assertFalse(EffectComparisons.covers(e2, theta));
        assertEquals(2.0, EffectComparisons.intervalScore(e2, theta, lambda), EPS);

        // The interval from 0.1 to 0.9.
        Interval e3 = new Interval(0.1, 0.9);
        assertEquals(0.1, EffectComparisons.hausdorff(truth, e3), EPS);
        assertEquals(0.0, EffectComparisons.under(truth, e3), EPS);
        assertEquals(0.2, EffectComparisons.over(truth, e3), EPS);
        assertTrue(EffectComparisons.covers(e3, theta));
        assertEquals(0.8, EffectComparisons.intervalScore(e3, theta, lambda), EPS);
    }

    /**
     * The chain X1 --> X2 --> X3, whose CPDAG is undirected throughout.
     */
    @Test
    public void testChain() {
        Node x1 = new GraphNode("X1");
        Node x2 = new GraphNode("X2");
        Node x3 = new GraphNode("X3");
        Graph dag = new EdgeListGraph(List.of(x1, x2, x3));
        dag.addDirectedEdge(x1, x2);
        dag.addDirectedEdge(x2, x3);

        SemIm im = new SemIm(new SemPm(dag));
        im.setEdgeCoef(x1, x2, 0.8);
        im.setEdgeCoef(x2, x3, -0.5);

        Matrix cov = im.getImplCovar(true);
        double sd1 = Math.sqrt(cov.get(0, 0)), sd2 = Math.sqrt(cov.get(1, 1)), sd3 = Math.sqrt(cov.get(2, 2));
        double direct12 = 0.8 * sd1 / sd2;
        double total13 = 0.8 * -0.5 * sd1 / sd3;

        // The true DAG against the true DAG: everything exact.
        EffectComparisons exact = new EffectComparisons(im, dag, null, Reference.TRUE_DAG,
                Source.TRUE_COVARIANCE, 20);
        List<Row> rows = exact.compute(exact.getNodes(), exact.getNodes());
        assertEquals(12, rows.size());

        for (Row row : rows) {
            assertEquals(0.0, row.hausdorff(), EPS);
            assertEquals(0.0, row.intervalScore(), EPS);
            assertTrue(row.covers());
        }

        assertEquals(direct12, find(rows, "X1", "X2", EffectType.DIRECT).theta(), EPS);
        assertEquals(total13, find(rows, "X1", "X3", EffectType.TOTAL).theta(), EPS);
        assertEquals(0.0, find(rows, "X1", "X3", EffectType.DIRECT).theta(), EPS);
        assertEquals(0.0, find(rows, "X3", "X1", EffectType.TOTAL).theta(), EPS);

        // Each pair is two consecutive rows, total and then direct.
        for (int i = 0; i < rows.size(); i += 2) {
            assertEquals(EffectType.TOTAL, rows.get(i).type());
            assertEquals(EffectType.DIRECT, rows.get(i + 1).type());
            assertEquals(rows.get(i).x(), rows.get(i + 1).x());
            assertEquals(rows.get(i).y(), rows.get(i + 1).y());
        }

        // The true CPDAG against the true CPDAG: the ranges agree, and each covers the true value.
        Graph cpdag = GraphTransforms.dagToCpdag(dag);
        EffectComparisons classes = new EffectComparisons(im, cpdag, null, Reference.TRUE_CPDAG,
                Source.TRUE_COVARIANCE, 20);

        for (Row row : classes.compute(classes.getNodes(), classes.getNodes())) {
            assertEquals(0.0, row.hausdorff(), EPS);
            assertTrue(row.covers());
            assertTrue(EffectComparisons.covers(row.truth(), row.theta()));
        }

        // The true CPDAG against the true DAG: the estimate is a range that covers the point, at the cost of width.
        EffectComparisons wide = new EffectComparisons(im, cpdag, null, Reference.TRUE_DAG,
                Source.TRUE_COVARIANCE, 20);
        Row direct = find(wide.compute(wide.getNodes(), wide.getNodes()), "X1", "X2", EffectType.DIRECT);
        assertTrue(direct.truth().isPoint());
        assertFalse(direct.estimate().isPoint());
        assertEquals(0.0, direct.estimate().lo(), EPS);
        assertEquals(direct12, direct.estimate().hi(), EPS);
        assertTrue(direct.covers());
        assertEquals(0.0, direct.under(), EPS);
        assertEquals(direct12, direct.over(), EPS);
        assertEquals(direct12, direct.intervalScore(), EPS);
        assertEquals("X1 --> X2", direct.trueEdge());
        assertEquals("X1 --- X2", direct.estimatedEdge());

        // The reversed chain against the true DAG: wrong in both directions.
        Graph reversed = new EdgeListGraph(List.of(x1, x2, x3));
        reversed.addDirectedEdge(x3, x2);
        reversed.addDirectedEdge(x2, x1);
        EffectComparisons wrong = new EffectComparisons(im, reversed, null, Reference.TRUE_DAG,
                Source.TRUE_COVARIANCE, 20);
        List<Row> wrongRows = wrong.compute(wrong.getNodes(), wrong.getNodes());

        Row forward = find(wrongRows, "X1", "X3", EffectType.TOTAL);
        assertEquals(0.0, forward.estimate().lo(), EPS);
        assertFalse(forward.covers());
        assertEquals(Math.abs(total13), forward.hausdorff(), EPS);
        assertEquals(20 * Math.abs(total13), forward.intervalScore(), EPS);

        Row backward = find(wrongRows, "X3", "X1", EffectType.TOTAL);
        assertEquals(0.0, backward.theta(), EPS);
        assertTrue(Math.abs(backward.estimate().lo()) > 0.01);
        assertFalse(backward.covers());

        // An interrupted thread stops the computation.
        Thread.currentThread().interrupt();

        try {
            exact.compute(exact.getNodes(), exact.getNodes());
            fail("Expected the computation to stop.");
        } catch (java.util.concurrent.CancellationException expected) {
            // Good.
        } finally {
            assertTrue(Thread.interrupted());
        }

        // Summaries leave out all-zero rows unless asked.
        Summary all = EffectComparisons.summarize(rows, EffectType.DIRECT, true);
        Summary nonzero = EffectComparisons.summarize(rows, EffectType.DIRECT, false);
        assertEquals(6, all.numRows());
        assertEquals(2, nonzero.numRows());
        assertEquals(1.0, nonzero.shareCovering(), EPS);

        Summary bad = EffectComparisons.summarize(wrongRows, EffectType.TOTAL, false);
        assertTrue(bad.hausdorff().max() >= bad.hausdorff().median());
        assertTrue(bad.shareCovering() < 1.0);
        assertTrue(EffectComparisons.summaryText(List.of(bad)).startsWith("Total effects: "));
    }

    /**
     * Random DAGs: the true CPDAG compared with itself agrees exactly, and the range over the true CPDAG always
     * holds the true value.
     */
    @Test
    public void testRandomDags() {
        RandomUtil.getInstance().setSeed(3984029L);

        for (int run = 0; run < 10; run++) {
            Graph dag = RandomGraph.randomGraph(8, 0, 12, 100, 100, 100, false);
            SemIm im = new SemIm(new SemPm(dag));
            Graph cpdag = GraphTransforms.dagToCpdag(dag);

            EffectComparisons classes = new EffectComparisons(im, cpdag, null, Reference.TRUE_CPDAG,
                    Source.TRUE_COVARIANCE, 20);

            for (Row row : classes.compute(classes.getNodes(), classes.getNodes())) {
                assertTrue(row.defined());
                assertEquals(0.0, row.hausdorff(), EPS);
                assertTrue(EffectComparisons.covers(row.truth(), row.theta()));
            }

            EffectComparisons exact = new EffectComparisons(im, dag, null, Reference.TRUE_DAG,
                    Source.TRUE_COVARIANCE, 20);

            for (Row row : exact.compute(exact.getNodes(), exact.getNodes())) {
                assertEquals(0.0, row.hausdorff(), 1e-7);
                assertTrue(row.covers());
            }
        }
    }

    /**
     * From data, the true DAG's effects are near the true values, and structural zeros are exactly zero.
     */
    @Test
    public void testFromData() throws Exception {
        RandomUtil.getInstance().setSeed(4820201L);

        Graph dag = RandomGraph.randomGraph(6, 0, 7, 100, 100, 100, false);
        SemIm im = new SemIm(new SemPm(dag));
        DataSet data = im.simulateData(20000, false);

        EffectComparisons fromData = new EffectComparisons(im, dag, data, Reference.TRUE_DAG, Source.DATA, 20);

        for (Row row : fromData.compute(fromData.getNodes(), fromData.getNodes())) {
            assertTrue(row.truth().isPoint());
            assertTrue(row.estimate().isPoint());
            assertEquals(row.theta(), row.estimate().lo(), 0.05);

            if (row.type() == EffectType.DIRECT && row.estimatedEdge().equals("no edge")) {
                assertEquals(0.0, row.estimate().lo(), 0.0);
            }
        }

        try {
            new EffectComparisons(im, dag, null, Reference.TRUE_DAG, Source.DATA, 20);
            fail("Expected a complaint about the missing data set.");
        } catch (IllegalArgumentException expected) {
            // Good.
        }
    }

    /**
     * Wildcards, and the inputs that are refused.
     */
    @Test
    public void testInputs() {
        Node x1 = new GraphNode("X1");
        Node x2 = new GraphNode("X2");
        Node y1 = new GraphNode("Y1");
        List<Node> nodes = List.of(x1, x2, y1);

        assertEquals(nodes, EffectComparisons.matchNodes("*", nodes));
        assertEquals(nodes, EffectComparisons.matchNodes("", nodes));
        assertEquals(List.of(x1, x2), EffectComparisons.matchNodes("X*", nodes));
        assertEquals(List.of(x2, y1), EffectComparisons.matchNodes("Y1, ?2", nodes));

        try {
            EffectComparisons.matchNodes("Z*", nodes);
            fail("Expected a complaint about a name that matches nothing.");
        } catch (IllegalArgumentException expected) {
            // Good.
        }

        Graph dag = new EdgeListGraph(new ArrayList<>(nodes));
        dag.addDirectedEdge(x1, y1);
        dag.addDirectedEdge(x2, y1);
        SemIm im = new SemIm(new SemPm(dag));

        // A graph with a bidirected edge is refused.
        Graph pagLike = new EdgeListGraph(new ArrayList<>(nodes));
        pagLike.addBidirectedEdge(x1, y1);

        try {
            new EffectComparisons(im, pagLike, null, Reference.TRUE_DAG, Source.TRUE_COVARIANCE, 20);
            fail("Expected a complaint about the bidirected edge.");
        } catch (IllegalArgumentException expected) {
            // Good.
        }

        // A graph over other variables is refused.
        Graph other = new EdgeListGraph(List.of(new GraphNode("A"), new GraphNode("B"), new GraphNode("C")));

        try {
            new EffectComparisons(im, other, null, Reference.TRUE_DAG, Source.TRUE_COVARIANCE, 20);
            fail("Expected a complaint about the variables.");
        } catch (IllegalArgumentException expected) {
            // Good.
        }

        // A true model with a latent variable is refused.
        Node latent = new GraphNode("L");
        latent.setNodeType(NodeType.LATENT);
        Graph withLatent = new EdgeListGraph(List.of(x1, x2, latent));
        withLatent.addDirectedEdge(latent, x1);
        withLatent.addDirectedEdge(latent, x2);

        try {
            new EffectComparisons(new SemIm(new SemPm(withLatent)), withLatent, null, Reference.TRUE_DAG,
                    Source.TRUE_COVARIANCE, 20);
            fail("Expected a complaint about the latent variable.");
        } catch (IllegalArgumentException expected) {
            // Good.
        }
    }

    private static Row find(List<Row> rows, String x, String y, EffectType type) {
        for (Row row : rows) {
            if (row.x().getName().equals(x) && row.y().getName().equals(y) && row.type() == type) return row;
        }

        throw new IllegalArgumentException("No such row: " + x + ", " + y + ", " + type);
    }
}
