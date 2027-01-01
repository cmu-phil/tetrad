///////////////////////////////////////////////////////////////////////////////
// For information as to what this class does, see the Javadoc, below.       //
//                                                                           //
// Copyright (C) 2026 by Joseph Ramsey, Peter Spirtes, Clark Glymour,        //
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

import edu.cmu.tetrad.data.ContinuousVariable;
import edu.cmu.tetrad.data.CovarianceMatrix;
import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.data.missing.TestwiseCovariance;
import edu.cmu.tetrad.data.missing.TestwiseRows;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphNode;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.NodeType;
import edu.cmu.tetrad.search.Bfci;
import edu.cmu.tetrad.search.Fcit;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.search.score.SemBicScore;
import edu.cmu.tetrad.search.test.IndTestFisherZ;
import edu.cmu.tetrad.search.test.IndependenceResult;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.Matrix;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Tests for two of the problems Clark Glymour reported in December 2026: the *-FCI searches and FCIT conditioning
 * on variables that the tiers place later than both variables under test, and the test-wise deletion caches growing
 * without bound.
 */
public class TestTierPoolsAndTestwiseCaches {

    /**
     * Constructs a new test.
     */
    public TestTierPoolsAndTestwiseCaches() {
    }

    /**
     * BFCI with tiers must not test a pair of variables given a variable in a later tier than both.
     */
    @Test
    public void bfciDoesNotConditionOnVariablesLaterThanBoth() throws Exception {
        assertNoTestOnALaterTier((test, score, knowledge) -> {
            Bfci bfci = new Bfci(test, score);
            bfci.setKnowledge(knowledge);
            bfci.search();
        });
    }

    /**
     * FCIT with tiers must not test a pair of variables given a variable in a later tier than both: its search for
     * a separating set withholds such variables from the recursive-blocking traversal and from every set it tests.
     */
    @Test
    public void fcitDoesNotConditionOnVariablesLaterThanBoth() throws Exception {
        assertNoTestOnALaterTier((test, score, knowledge) -> {
            Fcit fcit = new Fcit(test, score);
            fcit.setKnowledge(knowledge);
            fcit.search();
        });
    }

    /**
     * Runs the search on simulated data with tiers and fails if it tested a pair of variables given a variable in
     * a later tier than both. Twelve measured variables and three latent ones, in causal order; the measured
     * variables are put in four tiers of three in that order.
     */
    private static void assertNoTestOnALaterTier(TieredSearch search) throws Exception {
        RandomUtil.getInstance().setSeed(4821L);
        Random r = new Random(4821L);

        int numNodes = 15;
        List<Node> nodes = new ArrayList<>();
        List<Integer> latent = List.of(2, 7, 11);

        for (int i = 0; i < numNodes; i++) {
            if (latent.contains(i)) {
                Node l = new GraphNode("L" + i);
                l.setNodeType(NodeType.LATENT);
                nodes.add(l);
            } else {
                nodes.add(new ContinuousVariable("X" + i));
            }
        }

        Graph g = new EdgeListGraph(nodes);

        for (int i = 0; i < numNodes; i++) {
            for (int j = i + 1; j < numNodes; j++) {
                if (r.nextDouble() < 4.0 / (numNodes - 1)) g.addDirectedEdge(nodes.get(i), nodes.get(j));
            }
        }

        DataSet data = new SemIm(new SemPm(g)).simulateData(1000, false);
        List<Node> keep = new ArrayList<>(data.getVariables());
        keep.removeIf(n -> n.getName().startsWith("L"));
        data = data.subsetColumns(keep);

        Knowledge knowledge = new Knowledge();
        Map<String, Integer> tier = new HashMap<>();

        for (int i = 0; i < keep.size(); i++) {
            knowledge.addToTier(i / 3, keep.get(i).getName());
            tier.put(keep.get(i).getName(), i / 3);
        }

        List<String> laterThanBoth = new ArrayList<>();
        int[] calls = {0};
        IndependenceTest fisherZ = new IndTestFisherZ(data, 0.01);

        IndependenceTest recording = new IndependenceTest() {
            @Override
            public IndependenceResult checkIndependence(Node x, Node y, Set<Node> z) throws InterruptedException {
                int later = Math.max(tier.get(x.getName()), tier.get(y.getName()));

                synchronized (calls) {
                    calls[0]++;

                    for (Node c : z) {
                        if (tier.get(c.getName()) > later) laterThanBoth.add(x + " _||_ " + y + " | " + z);
                    }
                }

                return fisherZ.checkIndependence(x, y, z);
            }

            @Override
            public List<Node> getVariables() {
                return fisherZ.getVariables();
            }

            @Override
            public DataModel getData() {
                return fisherZ.getData();
            }

            @Override
            public boolean isVerbose() {
                return false;
            }

            @Override
            public void setVerbose(boolean verbose) {
            }

            @Override
            public double getAlpha() {
                return fisherZ.getAlpha();
            }
        };

        SemBicScore score = new SemBicScore(new CovarianceMatrix(data));
        score.setPenaltyDiscount(2.0);

        search.run(recording, score, knowledge);

        assertTrue("The search made no tests.", calls[0] > 0);
        assertTrue(laterThanBoth.size() + " of " + calls[0] + " tests conditioned on a variable in a later tier "
                   + "than both variables tested, the first being " + (laterThanBoth.isEmpty() ? "" : laterThanBoth.get(0)),
                laterThanBoth.isEmpty());
    }

    /**
     * A search to be run with a test, a score and tiers.
     */
    private interface TieredSearch {
        void run(IndependenceTest test, Score score, Knowledge knowledge) throws Exception;
    }

    /**
     * The rows complete on a column set are the rows complete on its incomplete columns, so column sets differing
     * only in fully observed columns must share one cache entry, and a fully observed column set must need none.
     */
    @Test
    public void rowCacheIsKeyedOnIncompleteColumns() {
        int n = 300;
        Random r = new Random(17);
        Matrix m = new Matrix(n, 4);
        List<Integer> expected = new ArrayList<>();

        for (int i = 0; i < n; i++) {
            for (int j = 0; j < 4; j++) m.set(i, j, r.nextGaussian());

            if (r.nextDouble() < 0.2) {
                m.set(i, 0, Double.NaN);
            } else {
                expected.add(i);
            }
        }

        TestwiseRows rows = TestwiseRows.forMatrix(m);
        rows.clearCache();

        assertEquals(expected, rows.validRows(new int[]{0, 1}));
        assertEquals(expected, rows.validRows(new int[]{2, 0}));
        assertEquals(expected, rows.validRows(new int[]{3, 2, 1, 0}));
        assertEquals(1, rows.cacheSize());

        List<Integer> all = rows.validRows(new int[]{1, 2, 3});
        assertEquals(n, all.size());
        for (int i = 0; i < n; i++) assertEquals(i, (int) all.get(i));
        assertEquals(1, rows.cacheSize());

        // A proper subset of the rows is filtered and not cached.
        List<Integer> half = new ArrayList<>();
        for (int i = 0; i < n; i += 2) half.add(i);
        List<Integer> expectedHalf = new ArrayList<>(half);
        expectedHalf.retainAll(expected);
        assertEquals(expectedHalf, rows.validRows(new int[]{0, 3}, half));
        assertEquals(1, rows.cacheSize());

        // A cached family reports the same rows, count and covariance as a direct calculation.
        TestwiseCovariance.Family family = new TestwiseCovariance(m).family(new int[]{0, 2});
        assertEquals(expected, family.rows());
        assertEquals(expected.size(), family.n());

        double mean0 = 0, mean2 = 0;
        for (int i : expected) {
            mean0 += m.get(i, 0);
            mean2 += m.get(i, 2);
        }
        mean0 /= expected.size();
        mean2 /= expected.size();

        double cov = 0;
        for (int i : expected) cov += (m.get(i, 0) - mean0) * (m.get(i, 2) - mean2);
        cov /= expected.size() - 1;

        assertEquals(cov, family.cov().get(0, 1), 1e-12);
    }
}
