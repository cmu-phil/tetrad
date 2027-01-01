package edu.cmu.tetrad.test;

import edu.cmu.tetrad.algcomparison.graph.RandomForward;
import edu.cmu.tetrad.algcomparison.independence.DegenerateGaussianLrt;
import edu.cmu.tetrad.algcomparison.score.DegenerateGaussianBicScore;
import edu.cmu.tetrad.algcomparison.simulation.LeeHastieSimulation;
import edu.cmu.tetrad.algcomparison.simulation.SemSimulation;
import edu.cmu.tetrad.algcomparison.simulation.Simulation;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DiscreteVariable;
import edu.cmu.tetrad.data.SimpleDataLoader;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.IndependenceFact;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.NodeType;
import edu.cmu.tetrad.search.ConditioningSetType;
import edu.cmu.tetrad.search.MarkovCheck;
import edu.cmu.tetrad.search.score.DegenerateGaussianScore;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import org.apache.commons.math3.distribution.ChiSquaredDistribution;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The Degenerate Gaussian test and score on mixed data: the test's statistic, the score's optional per-edge
 * penalty, and the latent variables of the Lee and Hastie simulation.
 *
 * <p>Until 2026-12-02 the test's statistic for a first variable of several embedded columns (a discrete variable
 * of three or more categories) was a ratio of traces with too few degrees of freedom. The test was then not
 * symmetric, depended on the order of a variable's categories, and gave p-values that were not uniform under
 * independence.</p>
 */
public class TestDegenerateGaussianLrtAndPenalty {

    private static final int NUM_VARIABLES = 15;

    private static Simulation mixed(long seed, int numLatents, int sampleSize) {
        RandomUtil.getInstance().setSeed(seed);

        Parameters p = new Parameters();
        p.set(Params.NUM_MEASURES, NUM_VARIABLES);
        p.set(Params.NUM_LATENTS, numLatents);
        p.set(Params.AVG_DEGREE, 2);
        p.set(Params.SAMPLE_SIZE, sampleSize);
        p.set(Params.PERCENT_DISCRETE, 50.0);
        p.set(Params.MIN_CATEGORIES, 3);
        p.set(Params.MAX_CATEGORIES, 6);
        p.set(Params.NUM_RUNS, 1);
        p.set(Params.DIFFERENT_GRAPHS, true);

        return create(new LeeHastieSimulation(new RandomForward()), p);
    }

    private static Simulation create(Simulation simulation, Parameters p) {
        try {
            simulation.createData(p, true);
        } catch (Exception e) {
            throw new IllegalStateException("Could not simulate the data.", e);
        }
        return simulation;
    }

    private static IndependenceTest test(DataSet data) {
        Parameters p = new Parameters();
        p.set(Params.ALPHA, 0.01);
        return new DegenerateGaussianLrt().getTest(data, p);
    }

    private static boolean wide(Node node) {
        return node instanceof DiscreteVariable d && d.getNumCategories() >= 3;
    }

    /**
     * The p-value is the same for (x, y) as for (y, x), and does not change when a variable's categories are
     * numbered in another order.
     */
    @Test
    public void symmetricAndIndifferentToCategoryOrder() throws InterruptedException {
        DataSet data = (DataSet) mixed(500, 0, 500).getDataModel(0);
        List<Node> vars = data.getVariables();
        IndependenceTest test = test(data);

        // The same data with every discrete variable's categories numbered backwards.
        DataSet reversed = data.copy();
        for (int j = 0; j < vars.size(); j++) {
            if (vars.get(j) instanceof DiscreteVariable d) {
                for (int i = 0; i < data.getNumRows(); i++) {
                    reversed.setInt(i, j, d.getNumCategories() - 1 - data.getInt(i, j));
                }
            }
        }
        IndependenceTest testReversed = test(reversed);
        List<Node> varsReversed = reversed.getVariables();

        int withWideFirst = 0;

        for (int a = 0; a < vars.size(); a++) {
            for (int b = 0; b < vars.size(); b++) {
                if (a == b) continue;
                int c = (a + b + 1) % vars.size();
                if (c == a || c == b) continue;

                Set<Node> z = Set.of(vars.get(c));
                double p = test.checkIndependence(vars.get(a), vars.get(b), z).getPValue();
                double q = test.checkIndependence(vars.get(b), vars.get(a), z).getPValue();
                assertEquals("p(" + vars.get(a) + ", " + vars.get(b) + " | " + vars.get(c) + ") against the pair "
                             + "the other way round", p, q, 1e-9);

                double r = testReversed.checkIndependence(varsReversed.get(a), varsReversed.get(b),
                        Set.of(varsReversed.get(c))).getPValue();
                assertEquals("p(" + vars.get(a) + ", " + vars.get(b) + " | " + vars.get(c) + ") with categories "
                             + "numbered backwards", p, r, 1e-9);

                if (wide(vars.get(a))) withWideFirst++;
            }
        }

        assertTrue("Too few tests with a discrete variable of three or more categories first: " + withWideFirst,
                withWideFirst >= 30);
    }

    /**
     * The test's statistic is the change in the Degenerate Gaussian score's likelihood, with one degree of freedom
     * for each pair of embedded columns: the test and the score judge the same quantity.
     */
    @Test
    public void statisticIsTheScoresLikelihoodRatio() throws InterruptedException {
        DataSet data = SimpleDataLoader.getMixedDataSet((DataSet) mixed(501, 0, 500).getDataModel(0));
        List<Node> vars = data.getVariables();
        IndependenceTest test = test(data);

        DegenerateGaussianScore likelihood = new DegenerateGaussianScore(data, true, 0.0);
        likelihood.setPenaltyDiscount(0.0);

        int checked = 0;

        for (int a = 0; a < vars.size(); a++) {
            for (int b = a + 1; b < vars.size(); b++) {
                int c = (a + b + 1) % vars.size();
                if (c == a || c == b) continue;

                double statistic = likelihood.localScore(a, b, c) - likelihood.localScore(a, c);
                int df = width(vars.get(a)) * width(vars.get(b));
                double expected = 1.0 - new ChiSquaredDistribution(df).cumulativeProbability(Math.max(0, statistic));

                double p = test.checkIndependence(vars.get(a), vars.get(b), Set.of(vars.get(c))).getPValue();
                assertEquals("p(" + vars.get(a) + ", " + vars.get(b) + " | " + vars.get(c) + "), " + df
                             + " degrees of freedom", expected, p, 1e-6);
                checked++;
            }
        }

        assertTrue(checked > 50);
    }

    private static int width(Node node) {
        return node instanceof DiscreteVariable d ? d.getNumCategories() - 1 : 1;
    }

    /**
     * Under independence the p-values for two discrete variables are close to uniform. The facts are the implied
     * independencies of the true DAG, over ten simulated data sets.
     */
    @Test
    public void pValuesForDiscretePairsAreNearUniformUnderIndependence() throws InterruptedException {
        List<Double> pValues = new ArrayList<>();

        for (long seed = 600; seed < 610; seed++) {
            Simulation simulation = mixed(seed, 0, 1000);
            DataSet data = (DataSet) simulation.getDataModel(0);
            Graph dag = GraphUtils.replaceNodes(simulation.getTrueGraph(0), data.getVariables());
            IndependenceTest test = test(data);

            for (IndependenceFact fact : MarkovCheck.computeAllImpliedFacts(dag,
                    ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY)) {
                if (!(fact.getX() instanceof DiscreteVariable) || !(fact.getY() instanceof DiscreteVariable)) continue;
                pValues.add(test.checkIndependence(fact.getX(), fact.getY(), new HashSet<>(fact.getZ())).getPValue());
            }
        }

        assertTrue("Too few facts: " + pValues.size(), pValues.size() >= 150);

        Collections.sort(pValues);
        double distance = 0.0;
        int below = 0;

        for (int i = 0; i < pValues.size(); i++) {
            double p = pValues.get(i);
            distance = Math.max(distance, Math.max(Math.abs((i + 1.0) / pValues.size() - p),
                    Math.abs((double) i / pValues.size() - p)));
            if (p <= 0.05) below++;
        }

        double rejected = below / (double) pValues.size();

        // Before the change: distance about 0.2, and about 1% rejected at 0.05.
        assertTrue("Kolmogorov-Smirnov distance from uniform: " + distance, distance < 0.09);
        assertTrue("Share rejected at 0.05: " + rejected, rejected > 0.02 && rejected < 0.10);
    }

    /**
     * The per-edge penalty is off by default, and on data with no discrete variables it changes no score.
     */
    @Test
    public void perEdgePenaltyChangesNothingOnContinuousData() {
        RandomUtil.getInstance().setSeed(502);
        Parameters p = new Parameters();
        p.set(Params.NUM_MEASURES, 8);
        p.set(Params.AVG_DEGREE, 2);
        p.set(Params.SAMPLE_SIZE, 400);
        p.set(Params.NUM_RUNS, 1);
        Simulation simulation = create(new SemSimulation(new RandomForward()), p);
        DataSet data = (DataSet) simulation.getDataModel(0);

        DegenerateGaussianScore perParameter = new DegenerateGaussianScore(data, true, 0.0);
        perParameter.setPenaltyDiscount(2.0);
        assertFalse(perParameter.isPenaltyPerEdge());

        DegenerateGaussianScore perEdge = new DegenerateGaussianScore(data, true, 0.0);
        perEdge.setPenaltyDiscount(2.0);
        perEdge.setPenaltyPerEdge(true);

        for (int i = 0; i < 8; i++) {
            int a = (i + 1) % 8, b = (i + 3) % 8, c = (i + 4) % 8;
            assertEquals(perParameter.localScore(i), perEdge.localScore(i), 1e-8);
            assertEquals(perParameter.localScore(i, a), perEdge.localScore(i, a), 1e-8);
            assertEquals(perParameter.localScore(i, a, b, c), perEdge.localScore(i, a, b, c), 1e-8);
        }
    }

    /**
     * Under the per-edge penalty an edge costs the chi-square quantile for its degrees of freedom at the level the
     * penalty discount implies for one degree of freedom, which is less than BIC charges for an edge of several;
     * and the score is the same whichever way an edge points.
     */
    @Test
    public void perEdgePenaltyIsTheChiSquareQuantileAndIsScoreEquivalent() {
        DataSet data = SimpleDataLoader.getMixedDataSet((DataSet) mixed(503, 0, 800).getDataModel(0));
        List<Node> vars = data.getVariables();
        double c = 2.0;
        int n = data.getNumRows();

        DegenerateGaussianScore likelihood = new DegenerateGaussianScore(data, true, 0.0);
        likelihood.setPenaltyDiscount(0.0);

        DegenerateGaussianScore perEdge = new DegenerateGaussianScore(data, true, 0.0);
        perEdge.setPenaltyDiscount(c);
        perEdge.setPenaltyPerEdge(true);
        assertEquals(c, perEdge.getPenaltyDiscount(), 0.0);

        DegenerateGaussianScore bic = new DegenerateGaussianScore(data, true, 0.0);
        bic.setPenaltyDiscount(c);

        double level = 1.0 - new ChiSquaredDistribution(1).cumulativeProbability(c * Math.log(n));
        int severalDf = 0;

        for (int a = 0; a < vars.size(); a++) {
            for (int b = 0; b < vars.size(); b++) {
                if (a == b) continue;
                int df = width(vars.get(a)) * width(vars.get(b));

                double charged = likelihood.localScore(a, b) - perEdge.localScore(a, b);
                double expected = df == 1 ? c * Math.log(n)
                        : new ChiSquaredDistribution(df).inverseCumulativeProbability(1.0 - level);
                assertEquals("penalty for " + vars.get(b) + " --> " + vars.get(a) + ", " + df
                             + " degrees of freedom", expected, charged, 1e-6);

                double bicCharged = (likelihood.localScore(a, b) - likelihood.localScore(a))
                                    - (bic.localScore(a, b) - bic.localScore(a));
                assertEquals(c * df * Math.log(n), bicCharged, 1e-6);

                if (df > 1) {
                    severalDf++;
                    assertTrue("The per-edge penalty is not below BIC's for " + df + " degrees of freedom.",
                            charged < bicCharged);
                }

                // Score equivalence: a --> b against b --> a, alone and with a common parent.
                int k = (a + b + 1) % vars.size();
                if (k == a || k == b) continue;

                for (DegenerateGaussianScore score : List.of(perEdge, bic)) {
                    assertEquals(score.localScore(a, b) + score.localScore(b),
                            score.localScore(b, a) + score.localScore(a), 1e-6);
                    assertEquals(score.localScore(a, b, k) + score.localScore(b, k),
                            score.localScore(b, a, k) + score.localScore(a, k), 1e-6);
                }
            }
        }

        assertTrue("Too few edges of several degrees of freedom: " + severalDf, severalDf >= 50);
    }

    /**
     * The wrapper passes the option on.
     */
    @Test
    public void wrapperHonorsPenaltyPerEdge() {
        DataSet data = (DataSet) mixed(504, 0, 300).getDataModel(0);

        Parameters p = new Parameters();
        p.set(Params.PENALTY_DISCOUNT, 2.0);
        assertFalse(((DegenerateGaussianScore) new DegenerateGaussianBicScore().getScore(data, p)).isPenaltyPerEdge());

        p.set(Params.PENALTY_PER_EDGE, true);
        DegenerateGaussianScore score = (DegenerateGaussianScore) new DegenerateGaussianBicScore().getScore(data, p);
        assertTrue(score.isPenaltyPerEdge());
        assertEquals(2.0, score.getPenaltyDiscount(), 0.0);
    }

    /**
     * The Lee and Hastie simulation leaves every latent variable out of the data, whether it was drawn as discrete
     * or continuous. Before, a latent variable drawn as discrete lost its latent type and its column stayed in.
     */
    @Test
    public void leeHastieSimulationDropsEveryLatentColumn() {
        for (long seed = 700; seed < 706; seed++) {
            Simulation simulation = mixed(seed, 3, 100);
            DataSet data = (DataSet) simulation.getDataModel(0);
            Graph dag = simulation.getTrueGraph(0);

            assertEquals("seed " + seed + ": columns in the data", NUM_VARIABLES, data.getNumColumns());

            for (Node node : dag.getNodes()) {
                if (node.getNodeType() == NodeType.LATENT) {
                    assertTrue("seed " + seed + ": latent " + node + " is in the data.",
                            data.getVariable(node.getName()) == null);
                }
            }
        }
    }
}
