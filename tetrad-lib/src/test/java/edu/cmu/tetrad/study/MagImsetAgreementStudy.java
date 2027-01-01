package edu.cmu.tetrad.study;

import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.Fcit;
import edu.cmu.tetrad.algcomparison.independence.DegenerateGaussianLrt;
import edu.cmu.tetrad.algcomparison.score.DegenerateGaussianBicScore;
import edu.cmu.tetrad.data.CovarianceMatrix;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.Discretizer;
import edu.cmu.tetrad.data.ICovarianceMatrix;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Edges;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.GraphNode;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.NodeType;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.search.BossMagDescent;
import edu.cmu.tetrad.search.score.MagImsetBicScorer;
import edu.cmu.tetrad.search.score.MagRicfBicScorer;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.search.score.SemBicScore;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Does the closed-form imset MAG score ({@link MagImsetBicScorer}) decide as the exact Gaussian MAG BIC
 * ({@link MagRicfBicScorer}) does, where both apply? If not, using the imset score to take BOSS-MAG Descent
 * beyond linear models has no footing.
 *
 * <p>Three parts.</p>
 * <ol>
 *   <li><b>At the true MAG</b>, on linear Gaussian data. Every legal MAG one edge away is scored both ways:
 *   the truth less an edge, and the truth with one more edge of each kind. Reported: how often the two
 *   scores agree on which of the pair is better, the size of their disagreement, and the gap between the
 *   two scores at the truth itself.</li>
 *   <li><b>The whole search</b>, on the same data: BOSS-MAG Descent with the exact score against BOSS-MAG
 *   Descent constructed from SEM BIC, which uses the imset score. Same penalty, same BOSS start.</li>
 *   <li><b>Mixed data</b>, where the exact score does not apply: BOSS-MAG Descent constructed from the
 *   Degenerate Gaussian BIC, beside FCIT with the Degenerate Gaussian test and score. The data are the linear
 *   Gaussian data with some measured variables cut into three categories of equal count. Cutting a variable
 *   is the same as hiding it and measuring a child of it, so the true PAG is that of the DAG so changed, and
 *   is known. (The Lee and Hastie simulation is not used: at these sizes BOSS with the Degenerate Gaussian
 *   BIC starts well short of the true adjacencies there, and a backward step has nothing to remove.) Skipped
 *   if the number of mixed runs is zero.</li>
 * </ol>
 *
 * <p>Arguments, all optional, in order: first seed (101), runs (20), sample size (1000), measured variables
 * (15), latent variables (3), edges (20), penalty discount (2), mixed-data runs (10), mixed-data sample size
 * (5000), variables cut into categories (5).</p>
 */
public class MagImsetAgreementStudy {

    /**
     * Runs the study.
     *
     * @param args see the class description.
     * @throws Exception if a simulation or search fails.
     */
    public static void main(String[] args) throws Exception {
        long seedBase = args.length > 0 ? Long.parseLong(args[0]) : 101L;
        int runs = arg(args, 1, 20);
        int n = arg(args, 2, 1000);
        int numMeasured = arg(args, 3, 15);
        int numLatents = arg(args, 4, 3);
        int numEdges = arg(args, 5, 20);
        double penaltyDiscount = args.length > 6 ? Double.parseDouble(args[6]) : 2.0;
        int mixedRuns = arg(args, 7, 10);
        int mixedN = arg(args, 8, 5000);
        int numDiscrete = arg(args, 9, 5);

        final PrintStream out = System.out;
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));

        out.printf("Imset MAG score against the exact Gaussian MAG BIC: %d measured + %d latent, %d edges, "
                   + "N = %d, penalty discount %s, seeds %d..%d%n%n", numMeasured, numLatents, numEdges, n,
                penaltyDiscount, seedBase, seedBase + runs - 1);

        // Part 1 tallies. Index 0: the truth less an edge; 1: the truth plus an edge.
        long[] pairs = new long[2], agree = new long[2], bothRight = new long[2], exactRight = new long[2],
                imsetRight = new long[2], largeHeadPairs = new long[2], largeHeadDisagree = new long[2];
        double[] sumAbsDiff = new double[2], maxAbsDiff = new double[2];
        double sumGap = 0.0, maxGap = Double.NEGATIVE_INFINITY, minGap = Double.POSITIVE_INFINITY;
        int truthsWithLargeHeads = 0, truthsRefused = 0, largestHead = 0;

        // Part 2 tallies. Index 0: exact; 1: imset.
        int[][] marks = new int[2][6];
        double[] seconds = new double[2];
        int samePag = 0, sameAdjacencies = 0;
        long candidatesLargeHead = 0, candidatesScored = 0, candidatesRefused = 0;
        long[] scoredByArm = new long[2], movesByArm = new long[2];

        for (int r = 0; r < runs; r++) {
            long seed = seedBase + r;
            RandomUtil.getInstance().setSeed(seed);

            Graph dag = RandomGraph.randomGraphRandomForwardEdges(numMeasured + numLatents, numLatents, numEdges,
                    100, 100, 100, false, seed);
            DataSet full = new SemIm(new SemPm(dag), new Parameters()).simulateData(n, false);
            List<Node> vars = new ArrayList<>(full.getVariables());
            Collections.shuffle(vars, new Random(seed * 7919 + 13));
            DataSet data = full.subsetColumns(vars);
            ICovarianceMatrix cov = new CovarianceMatrix(data);

            Graph truePag = GraphUtils.replaceNodes(GraphTransforms.dagToPag(dag, true), cov.getVariables());
            Graph trueMag = GraphUtils.replaceNodes(GraphTransforms.dagToMag(dag), cov.getVariables());

            MagRicfBicScorer exact = new MagRicfBicScorer(cov);
            exact.setPenaltyDiscount(penaltyDiscount);
            SemBicScore sem = new SemBicScore(cov);
            sem.setPenaltyDiscount(penaltyDiscount);
            MagImsetBicScorer imset = new MagImsetBicScorer(sem);

            // ---- Part 1 ----
            double exactTruth = exact.score(trueMag), imsetTruth = imset.score(trueMag);
            boolean refused = Double.isNaN(imsetTruth);
            int head = 0;

            if (refused) {
                // A head or a district of the true MAG is too large for the imset scorer's bounds.
                truthsRefused++;
            } else {
                double gap = imsetTruth - exactTruth;
                sumGap += gap;
                maxGap = Math.max(maxGap, gap);
                minGap = Math.min(minGap, gap);
                head = imset.largestHead(trueMag);
                largestHead = Math.max(largestHead, head);
                if (head > 2) truthsWithLargeHeads++;
            }

            List<Graph> fewer = new ArrayList<>(), more = new ArrayList<>();
            List<Node> nodes = trueMag.getNodes();

            for (Edge e : refused ? List.<Edge>of() : trueMag.getEdges()) {
                Graph g = new EdgeListGraph(trueMag);
                g.removeEdge(e);
                if (BossMagDescent.isLegalDirectedMag(g)) fewer.add(g);
            }

            for (int i = 0; i < nodes.size() && !refused; i++) {
                for (int j = i + 1; j < nodes.size(); j++) {
                    if (trueMag.isAdjacentTo(nodes.get(i), nodes.get(j))) continue;
                    for (int kind = 0; kind < 3; kind++) {
                        Graph g = new EdgeListGraph(trueMag);
                        g.addEdge(kind == 0 ? Edges.directedEdge(nodes.get(i), nodes.get(j))
                                : kind == 1 ? Edges.directedEdge(nodes.get(j), nodes.get(i))
                                : Edges.bidirectedEdge(nodes.get(i), nodes.get(j)));
                        if (BossMagDescent.isLegalDirectedMag(g)) more.add(g);
                    }
                }
            }

            for (int which = 0; which < 2; which++) {
                for (Graph g : which == 0 ? fewer : more) {
                    // Positive means the truth is the better of the pair.
                    double dExact = exactTruth - exact.score(g), dImset = imsetTruth - imset.score(g);
                    if (Double.isNaN(dImset)) continue;

                    boolean same = (dExact > 0) == (dImset > 0);
                    boolean large = Math.max(head, imset.largestHead(g)) > 2;
                    pairs[which]++;
                    if (same) agree[which]++;
                    if (dExact > 0 && dImset > 0) bothRight[which]++;
                    if (dExact > 0) exactRight[which]++;
                    if (dImset > 0) imsetRight[which]++;
                    if (large) largeHeadPairs[which]++;
                    if (large && !same) largeHeadDisagree[which]++;
                    double abs = Math.abs(dExact - dImset);
                    sumAbsDiff[which] += abs;
                    maxAbsDiff[which] = Math.max(maxAbsDiff[which], abs);
                }
            }

            // ---- Part 2 ----
            Graph[] pags = new Graph[2];

            for (int arm = 0; arm < 2; arm++) {
                SemBicScore s = new SemBicScore(cov);
                s.setPenaltyDiscount(penaltyDiscount);
                BossMagDescent search = arm == 0 ? new BossMagDescent(cov) : new BossMagDescent(s);
                search.setPenaltyDiscount(penaltyDiscount);

                RandomUtil.getInstance().setSeed(seed);
                long t0 = System.nanoTime();
                pags[arm] = search.search();
                seconds[arm] += (System.nanoTime() - t0) / 1e9;
                tally(marks[arm], truePag, pags[arm]);
                scoredByArm[arm] += search.getCandidatesScored();
                movesByArm[arm] += search.getMoves().size();

                if (arm == 1) {
                    candidatesScored += search.getImsetScorer().getGraphsScored();
                    candidatesLargeHead += search.getImsetScorer().getGraphsWithLargeHeads();
                    candidatesRefused += search.getCandidatesRefused();
                    largestHead = Math.max(largestHead, search.getImsetScorer().getLargestHeadSeen());
                }
            }

            if (pags[0].equals(pags[1])) samePag++;
            if (sameAdjacencies(pags[0], pags[1])) sameAdjacencies++;
        }

        out.println("1. At the true MAG: legal MAGs one edge away, scored both ways");
        out.println();
        out.printf("%-26s %8s %8s %12s %12s %10s %10s%n", "pair", "pairs", "agree", "exact right", "imset right",
                "mean |d|", "max |d|");
        String[] label = {"truth less an edge", "truth plus an edge"};
        for (int which = 0; which < 2; which++) {
            out.printf("%-26s %8d %8s %12s %12s %10.2f %10.2f%n", label[which], pairs[which],
                    pct(agree[which], pairs[which]), pct(exactRight[which], pairs[which]),
                    pct(imsetRight[which], pairs[which]), sumAbsDiff[which] / Math.max(1, pairs[which]),
                    maxAbsDiff[which]);
        }
        out.println();
        out.println("'Right' means the truth scored better than the other graph. |d| is the difference between the");
        out.println("two scores' margins, in BIC units; the penalties are equal, so it is all likelihood.");
        out.printf("Pairs with a head of more than two variables: %d and %d; of these the scores disagreed on %d "
                   + "and %d.%n", largeHeadPairs[0], largeHeadPairs[1], largeHeadDisagree[0], largeHeadDisagree[1]);
        out.printf("Imset score minus exact score at the truth: mean %.2f, least %.2f, greatest %.2f. True MAGs "
                   + "with a head of more than two variables: %d of %d.%n", sumGap / Math.max(1, runs - truthsRefused),
                minGap, maxGap, truthsWithLargeHeads, runs - truthsRefused);
        out.printf("True MAGs the imset scorer refused for size, left out of this part: %d of %d.%n%n",
                truthsRefused, runs);

        out.println("2. The whole search: BOSS-MAG Descent, exact score against imset score over SEM BIC");
        out.println();
        printMarksHeader(out);
        printMarks(out, "exact (RICF)", marks[0], seconds[0] / runs);
        printMarks(out, "imset over SEM BIC", marks[1], seconds[1] / runs);
        out.println();
        out.printf("Same PAG from both: %d of %d runs. Same adjacencies: %d of %d.%n", samePag, runs,
                sameAdjacencies, runs);
        out.printf("Moves per run: exact %.1f, imset %.1f. Candidates scored per run: exact %.0f, imset %.0f.%n",
                movesByArm[0] / (double) runs, movesByArm[1] / (double) runs, scoredByArm[0] / (double) runs,
                scoredByArm[1] / (double) runs);
        out.printf("Graphs the imset scorer met with a head of more than two variables: %d of %d (largest head "
                   + "%d). Refused for size: %d.%n%n", candidatesLargeHead, candidatesScored, largestHead,
                candidatesRefused);

        if (mixedRuns > 0) {
            mixed(out, seedBase, mixedRuns, mixedN, numMeasured, numLatents, numEdges, penaltyDiscount, numDiscrete);
        }

        System.exit(0);
    }

    /**
     * Part 3: mixed data, where there is no exact score to compare with.
     */
    private static void mixed(PrintStream out, long seedBase, int runs, int n, int numMeasured, int numLatents,
                              int numEdges, double penaltyDiscount, int numDiscrete) throws Exception {
        int[][] marks = new int[2][6];
        double[] seconds = new double[2];
        long large = 0, scored = 0, refused = 0, moves = 0, startEdges = 0, trueEdges = 0;
        int largestHead = 0;

        for (int r = 0; r < runs; r++) {
            long seed = seedBase + r;
            RandomUtil.getInstance().setSeed(seed);

            Graph dag = RandomGraph.randomGraphRandomForwardEdges(numMeasured + numLatents, numLatents, numEdges,
                    100, 100, 100, false, seed);
            DataSet full = new SemIm(new SemPm(dag), new Parameters()).simulateData(n, false);
            List<Node> vars = new ArrayList<>();
            for (Node v : full.getVariables()) {
                if (dag.getNode(v.getName()).getNodeType() != NodeType.LATENT) vars.add(v);
            }
            Collections.shuffle(vars, new Random(seed * 7919 + 13));
            DataSet continuous = full.subsetColumns(vars);

            // Cut the first few columns into categories. In the true graph each such variable becomes latent
            // and gets a measured child that carries its name.
            Discretizer discretizer = new Discretizer(continuous);
            discretizer.setVariablesCopied(true);
            Graph truth = new EdgeListGraph(dag);

            for (int k = 0; k < Math.min(numDiscrete, continuous.getNumColumns()); k++) {
                Node column = continuous.getVariable(k);
                discretizer.equalCounts(column, 3);

                Node cut = truth.getNode(column.getName());
                Node hidden = new GraphNode("Uncut_" + column.getName());
                hidden.setNodeType(NodeType.LATENT);
                truth.addNode(hidden);

                for (Edge e : new ArrayList<>(truth.getEdges(cut))) {
                    truth.removeEdge(e);
                    if (e.pointsTowards(cut)) truth.addDirectedEdge(Edges.getDirectedEdgeTail(e), hidden);
                    else truth.addDirectedEdge(hidden, Edges.getDirectedEdgeHead(e));
                }

                truth.addDirectedEdge(hidden, cut);
            }

            DataSet data = discretizer.discretize();
            Graph truePag = GraphUtils.replaceNodes(GraphTransforms.dagToPag(truth, true), data.getVariables());
            trueEdges += truePag.getNumEdges();

            Parameters parameters = new Parameters();
            parameters.set(Params.PENALTY_DISCOUNT, penaltyDiscount);
            parameters.set(Params.VERBOSE, false);

            long t0 = System.nanoTime();
            Graph fcit = new Fcit(new DegenerateGaussianLrt(), new DegenerateGaussianBicScore())
                    .search(data, parameters);
            seconds[0] += (System.nanoTime() - t0) / 1e9;
            tally(marks[0], truePag, GraphUtils.replaceNodes(fcit, data.getVariables()));

            Score dg = new DegenerateGaussianBicScore().getScore(data, parameters);
            BossMagDescent search = new BossMagDescent(dg);
            t0 = System.nanoTime();
            Graph descent = search.search();
            seconds[1] += (System.nanoTime() - t0) / 1e9;
            tally(marks[1], truePag, GraphUtils.replaceNodes(descent, data.getVariables()));

            moves += search.getMoves().size();
            startEdges += search.getStartGraph().getNumEdges();
            scored += search.getImsetScorer().getGraphsScored();
            large += search.getImsetScorer().getGraphsWithLargeHeads();
            refused += search.getCandidatesRefused();
            largestHead = Math.max(largestHead, search.getImsetScorer().getLargestHeadSeen());
        }

        out.printf("3. Mixed data: %d of %d measured variables cut into three categories, %d latent, %d edges, "
                   + "N = %d, %d runs%n%n", numDiscrete, numMeasured, numLatents, numEdges, n, runs);
        printMarksHeader(out);
        printMarks(out, "FCIT, DG test and score", marks[0], seconds[0] / runs);
        printMarks(out, "BOSS-MAG Descent, DG imset", marks[1], seconds[1] / runs);
        out.println();
        out.printf("Per run: true adjacencies %.1f, BOSS start %.1f, deletions by the descent %.1f.%n",
                trueEdges / (double) runs, startEdges / (double) runs, moves / (double) runs);
        out.printf("Graphs the imset scorer met with a head of more than two variables: %d of %d (largest head %d). "
                   + "Refused for size: %d.%n", large, scored, largestHead, refused);
    }

    // marks: 0 adjacencies right, 1 adjacencies wrong, 2 true adjacencies, 3 arrowheads right, 4 arrowheads
    // wrong, 5 true arrowheads.
    private static void tally(int[] m, Graph truePag, Graph est) {
        for (Edge e : est.getEdges()) {
            Node x = e.getNode1(), y = e.getNode2();
            Edge te = truePag.getEdge(truePag.getNode(x.getName()), truePag.getNode(y.getName()));
            m[te != null ? 0 : 1]++;

            for (int side = 0; side < 2; side++) {
                Node from = side == 0 ? x : y, to = side == 0 ? y : x;
                if (est.getEndpoint(from, to) != Endpoint.ARROW) continue;
                boolean right = te != null && truePag.getEndpoint(truePag.getNode(from.getName()),
                        truePag.getNode(to.getName())) == Endpoint.ARROW;
                m[right ? 3 : 4]++;
            }
        }

        m[2] += truePag.getNumEdges();
        for (Edge te : truePag.getEdges()) {
            if (te.getEndpoint1() == Endpoint.ARROW) m[5]++;
            if (te.getEndpoint2() == Endpoint.ARROW) m[5]++;
        }
    }

    private static boolean sameAdjacencies(Graph a, Graph b) {
        if (a.getNumEdges() != b.getNumEdges()) return false;
        for (Edge e : a.getEdges()) {
            if (!b.isAdjacentTo(b.getNode(e.getNode1().getName()), b.getNode(e.getNode2().getName()))) return false;
        }
        return true;
    }

    private static void printMarksHeader(PrintStream out) {
        out.printf("%-28s %10s %10s %10s %10s %10s%n", "search", "adj prec", "adj rec", "arrow prec", "arrow rec",
                "sec/run");
    }

    private static void printMarks(PrintStream out, String name, int[] m, double seconds) {
        out.printf("%-28s %10s %10s %10s %10s %10.3f%n", name, frac(m[0], m[0] + m[1]), frac(m[0], m[2]),
                frac(m[3], m[3] + m[4]), frac(m[3], m[5]), seconds);
    }

    private static String frac(int a, int b) {
        return b == 0 ? "--" : String.format("%.3f", a / (double) b);
    }

    private static String pct(long a, long b) {
        return b == 0 ? "--" : String.format("%.1f%%", 100.0 * a / b);
    }

    private static int arg(String[] args, int i, int dflt) {
        return args.length > i ? Integer.parseInt(args[i]) : dflt;
    }
}
