package edu.cmu.tetrad.algcomparison;

import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.Fcit;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.FcitMarkovChecked;
import edu.cmu.tetrad.algcomparison.independence.FisherZ;
import edu.cmu.tetrad.algcomparison.independence.MSeparationTest;
import edu.cmu.tetrad.algcomparison.score.MSepScore;
import edu.cmu.tetrad.algcomparison.score.SemBicScore;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.search.ConditioningSetType;
import edu.cmu.tetrad.search.MarkovCheck;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.search.utils.MarkovCheckGate;
import edu.cmu.tetrad.search.utils.MarkovCheckGate.Statistic;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import org.apache.commons.math3.distribution.BinomialDistribution;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * FCIT-MC, FCIT with a Markov-check gate ({@link MarkovCheckGate}).
 *
 * <p>The models are small linear Gaussian ones with latents: 15 measured and 3 latent variables, 20 edges, 1,000
 * rows, Fisher Z at alpha 0.01, SEM BIC at penalty discount 1. The seeds were picked from a run of forty for what
 * each shows; they are examples, not a measure of how often each case arises.</p>
 */
public class TestFcitMarkovChecked {

    private static final double ALPHA = 0.01;
    private static final double THRESHOLD = 0.05;

    private static DataSet data(long seed) {
        RandomUtil.getInstance().setSeed(seed);
        Graph dag = RandomGraph.randomGraphRandomForwardEdges(18, 3, 20, 100, 100, 100, false, seed);
        DataSet full;
        try {
            full = new SemIm(new SemPm(dag), new Parameters()).simulateData(1000, false);
        } catch (Exception e) {
            throw new IllegalStateException("Could not simulate the data for seed " + seed, e);
        }
        List<Node> vars = new ArrayList<>(full.getVariables());
        Collections.shuffle(vars, new Random(seed * 7919 + 13));
        return full.subsetColumns(vars);
    }

    private static Parameters parameters() {
        Parameters p = new Parameters();
        p.set(Params.PENALTY_DISCOUNT, 1.0);
        p.set(Params.ALPHA, ALPHA);
        p.set(Params.VERBOSE, false);
        return p;
    }

    /**
     * The Markov checker's own numbers for a graph: Anderson-Darling p, Kolmogorov-Smirnov p, upper-tail binomial
     * p, number of tests, fraction dependent.
     */
    private static double[] checker(Graph graph, DataSet data) {
        IndependenceTest test = new FisherZ().getTest(data, parameters());
        MarkovCheck mc = new MarkovCheck(graph, test, ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY);
        mc.generateResults(true, true);
        int n = mc.getNumTests(true);
        double fraction = mc.getFractionDependent(true);
        long k = Math.round(fraction * n);
        double upper = n == 0 ? Double.NaN
                : 1.0 - new BinomialDistribution(n, ALPHA).cumulativeProbability((int) k - 1);
        return new double[]{mc.getAndersonDarlingP(true), mc.getKsPValue(true), upper, n, fraction};
    }

    private static boolean passes(double[] c) {
        return c[0] >= THRESHOLD && c[1] >= THRESHOLD && c[2] >= THRESHOLD;
    }

    private static boolean passes(MarkovCheckGate.Summary s) {
        for (Statistic statistic : Statistic.values()) {
            if (s.value(statistic) < THRESHOLD) return false;
        }
        return true;
    }

    /**
     * The gate's summary of the returned graph is what the Markov checker reports for it.
     */
    @Test
    public void gateSummaryAgreesWithTheMarkovChecker() throws InterruptedException {
        for (long seed : new long[]{204, 212, 218, 222}) {
            DataSet data = data(seed);
            FcitMarkovChecked alg = new FcitMarkovChecked(new FisherZ(), new SemBicScore());
            Graph graph = alg.search(data, parameters());

            MarkovCheckGate.Summary s = alg.getFinalSummary();
            assertNotNull(s);
            double[] c = checker(graph, data);

            assertEquals("seed " + seed + ", number of tests", (int) c[3], s.numFacts());
            assertEquals("seed " + seed + ", fraction dependent", c[4], s.fractionDependent(), 1e-12);
            assertEquals("seed " + seed + ", Anderson-Darling p", c[0], s.andersonDarlingP(), 1e-6);
            assertEquals("seed " + seed + ", Kolmogorov-Smirnov p", c[1], s.kolmogorovSmirnovP(), 1e-6);
            assertEquals("seed " + seed + ", binomial upper-tail p", c[2], s.binomialUpperP(), 1e-9);
        }
    }

    /**
     * Where the start graph passes the Markov check and FCIT's result does not, FCIT-MC's result passes, and it
     * has still removed edges from the start graph.
     */
    @Test
    public void keepsTheMarkovCheckWhereFcitLosesIt() throws InterruptedException {
        for (long seed : new long[]{218, 222}) {
            DataSet data = data(seed);

            Graph fcit = new Fcit(new FisherZ(), new SemBicScore()).search(data, parameters());
            assertFalse("seed " + seed + ": FCIT's result was expected to fail the Markov check here.",
                    passes(checker(fcit, data)));

            FcitMarkovChecked alg = new FcitMarkovChecked(new FisherZ(), new SemBicScore());
            Graph gated = alg.search(data, parameters());

            assertTrue("seed " + seed + ": the start graph was expected to pass: " + alg.getStartSummary(),
                    passes(alg.getStartSummary()));
            assertTrue("seed " + seed + ": FCIT-MC's result fails by its own summary: " + alg.getFinalSummary(),
                    passes(alg.getFinalSummary()));
            assertTrue("seed " + seed + ": FCIT-MC's result fails the Markov checker.",
                    passes(checker(gated, data)));
            assertTrue("seed " + seed + ": FCIT-MC kept every edge FCIT removed, or more.",
                    gated.getNumEdges() > fcit.getNumEdges());
            assertTrue("seed " + seed + ": FCIT-MC returned a non-PAG.", gated.paths().isLegalPag());
        }
    }

    /**
     * Whenever the start graph passes, so does the result; this is the gate's rule, checked on twenty models.
     */
    @Test
    public void resultPassesWheneverTheStartGraphDoes() throws InterruptedException {
        int startPassed = 0;

        for (long seed = 201; seed <= 220; seed++) {
            DataSet data = data(seed);
            FcitMarkovChecked alg = new FcitMarkovChecked(new FisherZ(), new SemBicScore());
            alg.search(data, parameters());

            if (passes(alg.getStartSummary())) {
                startPassed++;
                assertTrue("seed " + seed + ": start passes, result does not: " + alg.getFinalSummary(),
                        passes(alg.getFinalSummary()));
            }
        }

        assertTrue("Too few start graphs passed for this to test anything: " + startPassed, startPassed >= 15);
    }

    /**
     * Where the start graph already fails on a statistic, the result is no worse on it.
     */
    @Test
    public void noWorseWhereTheStartGraphFails() throws InterruptedException {
        for (long seed : new long[]{212, 227}) {
            DataSet data = data(seed);
            FcitMarkovChecked alg = new FcitMarkovChecked(new FisherZ(), new SemBicScore());
            alg.search(data, parameters());

            MarkovCheckGate.Summary start = alg.getStartSummary();
            MarkovCheckGate.Summary end = alg.getFinalSummary();
            assertFalse("seed " + seed + ": the start graph was expected to fail: " + start, passes(start));

            for (Statistic statistic : Statistic.values()) {
                if (end.value(statistic) < THRESHOLD) {
                    assertTrue("seed " + seed + ": " + statistic + " got worse, " + start.value(statistic)
                               + " to " + end.value(statistic),
                            end.value(statistic) >= start.value(statistic));
                }
            }
        }
    }

    /**
     * Under an m-separation oracle the gate lets no implied independence become false, and on these models the
     * true PAG is returned. That it always is has not been proved.
     */
    @Test
    public void oracleRunsReturnTheTruePag() throws InterruptedException {
        for (int rep = 0; rep < 10; rep++) {
            RandomUtil.getInstance().setSeed(7000 + rep);
            Graph dag = RandomGraph.randomDag(12, 3, 18, 100, 100, 100, false);
            Graph truePag = GraphTransforms.dagToPag(dag, false);

            Parameters params = new Parameters();
            params.set(Params.FCIT_STARTS_WITH, 1);
            params.set(Params.USE_BES_DEFAULT_TRUE, true);
            params.set(Params.VERBOSE, false);

            MSeparationTest test = new MSeparationTest();
            test.setGraph(dag);
            MSepScore score = new MSepScore();
            score.setGraph(dag);

            FcitMarkovChecked alg = new FcitMarkovChecked(test, score);
            Graph est = alg.search(null, params);

            assertEquals("rep " + rep + ": implied independencies judged dependent by the oracle", 0,
                    alg.getFinalSummary().numDependent());
            assertEquals("rep " + rep + ": FCIT-MC (BOSS start, oracle) differs from the true PAG", truePag, est);
        }
    }

    @Test
    public void gateRefusesBadConfigurationAndUseBeforeBegin() throws InterruptedException {
        DataSet data = data(204);
        MarkovCheckGate gate = new MarkovCheckGate(new FisherZ().getTest(data, parameters()));

        for (double bad : new double[]{0.0, 1.0, -0.1, Double.NaN}) {
            try {
                gate.setThreshold(bad);
                fail("Threshold " + bad + " was accepted.");
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }

        try {
            gate.setConditioningSetType(ConditioningSetType.GLOBAL_MARKOV);
            fail("The all-subsets type was accepted.");
        } catch (IllegalArgumentException expected) {
            // expected
        }

        try {
            gate.accepts(new edu.cmu.tetrad.graph.EdgeListGraph(data.getVariables()), "a candidate");
            fail("A candidate was judged before begin().");
        } catch (IllegalStateException expected) {
            // expected
        }
    }
}
