package edu.cmu.tetrad.test;

import edu.cmu.tetrad.algcomparison.score.DegenerateGaussianBicScore;
import edu.cmu.tetrad.algcomparison.score.SemBicScore;
import edu.cmu.tetrad.algcomparison.utils.TakesScoreWrapper;
import edu.cmu.tetrad.data.ContinuousVariable;
import edu.cmu.tetrad.data.CovarianceMatrix;
import edu.cmu.tetrad.data.DataModelList;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DataType;
import edu.cmu.tetrad.data.Discretizer;
import edu.cmu.tetrad.data.ICovarianceMatrix;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.search.utils.MagToPag;
import edu.cmu.tetrad.search.BossMagDescent;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Tests for {@link BossMagDescent}, the score-only backward step in MAG space. Population covariance
 * matrices throughout, so nothing here speaks to behavior from sample.
 *
 * @author Claude
 */
public class TestBossMagDescent {

    /**
     * The implementation of Zhang and Spirtes' Lemma 1 and Lemma 2 agrees with the definition: a change
     * is reported legitimate exactly when the changed graph is a legal MAG with the same PAG.
     */
    @Test
    public void legitimacyConditionsMatchBruteForce() {
        RandomUtil.getInstance().setSeed(4242L);
        int checked = 0, legitimate = 0;

        for (int rep = 0; rep < 40; rep++) {
            int measured = 5 + rep % 3;
            Graph dag = RandomGraph.randomGraph(measured + 2, 2, measured + 3 + rep % 4, 100, 100, 100, false);
            Graph mag = GraphTransforms.dagToMag(dag);
            Graph pag = new MagToPag(mag).convert(false, true);

            for (Edge e : new ArrayList<>(mag.getEdges())) {
                for (int k = 0; k < 2; k++) {
                    Node p = k == 0 ? e.getNode1() : e.getNode2(), q = k == 0 ? e.getNode2() : e.getNode1();
                    Graph changed = new EdgeListGraph(mag);
                    changed.removeEdge(p, q);
                    boolean claim;

                    if (mag.isParentOf(p, q)) {
                        claim = BossMagDescent.legitimateToBidirected(mag, p, q);
                        changed.addBidirectedEdge(p, q);

                        Graph reversed = new EdgeListGraph(mag);
                        reversed.removeEdge(p, q);
                        reversed.addDirectedEdge(q, p);
                        assertEquals("reversal of " + e + " in " + mag, sameClass(reversed, pag),
                                BossMagDescent.legitimateReversal(mag, p, q));
                    } else if (Edges.isBidirectedEdge(e)) {
                        claim = BossMagDescent.legitimateToDirected(mag, p, q);
                        changed.addDirectedEdge(p, q);
                    } else {
                        continue;
                    }

                    assertEquals("mark change of " + e + ", tail at " + p + ", in " + mag, sameClass(changed, pag), claim);
                    checked++;
                    if (claim) legitimate++;
                }
            }
        }

        assertTrue("The stream should exercise both outcomes.", legitimate > 20 && checked - legitimate > 20);
    }

    /**
     * Truth c --> a <-> b <-- d. From the sparsest DAG with a --> b the truth is one mark change and one
     * deletion away; with no mark change allowed, nothing can be deleted.
     */
    @Test
    public void coveringEdgeIsRemovedAfterOneMarkChange() throws Exception {
        Fixture f = canonical();

        Graph start = graph(f.vars, "c-->a", "a-->b", "c-->b", "d-->b");

        BossMagDescent search = new BossMagDescent(f.cov);
        search.setMaxMarkChanges(0);
        assertEquals("No plain deletion should be accepted.", 4, search.descend(start).getNumEdges());

        search.setMaxMarkChanges(1);
        Graph mag = search.descend(start);
        assertTrue(mag.paths().isLegalMag());
        assertEquals(f.truePag, new MagToPag(mag).convert(false, true));
        assertEquals(1, search.getMoves().size());
        assertTrue(search.getFinalScore() > search.getStartScore());
    }

    /**
     * The same truth from the other DAG of BOSS's class, with c --- a turned the wrong way. The edge between
     * a and c has to be reversed or made bidirected first, so two changes; this is why the default is two.
     */
    @Test
    public void wrongRepresentativeNeedsTwoChanges() throws Exception {
        Fixture f = canonical();

        Graph start = graph(f.vars, "a-->c", "c-->b", "a-->b", "d-->b");

        BossMagDescent search = new BossMagDescent(f.cov);
        search.setMaxMarkChanges(1);
        assertEquals("One change should not be enough from this DAG.", 4, search.descend(start).getNumEdges());

        search.setMaxMarkChanges(2);
        Graph mag = search.descend(start);
        assertTrue(mag.paths().isLegalMag());
        assertEquals(f.truePag, new MagToPag(mag).convert(false, true));
    }

    /**
     * The cap on equivalent MAGs visited per pass. At 1 only the current MAG is visited, so a large number of
     * changes behaves as none; a pass that stops at the cap is counted; and with room to work, a large number of
     * changes still reaches the truth without the cap being hit.
     */
    @Test
    public void capOnEquivalentMagsVisited() throws Exception {
        Fixture f = canonical();
        Graph start = graph(f.vars, "a-->c", "c-->b", "a-->b", "d-->b");

        BossMagDescent search = new BossMagDescent(f.cov);
        search.setMaxMarkChanges(20);
        search.setMaxStatesPerPass(1);
        assertEquals("With one state per pass nothing should be deletable.", 4, search.descend(start).getNumEdges());
        assertEquals(1, search.getMaxStatesInAPass());
        assertTrue(search.getPassesCapped() >= 1);

        search.setMaxStatesPerPass(1000);
        Graph mag = search.descend(start);
        assertEquals(f.truePag, new MagToPag(mag).convert(false, true));
        assertEquals(0, search.getPassesCapped());
        assertTrue(search.getMaxStatesInAPass() > 1);
    }

    /**
     * Knowledge constrains the moves it should. A required edge is not made bidirected and not deleted. Where
     * a reversal would give a forbidden edge, the search reaches the same equivalence class through a
     * bidirected edge, which the knowledge allows. A start graph that violates the knowledge is counted. (The
     * knowledge in the first and third cases is false of the truth; the point is the mechanism.)
     */
    @Test
    public void knowledgeBlocksMoves() throws Exception {
        Fixture f = canonical();
        Graph start = graph(f.vars, "c-->a", "a-->b", "c-->b", "d-->b");

        // Without knowledge: a --> b becomes a <-> b and c --> b is deleted.
        BossMagDescent search = new BossMagDescent(f.cov);
        assertEquals(3, search.descend(start).getNumEdges());

        // Required a --> b: the mark change is not allowed, so nothing can be deleted.
        Knowledge requiredAb = new Knowledge();
        requiredAb.setRequired("a", "b");
        search.setKnowledge(requiredAb);
        Graph mag = search.descend(start);
        assertEquals(4, mag.getNumEdges());
        assertTrue(mag.isParentOf(mag.getNode("a"), mag.getNode("b")));
        assertEquals(0, search.getStartKnowledgeViolations());

        // Required c --> b: the edge whose deletion would pay is kept.
        Knowledge requiredCb = new Knowledge();
        requiredCb.setRequired("c", "b");
        search.setKnowledge(requiredCb);
        mag = search.descend(start);
        assertEquals(4, mag.getNumEdges());
        assertTrue(mag.isParentOf(mag.getNode("c"), mag.getNode("b")));

        // From the other DAG of the class, forbidding c --> a rules out reversing a --> c. The covering edge
        // still goes, by way of a <-> c, which is in the same equivalence class as the truth and has the
        // arrowhead at c that the knowledge asks for.
        Graph other = graph(f.vars, "a-->c", "c-->b", "a-->b", "d-->b");
        Knowledge forbiddenCa = new Knowledge();
        forbiddenCa.setForbidden("c", "a");
        search.setKnowledge(forbiddenCa);
        mag = search.descend(other);
        assertEquals(3, mag.getNumEdges());
        assertTrue(Edges.isBidirectedEdge(mag.getEdge(mag.getNode("a"), mag.getNode("c"))));
        assertTrue(mag.paths().isLegalMag());
        assertEquals(f.truePag, new MagToPag(mag).convert(false, true));
        assertEquals(0, search.getStartKnowledgeViolations());

        // A start graph that already has the forbidden edge is counted, and the edge is not repaired.
        mag = search.descend(start);
        assertEquals(1, search.getStartKnowledgeViolations());
    }

    /**
     * From sample, with tiers and required edges that are true of the generating DAG: the BOSS start satisfies
     * the knowledge, the final MAG has every required edge and no forbidden directed edge, and the PAG has an
     * arrowhead wherever the knowledge calls for one. Also through the wrapper.
     */
    @Test
    public void knowledgeIsKeptFromSample() throws Exception {
        for (long seed = 301; seed <= 306; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraphRandomForwardEdges(18, 3, 26, 100, 100, 100, false, seed);
            edu.cmu.tetrad.data.DataSet data = new SemIm(new SemPm(dag)).simulateData(1000, false);

            // Node names are in causal order; three tiers of measured variables by that order.
            List<Node> measured = new ArrayList<>();
            for (Node node : dag.getNodes()) if (node.getNodeType() == NodeType.MEASURED) measured.add(node);
            Knowledge knowledge = new Knowledge();
            for (int i = 0; i < measured.size(); i++) {
                knowledge.addToTier(3 * i / measured.size(), measured.get(i).getName());
            }

            // Up to two required edges that are true and between measured variables.
            int numRequired = 0;
            for (Edge e : dag.getEdges()) {
                if (numRequired == 2) break;
                Node tail = Edges.getDirectedEdgeTail(e), head = Edges.getDirectedEdgeHead(e);
                if (tail.getNodeType() == NodeType.MEASURED && head.getNodeType() == NodeType.MEASURED) {
                    knowledge.setRequired(tail.getName(), head.getName());
                    numRequired++;
                }
            }

            BossMagDescent search = new BossMagDescent(data);
            search.setKnowledge(knowledge);
            Graph pag = search.search();
            Graph mag = search.getFinalMag();

            assertEquals("seed " + seed, 0, search.getStartKnowledgeViolations());
            assertTrue("seed " + seed, mag.paths().isLegalMag());

            for (Node x : mag.getNodes()) {
                for (Node y : mag.getNodes()) {
                    if (x == y) continue;
                    Node px = pag.getNode(x.getName()), py = pag.getNode(y.getName());

                    if (knowledge.isRequired(x.getName(), y.getName())) {
                        assertTrue("seed " + seed + ": required " + x + " --> " + y + " missing from the MAG",
                                mag.isParentOf(x, y));
                        assertTrue("seed " + seed + ": required " + x + " --> " + y + " missing from the PAG",
                                pag.isParentOf(px, py));
                    }

                    if (knowledge.isForbidden(x.getName(), y.getName())) {
                        assertFalse("seed " + seed + ": forbidden " + x + " --> " + y + " in the MAG",
                                mag.isParentOf(x, y));
                        if (pag.isAdjacentTo(px, py)) {
                            assertEquals("seed " + seed + ": no arrowhead at " + x + " on " + pag.getEdge(px, py),
                                    Endpoint.ARROW, pag.getEndpoint(py, px));
                        }
                    }
                }
            }

            edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent wrapper =
                    new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent();
            wrapper.setKnowledge(knowledge);
            assertEquals("seed " + seed, pag, GraphUtils.replaceNodes(wrapper.search(data, new Parameters()),
                    pag.getNodes()));
        }
    }

    /**
     * The optional mark change that leaves the class. Truth c --> a <-> b <-- d. From the chain
     * c --> a --> b <-- d, which has the true adjacencies and no covering edge, nothing can be deleted and by
     * default nothing happens. With a margin set, a --> b becomes a <-> b. From c <-- a --> b <-- d the edge
     * between a and c has to be turned first. Knowledge requiring a --> b blocks the change.
     */
    @Test
    public void markChangeThatLeavesTheClass() throws Exception {
        Fixture f = canonical();
        Graph chain = graph(f.vars, "c-->a", "a-->b", "d-->b");

        BossMagDescent search = new BossMagDescent(f.cov);
        Graph mag = search.descend(chain);
        assertEquals(0, search.getMoves().size());
        assertNotEquals(f.truePag, new MagToPag(mag).convert(false, true));

        search.setMarkChangeMargin(2.0);
        mag = search.descend(chain);
        assertTrue(mag.paths().isLegalMag());
        assertEquals(f.truePag, new MagToPag(mag).convert(false, true));
        assertEquals(1, search.getClassChangingMarkChanges());

        mag = search.descend(graph(f.vars, "a-->c", "a-->b", "d-->b"));
        assertTrue(mag.paths().isLegalMag());
        assertEquals(f.truePag, new MagToPag(mag).convert(false, true));

        Knowledge requiredAb = new Knowledge();
        requiredAb.setRequired("a", "b");
        search.setKnowledge(requiredAb);
        mag = search.descend(chain);
        assertTrue(mag.isParentOf(mag.getNode("a"), mag.getNode("b")));
        assertEquals(0, search.getClassChangingMarkChanges());
    }

    /**
     * With the optional move on, the true DAG is still left alone at the population, and the search's own
     * legality checks agree with Tetrad's on graphs that are and are not legal MAGs.
     */
    @Test
    public void markChangeMoveLeavesDagTruthAloneAndLegalityChecksAgree() throws Exception {
        RandomUtil.getInstance().setSeed(27182818L);

        for (int rep = 0; rep < 6; rep++) {
            Graph dag = RandomGraph.randomGraph(7, 0, 10, 100, 100, 100, false);
            Fixture f = fixture(dag);
            BossMagDescent search = new BossMagDescent(f.cov);
            search.setMarkChangeMargin(2.0);
            search.descend(f.trueMag);
            assertEquals("rep " + rep + ": " + search.getMoves(), 0, search.getMoves().size());
        }

        int legal = 0, illegal = 0;

        for (int rep = 0; rep < 60; rep++) {
            Graph mag = GraphTransforms.dagToMag(RandomGraph.randomGraph(8, 2, 10 + rep % 4, 100, 100, 100, false));

            for (Edge e : new ArrayList<>(mag.getEdges())) {
                Graph changed = new EdgeListGraph(mag);
                changed.removeEdge(e);
                if (Edges.isBidirectedEdge(e)) changed.addDirectedEdge(e.getNode1(), e.getNode2());
                else changed.addBidirectedEdge(e.getNode1(), e.getNode2());

                boolean expected = changed.paths().isLegalMag();
                assertEquals("mark change of " + e + " in " + mag, expected, BossMagDescent.isLegalDirectedMag(changed));
                if (expected) legal++;
                else illegal++;
            }
        }

        assertTrue("The stream should exercise both outcomes: " + legal + " legal, " + illegal + " not.",
                legal > 20 && illegal > 20);
    }

    /**
     * No latents: from the true DAG, at the population, nothing is deleted.
     */
    @Test
    public void dagTruthIsLeftAlone() throws Exception {
        RandomUtil.getInstance().setSeed(31418596L);

        for (int rep = 0; rep < 6; rep++) {
            Graph dag = RandomGraph.randomGraph(7, 0, 10, 100, 100, 100, false);
            Fixture f = fixture(dag);

            BossMagDescent search = new BossMagDescent(f.cov);
            Graph mag = search.descend(f.trueMag);

            assertEquals("rep " + rep + ": " + search.getMoves(), f.trueMag.getNumEdges(), mag.getNumEdges());
        }
    }

    /**
     * The algcomparison wrapper runs from a data set and from a covariance matrix, returns a legal PAG, and
     * returns the same graph twice.
     */
    @Test
    public void wrapperRunsAndIsRepeatable() throws Exception {
        RandomUtil.getInstance().setSeed(20261203L);
        Graph dag = RandomGraph.randomGraph(12, 2, 14, 100, 100, 100, false);
        SemIm im = new SemIm(new SemPm(dag));
        edu.cmu.tetrad.data.DataSet data = im.simulateData(1000, false);

        Parameters params = new Parameters();
        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent wrapper =
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent();

        Graph first = wrapper.search(data, params);
        Graph second = wrapper.search(data, params);
        Graph fromCov = wrapper.search(new CovarianceMatrix(data), params);

        assertTrue(first.paths().isLegalPag());
        assertEquals(first, second);
        assertEquals(first, GraphUtils.replaceNodes(fromCov, first.getNodes()));
        assertTrue(wrapper.getParameters().contains(Params.MAG_DESCENT_MAX_MARK_CHANGES));
        assertTrue(wrapper.getParameters().contains(Params.MAG_DESCENT_MAX_STATES_PER_PASS));
        assertTrue(wrapper.getParameters().contains(Params.MAG_DESCENT_MARK_CHANGE_MARGIN));
    }

    /**
     * Oracle mode's I-map check, the pairwise Markov property answered by m-separation in the truth, agrees
     * with a brute-force comparison of the two separation models.
     */
    @Test
    public void oracleImapCheckMatchesBruteForce() {
        RandomUtil.getInstance().setSeed(5150L);
        int imaps = 0, others = 0;

        for (int rep = 0; rep < 60; rep++) {
            int measured = 4 + rep % 3;
            Graph truth = RandomGraph.randomGraph(measured + 2, 2, measured + 1 + rep % 4, 100, 100, 100, false);
            List<Node> ms = measuredNodes(truth);

            for (int c = 0; c < 4; c++) {
                Graph candidate;

                if (c == 0) {
                    candidate = GraphTransforms.dagToMag(truth);
                } else {
                    Graph other = RandomGraph.randomGraph(measured + 2, 2, measured + 2 + 2 * c, 100, 100, 100, false);
                    List<Node> otherMs = measuredNodes(other);
                    candidate = new EdgeListGraph(ms);
                    for (Edge e : GraphTransforms.dagToMag(other).getEdges()) {
                        candidate.addEdge(new Edge(ms.get(otherMs.indexOf(e.getNode1())),
                                ms.get(otherMs.indexOf(e.getNode2())), e.getEndpoint1(), e.getEndpoint2()));
                    }
                }

                boolean expected = isImapByBruteForce(candidate, truth, ms);
                assertEquals("candidate " + candidate + " against truth " + truth, expected,
                        BossMagDescent.isImap(candidate, truth));
                if (expected) imaps++;
                else others++;
            }
        }

        assertTrue("The stream should exercise both outcomes: " + imaps + " I-maps, " + others + " not.",
                imaps > 30 && others > 30);
    }

    /**
     * From the m-separation oracle, with no data. Truth X --> Y <-> Z <-- W is recovered for every order of the
     * variables. For the six-node pair from the generalized Meek work: started at the dense graph G the search
     * cannot move, having visited all 34 members of G's class; started from BOSS, as it normally runs, it
     * returns the true PAG.
     */
    @Test
    public void runsFromTheOracle() throws Exception {
        String[] names = {"X", "Y", "Z", "W"};
        int[][] orders = {{0, 1, 2, 3}, {3, 2, 1, 0}, {1, 0, 3, 2}, {2, 3, 0, 1}, {1, 2, 0, 3}, {2, 1, 3, 0}};

        for (int[] order : orders) {
            List<Node> nodes = new ArrayList<>();
            for (int i : order) nodes.add(new GraphNode(names[i]));
            Node l = new GraphNode("L");
            l.setNodeType(NodeType.LATENT);
            nodes.add(l);
            Graph dag = new EdgeListGraph(nodes);
            dag.addDirectedEdge(dag.getNode("X"), dag.getNode("Y"));
            dag.addDirectedEdge(dag.getNode("W"), dag.getNode("Z"));
            dag.addDirectedEdge(l, dag.getNode("Y"));
            dag.addDirectedEdge(l, dag.getNode("Z"));

            BossMagDescent search = new BossMagDescent(dag);
            assertTrue(search.isOracleMode());
            Graph truePag = GraphTransforms.dagToPag(dag, true);
            assertEquals(truePag, GraphUtils.replaceNodes(search.search(), truePag.getNodes()));
        }

        List<Node> v = new ArrayList<>();
        for (int i = 0; i < 6; i++) v.add(new GraphNode("V" + i));
        Graph k = mixedGraph(v, "0<->2 1->0 1->2 1->3 1->4 3->2 4->0 4->2 4->5 5->0");
        Graph g = mixedGraph(v, "0<->2 0<->4 1->0 1<->2 1<->4 1<->5 3->1 3->2 3->4 3->5 4->2 5->0 5->4");
        assertTrue(BossMagDescent.isImap(g, k));

        BossMagDescent fromG = new BossMagDescent(k);
        fromG.setMaxMarkChanges(30);
        fromG.setMaxStatesPerPass(1_000_000);
        Graph stuck = fromG.descend(g);
        assertEquals(13, stuck.getNumEdges());
        assertEquals(0, fromG.getMoves().size());
        assertEquals(34, fromG.getMaxStatesInAPass());

        BossMagDescent fromBoss = new BossMagDescent(k);
        Graph truePag = new MagToPag(k).convert(false, true);
        assertEquals(truePag, GraphUtils.replaceNodes(fromBoss.search(), truePag.getNodes()));
        assertTrue(BossMagDescent.isImap(fromBoss.getFinalMag(), k));
    }

    /**
     * Staged, from several DAGs of BOSS's class. With one DAG, the default, nothing is counted and the search is
     * the staged search as it was. With zero every DAG reached by reversals of covered edges is staged from and
     * the best result is kept, which from the oracle for X --> Y <-> Z <-- W is the true PAG. A cap cuts the class
     * short and says so. For the six-node truth K the result kept is an I-map with no more edges than the
     * single run's. The parameter is listed for BOSS-MD-Staged and not for BOSS-MD.
     */
    @Test
    public void stagedFromEveryDagOfTheClass() throws Exception {
        List<Node> nodes = new ArrayList<>();
        for (String name : new String[]{"X", "Y", "Z", "W"}) nodes.add(new GraphNode(name));
        Node l = new GraphNode("L");
        l.setNodeType(NodeType.LATENT);
        nodes.add(l);
        Graph dag = new EdgeListGraph(nodes);
        dag.addDirectedEdge(dag.getNode("X"), dag.getNode("Y"));
        dag.addDirectedEdge(dag.getNode("W"), dag.getNode("Z"));
        dag.addDirectedEdge(l, dag.getNode("Y"));
        dag.addDirectedEdge(l, dag.getNode("Z"));
        Graph truePag = GraphTransforms.dagToPag(dag, true);

        BossMagDescent one = new BossMagDescent(dag);
        one.setStaged(true);
        assertEquals(truePag, GraphUtils.replaceNodes(one.search(), truePag.getNodes()));
        assertEquals(0, one.getStagedDagsTried());
        assertFalse(one.isStagedClassExhausted());

        BossMagDescent all = new BossMagDescent(dag);
        all.setStaged(true);
        all.setStagedDags(0);
        assertEquals(truePag, GraphUtils.replaceNodes(all.search(), truePag.getNodes()));
        assertTrue(all.getStagedDagsTried() > 1);
        assertTrue(all.isStagedClassExhausted());
        assertTrue(all.getStagedRunsAtBest() >= 1);
        assertTrue(all.getStagedBestDag() >= 1 && all.getStagedBestDag() <= all.getStagedDagsTried());
        assertEquals(4, all.getStageOrder().size());

        BossMagDescent two = new BossMagDescent(dag);
        two.setStaged(true);
        two.setStagedDags(2);
        two.search();
        assertEquals(2, two.getStagedDagsTried());
        assertEquals(all.getStagedDagsTried() == 2, two.isStagedClassExhausted());

        // Not staged: the setting does nothing.
        BossMagDescent unstaged = new BossMagDescent(dag);
        unstaged.setStagedDags(0);
        assertEquals(truePag, GraphUtils.replaceNodes(unstaged.search(), truePag.getNodes()));
        assertEquals(0, unstaged.getStagedDagsTried());

        try {
            unstaged.setStagedDags(-1);
            fail("A negative number of DAGs should be refused.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("stagedDags"));
        }

        List<Node> v = new ArrayList<>();
        for (int i = 0; i < 6; i++) v.add(new GraphNode("V" + i));
        Graph k = mixedGraph(v, "0<->2 1->0 1->2 1->3 1->4 3->2 4->0 4->2 4->5 5->0");

        BossMagDescent single = new BossMagDescent(k);
        single.setStaged(true);
        single.search();

        BossMagDescent fromClass = new BossMagDescent(k);
        fromClass.setStaged(true);
        fromClass.setStagedDags(0);
        fromClass.search();
        assertTrue(BossMagDescent.isImap(fromClass.getFinalMag(), k));
        assertTrue(fromClass.getFinalMag().getNumEdges() <= single.getFinalMag().getNumEdges());
        assertTrue(fromClass.getStatesVisited() >= single.getStatesVisited());

        assertTrue(new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescentStaged().getParameters()
                .contains(Params.MAG_DESCENT_STAGED_DAGS));
        assertFalse(new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent().getParameters()
                .contains(Params.MAG_DESCENT_STAGED_DAGS));
    }

    /**
     * Stages run by the orientation rules. From an oracle, staged from every DAG of BOSS's class, the answer is
     * the true PAG, whether the marks the rules leave open are all made tails or filled in every way. The final
     * MAG has every arrow pointing from the earlier variable to the later in the stage order. The switches are
     * listed for the staged algorithm only and do nothing when the search is not staged.
     */
    @Test
    public void stagedByTheRules() throws Exception {
        List<Node> nodes = new ArrayList<>();
        for (String name : new String[]{"X", "Y", "Z", "W"}) nodes.add(new GraphNode(name));
        Node l = new GraphNode("L");
        l.setNodeType(NodeType.LATENT);
        nodes.add(l);
        Graph collider = new EdgeListGraph(nodes);
        collider.addDirectedEdge(collider.getNode("X"), collider.getNode("Y"));
        collider.addDirectedEdge(collider.getNode("W"), collider.getNode("Z"));
        collider.addDirectedEdge(l, collider.getNode("Y"));
        collider.addDirectedEdge(l, collider.getNode("Z"));
        Graph colliderPag = GraphTransforms.dagToPag(collider, true);

        BossMagDescent byRules = new BossMagDescent(collider);
        byRules.setStaged(true);
        byRules.setStagedByRules(true);
        byRules.setStagedDags(0);
        assertEquals(colliderPag, GraphUtils.replaceNodes(byRules.search(), colliderPag.getNodes()));
        assertTrue(byRules.getRuleLeaves() > 0);
        assertEquals(0, byRules.getStatesVisited());
        assertEquals(0, byRules.getRuleChoicesCapped());

        for (long seed = 1; seed <= 12; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraph(6, 1, 6, 100, 100, 100, false);
            Graph truePag = GraphTransforms.dagToPag(dag, true);
            Graph[] found = new Graph[2];

            for (int k = 0; k < 2; k++) {
                BossMagDescent search = new BossMagDescent(dag);
                search.setStaged(true);
                search.setStagedByRules(true);
                search.setStagedAllCompletions(k == 1);
                search.setStagedDags(0);
                found[k] = GraphUtils.replaceNodes(search.search(), truePag.getNodes());

                assertTrue("seed " + seed, BossMagDescent.isLegalDirectedMag(search.getFinalMag()));
                List<Node> order = search.getStageOrder();

                for (Edge edge : search.getFinalMag().getEdges()) {
                    if (!Edges.isDirectedEdge(edge)) continue;
                    Node tail = Edges.getDirectedEdgeTail(edge), head = Edges.getDirectedEdgeHead(edge);
                    assertTrue("seed " + seed + ": " + edge, order.indexOf(tail) < order.indexOf(head));
                }
            }

            assertEquals("seed " + seed, truePag, found[0]);
            assertEquals("seed " + seed, truePag, found[1]);
        }

        // Not staged: the switches do nothing.
        BossMagDescent unstaged = new BossMagDescent(collider);
        unstaged.setStagedByRules(true);
        unstaged.setStagedAllCompletions(true);
        assertEquals(colliderPag, GraphUtils.replaceNodes(unstaged.search(), colliderPag.getNodes()));
        assertEquals(0, unstaged.getRuleLeaves());

        List<String> staged = new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescentStaged()
                .getParameters();
        assertTrue(staged.contains(Params.MAG_DESCENT_STAGED_BY_RULES));
        assertTrue(staged.contains(Params.MAG_DESCENT_STAGED_ALL_COMPLETIONS));
        List<String> plain = new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent().getParameters();
        assertFalse(plain.contains(Params.MAG_DESCENT_STAGED_BY_RULES));
        assertFalse(plain.contains(Params.MAG_DESCENT_STAGED_ALL_COMPLETIONS));

        // The wrapper, from an oracle graph, with the switch on.
        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescentStaged wrapper
                = new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescentStaged();
        wrapper.setGraph(collider);
        Parameters parameters = new Parameters();
        parameters.set(Params.MAG_DESCENT_STAGED_BY_RULES, true);
        parameters.set(Params.MAG_DESCENT_STAGED_DAGS, 0);
        assertEquals(colliderPag, GraphUtils.replaceNodes(wrapper.search(null, parameters), colliderPag.getNodes()));
    }

    /**
     * A stage by the rules that follows every improving deletion and not only the best. From the oracle it returns
     * the true PAG, staged from every DAG of BOSS's class with all tails and, on three models, from three DAGs with every completion; it follows
     * MAGs where the greedy stage follows none; a cap of one MAG per stage stops it early and is counted, and what
     * it returns is still a legal MAG. The parameter is listed for BOSS-MD-Staged only and is off by default.
     */
    @Test
    public void stagedByTheRulesFollowingEveryDeletion() throws Exception {
        int capped = 0, moves = 0;

        for (long seed = 1; seed <= 10; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraph(9, 3, 11, 100, 100, 100, false);
            Graph truePag = GraphTransforms.dagToPag(dag, true);

            // Every completion is slow, so it is tried on the first three models only.
            for (int k = 0; k < (seed <= 3 ? 2 : 1); k++) {
                BossMagDescent search = new BossMagDescent(dag);
                search.setStaged(true);
                search.setStagedByRules(true);
                search.setStagedExhaustive(true);
                search.setStagedAllCompletions(k == 1);
                search.setStagedDags(k == 0 ? 0 : 3);
                Graph found = GraphUtils.replaceNodes(search.search(), truePag.getNodes());

                assertEquals("seed " + seed + ", " + k, truePag, found);
                assertTrue("seed " + seed, search.getRuleMagsExpanded() > 0);
                assertEquals("seed " + seed, 0, search.getPassesCapped());
                assertEquals("seed " + seed, 0, search.getStatesVisited());
                moves += search.getMoves().size();
            }

            BossMagDescent greedy = new BossMagDescent(dag);
            greedy.setStaged(true);
            greedy.setStagedByRules(true);
            greedy.search();
            assertEquals("seed " + seed, 0, greedy.getRuleMagsExpanded());

            BossMagDescent cut = new BossMagDescent(dag);
            cut.setStaged(true);
            cut.setStagedByRules(true);
            cut.setStagedExhaustive(true);
            cut.setMaxStatesPerPass(1);
            cut.search();
            assertTrue("seed " + seed, BossMagDescent.isLegalDirectedMag(cut.getFinalMag()));
            if (cut.getPassesCapped() > 0) capped++;
        }

        // The models are ones on which edges do get deleted, so the stage is exercised.
        assertTrue(moves > 0);
        assertTrue(capped > 0);

        // Without stages by the rules the switch does nothing.
        RandomUtil.getInstance().setSeed(4L);
        Graph dag = RandomGraph.randomGraph(9, 3, 11, 100, 100, 100, false);
        BossMagDescent walk = new BossMagDescent(dag);
        walk.setStaged(true);
        walk.setStagedExhaustive(true);
        walk.search();
        assertEquals(0, walk.getRuleMagsExpanded());

        List<String> staged = new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescentStaged()
                .getParameters();
        assertTrue(staged.contains(Params.MAG_DESCENT_STAGED_EXHAUSTIVE));
        assertFalse(new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent().getParameters()
                .contains(Params.MAG_DESCENT_STAGED_EXHAUSTIVE));
        assertFalse(new Parameters().getBoolean(Params.MAG_DESCENT_STAGED_EXHAUSTIVE));

        // The wrapper, from an oracle graph.
        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescentStaged wrapper
                = new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescentStaged();
        wrapper.setGraph(dag);
        Parameters parameters = new Parameters();
        parameters.set(Params.MAG_DESCENT_STAGED_BY_RULES, true);
        parameters.set(Params.MAG_DESCENT_STAGED_EXHAUSTIVE, true);
        parameters.set(Params.MAG_DESCENT_STAGED_DAGS, 0);
        Graph truePag = GraphTransforms.dagToPag(dag, true);
        assertEquals(truePag, GraphUtils.replaceNodes(wrapper.search(null, parameters), truePag.getNodes()));
    }

    /**
     * The staged walk with the locality rule dropped. From the oracle it still returns the true PAG, it visits at
     * least as many equivalent MAGs as the local walk does with the same bounds, and it leaves a stage run by the
     * rules alone. The parameter is listed for BOSS-MD-Staged only and defaults to the local walk.
     */
    @Test
    public void stagedWalkWithoutTheLocalityRule() throws Exception {
        for (long seed = 1; seed <= 8; seed++) {
            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraph(8, 2, 9, 100, 100, 100, false);
            Graph truePag = GraphTransforms.dagToPag(dag, true);
            long[] visited = new long[2];

            for (int k = 0; k < 2; k++) {
                BossMagDescent search = new BossMagDescent(dag);
                search.setStaged(true);
                search.setMaxMarkChanges(4);
                search.setLocalMarkChanges(k == 0);
                Graph found = GraphUtils.replaceNodes(search.search(), truePag.getNodes());
                visited[k] = search.getStatesVisited();

                assertEquals("seed " + seed + (k == 0 ? ", local" : ", whole class"), truePag, found);
                assertTrue("seed " + seed, BossMagDescent.isLegalDirectedMag(search.getFinalMag()));
            }

            assertTrue("seed " + seed + ": " + visited[1] + " < " + visited[0], visited[1] >= visited[0]);
        }

        // A stage run by the rules does no walk, so the switch changes nothing there.
        RandomUtil.getInstance().setSeed(3L);
        Graph dag = RandomGraph.randomGraph(8, 2, 9, 100, 100, 100, false);
        BossMagDescent byRules = new BossMagDescent(dag);
        byRules.setStaged(true);
        byRules.setStagedByRules(true);
        byRules.setLocalMarkChanges(false);
        byRules.search();
        assertEquals(0, byRules.getStatesVisited());

        List<String> staged = new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescentStaged()
                .getParameters();
        assertTrue(staged.contains(Params.MAG_DESCENT_LOCAL_MARK_CHANGES));
        assertTrue(staged.indexOf(Params.MAG_DESCENT_LOCAL_MARK_CHANGES)
                   < staged.indexOf(Params.MAG_DESCENT_MAX_MARK_CHANGES));
        assertFalse(new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent().getParameters()
                .contains(Params.MAG_DESCENT_LOCAL_MARK_CHANGES));
        assertTrue(new Parameters().getBoolean(Params.MAG_DESCENT_LOCAL_MARK_CHANGES));

        // The wrapper, from an oracle graph, with the rule dropped.
        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescentStaged wrapper
                = new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescentStaged();
        wrapper.setGraph(dag);
        Parameters parameters = new Parameters();
        parameters.set(Params.MAG_DESCENT_LOCAL_MARK_CHANGES, false);
        parameters.set(Params.MAG_DESCENT_MAX_MARK_CHANGES, 4);
        Graph truePag = GraphTransforms.dagToPag(dag, true);
        assertEquals(truePag, GraphUtils.replaceNodes(wrapper.search(null, parameters), truePag.getNodes()));
    }

    /**
     * The wrapper from an oracle, as the interface runs it: the true graph is handed over with setGraph and the
     * search is called with no data. It is declared for graph input, so that the chooser lists it when the Search
     * box has a graph and no data. With neither data nor a graph it says what it needs; a graph that is not a
     * DAG or a MAG is refused.
     */
    @Test
    public void wrapperRunsFromAnOracleGraph() throws Exception {
        RandomUtil.getInstance().setSeed(60606L);
        Graph dag = RandomGraph.randomGraph(10, 2, 12, 100, 100, 100, false);
        Graph truePag = GraphTransforms.dagToPag(dag, true);

        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent wrapper =
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent();
        assertTrue(wrapper instanceof edu.cmu.tetrad.algcomparison.independence.TakesGraph);

        edu.cmu.tetrad.annotation.Algorithm annotation =
                wrapper.getClass().getAnnotation(edu.cmu.tetrad.annotation.Algorithm.class);
        // Offered for a graph with no data: the annotation names graphs, or names every kind of input. There is
        // no annotation while the search is not listed in the interface.
        if (annotation != null) {
            assertTrue(java.util.Arrays.asList(annotation.dataType()).contains(DataType.Graph)
                       || java.util.Arrays.asList(annotation.dataType()).contains(DataType.All));
        }

        Parameters params = new Parameters();
        params.set(Params.MAG_DESCENT_MAX_MARK_CHANGES, 4);

        try {
            wrapper.search(null, params);
            fail("With no data and no graph the wrapper should say what it needs.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("oracle"));
        }

        wrapper.setGraph(dag);
        Graph pag = GraphUtils.replaceNodes(wrapper.search(null, params), truePag.getNodes());
        assertTrue(BossMagDescent.isImap(new BossMagDescent(dag).descend(GraphTransforms.dagToMag(dag)), dag));
        assertEquals(truePag.getNumEdges(), pag.getNumEdges());
        assertEquals(truePag, pag);

        Graph cpdag = GraphTransforms.dagToCpdag(RandomGraph.randomGraph(6, 0, 6, 100, 100, 100, false));
        boolean hasUndirected = false;
        for (Edge e : cpdag.getEdges()) if (Edges.isUndirectedEdge(e)) hasUndirected = true;
        if (hasUndirected) {
            try {
                new BossMagDescent(cpdag);
                fail("A graph with undirected edges should be refused as an oracle.");
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("DAG or a MAG"));
            }
        }
    }

    /**
     * The wrapper takes a score, and by default it is the search class built from that score, which uses the
     * imset MAG score; so with SEM BIC too, and so the search runs on mixed data and on several data sets pooled.
     * With none set the score is SEM BIC. With the exact score asked for, and SEM BIC, it is the search it was
     * before it took a score: the exact Gaussian MAG score, the same graph as the search class built from the
     * data.
     */
    @Test
    public void wrapperTakesAScore() throws Exception {
        RandomUtil.getInstance().setSeed(20261207L);
        Graph dag = RandomGraph.randomGraph(12, 2, 16, 100, 100, 100, false);
        SemIm im = new SemIm(new SemPm(dag));
        DataSet data = measured(im.simulateData(1000, false), dag);
        DataSet second = measured(im.simulateData(1000, false), dag);

        Parameters params = new Parameters();
        params.set(Params.PENALTY_DISCOUNT, 2.0);

        BossMagDescent direct = new BossMagDescent(data);
        direct.setPenaltyDiscount(2.0);
        Graph exact = direct.search();

        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent noScore =
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent();
        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent withSemBic =
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent(new SemBicScore());

        assertTrue(noScore instanceof TakesScoreWrapper);
        assertTrue(noScore.getScoreWrapper() instanceof SemBicScore);
        assertEquals(DataType.Continuous, noScore.getDataType());

        // By default: the imset score over SEM BIC.
        assertFalse(params.getBoolean(Params.MAG_DESCENT_EXACT_SCORE));
        Graph imset = new BossMagDescent(new SemBicScore().getScore(data, params)).search();
        assertTrue(imset.paths().isLegalPag());
        assertEquals(imset, GraphUtils.replaceNodes(noScore.search(data, params), imset.getNodes()));
        assertEquals(imset, GraphUtils.replaceNodes(withSemBic.search(data, params), imset.getNodes()));

        // Asked for: the exact score.
        Parameters exactParams = new Parameters(params);
        exactParams.set(Params.MAG_DESCENT_EXACT_SCORE, true);
        assertEquals(exact, GraphUtils.replaceNodes(noScore.search(data, exactParams), exact.getNodes()));
        assertEquals(exact, GraphUtils.replaceNodes(withSemBic.search(data, exactParams), exact.getNodes()));

        // Which of the two ran, on data where they give the same graph: the imset search builds the SEM BIC score
        // with all of its settings, so a rule it does not have is refused; the exact search uses only the penalty
        // discount, so it runs.
        Parameters noSuchRule = new Parameters(params);
        noSuchRule.set(Params.SEM_BIC_RULE, 3);
        try {
            withSemBic.search(data, noSuchRule);
            fail("By default the search should build the SEM BIC score, and so refuse a rule it does not have.");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("Expecting 1 or 2"));
        }
        noSuchRule.set(Params.MAG_DESCENT_EXACT_SCORE, true);
        assertEquals(exact, GraphUtils.replaceNodes(withSemBic.search(data, noSuchRule), exact.getNodes()));

        assertTrue(noScore.getParameters().contains(Params.MAG_DESCENT_EXACT_SCORE));
        assertFalse(noScore.getParameters().contains(Params.PENALTY_DISCOUNT));
        assertTrue(Params.getScoreParameters(noScore).contains(Params.PENALTY_DISCOUNT));
        assertTrue(noScore.getDescription().contains(noScore.getScoreWrapper().getDescription()));

        // Mixed data, which the exact score cannot take; asking for the exact score makes no difference there.
        params.set(Params.MAG_DESCENT_EXACT_SCORE, true);
        Discretizer discretizer = new Discretizer(data);
        discretizer.setVariablesCopied(true);
        discretizer.equalCounts(data.getVariable(0), 3);
        discretizer.equalCounts(data.getVariable(5), 2);
        DataSet mixed = discretizer.discretize();
        assertTrue(mixed.isMixed());

        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent withDg =
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent(new DegenerateGaussianBicScore());
        assertEquals(DataType.Mixed, withDg.getDataType());
        Graph fromDg = new BossMagDescent(new DegenerateGaussianBicScore().getScore(mixed, params)).search();
        assertTrue(fromDg.paths().isLegalPag());
        assertEquals(mixed.getNumColumns(), fromDg.getNumNodes());
        assertEquals(fromDg, GraphUtils.replaceNodes(withDg.search(mixed, params), fromDg.getNodes()));

        // Two data sets pooled into one search: a pooled score, so the imset score.
        DataModelList pooled = new DataModelList();
        pooled.add(data);
        pooled.add(second);
        Graph fromPooled = withSemBic.search(pooled, params);
        assertTrue(fromPooled.paths().isLegalPag());
        assertEquals(data.getNumColumns(), fromPooled.getNumNodes());
        assertTrue("The score should be put back after a pooled search.",
                withSemBic.getScoreWrapper() instanceof SemBicScore);
    }

    /**
     * A session saved before the wrapper took a score still loads. Its score is SEM BIC; with the exact score
     * asked for it runs the search it was saved with, and by default the imset search over SEM BIC. The bytes
     * are the wrapper as Java serialized it at commit 450df92, when it had no score field and did not take a
     * score.
     */
    @Test
    public void wrapperSavedBeforeItTookAScoreStillLoads() throws Exception {
        Object loaded;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(
                Base64.getDecoder().decode(WRAPPER_SAVED_AT_450DF92)))) {
            loaded = in.readObject();
        }

        assertTrue(loaded instanceof edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent);
        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent old =
                (edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent) loaded;

        assertTrue(old.getScoreWrapper() instanceof SemBicScore);
        assertEquals(DataType.Continuous, old.getDataType());
        assertTrue(old.getKnowledge().isEmpty());
        assertFalse(Params.getScoreParameters(old).isEmpty());

        RandomUtil.getInstance().setSeed(20261203L);
        Graph dag = RandomGraph.randomGraph(12, 2, 14, 100, 100, 100, false);
        DataSet data = new SemIm(new SemPm(dag)).simulateData(1000, false);
        Parameters params = new Parameters();

        Graph byDefault = new BossMagDescent(new SemBicScore().getScore(data, params)).search();
        assertEquals(byDefault, GraphUtils.replaceNodes(old.search(data, params), byDefault.getNodes()));

        BossMagDescent direct = new BossMagDescent(data);
        direct.setPenaltyDiscount(params.getDouble(Params.PENALTY_DISCOUNT));
        Graph asSaved = direct.search();
        params.set(Params.MAG_DESCENT_EXACT_SCORE, true);
        assertEquals(asSaved, GraphUtils.replaceNodes(old.search(data, params), asSaved.getNodes()));

        // And a wrapper with a score set goes out and comes back with it.
        edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent withDg =
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent(new DegenerateGaussianBicScore());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(withDg);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            Object back = in.readObject();
            assertTrue(((TakesScoreWrapper) back).getScoreWrapper() instanceof DegenerateGaussianBicScore);
        }
    }

    /**
     * The name in the interface is BOSS-MD; it was BOSS-MAG Descent until 2026-12-08. The command and the classes
     * keep their names, so scripts and saved sessions are untouched. A Grid Search box saves, for each algorithm
     * in its grid, the algorithm's class together with an instance of its annotation. The bytes here are that
     * pair as Java serialized it at commit 117ce03, under the former name: it still loads, it still names the
     * wrapper class, and it carries the name it was saved with.
     */
    @Test
    public void renamedInTheInterfaceWithSavedEntriesStillLoading() throws Exception {
        edu.cmu.tetrad.annotation.Algorithm now =
                edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent.class
                        .getAnnotation(edu.cmu.tetrad.annotation.Algorithm.class);
        // There is no current annotation while the search is not listed in the interface. What was saved must
        // load either way.
        if (now != null) {
            assertEquals("BOSS-MD", now.name());
            assertEquals("boss-mag-descent", now.command());
        }
        assertTrue(new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent().getDescription()
                .startsWith("BOSS-MD (BOSS-MAG Descent"));

        Object loaded;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(
                Base64.getDecoder().decode(ANNOTATED_CLASS_SAVED_AT_117CE03)))) {
            loaded = in.readObject();
        }

        assertTrue(loaded instanceof edu.cmu.tetrad.annotation.AnnotatedClass);
        edu.cmu.tetrad.annotation.AnnotatedClass<?> saved = (edu.cmu.tetrad.annotation.AnnotatedClass<?>) loaded;
        assertEquals(edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent.class, saved.clazz());

        edu.cmu.tetrad.annotation.Algorithm then = (edu.cmu.tetrad.annotation.Algorithm) saved.annotation();
        assertEquals("BOSS-MAG Descent", then.name());
        assertEquals("boss-mag-descent", then.command());

        if (now != null) {
            assertEquals(now.command(), then.command());
            assertEquals(now.algoType(), then.algoType());
            assertArrayEquals(now.dataType(), then.dataType());

            // Comparing a saved entry with a current one must not fail, whatever the answer.
            assertFalse(saved.equals(new edu.cmu.tetrad.annotation.AnnotatedClass<>(saved.clazz(), now)));
        }
        assertNotNull(saved.toString());
        saved.hashCode();
    }

    private static final String ANNOTATED_CLASS_SAVED_AT_117CE03 =
            "rO0ABXNyAChlZHUuY211LnRldHJhZC5hbm5vdGF0aW9uLkFubm90YXRlZENsYXNzRjuQ+5QfbqMCAAJMAAphbm5vdGF0aW9udAAh" +
            "TGphdmEvbGFuZy9hbm5vdGF0aW9uL0Fubm90YXRpb247TAAFY2xhenp0ABFMamF2YS9sYW5nL0NsYXNzO3hwc30AAAABACNlZHUu" +
            "Y211LnRldHJhZC5hbm5vdGF0aW9uLkFsZ29yaXRobXhyABdqYXZhLmxhbmcucmVmbGVjdC5Qcm94eeEn2iDMEEPLAgABTAABaHQA" +
            "JUxqYXZhL2xhbmcvcmVmbGVjdC9JbnZvY2F0aW9uSGFuZGxlcjt4cHNyADJzdW4ucmVmbGVjdC5hbm5vdGF0aW9uLkFubm90YXRp" +
            "b25JbnZvY2F0aW9uSGFuZGxlclXK9Q8Vy36lAgACTAAMbWVtYmVyVmFsdWVzdAAPTGphdmEvdXRpbC9NYXA7TAAEdHlwZXEAfgAC" +
            "eHBzcgAXamF2YS51dGlsLkxpbmtlZEhhc2hNYXA0wE5cEGzA+wIAAVoAC2FjY2Vzc09yZGVyeHIAEWphdmEudXRpbC5IYXNoTWFw" +
            "BQfawcMWYNEDAAJGAApsb2FkRmFjdG9ySQAJdGhyZXNob2xkeHA/QAAAAAAABncIAAAACAAAAAR0AAhkYXRhVHlwZXVyAB9bTGVk" +
            "dS5jbXUudGV0cmFkLmRhdGEuRGF0YVR5cGU7kGammd79uWsCAAB4cAAAAAF+cgAcZWR1LmNtdS50ZXRyYWQuZGF0YS5EYXRhVHlw" +
            "ZQAAAAAAAAAAEgAAeHIADmphdmEubGFuZy5FbnVtAAAAAAAAAAASAAB4cHQAA0FsbHQABG5hbWV0ABBCT1NTLU1BRyBEZXNjZW50" +
            "dAAHY29tbWFuZHQAEGJvc3MtbWFnLWRlc2NlbnR0AAhhbGdvVHlwZX5yACFlZHUuY211LnRldHJhZC5hbm5vdGF0aW9uLkFsZ1R5" +
            "cGUAAAAAAAAAABIAAHhxAH4AEnQAGmFsbG93X2xhdGVudF9jb21tb25fY2F1c2VzeAB2cgAjZWR1LmNtdS50ZXRyYWQuYW5ub3Rh" +
            "dGlvbi5BbGdvcml0aG0AAAAAAAAAAAAAAHhwdnIAQGVkdS5jbXUudGV0cmFkLmFsZ2NvbXBhcmlzb24uYWxnb3JpdGhtLm9yYWNs" +
            "ZS5wYWcuQm9zc01hZ0Rlc2NlbnQAAAAAAAAAFwIAAkwACWtub3dsZWRnZXQAH0xlZHUvY211L3RldHJhZC9kYXRhL0tub3dsZWRn" +
            "ZTtMAAVzY29yZXQAMUxlZHUvY211L3RldHJhZC9hbGdjb21wYXJpc29uL3Njb3JlL1Njb3JlV3JhcHBlcjt4cgBBZWR1LmNtdS50" +
            "ZXRyYWQuYWxnY29tcGFyaXNvbi5hbGdvcml0aG0uQWJzdHJhY3RCb290c3RyYXBBbGdvcml0aG30Iy8Np0EMSgIAAUkABWNvdW50" +
            "eHA=";

    private static final String WRAPPER_SAVED_AT_450DF92 =
            "rO0ABXNyAEBlZHUuY211LnRldHJhZC5hbGdjb21wYXJpc29uLmFsZ29yaXRobS5vcmFjbGUucGFnLkJvc3NNYWdEZXNjZW50AAAA" +
            "AAAAABcCAAFMAAlrbm93bGVkZ2V0AB9MZWR1L2NtdS90ZXRyYWQvZGF0YS9Lbm93bGVkZ2U7eHIAQWVkdS5jbXUudGV0cmFkLmFs" +
            "Z2NvbXBhcmlzb24uYWxnb3JpdGhtLkFic3RyYWN0Qm9vdHN0cmFwQWxnb3JpdGht9CMvDadBDEoCAAFJAAVjb3VudHhwAAAAAHNy" +
            "AB1lZHUuY211LnRldHJhZC5kYXRhLktub3dsZWRnZQAAAAAAAAAXAgAKWgAYZGVmYXVsdFRvS25vd2xlZGdlTGF5b3V0WgAZdGll" +
            "cmVkQmFja2dyb3VuZEtub3dsZWRnZUwAE2ZvcmJpZGRlblJ1bGVzU3BlY3N0ABBMamF2YS91dGlsL0xpc3Q7TAATa25vd2xlZGdl" +
            "R3JvdXBSdWxlc3QAD0xqYXZhL3V0aWwvTWFwO0wAD2tub3dsZWRnZUdyb3Vwc3EAfgAFTAAScmVxdWlyZWRSdWxlc1NwZWNzcQB+" +
            "AAVMAAt0ZXN0aW5nRGF0YXQAHUxlZHUvY211L3RldHJhZC9kYXRhL0RhdGFTZXQ7TAAJdGllclNwZWNzcQB+AAVMAA50aWVyU3Ry" +
            "dWN0dXJlc3EAfgAFTAAJdmFyaWFibGVzdAAPTGphdmEvdXRpbC9TZXQ7eHAAAHNyABNqYXZhLnV0aWwuQXJyYXlMaXN0eIHSHZnH" +
            "YZ0DAAFJAARzaXpleHAAAAAAdwQAAAAAeHNyABFqYXZhLnV0aWwuSGFzaE1hcAUH2sHDFmDRAwACRgAKbG9hZEZhY3RvckkACXRo" +
            "cmVzaG9sZHhwP0AAAAAAAAB3CAAAABAAAAAAeHNyABRqYXZhLnV0aWwuTGlua2VkTGlzdAwpU11KYIgiAwAAeHB3BAAAAAB4c3EA" +
            "fgAKAAAAAHcEAAAAAHhwc3EAfgAKAAAAAHcEAAAAAHhzcQB+AAoAAAAAdwQAAAAAeHNyABFqYXZhLnV0aWwuSGFzaFNldLpEhZWW" +
            "uLc0AwAAeHB3DAAAABA/QAAAAAAAAHg=";

    private static DataSet measured(DataSet full, Graph dag) {
        List<Node> keep = new ArrayList<>();
        for (Node n : full.getVariables()) {
            if (dag.getNode(n.getName()).getNodeType() != NodeType.LATENT) keep.add(n);
        }
        return full.subsetColumns(keep);
    }

    // ------------------------------------------------------------------------------------------

    private static boolean sameClass(Graph candidate, Graph pag) {
        return candidate.paths().isLegalMag() && new MagToPag(candidate).convert(false, true).equals(pag);
    }

    private record Fixture(ICovarianceMatrix cov, List<Node> vars, Graph trueMag, Graph truePag) {
    }

    private static Fixture canonical() {
        Node a = new GraphNode("a"), b = new GraphNode("b"), c = new GraphNode("c"), d = new GraphNode("d");
        Node l = new GraphNode("L");
        l.setNodeType(NodeType.LATENT);
        Graph dag = new EdgeListGraph(List.of(a, b, c, d, l));
        dag.addDirectedEdge(l, a);
        dag.addDirectedEdge(l, b);
        dag.addDirectedEdge(c, a);
        dag.addDirectedEdge(d, b);
        RandomUtil.getInstance().setSeed(1123581321L);
        return fixture(dag);
    }

    /** Population covariance of the measured variables at a nominal sample size of one million. */
    private static Fixture fixture(Graph dagPossiblyLatent) {
        Parameters params = new Parameters();
        params.set(Params.COEF_LOW, 0.5);
        params.set(Params.COEF_HIGH, 1.0);
        SemIm im = new SemIm(new SemPm(dagPossiblyLatent), params);

        List<Node> vars = new ArrayList<>();
        for (Node n : im.getMeasuredNodes()) vars.add(new ContinuousVariable(n.getName()));
        ICovarianceMatrix cov = new CovarianceMatrix(vars, im.getImplCovarMeas(), 1_000_000);

        Graph trueMag = GraphUtils.replaceNodes(GraphTransforms.dagToMag(dagPossiblyLatent), vars);
        return new Fixture(cov, vars, trueMag, new MagToPag(trueMag).convert(false, true));
    }

    private static List<Node> measuredNodes(Graph graph) {
        List<Node> ms = new ArrayList<>(graph.getNodes());
        ms.removeIf(node -> node.getNodeType() == NodeType.LATENT);
        return ms;
    }

    /** Every separation among the measured variables that the candidate asserts must hold in the truth. */
    private static boolean isImapByBruteForce(Graph candidate, Graph truth, List<Node> ms) {
        for (int i = 0; i < ms.size(); i++) {
            for (int j = i + 1; j < ms.size(); j++) {
                List<Node> rest = new ArrayList<>(ms);
                rest.remove(ms.get(j));
                rest.remove(ms.get(i));

                for (int mask = 0; mask < (1 << rest.size()); mask++) {
                    java.util.Set<Node> z = new java.util.HashSet<>();
                    for (int b = 0; b < rest.size(); b++) if ((mask & (1 << b)) != 0) z.add(rest.get(b));

                    if (candidate.paths().isMSeparatedFrom(ms.get(i), ms.get(j), z, false)
                        && !truth.paths().isMSeparatedFrom(ms.get(i), ms.get(j), z, false)) {
                        return false;
                    }
                }
            }
        }

        return true;
    }

    /** Edges given as "0->1" or "0<->1" over the listed nodes, separated by spaces. */
    private static Graph mixedGraph(List<Node> nodes, String spec) {
        Graph g = new EdgeListGraph(nodes);
        for (String e : spec.trim().split("\\s+")) {
            if (e.contains("<->")) {
                String[] p = e.split("<->");
                g.addBidirectedEdge(nodes.get(Integer.parseInt(p[0])), nodes.get(Integer.parseInt(p[1])));
            } else {
                String[] p = e.split("->");
                g.addDirectedEdge(nodes.get(Integer.parseInt(p[0])), nodes.get(Integer.parseInt(p[1])));
            }
        }
        return g;
    }

    private static Graph graph(List<Node> vars, String... edges) {
        Graph g = new EdgeListGraph(vars);
        for (String e : edges) {
            String[] p = e.split("-->");
            g.addDirectedEdge(g.getNode(p[0]), g.getNode(p[1]));
        }
        return g;
    }
}
