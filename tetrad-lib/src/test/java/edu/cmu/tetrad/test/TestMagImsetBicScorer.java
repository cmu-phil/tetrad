package edu.cmu.tetrad.test;

import edu.cmu.tetrad.data.ContinuousVariable;
import edu.cmu.tetrad.data.CovarianceMatrix;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.Discretizer;
import edu.cmu.tetrad.data.ICovarianceMatrix;
import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.search.BossMagDescent;
import edu.cmu.tetrad.search.score.DegenerateGaussianScore;
import edu.cmu.tetrad.search.score.MagImsetBicScorer;
import edu.cmu.tetrad.search.score.MagRicfBicScorer;
import edu.cmu.tetrad.search.score.SemBicScore;
import edu.cmu.tetrad.search.utils.MagToPag;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.*;

/**
 * Tests of the imset MAG score, {@link MagImsetBicScorer}, and of BOSS-MAG Descent constructed from a score.
 */
public class TestMagImsetBicScorer {

    /**
     * On a DAG the imset score is the sum of the local scores, and so equals the exact Gaussian MAG BIC of
     * {@link MagRicfBicScorer} at the same penalty discount.
     */
    @Test
    public void dagScoreIsTheSumOfLocalScores() throws Exception {
        RandomUtil.getInstance().setSeed(31415926L);
        Graph dag = RandomGraph.randomGraph(8, 0, 12, 100, 100, 100, false);
        DataSet data = new SemIm(new SemPm(dag)).simulateData(1000, false);
        ICovarianceMatrix cov = new CovarianceMatrix(data);
        Graph g = GraphUtils.replaceNodes(dag, cov.getVariables());

        SemBicScore sem = new SemBicScore(cov);
        sem.setPenaltyDiscount(2.0);
        MagImsetBicScorer imset = new MagImsetBicScorer(sem);

        double sum = 0.0;
        List<Node> vars = sem.getVariables();

        for (Node node : g.getNodes()) {
            List<Node> parents = g.getParents(node);
            int[] js = new int[parents.size()];
            for (int k = 0; k < js.length; k++) js[k] = vars.indexOf(parents.get(k));
            sum += sem.localScore(vars.indexOf(node), js);
        }

        assertEquals(sum, imset.score(g), 1e-8);

        MagRicfBicScorer ricf = new MagRicfBicScorer(cov);
        ricf.setPenaltyDiscount(2.0);
        assertEquals(ricf.score(g), imset.score(g), 1e-6);
        assertEquals(1, imset.getLargestHeadSeen());
        assertEquals(0, imset.getGraphsWithLargeHeads());
    }

    /**
     * X1 --> X2 &lt;-&gt; X3, by hand. The heads are X1, X2 with tail X1, X3, and the pair X2, X3 with tail X1,
     * whose term is ls(X3 | X1, X2) - ls(X3 | X1).
     */
    @Test
    public void handExpandedCase() {
        Fixture f = fixture(latentDag("X1-->X2", "L-->X2", "L-->X3"), 20240607L);
        List<Node> v = f.vars;
        Graph mag = new EdgeListGraph(v);
        mag.addDirectedEdge(v.get(0), v.get(1));
        mag.addBidirectedEdge(v.get(1), v.get(2));

        SemBicScore sem = new SemBicScore(f.cov);
        double expected = sem.localScore(0) + sem.localScore(1, 0) + sem.localScore(2)
                          + sem.localScore(2, 0, 1) - sem.localScore(2, 0);

        MagImsetBicScorer imset = new MagImsetBicScorer(sem);
        assertEquals(expected, imset.score(mag), 1e-8);
        assertEquals(2, imset.largestHead(mag));
    }

    /**
     * The heads and tails the scorer lists are those of the definition, found by going through every subset
     * of the variables: no member an ancestor of another, all in one district of the subgraph on the
     * ancestors; tail, the rest of that district and its parents.
     */
    @Test
    public void headsAndTailsMatchTheDefinition() {
        int graphs = 0, largeHeads = 0;

        for (int trial = 0; trial < 60; trial++) {
            RandomUtil.getInstance().setSeed(7000L + trial);
            Graph dag = RandomGraph.randomGraph(7, 3 + trial % 3, 14 + trial % 6, 100, 100, 100, false);
            Fixture f = fixture(dag, 7000L + trial);
            MagImsetBicScorer imset = new MagImsetBicScorer(new SemBicScore(f.cov));

            Set<String> expected = headsByDefinition(f.trueMag, f.vars);
            Set<String> found = new TreeSet<>();
            for (MagImsetBicScorer.HeadAndTail ht : imset.headsAndTails(f.trueMag)) {
                assertTrue("A head listed twice: " + ht, found.add(ht.head() + " | " + ht.tail()));
            }

            assertEquals("Trial " + trial + ": " + f.trueMag, expected, found);
            graphs++;
            if (imset.largestHead(f.trueMag) > 2) largeHeads++;
        }

        assertEquals(60, graphs);
        assertTrue("The trials should include MAGs with heads of more than two variables.", largeHeads >= 5);
    }

    /**
     * A head that cannot be built up one variable at a time: with v &lt;-&gt; x &lt;-&gt; w, x --&gt; w2,
     * w2 &lt;-&gt; y &lt;-&gt; v and y --&gt; w, the set v, w, w2 is a head though no two of them are.
     */
    @Test
    public void headWithNoSmallerHeadInside() throws Exception {
        List<Node> vars = new ArrayList<>();
        for (String name : List.of("v", "w", "w2", "x", "y")) vars.add(new ContinuousVariable(name));
        Graph g = new EdgeListGraph(vars);
        g.addBidirectedEdge(g.getNode("v"), g.getNode("x"));
        g.addBidirectedEdge(g.getNode("x"), g.getNode("w"));
        g.addDirectedEdge(g.getNode("x"), g.getNode("w2"));
        g.addBidirectedEdge(g.getNode("w2"), g.getNode("y"));
        g.addBidirectedEdge(g.getNode("y"), g.getNode("v"));
        g.addDirectedEdge(g.getNode("y"), g.getNode("w"));

        RandomUtil.getInstance().setSeed(99L);
        DataSet data = new SemIm(new SemPm(RandomGraph.randomGraph(vars, 0, 5, 100, 100, 100, false)))
                .simulateData(200, false);
        MagImsetBicScorer imset = new MagImsetBicScorer(new SemBicScore(new CovarianceMatrix(data)));

        Set<String> found = new TreeSet<>();
        for (MagImsetBicScorer.HeadAndTail ht : imset.headsAndTails(g)) found.add(ht.head() + " | " + ht.tail());

        assertEquals(headsByDefinition(g, imset.getVariables()), found);
        assertTrue(found.contains("[v, w, w2] | [x, y]"));
        assertFalse(found.stream().anyMatch(s -> s.startsWith("[v, w] ") || s.startsWith("[v, w2] ")
                                                 || s.startsWith("[w, w2] ")));
    }

    /**
     * Markov equivalent MAGs score the same, for SEM BIC and for the Degenerate Gaussian score on mixed data,
     * both of whose local scores are differences of one set function.
     */
    @Test
    public void equivalentMagsScoreTheSame() throws Exception {
        int classes = 0, members = 0;

        for (int trial = 0; trial < 12; trial++) {
            RandomUtil.getInstance().setSeed(4100L + trial);
            Graph dag = RandomGraph.randomGraph(6, 2, 9, 100, 100, 100, false);
            DataSet full = new SemIm(new SemPm(dag)).simulateData(600, false);
            List<Node> measured = new ArrayList<>();
            for (Node n : full.getVariables()) if (dag.getNode(n.getName()).getNodeType() != NodeType.LATENT) measured.add(n);
            DataSet data = full.subsetColumns(measured);

            Discretizer discretizer = new Discretizer(data);
            discretizer.setVariablesCopied(true);
            discretizer.equalCounts(data.getVariable(0), 3);
            discretizer.equalCounts(data.getVariable(3), 2);
            DataSet mixed = discretizer.discretize();

            SemBicScore sem = new SemBicScore(new CovarianceMatrix(data));
            DegenerateGaussianScore dg = new DegenerateGaussianScore(mixed, true, 0.0);
            MagImsetBicScorer semImset = new MagImsetBicScorer(sem);
            MagImsetBicScorer dgImset = new MagImsetBicScorer(dg);

            Graph pag = GraphTransforms.dagToPag(dag, true);
            double firstSem = Double.NaN, firstDg = Double.NaN;
            int count = 0;

            for (Graph mag : GraphTransforms.zhangMagsFromPag(pag)) {
                double s = semImset.score(mag), d = dgImset.score(mag);
                if (count == 0) {
                    firstSem = s;
                    firstDg = d;
                } else {
                    assertEquals("SEM BIC, trial " + trial, firstSem, s, 1e-6 * Math.max(1.0, Math.abs(firstSem)));
                    assertEquals("DG, trial " + trial, firstDg, d, 1e-6 * Math.max(1.0, Math.abs(firstDg)));
                }
                if (++count >= 40) break;
            }

            if (count > 1) classes++;
            members += count;
        }

        assertTrue("Too few classes with more than one member: " + classes, classes >= 6);
        assertTrue(members > 30);
    }

    /**
     * Where the distribution lies in the model the two likelihoods agree: at the population covariance the
     * imset score of the true MAG equals its exact Gaussian MAG BIC.
     */
    @Test
    public void agreesWithRicfAtThePopulationCovariance() {
        Fixture f = fixture(latentDag("L-->a", "L-->b", "c-->a", "d-->b"), 1123581321L);

        SemBicScore sem = new SemBicScore(f.cov);
        sem.setPenaltyDiscount(2.0);
        MagRicfBicScorer ricf = new MagRicfBicScorer(f.cov);
        ricf.setPenaltyDiscount(2.0);

        double exact = ricf.score(f.trueMag);
        assertEquals(exact, new MagImsetBicScorer(sem).score(f.trueMag), 1e-6 * Math.abs(exact));
    }

    /**
     * A graph with a head above the bound is refused, not scored in part.
     */
    @Test
    public void oversizeHeadIsRefused() throws Exception {
        RandomUtil.getInstance().setSeed(5L);
        Graph dag = RandomGraph.randomGraph(6, 0, 6, 100, 100, 100, false);
        ICovarianceMatrix cov = new CovarianceMatrix(new SemIm(new SemPm(dag)).simulateData(300, false));

        Graph clique = new EdgeListGraph(cov.getVariables());
        List<Node> v = cov.getVariables();
        for (int i = 0; i < v.size(); i++) {
            for (int j = i + 1; j < v.size(); j++) clique.addBidirectedEdge(v.get(i), v.get(j));
        }

        MagImsetBicScorer imset = new MagImsetBicScorer(new SemBicScore(cov));
        assertFalse(Double.isNaN(imset.score(clique)));
        assertEquals(6, imset.getLargestHeadSeen());
        assertEquals(63, imset.headsAndTails(clique).size());

        imset.setMaxHeadSize(4);
        assertTrue(Double.isNaN(imset.score(clique)));
        assertEquals(1, imset.getGraphsRefused());

        imset.setMaxHeadSize(12);
        imset.setMaxSetsPerDistrict(10);
        assertTrue(Double.isNaN(imset.score(clique)));
        assertEquals(2, imset.getGraphsRefused());
    }

    /**
     * BOSS-MAG Descent constructed from a score. Truth c --&gt; a &lt;-&gt; b &lt;-- d: from the DAG with
     * a --&gt; b the backward step reaches the truth by one mark change and one deletion, as it does with the
     * exact score, and the whole search returns the true PAG.
     */
    @Test
    public void descentFromAScoreFindsTheCanonicalCase() throws Exception {
        Fixture f = fixture(latentDag("L-->a", "L-->b", "c-->a", "d-->b"), 1123581321L);

        SemBicScore sem = new SemBicScore(f.cov);
        sem.setPenaltyDiscount(2.0);

        BossMagDescent search = new BossMagDescent(sem);
        assertNull(search.getScorer());
        assertNotNull(search.getImsetScorer());

        Graph start = new EdgeListGraph(f.vars);
        for (String e : List.of("c-->a", "a-->b", "c-->b", "d-->b")) {
            String[] p = e.split("-->");
            start.addDirectedEdge(start.getNode(p[0]), start.getNode(p[1]));
        }

        search.setMaxMarkChanges(0);
        assertEquals(4, search.descend(start).getNumEdges());

        search.setMaxMarkChanges(1);
        Graph mag = search.descend(start);
        assertTrue(mag.paths().isLegalMag());
        assertEquals(f.truePag, new MagToPag(mag).convert(false, true));
        assertTrue(search.getFinalScore() > search.getStartScore());
        assertEquals(0, search.getCandidatesRefused());

        search.setMaxMarkChanges(2);
        assertEquals(f.truePag, search.search());
    }

    /**
     * The backward step at work on mixed data, which the exact Gaussian score cannot take. Truth
     * c --&gt; a &lt;-&gt; b &lt;-- d with c and d cut into three categories; c and d each have one child, so
     * cutting them leaves the PAG as it was. With the Degenerate Gaussian score, from the DAG with a --&gt; b,
     * the step makes the mark change and the deletion and ends in the true class.
     */
    @Test
    public void descentMovesOnMixedData() throws Exception {
        Graph dag = latentDag("L-->a", "L-->b", "c-->a", "d-->b");
        RandomUtil.getInstance().setSeed(271828182L);
        Parameters params = new Parameters();
        params.set(Params.COEF_LOW, 0.5);
        params.set(Params.COEF_HIGH, 1.0);
        DataSet full = new SemIm(new SemPm(dag), params).simulateData(5000, false);
        DataSet data = full.subsetColumns(List.of(full.getVariable("a"), full.getVariable("b"),
                full.getVariable("c"), full.getVariable("d")));

        Discretizer discretizer = new Discretizer(data);
        discretizer.setVariablesCopied(true);
        discretizer.equalCounts(data.getVariable("c"), 3);
        discretizer.equalCounts(data.getVariable("d"), 3);
        DataSet mixed = discretizer.discretize();
        assertTrue(mixed.isMixed());

        DegenerateGaussianScore dg = new DegenerateGaussianScore(mixed, true, 0.0);
        dg.setPenaltyDiscount(2.0);

        List<Node> vars = dg.getVariables();
        Graph trueMag = new EdgeListGraph(vars);
        trueMag.addDirectedEdge(trueMag.getNode("c"), trueMag.getNode("a"));
        trueMag.addDirectedEdge(trueMag.getNode("d"), trueMag.getNode("b"));
        trueMag.addBidirectedEdge(trueMag.getNode("a"), trueMag.getNode("b"));
        Graph truePag = new MagToPag(trueMag).convert(false, true);

        Graph start = new EdgeListGraph(vars);
        for (String e : List.of("c-->a", "a-->b", "c-->b", "d-->b")) {
            String[] p = e.split("-->");
            start.addDirectedEdge(start.getNode(p[0]), start.getNode(p[1]));
        }

        BossMagDescent search = new BossMagDescent(dg);
        Graph mag = search.descend(start);

        assertEquals(1, search.getMoves().size());
        assertTrue(mag.paths().isLegalMag());
        assertEquals(truePag, new MagToPag(mag).convert(false, true));
        assertEquals(truePag, search.search());
    }

    /**
     * From a Degenerate Gaussian score on mixed data the search runs and returns a legal PAG over the data's
     * variables.
     */
    @Test
    public void descentRunsOnMixedData() throws Exception {
        RandomUtil.getInstance().setSeed(60221023L);
        Graph dag = RandomGraph.randomGraph(8, 2, 12, 100, 100, 100, false);
        DataSet full = new SemIm(new SemPm(dag)).simulateData(1000, false);
        List<Node> measured = new ArrayList<>();
        for (Node n : full.getVariables()) if (dag.getNode(n.getName()).getNodeType() != NodeType.LATENT) measured.add(n);
        DataSet data = full.subsetColumns(measured);

        Discretizer discretizer = new Discretizer(data);
        discretizer.setVariablesCopied(true);
        discretizer.equalCounts(data.getVariable(1), 3);
        discretizer.equalCounts(data.getVariable(4), 2);
        discretizer.equalCounts(data.getVariable(6), 3);
        DataSet mixed = discretizer.discretize();

        DegenerateGaussianScore dg = new DegenerateGaussianScore(mixed, true, 0.0);
        dg.setPenaltyDiscount(2.0);

        BossMagDescent search = new BossMagDescent(dg);
        Graph pag = search.search();

        assertTrue(pag.paths().isLegalPag());
        assertEquals(mixed.getNumColumns(), pag.getNumNodes());
        assertTrue(search.getFinalScore() >= search.getStartScore());
        assertTrue(search.getFinalMag().paths().isLegalMag());
    }

    // ------------------------------------------------------------------------------------------

    private record Fixture(ICovarianceMatrix cov, List<Node> vars, Graph trueMag, Graph truePag) {
    }

    /** Edges "a-->b" over nodes named in the edges; a node named L, or starting with L and a digit, is latent. */
    private static Graph latentDag(String... edges) {
        Graph g = new EdgeListGraph();
        for (String e : edges) {
            String[] p = e.split("-->");
            for (String name : p) {
                if (g.getNode(name) == null) {
                    Node node = new GraphNode(name);
                    if (name.equals("L")) node.setNodeType(NodeType.LATENT);
                    g.addNode(node);
                }
            }
            g.addDirectedEdge(g.getNode(p[0]), g.getNode(p[1]));
        }
        return g;
    }

    /** Population covariance of the measured variables at a nominal sample size of one million. */
    private static Fixture fixture(Graph dagPossiblyLatent, long seed) {
        RandomUtil.getInstance().setSeed(seed);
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

    /** Heads and tails straight from the definition, as "[head] | [tail]" with names in the order of vars. */
    private static Set<String> headsByDefinition(Graph g, List<Node> vars) {
        int n = vars.size();
        List<Node> nodes = new ArrayList<>();
        for (Node v : vars) nodes.add(g.getNode(v.getName()));

        boolean[][] anc = new boolean[n][n];   // anc[i][j]: i is an ancestor of j, or i == j
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) anc[i][j] = i == j || g.paths().isAncestorOf(nodes.get(i), nodes.get(j));
        }

        Set<String> out = new TreeSet<>();

        for (int mask = 1; mask < (1 << n); mask++) {
            boolean barren = true;
            for (int i = 0; i < n && barren; i++) {
                for (int j = 0; j < n && barren; j++) {
                    if (i != j && (mask & (1 << i)) != 0 && (mask & (1 << j)) != 0 && anc[i][j]) barren = false;
                }
            }
            if (!barren) continue;

            Set<Integer> ancestors = new HashSet<>();
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) if ((mask & (1 << j)) != 0 && anc[i][j]) ancestors.add(i);
            }

            // The district, in the subgraph on the ancestors, of the first member of the candidate head.
            Set<Integer> district = new HashSet<>();
            List<Integer> queue = new ArrayList<>();
            int first = Integer.numberOfTrailingZeros(mask);
            district.add(first);
            queue.add(first);
            for (int q = 0; q < queue.size(); q++) {
                int i = queue.get(q);
                for (int j : ancestors) {
                    Edge e = g.getEdge(nodes.get(i), nodes.get(j));
                    if (e != null && Edges.isBidirectedEdge(e) && district.add(j)) queue.add(j);
                }
            }

            boolean oneDistrict = true;
            for (int i = 0; i < n; i++) if ((mask & (1 << i)) != 0 && !district.contains(i)) oneDistrict = false;
            if (!oneDistrict) continue;

            Set<Integer> tail = new TreeSet<>();
            for (int i : district) {
                if ((mask & (1 << i)) == 0) tail.add(i);
                for (Node p : g.getParents(nodes.get(i))) tail.add(nodes.indexOf(p));
            }

            List<String> h = new ArrayList<>(), t = new ArrayList<>();
            for (int i = 0; i < n; i++) if ((mask & (1 << i)) != 0) h.add(vars.get(i).getName());
            for (int i : tail) t.add(vars.get(i).getName());
            out.add(h + " | " + t);
        }

        return out;
    }
}
