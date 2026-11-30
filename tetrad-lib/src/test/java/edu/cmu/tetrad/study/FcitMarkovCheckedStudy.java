package edu.cmu.tetrad.study;

import edu.cmu.tetrad.algcomparison.algorithm.Algorithm;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.Fcit;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.FcitMarkovChecked;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvHeuristic;
import edu.cmu.tetrad.algcomparison.independence.FisherZ;
import edu.cmu.tetrad.algcomparison.score.SemBicScore;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.search.ConditioningSetType;
import edu.cmu.tetrad.search.MarkovCheck;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import org.apache.commons.math3.distribution.BinomialDistribution;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * How often does the result of a latent-variable search pass the Markov checker, and what does FCIT-MC's gate cost
 * in precision? A hand-run study; not a test.
 *
 * <p>For each seed: a random DAG with latents, linear Gaussian data, then the true PAG, the start graph (the PAG of
 * the BOSS result), FCIT with no gate, FCIT at its default (the I-map gate), and FCIT-MC. Each graph is given to
 * the Markov checker with the ordered local Markov independencies and Fisher Z, and counted as failing a statistic
 * when its p-value is below 0.05. The binomial column is the upper tail only, as in the gate. The true PAG row
 * shows how often a correct graph fails; the statistics assume independent p-values and these are not.</p>
 *
 * <p>Arguments, all optional, in order: first seed (201), runs (40), sample size (1000), measured variables (15),
 * latent variables (3), edges (20), penalty discount (1.0), alpha (0.01). Add the word {@code seeds} as a ninth
 * argument for a line per graph per seed.</p>
 */
public class FcitMarkovCheckedStudy {

    private static final double PASS = 0.05;

    /**
     * Runs the study.
     *
     * @param args see the class comment.
     * @throws Exception if a simulation or search fails.
     */
    public static void main(String[] args) throws Exception {
        long seedBase = args.length > 0 ? Long.parseLong(args[0]) : 201L;
        int runs = args.length > 1 ? Integer.parseInt(args[1]) : 40;
        int n = args.length > 2 ? Integer.parseInt(args[2]) : 1000;
        int numMeasured = args.length > 3 ? Integer.parseInt(args[3]) : 15;
        int numLatents = args.length > 4 ? Integer.parseInt(args[4]) : 3;
        int numEdges = args.length > 5 ? Integer.parseInt(args[5]) : 20;
        double penaltyDiscount = args.length > 6 ? Double.parseDouble(args[6]) : 1.0;
        double alpha = args.length > 7 ? Double.parseDouble(args[7]) : 0.01;
        boolean perSeed = args.length > 8 && args[8].equals("seeds");

        // The searches print diagnostics to System.out whatever verbose says; keep the table readable.
        final PrintStream out = System.out;
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));

        String[] names = {"True PAG", "Start graph (PAG of BOSS result)", "FCIT, no gate", "FCIT, default (I-map gate)",
                "FCIT-MC"};
        double[][] acc = new double[names.length][12];

        for (int r = 0; r < runs; r++) {
            long seed = seedBase + r;

            RandomUtil.getInstance().setSeed(seed);
            Graph dag = RandomGraph.randomGraphRandomForwardEdges(numMeasured + numLatents, numLatents, numEdges,
                    100, 100, 100, false, seed);
            DataSet full = new SemIm(new SemPm(dag), new Parameters()).simulateData(n, false);
            List<Node> vars = new ArrayList<>(full.getVariables());
            Collections.shuffle(vars, new Random(seed * 7919 + 13));
            DataSet data = full.subsetColumns(vars);
            Graph truePag = GraphTransforms.dagToPag(dag, true);

            Parameters parameters = new Parameters();
            parameters.set(Params.PENALTY_DISCOUNT, penaltyDiscount);
            parameters.set(Params.ALPHA, alpha);
            parameters.set(Params.VERBOSE, false);

            IndependenceTest test = new FisherZ().getTest(data, parameters);

            for (int a = 0; a < names.length; a++) {
                Graph graph;
                long millis = 0;

                if (a == 0) {
                    graph = truePag;
                } else {
                    Parameters p = new Parameters(parameters);
                    Algorithm algorithm;

                    if (a == 1) {
                        algorithm = new LvHeuristic(new SemBicScore());
                    } else if (a == 2) {
                        algorithm = new Fcit(new FisherZ(), new SemBicScore());
                        p.set(Params.FCIT_CORRECTNESS, 3);
                    } else if (a == 3) {
                        algorithm = new Fcit(new FisherZ(), new SemBicScore());
                    } else {
                        algorithm = new FcitMarkovChecked(new FisherZ(), new SemBicScore());
                    }

                    long t0 = System.currentTimeMillis();
                    graph = algorithm.search(data, p);
                    millis = System.currentTimeMillis() - t0;
                }

                MarkovCheck check = new MarkovCheck(graph, test, ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY);
                check.generateResults(true, true);

                int numTests = check.getNumTests(true);
                double fraction = check.getFractionDependent(true);
                double ks = check.getKsPValue(true);
                double ad = check.getAndersonDarlingP(true);
                long k = Math.round(fraction * numTests);
                double binomial = numTests == 0 ? 1.0
                        : 1.0 - new BinomialDistribution(numTests, alpha).cumulativeProbability((int) k - 1);

                Graph est = GraphUtils.replaceNodes(graph, truePag.getNodes());
                int adjTp = 0, adjFp = 0, arrowTp = 0, arrowFp = 0;

                for (Edge e : est.getEdges()) {
                    Edge t = truePag.getEdge(e.getNode1(), e.getNode2());
                    if (t == null) {
                        adjFp++;
                        continue;
                    }
                    adjTp++;
                    for (Node end : List.of(e.getNode1(), e.getNode2())) {
                        if (e.getProximalEndpoint(end) == Endpoint.ARROW) {
                            if (t.getProximalEndpoint(end) == Endpoint.ARROW) arrowTp++;
                            else arrowFp++;
                        }
                    }
                }

                acc[a][0] += graph.getNumEdges();
                acc[a][1] += adjTp;
                acc[a][2] += adjFp;
                acc[a][3] += truePag.getNumEdges();
                acc[a][4] += arrowTp;
                acc[a][5] += arrowFp;
                acc[a][6] += fraction;
                acc[a][7] += binomial < PASS ? 1 : 0;
                acc[a][8] += ks < PASS ? 1 : 0;
                acc[a][9] += ad < PASS ? 1 : 0;
                acc[a][10] += (binomial < PASS || ks < PASS || ad < PASS) ? 1 : 0;
                acc[a][11] += millis;

                if (perSeed) {
                    out.printf("seed %d  %-34s edges %2d  tests %3d  dependent %.3f  binomial %.4f  KS %.4f  AD %.4f%n",
                            seed, names[a], graph.getNumEdges(), numTests, fraction, binomial, ks, ad);
                }
            }
        }

        out.printf("%n%d measured + %d latent, %d edges, N = %d, penalty discount %.1f, alpha %.3f, seeds %d to %d%n%n",
                numMeasured, numLatents, numEdges, n, penaltyDiscount, alpha, seedBase, seedBase + runs - 1);
        out.printf("%-34s %6s %7s %7s %7s %10s   %-34s %7s%n", "", "edges", "adj P", "adj R", "arrow P",
                "dependent", "runs failing, of " + runs + ":", "ms/run");
        out.printf("%-34s %6s %7s %7s %7s %10s   %8s %6s %6s %6s%n", "", "", "", "", "", "", "binomial", "KS", "AD",
                "any");

        for (int a = 0; a < names.length; a++) {
            out.printf("%-34s %6.1f %7.3f %7.3f %7.3f %10.4f   %8.0f %6.0f %6.0f %6.0f %10.0f%n", names[a],
                    acc[a][0] / runs, acc[a][1] / (acc[a][1] + acc[a][2]), acc[a][1] / acc[a][3],
                    acc[a][4] / (acc[a][4] + acc[a][5]), acc[a][6] / runs, acc[a][7], acc[a][8], acc[a][9],
                    acc[a][10], acc[a][11] / runs);
        }
    }
}
