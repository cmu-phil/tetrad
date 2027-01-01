package edu.cmu.tetrad.test;

import edu.cmu.tetrad.algcomparison.graph.RandomForward;
import edu.cmu.tetrad.algcomparison.independence.BasisFunctionLrt;
import edu.cmu.tetrad.algcomparison.score.BasisFunctionBicScore;
import edu.cmu.tetrad.algcomparison.simulation.SemSimulation;
import edu.cmu.tetrad.data.BoxDataSet;
import edu.cmu.tetrad.data.ContinuousVariable;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DiscreteVariable;
import edu.cmu.tetrad.data.DoubleDataBox;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.search.test.IndTestBasisFunctionBlocks;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.search.test.RowsSettable;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import org.apache.commons.math3.distribution.ChiSquaredDistribution;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The one-equation option of the basis function test and score, and the per-edge penalty of the score.
 *
 * <p>As published, BF-LRT and BF-BIC treat every basis column of a variable as a response. The mean of a
 * higher-order column, given two or more other variables, is not a sum of functions of them one at a time, so the
 * test rejects true independencies and the score prefers edges that are not there. With the option only the raw
 * variable is a response.</p>
 */
public class TestBasisFunctionOneEquation {

    private static final int N = 500;

    /**
     * X and Y, each a function of Z1, ..., Zk plus noise, and independent given them; then {@code dependence} of a
     * function of X is added to Y.
     *
     * @param kind 0 linear and Gaussian; 1 linear with noise whose scale depends on Z1.
     * @param form 0 no dependence; 1 linear in X; 2 even in X.
     */
    private static DataSet data(long seed, int k, int kind, int form) {
        Random r = new Random(seed);
        double[][] d = new double[N][k + 2];
        double[] a = new double[k], b = new double[k];
        for (int j = 0; j < k; j++) {
            a[j] = (0.5 + 0.5 * r.nextDouble()) * (r.nextBoolean() ? 1 : -1);
            b[j] = (0.5 + 0.5 * r.nextDouble()) * (r.nextBoolean() ? 1 : -1);
        }

        for (int i = 0; i < N; i++) {
            double x = 0.0, y = 0.0;
            for (int j = 0; j < k; j++) {
                d[i][j] = r.nextGaussian();
                x += a[j] * d[i][j];
                y += b[j] * d[i][j];
            }
            double ex = r.nextGaussian(), ey = r.nextGaussian();
            if (kind == 1 && k > 0) {
                ex *= 0.4 + Math.abs(d[i][0]);
                ey *= 0.4 + Math.abs(d[i][0]);
            }
            x += ex;
            y += ey;
            if (form == 1) y += 0.25 * x;
            if (form == 2) y += 0.25 * (x * x - 1.0);
            d[i][k] = x;
            d[i][k + 1] = y;
        }

        List<Node> variables = new ArrayList<>();
        for (int j = 0; j < k; j++) variables.add(new ContinuousVariable("Z" + (j + 1)));
        variables.add(new ContinuousVariable("X"));
        variables.add(new ContinuousVariable("Y"));
        return new BoxDataSet(new DoubleDataBox(d), variables);
    }

    private static Parameters parameters(boolean oneEquation) {
        Parameters p = new Parameters();
        p.set(Params.ALPHA, 0.05);
        p.set(Params.TRUNCATION_LIMIT, 3);
        p.set(Params.DO_ONE_EQUATION_ONLY, oneEquation);
        return p;
    }

    private static double pValue(DataSet data, Parameters p) throws InterruptedException {
        IndependenceTest test = new BasisFunctionLrt().getTest(data, p);
        Set<Node> z = new HashSet<>();
        for (Node v : data.getVariables()) if (v.getName().startsWith("Z")) z.add(v);
        return test.checkIndependence(data.getVariable("X"), data.getVariable("Y"), z).getPValue();
    }

    private static double rejectionRate(int k, int kind, int form, boolean oneEquation, int reps)
            throws InterruptedException {
        int rejected = 0;
        for (int rep = 0; rep < reps; rep++) {
            if (pValue(data(4000 + 31L * rep + 7L * k, k, kind, form), parameters(oneEquation)) < 0.05) rejected++;
        }
        return rejected / (double) reps;
    }

    /**
     * Linear, Gaussian data, X and Y independent given two common causes: the published test rejects far more often
     * than its level, and the one-equation test does not.
     */
    @Test
    public void oneEquationHoldsItsLevelGivenTwoCommonCauses() throws InterruptedException {
        double published = rejectionRate(2, 0, 0, false, 200);
        double oneEquation = rejectionRate(2, 0, 0, true, 200);

        assertTrue("The published test is expected to over-reject here; rate " + published, published > 0.3);
        assertTrue("One equation should reject at about 0.05; rate " + oneEquation, oneEquation < 0.11);
    }

    /**
     * The same with three common causes, and with none.
     */
    @Test
    public void oneEquationHoldsItsLevelForOtherConditioningSetSizes() throws InterruptedException {
        for (int k : new int[]{0, 1, 3}) {
            double rate = rejectionRate(k, 0, 0, true, 200);
            assertTrue("One equation should reject at about 0.05 given " + k + " variables; rate " + rate,
                    rate < 0.11);
        }
    }

    /**
     * Noise whose scale depends on a conditioning variable: the variance estimate allows for it.
     */
    @Test
    public void oneEquationHoldsItsLevelUnderHeteroskedasticNoise() throws InterruptedException {
        double rate = rejectionRate(2, 1, 0, true, 200);
        assertTrue("One equation should reject at about 0.05 under heteroskedastic noise; rate " + rate,
                rate < 0.11);
    }

    /**
     * Power is kept against dependence in the mean, whether linear in X or even in X. A test of the two raw
     * variables alone would miss the second.
     */
    @Test
    public void oneEquationDetectsLinearAndEvenDependence() throws InterruptedException {
        double linear = rejectionRate(2, 0, 1, true, 100);
        double even = rejectionRate(2, 0, 2, true, 100);

        assertTrue("Linear dependence should be detected; rate " + linear, linear > 0.9);
        assertTrue("Even dependence should be detected; rate " + even, even > 0.9);
    }

    /**
     * The p-value does not depend on the order in which the two variables are given.
     */
    @Test
    public void oneEquationIsSymmetric() throws InterruptedException {
        DataSet data = data(77L, 2, 0, 2);
        Set<Node> z = Set.of(data.getVariable("Z1"), data.getVariable("Z2"));
        Node x = data.getVariable("X"), y = data.getVariable("Y");

        IndependenceTest one = new BasisFunctionLrt().getTest(data, parameters(true));
        IndependenceTest two = new BasisFunctionLrt().getTest(data, parameters(true));

        assertEquals(one.checkIndependence(x, y, z).getPValue(), two.checkIndependence(y, x, z).getPValue(), 1e-12);
    }

    /**
     * Rows can be set and unset, and the option can be turned off again, without stale p-values.
     */
    @Test
    public void oneEquationFollowsRowsAndTheSetting() throws InterruptedException {
        DataSet data = data(78L, 2, 0, 1);
        Set<Node> z = Set.of(data.getVariable("Z1"), data.getVariable("Z2"));
        Node x = data.getVariable("X"), y = data.getVariable("Y");

        IndTestBasisFunctionBlocks test = (IndTestBasisFunctionBlocks) new BasisFunctionLrt().getTest(data,
                parameters(true));
        assertTrue(test.isDoOneEquationOnly());

        double all = test.checkIndependence(x, y, z).getPValue();

        List<Integer> rows = new ArrayList<>();
        for (int i = 0; i < N / 4; i++) rows.add(i);
        ((RowsSettable) test).setRows(rows);
        double some = test.checkIndependence(x, y, z).getPValue();
        assertTrue("A quarter of the rows should give a different p-value", Math.abs(some - all) > 1e-9);

        DataSet quarter = data.subsetRows(rows);
        double direct = new BasisFunctionLrt().getTest(quarter, parameters(true)).checkIndependence(
                quarter.getVariable("X"), quarter.getVariable("Y"),
                Set.of(quarter.getVariable("Z1"), quarter.getVariable("Z2"))).getPValue();
        assertTrue("The rows are those of the embedded full data, so only roughly those of a fresh embedding",
                Math.abs(Math.log10(some + 1e-300) - Math.log10(direct + 1e-300)) < 3.0);

        ((RowsSettable) test).setRows(null);
        assertEquals(all, test.checkIndependence(x, y, z).getPValue(), 1e-12);

        test.setDoOneEquationOnly(false);
        double published = test.checkIndependence(x, y, z).getPValue();
        double fresh = new BasisFunctionLrt().getTest(data, parameters(false)).checkIndependence(x, y, z).getPValue();
        assertEquals(fresh, published, 1e-12);
    }

    /**
     * Missing values: testwise deletion uses the rows complete for the test, and the estimated-covariance policy
     * uses the covariance form. Both keep the level here, with values missing completely at random.
     */
    @Test
    public void oneEquationHandlesMissingValues() throws InterruptedException {
        for (String policy : new String[]{"testwise", "em"}) {
            int reps = 60, rejected = 0;

            for (int rep = 0; rep < reps; rep++) {
                DataSet data = data(9000 + rep, 2, 0, 0);
                Random r = new Random(rep);
                for (int i = 0; i < data.getNumRows(); i++) {
                    for (int j = 0; j < data.getNumColumns(); j++) {
                        if (r.nextDouble() < 0.05) data.setDouble(i, j, Double.NaN);
                    }
                }

                Parameters p = parameters(true);
                p.set(Params.MISSING_DATA_POLICY, policy);
                double pValue = pValue(data, p);
                assertTrue(pValue >= 0.0 && pValue <= 1.0);
                if (pValue < 0.05) rejected++;
            }

            assertTrue("Policy " + policy + ": rejected " + rejected + " of " + reps, rejected <= 10);
        }
    }

    /**
     * Mixed data: every indicator column of a discrete variable counts as raw, and dependence between a discrete
     * and a continuous variable, and between two discrete variables, is detected.
     */
    @Test
    public void oneEquationHandlesDiscreteVariables() throws InterruptedException {
        Random r = new Random(5L);
        double[][] d = new double[N][4];

        for (int i = 0; i < N; i++) {
            double z = r.nextGaussian();
            int a = r.nextInt(3);
            int b = r.nextDouble() < 0.7 ? a : r.nextInt(3);          // depends on a
            double x = 0.8 * z + (a == 2 ? 1.0 : 0.0) + r.nextGaussian(); // depends on a and z
            d[i][0] = z;
            d[i][1] = a;
            d[i][2] = b;
            d[i][3] = x;
        }

        List<Node> variables = List.of(new ContinuousVariable("Z"), new DiscreteVariable("A", 3),
                new DiscreteVariable("B", 3), new ContinuousVariable("X"));
        DataSet data = new BoxDataSet(new DoubleDataBox(d), variables);

        IndependenceTest test = new BasisFunctionLrt().getTest(data, parameters(true));
        Node z = data.getVariable("Z"), a = data.getVariable("A"), b = data.getVariable("B"),
                x = data.getVariable("X");

        assertTrue(test.checkIndependence(a, b, Set.of(z)).getPValue() < 1e-6);
        assertTrue(test.checkIndependence(a, x, Set.of(z)).getPValue() < 1e-6);
        assertTrue(test.checkIndependence(b, x, Set.of(a, z)).getPValue() > 0.001);
        assertTrue(test.checkIndependence(a, z, Set.of()).getPValue() > 0.001);
    }

    /**
     * The score with one equation keeps every indicator column of a discrete child. Here a three-category child
     * depends on its parent only through which of two of its categories it takes; the third is taken a third of
     * the time whatever the parent. Whichever category that is, the parent must improve the score.
     */
    @Test
    public void oneEquationScoreKeepsEveryCategoryOfADiscreteChild() {
        for (int indifferent = 0; indifferent < 3; indifferent++) {
            Random r = new Random(11L + indifferent);
            double[][] d = new double[1000][2];
            int first = (indifferent + 1) % 3, second = (indifferent + 2) % 3;

            for (int i = 0; i < d.length; i++) {
                double x = r.nextGaussian();
                int y = r.nextInt(3) == 0 ? indifferent : (x + 0.5 * r.nextGaussian() > 0 ? first : second);
                d[i][0] = x;
                d[i][1] = y;
            }

            DataSet data = new BoxDataSet(new DoubleDataBox(d),
                    List.of(new ContinuousVariable("X"), new DiscreteVariable("Y", 3)));
            Score score = new BasisFunctionBicScore().getScore(data, parameters(true));

            assertTrue("The parent should improve the score when category " + indifferent + " is the indifferent one",
                    score.localScore(1, 0) > score.localScore(1));
        }
    }

    /**
     * With the per-edge penalty, an edge of d parameters is charged the chi-square quantile on d degrees of freedom
     * at the level that c ln n has on one, instead of c d ln n; the likelihood is untouched.
     */
    @Test
    public void perEdgePenaltyChargesTheQuantile() {
        DataSet data = data(21L, 1, 0, 1);
        double c = 2.0;

        for (boolean oneEquation : new boolean[]{true, false}) {
            Parameters perParameter = parameters(oneEquation);
            perParameter.set(Params.PENALTY_DISCOUNT, c);
            perParameter.set(Params.ADAPTIVE_BASIS_SELECTION, false);
            Parameters perEdge = new Parameters(perParameter);
            perEdge.set(Params.PENALTY_PER_EDGE, true);

            Score a = new BasisFunctionBicScore().getScore(data, perParameter);
            Score b = new BasisFunctionBicScore().getScore(data, perEdge);

            int x = data.getVariables().indexOf(data.getVariable("X"));
            int y = data.getVariables().indexOf(data.getVariable("Y"));

            int d = oneEquation ? 3 : 9;
            double threshold = c * Math.log(N);
            double level = 1.0 - new ChiSquaredDistribution(1).cumulativeProbability(threshold);
            double quantile = new ChiSquaredDistribution(d).inverseCumulativeProbability(1.0 - level);

            double gainPerParameter = a.localScore(y, x) - a.localScore(y);
            double gainPerEdge = b.localScore(y, x) - b.localScore(y);

            assertEquals("one equation " + oneEquation, threshold * d - quantile, gainPerEdge - gainPerParameter,
                    1e-6);
            assertTrue(quantile < threshold * d);
        }
    }

    /**
     * The test and the score list the options they read.
     */
    @Test
    public void wrappersListTheParameters() {
        assertTrue(new BasisFunctionLrt().getParameters().contains(Params.DO_ONE_EQUATION_ONLY));
        assertTrue(new BasisFunctionBicScore().getParameters().contains(Params.DO_ONE_EQUATION_ONLY));
        assertTrue(new BasisFunctionBicScore().getParameters().contains(Params.PENALTY_PER_EDGE));
    }

    /**
     * Simulating from a linear model leaves the caller's Fisher Z settings alone.
     */
    @Test
    public void semSimulationLeavesShrinkageSettingsAlone() {
        RandomUtil.getInstance().setSeed(3L);

        Parameters p = new Parameters();
        p.set(Params.NUM_MEASURES, 6);
        p.set(Params.AVG_DEGREE, 2);
        p.set(Params.SAMPLE_SIZE, 100);
        p.set(Params.NUM_RUNS, 1);

        int shrinkageMode = p.getInt(Params.SHRINKAGE_MODE);
        double lambda = p.getDouble(Params.REGULARIZATION_LAMBDA);

        try {
            new SemSimulation(new RandomForward()).createData(p, true);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }

        assertEquals(shrinkageMode, p.getInt(Params.SHRINKAGE_MODE));
        assertEquals(lambda, p.getDouble(Params.REGULARIZATION_LAMBDA), 0.0);
    }
}
