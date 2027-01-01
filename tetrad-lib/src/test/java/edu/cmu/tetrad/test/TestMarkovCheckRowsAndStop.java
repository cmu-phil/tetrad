package edu.cmu.tetrad.test;

import edu.cmu.tetrad.algcomparison.independence.FisherZ;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.EmCovarianceEstimator;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.search.ConditioningSetType;
import edu.cmu.tetrad.search.MarkovCheck;
import edu.cmu.tetrad.search.test.IndependenceResult;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.search.test.RowsSettable;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The Markov checker and the rows of its test, and stopping the check.
 *
 * <p>Until 2026-11-30 the checker set the rows of its test before every fact, at any fraction. At a fraction of 1
 * that is every row, which the test already uses, but setting rows makes a test throw away what it computed from the
 * whole data set. BF-LRT under the EM missing-data policy then reran the whole EM estimate for each fact, and that
 * estimate could not be interrupted, so the Stop button waited for it. Fisher Z dropped the covariance matrix it was
 * built with, so under the EM policy the check was silently run with test-wise deletion.</p>
 */
public class TestMarkovCheckRowsAndStop {

    private static final int NUM_VARIABLES = 10;
    private static final int NUM_ROWS = 600;

    private static Graph dag() {
        RandomUtil.getInstance().setSeed(11);
        return RandomGraph.randomGraphRandomForwardEdges(NUM_VARIABLES, 0, 15, 100, 100, 100, false, 11);
    }

    /**
     * Linear Gaussian data from the graph, with a tenth of the values of every other column missing.
     */
    private static DataSet dataWithMissing(Graph dag) {
        DataSet data;
        try {
            data = new SemIm(new SemPm(dag), new Parameters()).simulateData(NUM_ROWS, false);
        } catch (Exception e) {
            throw new IllegalStateException("Could not simulate the data.", e);
        }

        Random r = new Random(5);
        for (int j = 0; j < NUM_VARIABLES; j += 2) {
            for (int i = 0; i < NUM_ROWS; i++) {
                if (r.nextDouble() < 0.1) data.setDouble(i, j, Double.NaN);
            }
        }

        return data;
    }

    private static IndependenceTest fisherZ(DataSet data, String policy) {
        Parameters parameters = new Parameters();
        parameters.set(Params.MISSING_DATA_POLICY, policy);
        return new FisherZ().getTest(data, parameters);
    }

    /**
     * The given test, with its setRows calls counted and recorded, and optionally throwing as an interrupted test
     * would from checkIndependence.
     */
    private static IndependenceTest watched(IndependenceTest real, AtomicInteger setRowsCalls,
                                            List<Integer> lastRowCount, boolean throwInterrupted) {
        return (IndependenceTest) Proxy.newProxyInstance(TestMarkovCheckRowsAndStop.class.getClassLoader(),
                new Class<?>[]{IndependenceTest.class, RowsSettable.class}, (proxy, method, args) -> {
                    if (method.getName().equals("setRows")) {
                        setRowsCalls.incrementAndGet();
                        lastRowCount.clear();
                        lastRowCount.add(((List<?>) args[0]).size());
                    }

                    if (throwInterrupted && method.getName().equals("checkIndependence")) {
                        // What a test does that polls for a stop and has no checked exception to throw.
                        throw new IllegalStateException("stopped", new InterruptedException("stopped"));
                    }

                    try {
                        return method.invoke(real, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    private static int numFacts(Graph dag) {
        return MarkovCheck.computeAllImpliedFacts(dag, ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY).size();
    }

    /**
     * At a fraction of 1 the test's rows are not touched; below 1 they are set for each fact; back at 1 they are set
     * once more, to all the rows.
     */
    @Test
    public void rowsAreSetOnlyWhenSubsampling() {
        Graph dag = dag();
        DataSet data = dataWithMissing(dag);
        AtomicInteger calls = new AtomicInteger();
        List<Integer> lastRowCount = new ArrayList<>();
        IndependenceTest test = watched(fisherZ(data, "testwise"), calls, lastRowCount, false);

        MarkovCheck check = new MarkovCheck(dag, test, ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY);
        int facts = numFacts(dag);
        assertTrue("Too few facts for this to test anything: " + facts, facts >= 10);

        check.generateResults(true, true);
        assertEquals("setRows calls at fraction 1", 0, calls.get());
        assertEquals(facts, check.getNumTests(true));

        check.setFractionResample(0.5);
        check.generateResults(true, true);
        assertEquals("setRows calls at fraction 0.5", facts, calls.get());
        assertEquals("rows in the last subsample", NUM_ROWS / 2, (int) lastRowCount.getFirst());

        calls.set(0);
        check.setFractionResample(1.0);
        check.generateResults(true, true);
        assertEquals("setRows calls on going back to fraction 1", 1, calls.get());
        assertEquals("rows after going back to fraction 1", NUM_ROWS, (int) lastRowCount.getFirst());

        calls.set(0);
        check.generateResults(true, true);
        assertEquals("setRows calls at fraction 1, second run", 0, calls.get());
    }

    /**
     * Under the EM policy the checker reports the p-values of the test it was given, which are those of the EM
     * covariance matrix and differ from those of test-wise deletion.
     */
    @Test
    public void emPolicyIsWhatTheCheckerTests() throws InterruptedException {
        Graph dag = dag();
        DataSet data = dataWithMissing(dag);

        MarkovCheck check = new MarkovCheck(dag, fisherZ(data, "em"),
                ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY);
        check.generateResults(true, true);

        IndependenceTest em = fisherZ(data, "em");
        IndependenceTest testwise = fisherZ(data, "testwise");

        double maxFromEm = 0.0, maxFromTestwise = 0.0;

        for (IndependenceResult r : check.getResults(true)) {
            Node x = em.getVariable(r.getFact().getX().getName());
            Node y = em.getVariable(r.getFact().getY().getName());
            Set<Node> z = new HashSet<>();
            Set<Node> zTestwise = new HashSet<>();
            for (Node n : r.getFact().getZ()) {
                z.add(em.getVariable(n.getName()));
                zTestwise.add(testwise.getVariable(n.getName()));
            }

            maxFromEm = Math.max(maxFromEm, Math.abs(r.getPValue() - em.checkIndependence(x, y, z).getPValue()));
            maxFromTestwise = Math.max(maxFromTestwise, Math.abs(r.getPValue() - testwise.checkIndependence(
                    testwise.getVariable(x.getName()), testwise.getVariable(y.getName()), zTestwise).getPValue()));
        }

        assertEquals("The checker's p-values are not those of the EM test it was given.", 0.0, maxFromEm, 1e-12);
        assertTrue("EM and test-wise deletion gave the same p-values, so this data cannot tell them apart.",
                maxFromTestwise > 1e-3);
    }

    /**
     * The EM estimate stops when its thread is interrupted, reporting it unchecked with an InterruptedException as
     * the cause and leaving the interrupt flag set.
     */
    @Test
    public void emEstimateStopsOnInterrupt() {
        DataSet data = dataWithMissing(dag());

        Thread.currentThread().interrupt();

        try {
            EmCovarianceEstimator.estimateCovariance(data);
            fail("The EM estimate ran to the end on an interrupted thread.");
        } catch (CancellationException e) {
            assertTrue("The cause is not an InterruptedException: " + e.getCause(),
                    e.getCause() instanceof InterruptedException);
            assertTrue("The interrupt flag was cleared.", Thread.currentThread().isInterrupted());
        } finally {
            // Clear the flag so that it does not reach the next test.
            assertTrue(Thread.interrupted());
        }

        // And it still runs when not interrupted.
        assertEquals(NUM_VARIABLES, EmCovarianceEstimator.estimateCovariance(data).getDimension());
    }

    /**
     * A test that reports an interruption ends the check: nothing is counted as a failed test, and the interrupt
     * flag is set for the caller to see.
     */
    @Test
    public void interruptedTestIsAStopNotAFailure() {
        Graph dag = dag();
        DataSet data = dataWithMissing(dag);
        IndependenceTest test = watched(fisherZ(data, "testwise"), new AtomicInteger(), new ArrayList<>(), true);

        MarkovCheck check = new MarkovCheck(dag, test, ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY);

        try {
            check.generateResults(true, true);

            assertEquals("An interruption was counted as a failed test.", 0, check.getTestFailureCount());
            assertEquals(0, check.getNumTests(true));
            assertTrue("The interrupt flag was not set.", Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }

        assertFalse(Thread.currentThread().isInterrupted());
    }
}
