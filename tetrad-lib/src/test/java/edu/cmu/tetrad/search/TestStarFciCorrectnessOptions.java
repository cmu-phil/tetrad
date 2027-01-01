package edu.cmu.tetrad.search;

import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.NodeType;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.search.score.SemBicScore;
import edu.cmu.tetrad.search.test.IndTestFisherZ;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Tests of the three correctness options of {@link Bfci} (through {@link StarFci#setCorrectnessOption}): with tier
 * knowledge and a required edge, the output of each option honors both; and the score step (option 2) refuses a
 * score that is not a SEM BIC score.
 *
 * <p>This class was {@code TestStarFciCorrectnessParity}. Until 2026-12-08 it also certified, option by option, that
 * the output was identical to that of the fork that first implemented the option ({@code BfciBryan} with the I-map
 * gate on, {@code BfciBryanScore}, and {@code BfciBryan} with the gate off). Those forks were removed with the other
 * superseded latent-variable search classes, and the identity tests went with them.
 *
 * @author josephramsey
 */
public class TestStarFciCorrectnessOptions {

    private static final int NUM_MEASURED = 10;
    private static final int NUM_LATENT = 3;
    private static final int NUM_EDGES = 17;
    private static final int SAMPLE_SIZE = 1000;
    private static final double ALPHA = 0.01;
    private static final double PENALTY = 2.0;
    private static final double IMAP_ALPHA = 0.001;
    private static final int REPS = 8;

    /**
     * One simulated problem: the true DAG with latents, the measured data, and the test and score built on it.
     */
    private record Problem(Graph trueDag, DataSet data, IndTestFisherZ test, SemBicScore score) {
    }

    private static Problem problem(long seed) {
        RandomUtil.getInstance().setSeed(seed);
        Graph dag = RandomGraph.randomDag(NUM_MEASURED + NUM_LATENT, NUM_LATENT, NUM_EDGES, 100, 100, 100, false);
        SemPm pm = new SemPm(dag);
        SemIm im = new SemIm(pm);
        DataSet data;
        try {
            data = im.simulateData(SAMPLE_SIZE, false);
        } catch (java.text.ParseException e) {
            throw new IllegalStateException(e);
        }

        // Drop the latent columns, as a user would never have them.
        List<Node> keep = new ArrayList<>();
        for (Node n : data.getVariables()) {
            Node inDag = dag.getNode(n.getName());
            if (inDag == null || inDag.getNodeType() != NodeType.LATENT) keep.add(n);
        }
        data = data.subsetColumns(keep);

        IndTestFisherZ test = new IndTestFisherZ(data, ALPHA);
        SemBicScore score = new SemBicScore(data, PENALTY, true);
        return new Problem(dag, data, test, score);
    }

    /**
     * Two tiers from the true DAG's causal order over the measured variables, plus one required edge taken from the
     * true DAG whose endpoints are both measured.
     */
    private static Knowledge knowledgeFor(Problem p) {
        Knowledge k = new Knowledge();
        List<Node> order = p.trueDag().paths().getValidOrder(p.trueDag().getNodes(), true);
        List<Node> measured = new ArrayList<>();
        for (Node n : order) if (n.getNodeType() == NodeType.MEASURED) measured.add(n);

        int half = measured.size() / 2;
        for (int i = 0; i < measured.size(); i++) {
            k.addToTier(i < half ? 0 : 1, measured.get(i).getName());
        }

        for (Edge e : p.trueDag().getEdges()) {
            Node a = e.getNode1(), b = e.getNode2();
            if (a.getNodeType() == NodeType.MEASURED && b.getNodeType() == NodeType.MEASURED) {
                // A DAG edge: the parent is whichever endpoint the edge points away from.
                Node tail = p.trueDag().isParentOf(a, b) ? a : b;
                Node head = tail == a ? b : a;
                if (!k.isForbidden(tail.getName(), head.getName())) {
                    k.setRequired(tail.getName(), head.getName());
                    break;
                }
            }
        }
        return k;
    }

    private static Graph runBfci(Problem p, int option, Knowledge k) throws InterruptedException {
        Bfci s = new Bfci(p.test(), p.score());
        s.setNumStarts(1);
        s.setBossUseBes(true);
        s.setNumThreads(1);
        s.setCorrectnessOption(option, p.score(), IMAP_ALPHA);
        if (k != null) s.setKnowledge(k);
        return s.search();
    }

    private static void assertHonorsKnowledge(String what, Graph g, Knowledge k) {
        for (Edge e : g.getEdges()) {
            String a = e.getNode1().getName(), b = e.getNode2().getName();
            // No edge may be oriented against a forbidden direction.
            if (g.isParentOf(e.getNode1(), e.getNode2())) {
                assertFalse(what + ": " + a + " -> " + b + " is forbidden", k.isForbidden(a, b));
            }
            if (g.isParentOf(e.getNode2(), e.getNode1())) {
                assertFalse(what + ": " + b + " -> " + a + " is forbidden", k.isForbidden(b, a));
            }
        }
        // Every required edge must be present as a directed edge.
        for (Node x : g.getNodes()) {
            for (Node y : g.getNodes()) {
                if (x == y) continue;
                if (k.isRequired(x.getName(), y.getName())) {
                    assertTrue(what + ": required " + x + " -> " + y + " missing", g.isParentOf(x, y));
                }
            }
        }
    }

    @Test
    public void testAllOptionsWithKnowledge() throws InterruptedException {
        for (int r = 0; r < REPS; r++) {
            Problem p = problem(4000 + r);
            Knowledge k = knowledgeFor(p);

            Graph g1 = runBfci(p, 1, k);
            assertHonorsKnowledge("option 1, rep " + r, g1, k);

            Graph g2 = runBfci(p, 2, k);
            assertHonorsKnowledge("option 2, rep " + r, g2, k);

            Graph g3 = runBfci(p, 3, k);
            assertHonorsKnowledge("option 3, rep " + r, g3, k);
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void testOption2RefusesNonSemBicScore() {
        Problem p = problem(5000);
        Bfci s = new Bfci(p.test(), p.score());
        // Any Score that is not a SemBicScore must be refused for the score step.
        edu.cmu.tetrad.search.score.Score notSemBic = new edu.cmu.tetrad.search.score.GraphScore(p.trueDag());
        s.setCorrectnessOption(2, notSemBic, IMAP_ALPHA);
    }
}
