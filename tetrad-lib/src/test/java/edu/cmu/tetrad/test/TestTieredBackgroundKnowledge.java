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

import edu.cmu.tetrad.algcomparison.algorithm.Algorithm;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.Cfci;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.FciMax;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.FcitMarkovChecked;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.FcitSl;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.FcitZm;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.Gfci;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.GraspFci;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvHeuristic;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.Rfci;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.SpFci;
import edu.cmu.tetrad.algcomparison.independence.FisherZ;
import edu.cmu.tetrad.algcomparison.score.SemBicScore;
import edu.cmu.tetrad.algcomparison.utils.AcceptsKnowledge;
import edu.cmu.tetrad.data.ContinuousVariable;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.NodeType;
import edu.cmu.tetrad.search.Bfci;
import edu.cmu.tetrad.search.Fci;
import edu.cmu.tetrad.search.Fcit;
import edu.cmu.tetrad.search.score.GraphScore;
import edu.cmu.tetrad.search.test.MsepTest;
import edu.cmu.tetrad.search.utils.FciOrient;
import edu.cmu.tetrad.search.utils.R0R4StrategyTestBased;
import edu.cmu.tetrad.search.utils.SepsetMap;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.ChoiceGenerator;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import edu.cmu.tetrad.util.SublistGenerator;
import org.junit.Test;

import java.rmi.MarshalledObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Tests of the option to read tiers as the tiered background knowledge of Andrews, Spirtes and Cooper (2020), "On
 * the Completeness of Causal Discovery in the Presence of Latent Confounding with Tiered Background Knowledge",
 * AISTATS 2020: for A in an earlier tier and B in a later tier, A is an ancestor of B or the two are not adjacent.
 */
public class TestTieredBackgroundKnowledge {

    /**
     * Constructs a new test.
     */
    public TestTieredBackgroundKnowledge() {
    }

    // ---------------------------------------------------------------------------------------------------------
    // The knowledge itself.
    // ---------------------------------------------------------------------------------------------------------

    /**
     * The paper's knowledge is a division of all the variables into two or more tiers and nothing else.
     */
    @Test
    public void knowledgeOfAnyOtherSortIsRefused() {
        List<String> variables = List.of("a", "b", "c", "d");

        Knowledge good = tiers(List.of(List.of("a"), List.of("b", "c"), List.of("d")));
        assertTrue(good.tieredBackgroundKnowledgeProblems(variables).isEmpty());
        assertTrue(good.asTieredBackgroundKnowledge(variables).isTieredBackgroundKnowledge());
        assertFalse(good.isTieredBackgroundKnowledge());

        // A variable in no tier.
        Knowledge untiered = tiers(List.of(List.of("a"), List.of("b", "c")));
        assertRefused(untiered, variables, "in no tier (d)");

        // One tier only.
        assertRefused(tiers(List.of(List.of("a", "b", "c", "d"))), variables, "at least two tiers");

        // A forbidden edge besides the tiers.
        Knowledge forbidden = good.copy();
        forbidden.setForbidden("b", "c");
        assertRefused(forbidden, variables, "1 forbidden edge besides the tiers");

        // A required edge.
        Knowledge required = good.copy();
        required.setRequired("a", "b");
        assertRefused(required, variables, "1 required edge");

        // A tier marked forbidden within.
        Knowledge within = good.copy();
        within.setTierForbiddenWithin(1, true);
        assertRefused(within, variables, "Tier 2 is marked forbidden within");

        // A tier marked as causing only the next tier.
        Knowledge next = good.copy();
        next.setOnlyCanCauseNextTier(0, true);
        assertRefused(next, variables, "Tier 1 is marked as able to cause only the next tier");
    }

    /**
     * The mark is kept by a copy and by serialization, and distinguishes two otherwise equal objects.
     */
    @Test
    public void theMarkSurvivesCopyingAndSerialization() throws Exception {
        Knowledge plain = tiers(List.of(List.of("a"), List.of("b")));
        Knowledge marked = plain.asTieredBackgroundKnowledge(List.of("a", "b"));

        assertTrue(marked.copy().isTieredBackgroundKnowledge());
        assertTrue(new Knowledge(marked).isTieredBackgroundKnowledge());
        assertTrue(new MarshalledObject<>(marked).get().isTieredBackgroundKnowledge());
        assertFalse(new MarshalledObject<>(plain).get().isTieredBackgroundKnowledge());
        assertNotEquals(plain, marked);
        assertEquals(marked, marked.copy());
    }

    // ---------------------------------------------------------------------------------------------------------
    // The chain a --> b --> c --> d with one variable to a tier.
    // ---------------------------------------------------------------------------------------------------------

    /**
     * Under the regular reading the first edge is a o-&gt; b, which allows a latent common cause; under the paper's
     * it is a --&gt; b. FCI, BFCI and FCIT, given an independence oracle.
     */
    @Test
    public void theChainIsFullyDirectedUnderThePapersReading() throws InterruptedException {
        List<Node> nodes = new ArrayList<>();
        for (String name : List.of("a", "b", "c", "d")) nodes.add(new ContinuousVariable(name));
        Graph dag = new EdgeListGraph(nodes);
        for (int i = 0; i + 1 < nodes.size(); i++) dag.addDirectedEdge(nodes.get(i), nodes.get(i + 1));

        Knowledge plain = tiers(List.of(List.of("a"), List.of("b"), List.of("c"), List.of("d")));
        Knowledge papers = plain.asTieredBackgroundKnowledge(List.of("a", "b", "c", "d"));

        for (String search : List.of("FCI", "BFCI", "FCIT")) {
            Graph regular = run(search, dag, plain);
            Graph g = run(search, dag, papers);

            assertEquals(search, Endpoint.CIRCLE, regular.getEndpoint(regular.getNode("b"), regular.getNode("a")));

            for (String[] pair : new String[][]{{"a", "b"}, {"b", "c"}, {"c", "d"}}) {
                Node x = g.getNode(pair[0]), y = g.getNode(pair[1]);
                assertTrue(search + ": " + g.getEdge(x, y), g.isParentOf(x, y));
            }

            assertEquals(search, 3, g.getNumEdges());
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // The paper's own two worked examples.
    // ---------------------------------------------------------------------------------------------------------

    /**
     * Figure 3 of the paper. The MAG of panel (a) is B --&gt; A, D --&gt; A, B --&gt; D, C --&gt; B, C --&gt; D. With
     * the tiers {C} then {A, B, D}, panel (f) gives the output of FCI with tiered background knowledge:
     * C --&gt; B, C --&gt; D, B --&gt; A, D --&gt; A and B o-o D.
     */
    @Test
    public void figure3OfThePaper() throws InterruptedException {
        Graph dag = graph(List.of("A", "B", "C", "D"));
        directed(dag, "B", "A");
        directed(dag, "D", "A");
        directed(dag, "B", "D");
        directed(dag, "C", "B");
        directed(dag, "C", "D");

        Graph panelF = graph(List.of("A", "B", "C", "D"));
        directed(panelF, "C", "B");
        directed(panelF, "C", "D");
        directed(panelF, "B", "A");
        directed(panelF, "D", "A");
        panelF.addNondirectedEdge(panelF.getNode("B"), panelF.getNode("D"));

        Knowledge papers = tiers(List.of(List.of("C"), List.of("A", "B", "D")))
                .asTieredBackgroundKnowledge(List.of("A", "B", "C", "D"));

        for (String search : List.of("FCI", "BFCI", "FCIT")) {
            Graph g = run(search, dag, papers);
            assertTrue(search + ": not panel (f) of Figure 3.\n" + g, sameMarks(panelF, g));
        }
    }

    /**
     * Figure 7 of the paper. The MAG of panel (a) is A1 &lt;-&gt; A2, A1 --&gt; B1 --&gt; B3, A2 --&gt; B2 --&gt; B4.
     * With {A1, A2} exogenous to the rest, panel (b) gives the class: A1 o-o A2 and the four directed edges.
     */
    @Test
    public void figure7OfThePaper() throws InterruptedException {
        List<String> names = List.of("A1", "A2", "B1", "B2", "B3", "B4");
        Graph dag = graph(names);
        Node latent = new ContinuousVariable("L");
        latent.setNodeType(NodeType.LATENT);
        dag.addNode(latent);
        dag.addDirectedEdge(latent, dag.getNode("A1"));
        dag.addDirectedEdge(latent, dag.getNode("A2"));

        Graph panelB = graph(names);
        panelB.addNondirectedEdge(panelB.getNode("A1"), panelB.getNode("A2"));

        for (Graph g : List.of(dag, panelB)) {
            directed(g, "A1", "B1");
            directed(g, "B1", "B3");
            directed(g, "A2", "B2");
            directed(g, "B2", "B4");
        }

        Knowledge papers = tiers(List.of(List.of("A1", "A2"), List.of("B1", "B2", "B3", "B4")))
                .asTieredBackgroundKnowledge(names);

        for (String search : List.of("FCI", "BFCI", "FCIT")) {
            Graph g = run(search, dag, papers);
            assertTrue(search + ": not panel (b) of Figure 7.\n" + g, sameMarks(panelB, g));
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // The paper's algorithm, written out, against a single run of each search.
    // ---------------------------------------------------------------------------------------------------------

    /**
     * On random models that satisfy the paper's knowledge, a single run of FCI, BFCI and FCIT over all the variables,
     * given the knowledge marked, must return the PAG that the paper's FciTiers returns (Algorithms 1 and 2, one
     * run of FCI for each tier over that tier and the earlier ones), and no mark of it may contradict the true MAG.
     */
    @Test
    public void aSingleRunAgreesWithFciTiersWrittenOut() throws InterruptedException {
        for (int rep = 0; rep < 12; rep++) {
            Model m = model(5000 + rep, 3, 3, 2, 0.3);
            MsepTest oracle = new MsepTest(m.dag);

            List<List<Node>> tierNodes = new ArrayList<>();
            List<String> names = new ArrayList<>();

            for (List<String> tier : m.tiers) {
                List<Node> ns = new ArrayList<>();
                for (String v : tier) ns.add(oracle.getVariable(v));
                tierNodes.add(ns);
                names.addAll(tier);
            }

            Graph reference = fciTiers(tierNodes, oracle);
            Knowledge papers = tiers(m.tiers).asTieredBackgroundKnowledge(names);

            for (String search : List.of("FCI", "BFCI", "FCIT")) {
                Graph g = run(search, m.dag, papers);
                assertTrue(search + ", model " + rep + ": differs from FciTiers.\nFciTiers:\n" + reference
                           + "\n" + search + ":\n" + g, sameMarks(reference, g));
                assertEquals(search + ", model " + rep + ": marks contradicting the true MAG", 0,
                        contradictions(g, m.mag));
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // The parameter, through each algorithm that lists it.
    // ---------------------------------------------------------------------------------------------------------

    /**
     * With the parameter on, every algorithm that lists it must return every edge across tiers directed from the
     * earlier variable to the later, on data; and must refuse knowledge that leaves a variable out of the tiers.
     */
    @Test
    public void everyAlgorithmThatListsTheParameterHonorsIt() throws Exception {
        Model m = model(900, 3, 3, 2, 0.3);
        RandomUtil.getInstance().setSeed(900);
        DataSet data = new SemIm(new SemPm(m.dag)).simulateData(500, false);

        List<Algorithm> algorithms = List.of(
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.Fci(new FisherZ()),
                new FciMax(new FisherZ()), new Cfci(new FisherZ()), new Rfci(new FisherZ()),
                new Gfci(new FisherZ(), new SemBicScore()), new GraspFci(new FisherZ(), new SemBicScore()),
                new SpFci(new FisherZ(), new SemBicScore()),
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.Bfci(new FisherZ(), new SemBicScore()),
                new edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.Fcit(new FisherZ(), new SemBicScore()),
                new FcitZm(new FisherZ(), new SemBicScore()), new FcitSl(new FisherZ(), new SemBicScore()),
                new FcitMarkovChecked(new FisherZ(), new SemBicScore()), new LvHeuristic(new SemBicScore()),
                new BossMagDescent());

        Map<String, Integer> tierOf = new HashMap<>();
        for (int t = 0; t < m.tiers.size(); t++) for (String v : m.tiers.get(t)) tierOf.put(v, t);

        for (Algorithm algorithm : algorithms) {
            String name = algorithm.getClass().getSimpleName();
            assertTrue(name + " does not list the parameter.",
                    algorithm.getParameters().contains(Params.TIERED_BACKGROUND_KNOWLEDGE));

            Parameters parameters = new Parameters();
            parameters.set(Params.ALPHA, 0.01);
            parameters.set(Params.PENALTY_DISCOUNT, 2.0);
            parameters.set(Params.NUM_THREADS, 1);
            parameters.set(Params.TIERED_BACKGROUND_KNOWLEDGE, true);

            ((AcceptsKnowledge) algorithm).setKnowledge(tiers(m.tiers));
            Graph g = algorithm.search(data, parameters);
            int across = 0;

            for (Edge e : g.getEdges()) {
                int t1 = tierOf.get(e.getNode1().getName()), t2 = tierOf.get(e.getNode2().getName());
                if (t1 == t2) continue;
                Node early = t1 < t2 ? e.getNode1() : e.getNode2(), late = t1 < t2 ? e.getNode2() : e.getNode1();
                assertTrue(name + ": " + e + " is not directed from the earlier tier to the later.",
                        g.isParentOf(early, late));
                across++;
            }

            assertTrue(name + " returned no edge across tiers.", across > 0);

            // The last tier's variables left out of the tiers: refused, with the reason.
            ((AcceptsKnowledge) algorithm).setKnowledge(tiers(m.tiers.subList(0, 2)));

            try {
                algorithm.search(data, parameters);
                fail(name + " accepted knowledge that leaves variables out of the tiers.");
            } catch (IllegalArgumentException e) {
                assertTrue(name + ": " + e.getMessage(), e.getMessage().contains("in no tier"));
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Helpers.
    // ---------------------------------------------------------------------------------------------------------

    private static void assertRefused(Knowledge knowledge, List<String> variables, String reason) {
        assertFalse(knowledge.tieredBackgroundKnowledgeProblems(variables).isEmpty());

        try {
            knowledge.asTieredBackgroundKnowledge(variables);
            fail("Accepted, though: " + reason);
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(reason));
        }
    }

    private static Graph graph(List<String> names) {
        List<Node> nodes = new ArrayList<>();
        for (String name : names) nodes.add(new ContinuousVariable(name));
        return new EdgeListGraph(nodes);
    }

    private static void directed(Graph graph, String from, String to) {
        graph.addDirectedEdge(graph.getNode(from), graph.getNode(to));
    }

    private static Knowledge tiers(List<List<String>> tiers) {
        Knowledge knowledge = new Knowledge();
        for (int t = 0; t < tiers.size(); t++) for (String v : tiers.get(t)) knowledge.addToTier(t, v);
        return knowledge;
    }

    private static Graph run(String search, Graph dag, Knowledge knowledge) throws InterruptedException {
        switch (search) {
            case "FCI" -> {
                Fci fci = new Fci(new MsepTest(dag));
                fci.setKnowledge(knowledge);
                fci.setCompleteRuleSetUsed(true);
                return fci.search();
            }
            case "BFCI" -> {
                Bfci bfci = new Bfci(new MsepTest(dag), new GraphScore(dag));
                bfci.setKnowledge(knowledge);
                bfci.setCompleteRuleSetUsed(true);
                return bfci.search();
            }
            case "FCIT" -> {
                Fcit fcit = new Fcit(new MsepTest(dag), new GraphScore(dag));
                fcit.setKnowledge(knowledge);
                fcit.setCompleteRuleSetUsed(true);
                return fcit.search();
            }
            default -> throw new IllegalArgumentException(search);
        }
    }

    /**
     * A DAG with latent variables, its MAG, and tiers of the measured variables.
     */
    private record Model(Graph dag, Graph mag, List<List<String>> tiers) {
    }

    /**
     * A random DAG with latent variables whose MAG satisfies the paper's knowledge for the returned tiers: every edge
     * of the MAG across tiers is directed from the earlier variable to the later. Measured variables are in causal
     * order and tiers are consecutive blocks of them; each latent has two children in one tier; a draw whose MAG
     * has any other kind of edge across tiers is thrown away.
     */
    private static Model model(long seed, int numTiers, int perTier, int numLatent, double edgeProbability) {
        Random r = new Random(seed);

        for (int attempt = 0; attempt < 2000; attempt++) {
            int p = numTiers * perTier;
            List<Node> measured = new ArrayList<>();
            for (int i = 0; i < p; i++) measured.add(new ContinuousVariable("X" + (i + 1)));
            Graph dag = new EdgeListGraph(measured);

            for (int i = 0; i < p; i++) {
                for (int j = i + 1; j < p; j++) {
                    if (r.nextDouble() < edgeProbability) dag.addDirectedEdge(measured.get(i), measured.get(j));
                }
            }

            for (int l = 0; l < numLatent; l++) {
                Node latent = new ContinuousVariable("L" + (l + 1));
                latent.setNodeType(NodeType.LATENT);
                dag.addNode(latent);
                int t = r.nextInt(numTiers), a = r.nextInt(perTier), b = r.nextInt(perTier);
                if (a == b) b = (a + 1) % perTier;
                dag.addDirectedEdge(latent, measured.get(t * perTier + a));
                dag.addDirectedEdge(latent, measured.get(t * perTier + b));
            }

            List<List<String>> tiers = new ArrayList<>();
            Map<String, Integer> tierOf = new HashMap<>();

            for (int t = 0; t < numTiers; t++) {
                List<String> names = new ArrayList<>();
                for (int k = 0; k < perTier; k++) {
                    String name = "X" + (t * perTier + k + 1);
                    names.add(name);
                    tierOf.put(name, t);
                }
                tiers.add(names);
            }

            Graph mag = GraphTransforms.dagToMag(dag);
            boolean satisfied = true;

            for (Edge e : mag.getEdges()) {
                int t1 = tierOf.get(e.getNode1().getName()), t2 = tierOf.get(e.getNode2().getName());
                if (t1 == t2) continue;
                Node early = t1 < t2 ? e.getNode1() : e.getNode2(), late = t1 < t2 ? e.getNode2() : e.getNode1();
                if (!mag.isParentOf(early, late)) {
                    satisfied = false;
                    break;
                }
            }

            if (satisfied) return new Model(dag, mag, tiers);
        }

        throw new IllegalStateException("No model found.");
    }

    /**
     * Algorithm 1 of the paper, FciTiers: for each tier, FciExogenous over the earlier tiers and that tier; the
     * edges of the results are collected.
     */
    private static Graph fciTiers(List<List<Node>> tiers, MsepTest oracle) throws InterruptedException {
        List<Node> all = new ArrayList<>();
        for (List<Node> tier : tiers) all.addAll(tier);
        Graph pag = new EdgeListGraph(all);

        for (int i = tiers.size() - 1; i >= 0; i--) {
            List<Node> earlier = new ArrayList<>();
            for (int j = 0; j < i; j++) earlier.addAll(tiers.get(j));
            Graph pi = fciExogenous(earlier, tiers.get(i), oracle);

            for (Edge e : pi.getEdges()) {
                if (!pag.isAdjacentTo(e.getNode1(), e.getNode2())) pag.addEdge(e);
            }
        }

        return pag;
    }

    /**
     * Algorithm 2 of the paper, FciExogenous(A, B), step by step. The oracle is over all the variables; only
     * variables in A and B are ever conditioned on, which is the oracle of the model marginalized to them.
     */
    private static Graph fciExogenous(List<Node> a, List<Node> b, MsepTest oracle) throws InterruptedException {
        List<Node> o = new ArrayList<>(a);
        o.addAll(b);
        Graph p = new EdgeListGraph(o);

        // Steps 2 and 3: A --> B everywhere, B complete with circles, nothing within A.
        for (Node x : a) for (Node y : b) p.addDirectedEdge(x, y);
        for (int i = 0; i < b.size(); i++) {
            for (int j = i + 1; j < b.size(); j++) p.addNondirectedEdge(b.get(i), b.get(j));
        }

        Map<Set<Node>, Set<Node>> sepsets = new HashMap<>();

        // Steps 4 to 14: removal on subsets of adjacents, by size.
        for (int n = 0; ; n++) {
            boolean any = false;

            for (Node x : o) {
                for (Node y : new ArrayList<>(p.getAdjacentNodes(x))) {
                    List<Node> adj = new ArrayList<>(p.getAdjacentNodes(x));
                    adj.remove(y);
                    if (adj.size() < n) continue;
                    any = true;
                    ChoiceGenerator gen = new ChoiceGenerator(adj.size(), n);
                    int[] choice;

                    while ((choice = gen.next()) != null) {
                        Set<Node> s = new HashSet<>();
                        for (int k : choice) s.add(adj.get(k));

                        if (oracle.checkIndependence(x, y, s).isIndependent()) {
                            p.removeEdge(x, y);
                            sepsets.put(Set.of(x, y), s);
                            break;
                        }
                    }
                }
            }

            if (!any) break;
        }

        // Step 15.
        r0(p, sepsets);

        // Steps 16 to 22: removal on subsets of Possible-D-SEP.
        for (Node x : o) {
            for (Node y : new ArrayList<>(p.getAdjacentNodes(x))) {
                List<Node> pds = new ArrayList<>(p.paths().possibleDsep(x, -1));
                pds.remove(x);
                pds.remove(y);
                SublistGenerator gen = new SublistGenerator(pds.size(), pds.size());
                int[] choice;

                while ((choice = gen.next()) != null) {
                    Set<Node> s = new HashSet<>();
                    for (int k : choice) s.add(pds.get(k));

                    if (oracle.checkIndependence(x, y, s).isIndependent()) {
                        p.removeEdge(x, y);
                        sepsets.put(Set.of(x, y), s);
                        break;
                    }
                }
            }
        }

        // Steps 23 to 25: edges within B back to circles.
        for (int i = 0; i < b.size(); i++) {
            for (int j = i + 1; j < b.size(); j++) {
                Node x = b.get(i), y = b.get(j);

                if (p.isAdjacentTo(x, y)) {
                    p.setEndpoint(x, y, Endpoint.CIRCLE);
                    p.setEndpoint(y, x, Endpoint.CIRCLE);
                }
            }
        }

        // Step 26: R0, then R1 to R4 and R8 to R10. R4 reads the separating sets this run recorded, as in the
        // paper; Tetrad's test-based R4 would otherwise look for one along paths of the graph, and this graph has
        // no edges within A to follow.
        r0(p, sepsets);

        SepsetMap map = new SepsetMap();
        for (Map.Entry<Set<Node>, Set<Node>> entry : sepsets.entrySet()) {
            Iterator<Node> pair = entry.getKey().iterator();
            map.set(pair.next(), pair.next(), entry.getValue());
        }

        R0R4StrategyTestBased strategy = new R0R4StrategyTestBased(oracle);
        strategy.setSepsetMap(map);
        FciOrient orient = new FciOrient(strategy);
        orient.setKnowledge(new Knowledge());
        orient.setCompleteRuleSetUsed(true);
        orient.finalOrientation(p, true);

        return p;
    }

    /**
     * R0 from recorded separating sets. A pair within A was never tested and has none; its common neighbours in
     * B already carry arrowheads. A tail is never overwritten.
     */
    private static void r0(Graph p, Map<Set<Node>, Set<Node>> sepsets) {
        for (Node z : p.getNodes()) {
            List<Node> adj = p.getAdjacentNodes(z);

            for (int i = 0; i < adj.size(); i++) {
                for (int j = i + 1; j < adj.size(); j++) {
                    Node x = adj.get(i), y = adj.get(j);
                    if (p.isAdjacentTo(x, y)) continue;
                    Set<Node> s = sepsets.get(Set.of(x, y));
                    if (s == null || s.contains(z)) continue;
                    if (p.getEndpoint(x, z) != Endpoint.TAIL) p.setEndpoint(x, z, Endpoint.ARROW);
                    if (p.getEndpoint(y, z) != Endpoint.TAIL) p.setEndpoint(y, z, Endpoint.ARROW);
                }
            }
        }
    }

    private static boolean sameMarks(Graph g1, Graph g2) {
        if (g1.getNumEdges() != g2.getNumEdges()) return false;

        for (Edge e : g1.getEdges()) {
            Node x = g2.getNode(e.getNode1().getName()), y = g2.getNode(e.getNode2().getName());
            if (!g2.isAdjacentTo(x, y)) return false;
            if (g2.getEndpoint(y, x) != e.getEndpoint1() || g2.getEndpoint(x, y) != e.getEndpoint2()) return false;
        }

        return true;
    }

    /**
     * The number of adjacencies and non-circle marks of g that the MAG does not have, plus the adjacencies of the
     * MAG that g lacks.
     */
    private static int contradictions(Graph g, Graph mag) {
        int count = 0;

        for (Edge e : g.getEdges()) {
            Node x = mag.getNode(e.getNode1().getName()), y = mag.getNode(e.getNode2().getName());

            if (!mag.isAdjacentTo(x, y)) {
                count++;
                continue;
            }

            if (e.getEndpoint1() != Endpoint.CIRCLE && e.getEndpoint1() != mag.getEndpoint(y, x)) count++;
            if (e.getEndpoint2() != Endpoint.CIRCLE && e.getEndpoint2() != mag.getEndpoint(x, y)) count++;
        }

        for (Edge e : mag.getEdges()) {
            if (!g.isAdjacentTo(g.getNode(e.getNode1().getName()), g.getNode(e.getNode2().getName()))) count++;
        }

        return count;
    }
}
