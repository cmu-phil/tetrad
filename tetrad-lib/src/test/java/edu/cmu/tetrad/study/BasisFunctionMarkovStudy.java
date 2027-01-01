package edu.cmu.tetrad.study;

import edu.cmu.tetrad.algcomparison.algorithm.Algorithm;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.cpdag.Boss;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.Fcit;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.FcitMarkovChecked;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.LvHeuristic;
import edu.cmu.tetrad.algcomparison.graph.RandomForward;
import edu.cmu.tetrad.algcomparison.independence.BasisFunctionLrt;
import edu.cmu.tetrad.algcomparison.score.BasisFunctionBicScore;
import edu.cmu.tetrad.algcomparison.simulation.LeeHastieSimulation;
import edu.cmu.tetrad.algcomparison.simulation.SemSimulation;
import edu.cmu.tetrad.algcomparison.simulation.Simulation;
import edu.cmu.tetrad.data.BoxDataSet;
import edu.cmu.tetrad.data.ContinuousVariable;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DoubleDataBox;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.NodeType;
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
import java.util.Random;

/**
 * The basis function score and test: how often does a correct graph, or a search result, pass the Markov checker with
 * BF-LRT, and what do the one-equation and per-edge options have to do with it? A hand-run study; not a test.
 *
 * <p>For each seed, a random DAG and data from one of four models: linear Gaussian ({@code lg}); additive with smooth
 * nonlinear functions of each parent and Gaussian noise ({@code an}); the same with noise whose scale depends on the
 * first parent ({@code het}); or Lee and Hastie mixed data, half the variables discrete ({@code lh}). Without latent
 * variables the search is BOSS with BF-BIC and the truth is the CPDAG. With latent variables the searches are the
 * start graph (the PAG of the BOSS result), FCIT at its default, and FCIT-MC, and the truth is the PAG. The score is
 * run as published, with one equation only, with the per-edge penalty, and with both; in the latent case the test in
 * the search has one equation only when the score does.</p>
 *
 * <p>Each graph is given to the Markov checker twice, with the ordered local Markov independencies: once with BF-LRT
 * as published and once with BF-LRT with one equation only. A run fails a statistic when its p-value is below 0.05;
 * the binomial statistic is the upper tail only. The table gives, for each of the two tests, the mean fraction of
 * implied independencies judged dependent and the number of runs failing any of the three statistics. The row for
 * the true graph shows how often a correct graph fails.</p>
 *
 * <p>Arguments, all optional, in order: model (lg); runs (40); measured variables (15); latent variables (0); sample
 * size (1000); average degree (3); truncation limit (3); penalty discount (2); alpha for BF-LRT (0.01); first seed
 * (900).</p>
 */
public class BasisFunctionMarkovStudy {

    private static final double PASS = 0.05;

    /**
     * Runs the study.
     *
     * @param args see the class comment.
     * @throws Exception if a simulation or search fails.
     */
    public static void main(String[] args) throws Exception {
        String model = args.length > 0 ? args[0] : "lg";
        int runs = args.length > 1 ? Integer.parseInt(args[1]) : 40;
        int numMeasured = args.length > 2 ? Integer.parseInt(args[2]) : 15;
        int numLatents = args.length > 3 ? Integer.parseInt(args[3]) : 0;
        int n = args.length > 4 ? Integer.parseInt(args[4]) : 1000;
        int avgDegree = args.length > 5 ? Integer.parseInt(args[5]) : 3;
        int truncationLimit = args.length > 6 ? Integer.parseInt(args[6]) : 3;
        double discount = args.length > 7 ? Double.parseDouble(args[7]) : 2.0;
        double alpha = args.length > 8 ? Double.parseDouble(args[8]) : 0.01;
        long seedBase = args.length > 9 ? Long.parseLong(args[9]) : 900L;

        // The searches print diagnostics to System.out whatever verbose says; keep the table readable.
        final PrintStream out = System.out;
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));

        boolean latents = numLatents > 0;
        String[] searches = latents ? new String[]{"Start graph", "FCIT, default", "FCIT-MC"} : new String[]{"BOSS"};
        boolean[] oneEquation = {false, true, false, true};
        boolean[] perEdge = {false, false, true, true};

        List<String> names = new ArrayList<>();
        names.add(latents ? "True PAG" : "True CPDAG");
        for (int s = 0; s < oneEquation.length; s++) {
            for (String search : searches) {
                names.add(search + ", " + (oneEquation[s] ? "one equation" : "as published")
                          + (perEdge[s] ? ", per edge" : ""));
            }
        }

        // Per row: 0 edges, 1 adjacency TP, 2 adjacency FP, 3 true edges, 4 arrowhead TP, 5 arrowhead FP; then for
        // each of the two tests, fraction dependent and runs failing any statistic (6, 7 as published; 8, 9 one
        // equation).
        double[][] acc = new double[names.size()][10];

        for (int run = 0; run < runs; run++) {
            RandomUtil.getInstance().setSeed(seedBase + run);

            Parameters parameters = new Parameters();
            parameters.set(Params.NUM_MEASURES, numMeasured);
            parameters.set(Params.NUM_LATENTS, numLatents);
            parameters.set(Params.AVG_DEGREE, avgDegree);
            parameters.set(Params.SAMPLE_SIZE, n);
            parameters.set(Params.PERCENT_DISCRETE, 50.0);
            parameters.set(Params.MIN_CATEGORIES, 3);
            parameters.set(Params.MAX_CATEGORIES, 4);
            parameters.set(Params.NUM_RUNS, 1);
            parameters.set(Params.DIFFERENT_GRAPHS, true);
            parameters.set(Params.ALPHA, alpha);
            parameters.set(Params.TRUNCATION_LIMIT, truncationLimit);
            parameters.set(Params.PENALTY_DISCOUNT, discount);
            parameters.set(Params.VERBOSE, false);

            Graph dag;
            DataSet data;

            if (model.equals("an") || model.equals("het")) {
                dag = new RandomForward().createGraph(parameters);
                data = additive(dag, n, model.equals("het"), new Random(seedBase + run));
            } else {
                Simulation simulation = model.equals("lh") ? new LeeHastieSimulation(new RandomForward())
                        : new SemSimulation(new RandomForward());
                simulation.createData(parameters, true);
                dag = simulation.getTrueGraph(0);
                data = (DataSet) simulation.getDataModel(0);
            }

            Graph truth = latents ? GraphTransforms.dagToPag(dag, true) : GraphTransforms.dagToCpdag(dag);
            truth = GraphUtils.replaceNodes(truth, data.getVariables());

            Parameters asPublished = new Parameters(parameters);
            asPublished.set(Params.DO_ONE_EQUATION_ONLY, false);
            Parameters oneEq = new Parameters(parameters);
            oneEq.set(Params.DO_ONE_EQUATION_ONLY, true);
            IndependenceTest[] tests = {new BasisFunctionLrt().getTest(data, asPublished),
                    new BasisFunctionLrt().getTest(data, oneEq)};

            int row = 0;
            tally(acc[row++], truth, truth, tests, alpha);

            for (int s = 0; s < oneEquation.length; s++) {
                Parameters p = new Parameters(parameters);
                p.set(Params.DO_ONE_EQUATION_ONLY, oneEquation[s]);
                p.set(Params.PENALTY_PER_EDGE, perEdge[s]);

                for (String search : searches) {
                    Algorithm algorithm = switch (search) {
                        case "BOSS" -> new Boss(new BasisFunctionBicScore());
                        case "Start graph" -> new LvHeuristic(new BasisFunctionBicScore());
                        case "FCIT, default" -> new Fcit(new BasisFunctionLrt(), new BasisFunctionBicScore());
                        default -> new FcitMarkovChecked(new BasisFunctionLrt(), new BasisFunctionBicScore());
                    };

                    tally(acc[row++], algorithm.search(data, p), truth, tests, alpha);
                }
            }
        }

        out.printf("%nModel %s, %d measured + %d latent, average degree %d, N = %d, truncation limit %d, penalty "
                   + "discount %.1f, BF-LRT alpha %.3f, seeds %d to %d%n%n", model, numMeasured, numLatents, avgDegree,
                n, truncationLimit, discount, alpha, seedBase, seedBase + runs - 1);
        out.printf("%-36s %6s %7s %7s %7s   %-24s   %-24s%n", "", "edges", "adj P", "adj R", "arrow P",
                "BF-LRT as published", "BF-LRT one equation");
        out.printf("%-36s %6s %7s %7s %7s   %10s %13s   %10s %13s%n", "", "", "", "", "", "dependent",
                "failing of " + runs, "dependent", "failing of " + runs);

        for (int a = 0; a < names.size(); a++) {
            double[] r = acc[a];
            out.printf("%-36s %6.1f %7.3f %7.3f %7.3f   %10.4f %13.0f   %10.4f %13.0f%n", names.get(a), r[0] / runs,
                    r[1] / (r[1] + r[2]), r[1] / r[3], r[4] / (r[4] + r[5]), r[6] / runs, r[7], r[8] / runs, r[9]);
        }
    }

    /**
     * Data from an additive model on the DAG: each variable is a sum of smooth functions of its parents, one per
     * parent, plus Gaussian noise, and is then standardized. Latent variables are left out of the data.
     */
    private static DataSet additive(Graph dag, int n, boolean heteroskedastic, Random random) {
        List<Node> order = dag.paths().getValidOrder(dag.getNodes(), true);
        List<Node> measured = new ArrayList<>();
        for (Node node : dag.getNodes()) if (node.getNodeType() == NodeType.MEASURED) measured.add(node);

        java.util.Map<Node, double[]> values = new java.util.HashMap<>();

        for (Node node : order) {
            List<Node> parents = dag.getParents(node);
            double[] x = new double[n];

            for (Node parent : parents) {
                double[] z = values.get(parent);
                double coefficient = (0.5 + 0.5 * random.nextDouble()) * (random.nextBoolean() ? 1 : -1);
                int which = random.nextInt(4);
                for (int i = 0; i < n; i++) x[i] += coefficient * smooth(which, z[i]);
            }

            for (int i = 0; i < n; i++) {
                double e = random.nextGaussian();
                if (heteroskedastic && !parents.isEmpty()) e *= 0.4 + Math.abs(values.get(parents.get(0))[i]);
                x[i] += e;
            }

            double mean = 0.0, sd = 0.0;
            for (double v : x) mean += v / n;
            for (double v : x) sd += (v - mean) * (v - mean) / n;
            sd = Math.sqrt(sd);
            for (int i = 0; i < n; i++) x[i] = (x[i] - mean) / sd;
            values.put(node, x);
        }

        double[][] rows = new double[n][measured.size()];
        List<Node> variables = new ArrayList<>();
        for (int j = 0; j < measured.size(); j++) {
            variables.add(new ContinuousVariable(measured.get(j).getName()));
            double[] x = values.get(measured.get(j));
            for (int i = 0; i < n; i++) rows[i][j] = x[i];
        }

        return new BoxDataSet(new DoubleDataBox(rows), variables);
    }

    private static double smooth(int which, double z) {
        return switch (which) {
            case 0 -> 1.5 * Math.tanh(z);
            case 1 -> (z * z - 1.0) / 1.4;
            case 2 -> (z + 0.3 * z * z * z) / 1.6;
            default -> 1.6 * (Math.exp(z / 2.0) - 1.13);
        };
    }

    private static void tally(double[] r, Graph graph, Graph truth, IndependenceTest[] tests, double alpha) {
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

        r[0] += graph.getNumEdges();
        r[3] += truth.getNumEdges();

        for (int t = 0; t < tests.length; t++) {
            MarkovCheck check = new MarkovCheck(graph, tests[t], ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY);
            check.generateResults(true, true);

            int numTests = check.getNumTests(true);
            double fraction = check.getFractionDependent(true);
            double ks = check.getKsPValue(true);
            double ad = check.getAndersonDarlingP(true);
            long k = Math.round(fraction * numTests);
            double binomial = numTests == 0 ? 1.0
                    : 1.0 - new BinomialDistribution(numTests, alpha).cumulativeProbability((int) k - 1);

            r[6 + 2 * t] += Double.isNaN(fraction) ? 0.0 : fraction;
            r[7 + 2 * t] += (binomial < PASS || ks < PASS || ad < PASS) ? 1 : 0;
        }
    }
}
