/// ////////////////////////////////////////////////////////////////////////////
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
/// ////////////////////////////////////////////////////////////////////////////

package edu.cmu.tetrad.test;

import edu.cmu.tetrad.data.CovarianceMatrix;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.search.BossMagDescent;
import edu.cmu.tetrad.search.LvBoss;
import edu.cmu.tetrad.search.LvGrasp;
import edu.cmu.tetrad.search.LvSp;
import edu.cmu.tetrad.search.score.SemBicScore;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Tests of LV-GRaSP and LV-SP: {@link LvGrasp}, {@link LvSp} and their wrappers.
 *
 * @author Claude
 */
public class TestLvGraspAndLvSp {

    /**
     * LV-SP from an oracle returns the true PAG, with stages greedy or not, each DAG projected once or every
     * order projected, and the stage cache on or off. Six measured variables and one latent.
     */
    @Test
    public void lvSpFromAnOracle() throws Exception {
        for (long seed = 1; seed <= 8; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraph(6, 1, 7, 100, 100, 100, false);
            Graph truePag = GraphTransforms.dagToPag(dag, true);

            LvSp search = new LvSp(dag);
            Graph found = GraphUtils.replaceNodes(search.search(), truePag.getNodes());
            assertEquals("seed " + seed, truePag, found);
            assertEquals("seed " + seed, 720, search.getOrdersScored());
            assertEquals("seed " + seed, 0, search.getStagesCapped());
            assertTrue("seed " + seed, search.getFinalMag().paths().isLegalMag());
            assertTrue("seed " + seed, search.getDagsProjected() <= search.getSparsestOrders());
            long once = search.getDagsProjected();
            double score = search.getFinalScore();

            LvSp everyOrder = new LvSp(dag);
            everyOrder.setSkipRepeatedDags(false);
            assertEquals("seed " + seed, truePag, GraphUtils.replaceNodes(everyOrder.search(), truePag.getNodes()));
            assertEquals("seed " + seed, everyOrder.getSparsestOrders(), everyOrder.getDagsProjected());
            assertTrue("seed " + seed, once <= everyOrder.getDagsProjected());
            assertEquals("seed " + seed, score, everyOrder.getFinalScore(), 0.0);

            LvSp greedy = new LvSp(dag);
            greedy.setGreedyStage(true);
            assertEquals("seed " + seed, truePag, GraphUtils.replaceNodes(greedy.search(), truePag.getNodes()));

            LvSp noCache = new LvSp(dag);
            noCache.setStageCache(false);
            assertEquals("seed " + seed, truePag, GraphUtils.replaceNodes(noCache.search(), truePag.getNodes()));
            assertEquals("seed " + seed, once, noCache.getDagsProjected());
        }
    }

    /**
     * LV-BOSS from an oracle returns the true PAG when every DAG of BOSS's class is projected, and is the staged
     * search of BOSS-MD run by the rules: from data it returns what that search returns under the same settings,
     * from one DAG and from the whole class, with greedy stages and without.
     */
    @Test
    public void lvBoss() throws Exception {
        for (long seed = 1; seed <= 8; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraph(9, 3, 11, 100, 100, 100, false);
            Graph truePag = GraphTransforms.dagToPag(dag, true);

            LvBoss oracle = new LvBoss(dag);
            oracle.setNumDags(0);
            assertEquals("seed " + seed, truePag, GraphUtils.replaceNodes(oracle.search(), truePag.getNodes()));
            assertEquals("seed " + seed, 0, oracle.getStagesCapped());
            assertTrue("seed " + seed, oracle.getDagsProjected() >= 1);
            assertTrue("seed " + seed, oracle.getFinalMag().paths().isLegalMag());
            assertEquals("seed " + seed, 9, oracle.getBestOrder().size());

            DataSet data = new SemIm(new SemPm(dag)).simulateData(500, false);
            SemBicScore score = new SemBicScore(new CovarianceMatrix(data));
            score.setPenaltyDiscount(2);

            for (int numDags : new int[]{1, 0}) {
                for (boolean greedy : new boolean[]{false, true}) {
                    String at = "seed " + seed + ", DAGs " + numDags + ", greedy " + greedy;

                    LvBoss search = new LvBoss(score);
                    search.setNumDags(numDags);
                    search.setGreedyStage(greedy);
                    Graph found = search.search();

                    BossMagDescent staged = new BossMagDescent(score);
                    staged.setStaged(true);
                    staged.setStagedByRules(true);
                    staged.setStagedDags(numDags);
                    staged.setStagedExhaustive(!greedy);
                    staged.setMaxStatesPerPass(100000);
                    Graph expected = staged.search();

                    assertEquals(at, expected, GraphUtils.replaceNodes(found, expected.getNodes()));
                    assertEquals(at, staged.getFinalScore(), search.getFinalScore(), 1e-8);
                    assertEquals(at, numDags == 1 ? 1 : staged.getStagedDagsTried(), search.getDagsProjected());
                }
            }
        }
    }

    /**
     * The tieredBackgroundKnowledge parameter in the three wrappers. With it, every edge across tiers comes out
     * directed from the earlier variable to the later; without it, the result is what plain tiers give; and
     * knowledge that is more than tiers is refused.
     */
    @Test
    public void tieredBackgroundKnowledge() throws Exception {
        for (long seed = 401; seed <= 404; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraphRandomForwardEdges(8, 2, 10, 100, 100, 100, false, seed);
            DataSet data = new SemIm(new SemPm(dag)).simulateData(1000, false);

            Knowledge knowledge = new Knowledge();
            List<String> names = data.getVariableNames();
            for (int i = 0; i < names.size(); i++) knowledge.addToTier(2 * i / names.size(), names.get(i));

            List<edu.cmu.tetrad.algcomparison.algorithm.Algorithm> wrappers = List.of(
                    new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvBoss(),
                    new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvGrasp(),
                    new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvSp());

            for (edu.cmu.tetrad.algcomparison.algorithm.Algorithm wrapper : wrappers) {
                String at = "seed " + seed + ", " + wrapper.getDescription();
                assertTrue(at, wrapper.getParameters().contains(Params.TIERED_BACKGROUND_KNOWLEDGE));
                ((edu.cmu.tetrad.algcomparison.utils.AcceptsKnowledge) wrapper).setKnowledge(knowledge);

                Parameters tiered = new Parameters();
                tiered.set(Params.TIERED_BACKGROUND_KNOWLEDGE, true);
                Graph withIt = wrapper.search(data, tiered);
                int across = 0;

                for (Edge edge : withIt.getEdges()) {
                    String a = edge.getNode1().getName(), b = edge.getNode2().getName();
                    if (knowledge.isForbiddenByTiers(b, a)) {
                        assertEquals(at + ": " + edge, Edges.directedEdge(edge.getNode1(), edge.getNode2()), edge);
                        across++;
                    } else if (knowledge.isForbiddenByTiers(a, b)) {
                        assertEquals(at + ": " + edge, Edges.directedEdge(edge.getNode2(), edge.getNode1()), edge);
                        across++;
                    }
                }

                assertTrue(at, across > 0);

                // Without the parameter the tiers are plain tiers, as before.
                Graph plain = wrapper.search(data, new Parameters());
                Parameters off = new Parameters();
                off.set(Params.TIERED_BACKGROUND_KNOWLEDGE, false);
                assertEquals(at, plain, wrapper.search(data, off));

                // Knowledge that is more than tiers is refused.
                Knowledge more = new Knowledge(knowledge);
                more.setForbidden(names.get(0), names.get(1));
                ((edu.cmu.tetrad.algcomparison.utils.AcceptsKnowledge) wrapper).setKnowledge(more);

                try {
                    wrapper.search(data, tiered);
                    fail(at + ": ran with knowledge that is more than tiers");
                } catch (IllegalArgumentException expected) {
                    assertNotNull(at, expected.getMessage());
                }
            }
        }
    }

    /**
     * With BOSS in place of GRaSP in phase one, LV-GRaSP from an oracle still returns the true PAG, and the
     * default is still GRaSP.
     */
    @Test
    public void lvGraspStartingWithBoss() throws Exception {
        for (long seed = 1; seed <= 8; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraph(9, 3, 11, 100, 100, 100, false);
            Graph truePag = GraphTransforms.dagToPag(dag, true);

            LvGrasp withBoss = new LvGrasp(dag);
            withBoss.setStartWithBoss(true);
            assertEquals("seed " + seed, truePag, GraphUtils.replaceNodes(withBoss.search(), truePag.getNodes()));
            assertEquals("seed " + seed, 9, withBoss.getGraspOrder().size());
            assertTrue("seed " + seed, withBoss.getFinalMag().paths().isLegalMag());

            LvGrasp byDefault = new LvGrasp(dag);
            LvGrasp withGrasp = new LvGrasp(dag);
            withGrasp.setStartWithBoss(false);
            byDefault.search();
            withGrasp.search();
            assertEquals("seed " + seed, withGrasp.getGraspOrder(), byDefault.getGraspOrder());
        }
    }

    /**
     * LV-GRaSP from an oracle returns the true PAG with no bound on the covered tucks, in the same variants. Nine
     * measured variables and three latent.
     */
    @Test
    public void lvGraspFromAnOracle() throws Exception {
        long hits = 0;

        for (long seed = 1; seed <= 8; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraph(9, 3, 11, 100, 100, 100, false);
            Graph truePag = GraphTransforms.dagToPag(dag, true);

            LvGrasp search = new LvGrasp(dag);
            Graph found = GraphUtils.replaceNodes(search.search(), truePag.getNodes());
            assertEquals("seed " + seed, truePag, found);
            assertEquals("seed " + seed, 0, search.getStagesCapped());
            assertTrue("seed " + seed, search.getFinalMag().paths().isLegalMag());
            assertEquals("seed " + seed, 9, search.getGraspOrder().size());
            assertEquals("seed " + seed, 9, search.getBestOrder().size());
            long once = search.getDagsProjected();
            double score = search.getFinalScore();
            hits += search.getStageCacheHits();

            LvGrasp noCache = new LvGrasp(dag);
            noCache.setStageCache(false);
            assertEquals("seed " + seed, truePag, GraphUtils.replaceNodes(noCache.search(), truePag.getNodes()));
            assertEquals("seed " + seed, 0, noCache.getStageCacheHits());
            assertEquals("seed " + seed, score, noCache.getFinalScore(), 0.0);

            LvGrasp everyOrder = new LvGrasp(dag);
            everyOrder.setSkipRepeatedDags(false);
            assertEquals("seed " + seed, truePag, GraphUtils.replaceNodes(everyOrder.search(), truePag.getNodes()));
            assertTrue("seed " + seed, once <= everyOrder.getDagsProjected());

            LvGrasp greedy = new LvGrasp(dag);
            greedy.setGreedyStage(true);
            assertEquals("seed " + seed, truePag, GraphUtils.replaceNodes(greedy.search(), truePag.getNodes()));

            // Depth zero projects GRaSP's order alone; the result is still a legal MAG.
            LvGrasp alone = new LvGrasp(dag);
            alone.setCoveredDepth(0);
            alone.search();
            assertEquals("seed " + seed, 1, alone.getDagsProjected());
            assertTrue("seed " + seed, alone.getFinalMag().paths().isLegalMag());
            assertTrue("seed " + seed, alone.getFinalScore() <= score);
        }

        assertTrue("the stage cache was never used", hits > 0);
    }

    /**
     * LV-SP refuses more than nine variables, and says why.
     */
    @Test
    public void lvSpRefusesTenVariables() throws Exception {
        RandomUtil.getInstance().setSeed(1);
        Graph dag = RandomGraph.randomGraph(10, 0, 10, 100, 100, 100, false);

        try {
            new LvSp(dag).search();
            fail("ten variables were accepted");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("at most 9"));
        }
    }

    /**
     * Knowledge that says nothing changes nothing: the same PAG, the same score and the same number of orders
     * projected as with no knowledge given.
     */
    @Test
    public void emptyKnowledgeChangesNothing() throws Exception {
        for (long seed = 1; seed <= 4; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraph(7, 2, 9, 100, 100, 100, false);

            LvGrasp plain = new LvGrasp(dag);
            Graph a = plain.search();
            LvGrasp withEmpty = new LvGrasp(dag);
            withEmpty.setKnowledge(new Knowledge());
            Graph b = withEmpty.search();
            assertEquals("seed " + seed, a, b);
            assertEquals("seed " + seed, plain.getDagsProjected(), withEmpty.getDagsProjected());
            assertEquals("seed " + seed, plain.getFinalScore(), withEmpty.getFinalScore(), 0.0);

            LvSp plainSp = new LvSp(dag);
            Graph c = plainSp.search();
            LvSp withEmptySp = new LvSp(dag);
            withEmptySp.setKnowledge(null);
            assertEquals("seed " + seed, c, withEmptySp.search());
            assertEquals("seed " + seed, plainSp.getDagsProjected(), withEmptySp.getDagsProjected());
        }
    }

    /**
     * From sample, with tiers and required edges that are true of the generating DAG: the MAG kept has every
     * required edge and no forbidden directed edge, and the order it came from keeps the tiers.
     */
    @Test
    public void knowledgeIsKeptFromSample() throws Exception {
        for (long seed = 301; seed <= 304; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraphRandomForwardEdges(8, 2, 10, 100, 100, 100, false, seed);
            DataSet data = new SemIm(new SemPm(dag)).simulateData(1000, false);

            List<Node> measured = new ArrayList<>();
            for (Node node : dag.getNodes()) if (node.getNodeType() == NodeType.MEASURED) measured.add(node);
            Knowledge knowledge = new Knowledge();
            for (int i = 0; i < measured.size(); i++) {
                knowledge.addToTier(2 * i / measured.size(), measured.get(i).getName());
            }

            int numRequired = 0;
            for (Edge e : dag.getEdges()) {
                if (numRequired == 2) break;
                Node tail = Edges.getDirectedEdgeTail(e), head = Edges.getDirectedEdgeHead(e);
                if (tail.getNodeType() == NodeType.MEASURED && head.getNodeType() == NodeType.MEASURED) {
                    knowledge.setRequired(tail.getName(), head.getName());
                    numRequired++;
                }
            }

            SemBicScore score = new SemBicScore(new CovarianceMatrix(data));

            LvGrasp grasp = new LvGrasp(score);
            grasp.setKnowledge(knowledge);
            grasp.search();
            check(seed, "LV-GRaSP", knowledge, grasp.getFinalMag(), grasp.getBestOrder());

            LvSp sp = new LvSp(score);
            sp.setKnowledge(knowledge);
            sp.search();
            check(seed, "LV-SP", knowledge, sp.getFinalMag(), sp.getBestOrder());
        }
    }

    private static void check(long seed, String name, Knowledge knowledge, Graph mag, List<Node> order) {
        String at = name + ", seed " + seed;
        assertTrue(at, mag.paths().isLegalMag());

        for (Node x : mag.getNodes()) {
            for (Node y : mag.getNodes()) {
                if (x == y) continue;

                if (knowledge.isRequired(x.getName(), y.getName())) {
                    assertTrue(at + ": required " + x + " --> " + y + " missing", mag.isParentOf(x, y));
                }

                if (knowledge.isForbidden(x.getName(), y.getName())) {
                    assertFalse(at + ": forbidden " + x + " --> " + y + " present", mag.isParentOf(x, y));
                }
            }
        }

        for (int i = 0; i < order.size(); i++) {
            for (int j = 0; j < i; j++) {
                assertFalse(at + ": " + order.get(j) + " before " + order.get(i) + " against the tiers",
                        knowledge.isInWhichTier(order.get(j)) > knowledge.isInWhichTier(order.get(i)));
            }
        }
    }

    /**
     * The wrappers: their parameters, a run from data with each MAG score, and a run from a true graph as an
     * oracle. The two older searches are deprecated and so not offered.
     */
    @Test
    public void wrappers() throws Exception {
        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvGrasp grasp =
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvGrasp();
        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvSp sp =
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvSp();

        assertEquals(List.of(Params.LV_GREEDY_STAGE, Params.LV_MAX_GRAPHS_PER_STAGE, Params.LV_COVERED_DEPTH,
                Params.LV_SKIP_REPEATED_DAGS, Params.MAG_DESCENT_EXACT_SCORE, Params.LV_START_WITH_BOSS,
                Params.USE_BES_DEFAULT_TRUE, Params.GRASP_DEPTH, Params.GRASP_SINGULAR_DEPTH,
                Params.GRASP_NONSINGULAR_DEPTH, Params.GRASP_ORDERED_ALG,
                Params.USE_DATA_ORDER, Params.NUM_STARTS,
                Params.TIERED_BACKGROUND_KNOWLEDGE, Params.VERBOSE), grasp.getParameters());
        assertEquals(List.of(Params.LV_GREEDY_STAGE, Params.LV_MAX_GRAPHS_PER_STAGE, Params.LV_SKIP_REPEATED_DAGS,
                Params.MAG_DESCENT_EXACT_SCORE, Params.TIERED_BACKGROUND_KNOWLEDGE, Params.VERBOSE), sp.getParameters());

        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvBoss boss =
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvBoss();
        assertEquals(List.of(Params.LV_GREEDY_STAGE, Params.LV_MAX_GRAPHS_PER_STAGE, Params.MAG_DESCENT_STAGED_DAGS,
                Params.MAG_DESCENT_EXACT_SCORE, Params.USE_BES_DEFAULT_TRUE, Params.NUM_STARTS,
                Params.TIERED_BACKGROUND_KNOWLEDGE, Params.VERBOSE),
                boss.getParameters());

        // The registered defaults.
        Parameters parameters = new Parameters();
        assertFalse(parameters.getBoolean(Params.LV_GREEDY_STAGE));
        assertEquals(100000, parameters.getInt(Params.LV_MAX_GRAPHS_PER_STAGE));
        assertEquals(-1, parameters.getInt(Params.LV_COVERED_DEPTH));
        assertTrue(parameters.getBoolean(Params.LV_SKIP_REPEATED_DAGS));

        RandomUtil.getInstance().setSeed(11);
        Graph dag = RandomGraph.randomGraph(6, 1, 7, 100, 100, 100, false);
        DataSet data = new SemIm(new SemPm(dag)).simulateData(500, false);

        for (boolean exact : new boolean[]{false, true}) {
            Parameters p = new Parameters();
            p.set(Params.MAG_DESCENT_EXACT_SCORE, exact);
            Graph a = grasp.search(data, p);
            Graph b = sp.search(data, p);
            assertEquals(6, a.getNumNodes());
            assertEquals(6, boss.search(data, p).getNumNodes());
            assertEquals(6, b.getNumNodes());
        }

        Graph truePag = GraphTransforms.dagToPag(dag, true);
        grasp.setGraph(dag);
        sp.setGraph(dag);
        assertEquals(truePag, GraphUtils.replaceNodes(grasp.search(null, new Parameters()), truePag.getNodes()));
        assertEquals(truePag, GraphUtils.replaceNodes(sp.search(null, new Parameters()), truePag.getNodes()));

        boss.setGraph(dag);
        Parameters everyDag = new Parameters();
        everyDag.set(Params.MAG_DESCENT_STAGED_DAGS, 0);
        assertEquals(truePag, GraphUtils.replaceNodes(boss.search(null, everyDag), truePag.getNodes()));

        try {
            new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvSp().search(null, new Parameters());
            fail("ran with neither data nor a graph");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("LV-SP needs data"));
        }

        assertNotNull(edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent.class
                .getAnnotation(Deprecated.class));
        assertNotNull(edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescentStaged.class
                .getAnnotation(Deprecated.class));
        assertNull(edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvGrasp.class.getAnnotation(Deprecated.class));
        assertNull(edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvSp.class.getAnnotation(Deprecated.class));
    }
}
