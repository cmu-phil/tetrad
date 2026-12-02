package edu.cmu.tetrad.study;

import edu.cmu.tetrad.algcomparison.algorithm.Algorithm;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.cpdag.Boss;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.Fcit;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.FcitMarkovChecked;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvHeuristic;
import edu.cmu.tetrad.algcomparison.graph.RandomForward;
import edu.cmu.tetrad.algcomparison.independence.DegenerateGaussianLrt;
import edu.cmu.tetrad.algcomparison.score.DegenerateGaussianBicScore;
import edu.cmu.tetrad.algcomparison.simulation.ConditionalGaussianSimulation;
import edu.cmu.tetrad.algcomparison.simulation.LeeHastieSimulation;
import edu.cmu.tetrad.algcomparison.simulation.Simulation;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DiscreteVariable;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.ConditioningSetType;
import edu.cmu.tetrad.search.MarkovCheck;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import org.apache.commons.math3.distribution.BinomialDistribution;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Mixed discrete and continuous data: how often does a search result pass the Markov checker with DG-LRT, and what
 * does the DG-BIC penalty have to do with it? A hand-run study; not a test.
 *
 * <p>For each seed, a random DAG and data from a mixed model, half the variables discrete. Without latent variables
 * the search is BOSS with DG-BIC and the truth is the CPDAG. With latent variables the searches are the start graph
 * (the PAG of the BOSS result), FCIT at its default, and FCIT-MC, all with DG-BIC and DG-LRT, and the truth is the
 * PAG. Each is run with the penalty charged per parameter (BIC) and per edge
 * ({@link Params#PENALTY_PER_EDGE}), at penalty discounts 1 and 2. Each graph is given to the Markov checker with the
 * ordered local Markov independencies and DG-LRT, and counted as failing a statistic when its p-value is below
 * 0.05; the binomial column is the upper tail only. The row for the true graph shows how often a correct graph
 * fails.</p>
 *
 * <p>Arguments, all optional, in order: simulation, {@code lh} for Lee and Hastie or {@code cg} for conditional
 * Gaussian (lh); runs (40); measured variables (15); latent variables (0); sample size (1000); fewest categories
 * (3); most categories (6); alpha for DG-LRT (0.01); first seed (700).</p>
 */
public class MixedDataMarkovStudy {

    private static final double PASS = 0.05;

    /**
     * Runs the study.
     *
     * @param args see the class comment.
     * @throws Exception if a simulation or search fails.
     */
    public static void main(String[] args) throws Exception {
        String simulationName = args.length > 0 ? args[0] : "lh";
        int runs = args.length > 1 ? Integer.parseInt(args[1]) : 40;
        int numMeasured = args.length > 2 ? Integer.parseInt(args[2]) : 15;
        int numLatents = args.length > 3 ? Integer.parseInt(args[3]) : 0;
        int n = args.length > 4 ? Integer.parseInt(args[4]) : 1000;
        int minCategories = args.length > 5 ? Integer.parseInt(args[5]) : 3;
        int maxCategories = args.length > 6 ? Integer.parseInt(args[6]) : 6;
        double alpha = args.length > 7 ? Double.parseDouble(args[7]) : 0.01;
        long seedBase = args.length > 8 ? Long.parseLong(args[8]) : 700L;

        // The searches print diagnostics to System.out whatever verbose says; keep the table readable.
        final PrintStream out = System.out;
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));

        boolean latents = numLatents > 0;
        String[] searches = latents ? new String[]{"Start graph", "FCIT, default", "FCIT-MC"} : new String[]{"BOSS"};
        boolean[] perEdgeSettings = {false, false, true, true};
        double[] discounts = {1.0, 2.0, 1.0, 2.0};

        List<String> names = new ArrayList<>();
        names.add(latents ? "True PAG" : "True CPDAG");
        for (int s = 0; s < discounts.length; s++) {
            for (String search : searches) {
                names.add(search + ", " + (perEdgeSettings[s] ? "per edge" : "per parameter") + ", c = "
                          + (int) discounts[s]);
            }
        }

        // Per row: 0 edges, 1 adjacency TP, 2 adjacency FP, 3 true edges, 4 arrowhead TP, 5 arrowhead FP,
        // 6 fraction dependent, 7 to 10 runs failing binomial, KS, AD, any; 11 to 13 true adjacencies between two
        // continuous, one of each, two discrete; 14 to 16 those found.
        double[][] acc = new double[names.size()][17];

        for (int run = 0; run < runs; run++) {
            RandomUtil.getInstance().setSeed(seedBase + run);

            Parameters parameters = new Parameters();
            parameters.set(Params.NUM_MEASURES, numMeasured);
            parameters.set(Params.NUM_LATENTS, numLatents);
            parameters.set(Params.AVG_DEGREE, 2);
            parameters.set(Params.SAMPLE_SIZE, n);
            parameters.set(Params.PERCENT_DISCRETE, 50.0);
            parameters.set(Params.MIN_CATEGORIES, minCategories);
            parameters.set(Params.MAX_CATEGORIES, maxCategories);
            parameters.set(Params.NUM_RUNS, 1);
            parameters.set(Params.DIFFERENT_GRAPHS, true);
            parameters.set(Params.ALPHA, alpha);
            parameters.set(Params.VERBOSE, false);

            Simulation simulation = simulationName.equals("cg")
                    ? new ConditionalGaussianSimulation(new RandomForward())
                    : new LeeHastieSimulation(new RandomForward());
            simulation.createData(parameters, true);

            Graph dag = simulation.getTrueGraph(0);
            DataSet data = (DataSet) simulation.getDataModel(0);
            Graph truth = latents ? GraphTransforms.dagToPag(dag, true) : GraphTransforms.dagToCpdag(dag);
            truth = GraphUtils.replaceNodes(truth, data.getVariables());

            IndependenceTest test = new DegenerateGaussianLrt().getTest(data, parameters);

            int row = 0;
            tally(acc[row++], truth, truth, test, alpha);

            for (int s = 0; s < discounts.length; s++) {
                Parameters p = new Parameters(parameters);
                p.set(Params.PENALTY_DISCOUNT, discounts[s]);
                p.set(Params.PENALTY_PER_EDGE, perEdgeSettings[s]);

                for (String search : searches) {
                    Algorithm algorithm = switch (search) {
                        case "BOSS" -> new Boss(new DegenerateGaussianBicScore());
                        case "Start graph" -> new LvHeuristic(new DegenerateGaussianBicScore());
                        case "FCIT, default" -> new Fcit(new DegenerateGaussianLrt(), new DegenerateGaussianBicScore());
                        default -> new FcitMarkovChecked(new DegenerateGaussianLrt(),
                                new DegenerateGaussianBicScore());
                    };

                    tally(acc[row++], algorithm.search(data, p), truth, test, alpha);
                }
            }
        }

        out.printf("%n%s simulation, %d measured + %d latent, half discrete with %d to %d categories, average degree "
                   + "2, N = %d, DG-LRT alpha %.3f, seeds %d to %d%n%n",
                simulationName.equals("cg") ? "Conditional Gaussian" : "Lee and Hastie", numMeasured, numLatents,
                minCategories, maxCategories, n, alpha, seedBase, seedBase + runs - 1);
        out.printf("%-40s %6s %7s %7s %7s %10s   %-22s   %s%n", "", "edges", "adj P", "adj R", "arrow P",
                "dependent", "runs failing, of " + runs, "share of true adjacencies found");
        out.printf("%-40s %6s %7s %7s %7s %10s   %5s %4s %4s %4s   %9s %7s %9s%n", "", "", "", "", "", "", "binom",
                "KS", "AD", "any", "cont-cont", "mixed", "disc-disc");

        for (int a = 0; a < names.size(); a++) {
            double[] r = acc[a];
            out.printf("%-40s %6.1f %7.3f %7.3f %7.3f %10.4f   %5.0f %4.0f %4.0f %4.0f   %9.2f %7.2f %9.2f%n",
                    names.get(a), r[0] / runs, r[1] / (r[1] + r[2]), r[1] / r[3], r[4] / (r[4] + r[5]), r[6] / runs,
                    r[7], r[8], r[9], r[10], r[14] / r[11], r[15] / r[12], r[16] / r[13]);
        }
    }

    private static void tally(double[] r, Graph graph, Graph truth, IndependenceTest test, double alpha) {
        MarkovCheck check = new MarkovCheck(graph, test, ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY);
        check.generateResults(true, true);

        int numTests = check.getNumTests(true);
        double fraction = check.getFractionDependent(true);
        double ks = check.getKsPValue(true);
        double ad = check.getAndersonDarlingP(true);
        long k = Math.round(fraction * numTests);
        double binomial = numTests == 0 ? 1.0
                : 1.0 - new BinomialDistribution(numTests, alpha).cumulativeProbability((int) k - 1);

        Graph est = GraphUtils.replaceNodes(graph, truth.getNodes());

        for (Edge e : est.getEdges()) {
            Edge t = truth.getEdge(e.getNode1(), e.getNode2());
            if (t == null) {
                r[2]++;
                continue;
            }
            r[1]++;
            for (Node end : List.of(e.getNode1(), e.getNode2())) {
                if (e.getProximalEndpoint(end) == Endpoint.ARROW) {
                    if (t.getProximalEndpoint(end) == Endpoint.ARROW) r[4]++;
                    else r[5]++;
                }
            }
        }

        for (Edge t : truth.getEdges()) {
            int kind = (t.getNode1() instanceof DiscreteVariable ? 1 : 0)
                       + (t.getNode2() instanceof DiscreteVariable ? 1 : 0);
            r[11 + kind]++;
            if (est.isAdjacentTo(t.getNode1(), t.getNode2())) r[14 + kind]++;
        }

        r[0] += graph.getNumEdges();
        r[3] += truth.getNumEdges();
        r[6] += fraction;
        r[7] += binomial < PASS ? 1 : 0;
        r[8] += ks < PASS ? 1 : 0;
        r[9] += ad < PASS ? 1 : 0;
        r[10] += (binomial < PASS || ks < PASS || ad < PASS) ? 1 : 0;
    }
}
