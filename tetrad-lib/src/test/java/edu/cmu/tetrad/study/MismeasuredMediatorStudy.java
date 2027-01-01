package edu.cmu.tetrad.study;

import edu.cmu.tetrad.algcomparison.algorithm.oracle.cpdag.TrekMimic;
import edu.cmu.tetrad.data.BoxDataSet;
import edu.cmu.tetrad.data.ContinuousVariable;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DoubleDataBox;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.NodeType;
import edu.cmu.tetrad.search.Boss;
import edu.cmu.tetrad.search.PermutationSearch;
import edu.cmu.tetrad.search.score.SemBicScore;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RankTests;
import org.ejml.simple.SimpleMatrix;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

/**
 * Mismeasured mediators: does Trek-MIMIC, as it is offered in the interface, already return the alternative graph of
 * Clark's note "Mismeasured Mediators" (December 2026), and does it do so in the samples where his rank test does not
 * reject? A hand-run study; not a test.
 *
 * <p>The note's question. A cause X affects Y only through a mediator M, and M is recorded with error. A search on the
 * recorded variables then adds a direct edge from X to Y. With more causes than mediators, the cross-covariance block
 * between the causes and the set of recorded mediators together with Y has rank at most the number of mediators if
 * error in the mediators is the whole story, and higher rank if some cause reaches Y by a route that avoids them.</p>
 *
 * <p>For each sample three things are done.</p>
 * <ul>
 * <li>BOSS as in the note: the SEM BIC score at penalty discount 1, one start, BES on, and the time order as tiers.
 * Recorded: whether every direct edge in question was returned.</li>
 * <li>The note's test: rank at most k for the causes against the recorded mediators and Y, by
 * {@link RankTests#rankLeByWilks}, which is the note's statistic. Recorded: whether it rejects.</li>
 * <li>Trek-MIMIC through its algorithm-comparison wrapper, with the causes in tier 0 and the recorded mediators and Y
 * in tier 1, which the wrapper reads as inputs and outputs. All other parameters are at their registered defaults.
 * Recorded: whether the graph has a latent whose measured children are exactly the recorded mediators and Y
 * ("cluster"); whether in addition every cause is a measured parent of that latent; whether in addition it has no
 * other measured parent ("the alternative", the graph the note would report); whether the graph has no latent at
 * all; and the three graphs returned most often.</li>
 * </ul>
 *
 * <p>Added variables. Trek-MIMIC finds its latents with TSC, and TSC looks for a cluster only when the cluster
 * would be less than half of the variables. On the note's four-variable structures it therefore looks for nothing
 * and Trek-MIMIC returns an empty graph. So each cell is run with three paddings: none; three mutually independent
 * variables Z1 to Z3 placed with the causes in tier 0; and four indicators W1 to W4 of one unrelated factor, in no
 * tier. The added variables are given to BOSS and to Trek-MIMIC. The rank test does not use them.</p>
 *
 * <p>The eleven structures are those of the note's simulation table, with the coefficients Clark supplied (December
 * 30, 2026); they are given in the comments on the three generators below. All variables are normal. A mediator
 * recorded with error has reliability .7, which is taken here to mean an error variance of (1/.7 - 1) times the
 * variance of the true mediator; that variance is 1 except in structure 7 (1.0625) and structures 10 and 11 (.96).
 * The harness prints a large-sample check against the note's table of population correlations before it starts.</p>
 *
 * <p>For the two structures with mediators in series, the test and Trek-MIMIC are set up as the note's equation (3)
 * has it: the cause and the recorded first mediator are the inputs, the recorded second mediator and Y the outputs.
 * </p>
 *
 * <p>Arguments, all optional, in order: samples per cell (1000); sample sizes, separated by commas (500,2000); the
 * level for the rank test and for Trek-MIMIC (0.05, the note's level; Trek-MIMIC's registered default is 0.01); first
 * seed (3100); the paddings, separated by commas, a number for that many independent variables or f and a number
 * for that many indicators of an unrelated factor (0,3,f4); the structures to run, by number, separated by commas
 * (all).</p>
 *
 * @author Claude
 */
public class MismeasuredMediatorStudy {

    private static final PrintStream OUT = System.out;
    private static final PrintStream SILENT = new PrintStream(OutputStream.nullOutputStream());

    private MismeasuredMediatorStudy() {
    }

    /**
     * Runs the study.
     *
     * @param args see the class comment.
     * @throws InterruptedException if a search is interrupted.
     */
    public static void main(String[] args) throws InterruptedException {
        int reps = args.length > 0 ? Integer.parseInt(args[0]) : 1000;
        String[] sizes = (args.length > 1 ? args[1] : "500,2000").split(",");
        double alpha = args.length > 2 ? Double.parseDouble(args[2]) : 0.05;
        long seedBase = args.length > 3 ? Long.parseLong(args[3]) : 3100L;
        String[] paddings = (args.length > 4 ? args[4] : "0,3,f4").split(",");
        Set<Integer> wanted = new HashSet<>();
        if (args.length > 5) {
            for (String s : args[5].split(",")) wanted.add(Integer.parseInt(s.trim()));
        }

        List<Design> designs = designs();

        OUT.printf(Locale.US, "Mismeasured mediator study: %d samples per cell, level %.3f, first seed %d%n%n",
                reps, alpha, seedBase);
        printCalibration(designs);

        for (int d = 0; d < designs.size(); d++) {
            if (!wanted.isEmpty() && !wanted.contains(d + 1)) continue;
            Design design = designs.get(d);
            OUT.printf(Locale.US, "%n== %d. %s%n", d + 1, design.name);

            for (String size : sizes) {
                int n = Integer.parseInt(size.trim());
                for (String padding : paddings) {
                    runCell(design, n, Padding.parse(padding), reps, alpha, seedBase + 1000L * d + n);
                }
            }
        }
    }

    private static void runCell(Design design, int n, Padding padding, int reps, double alpha, long seed)
            throws InterruptedException {
        Random random = new Random(seed);
        int allEdges = 0, rejected = 0, cluster = 0, withCauses = 0, alternative = 0, noLatent = 0, errors = 0;
        int alternativeAndRejected = 0, alternativeAndKept = 0;
        Map<String, Integer> graphs = new LinkedHashMap<>();
        Map<String, Integer> errorMessages = new LinkedHashMap<>();

        for (int rep = 0; rep < reps; rep++) {
            DataSet data = sample(design, n, padding, random);

            if (bossReturnsEveryDirectEdge(design, data, padding)) allEdges++;

            boolean reject = rankTestPValue(design, data) < alpha;
            if (reject) rejected++;

            Graph graph;
            try {
                graph = trekMimic(design, data, padding, alpha);
            } catch (RuntimeException e) {
                errors++;
                errorMessages.merge(String.valueOf(e.getMessage()), 1, Integer::sum);
                continue;
            }

            Outcome outcome = classify(design, graph);
            if (outcome == Outcome.NO_LATENT) noLatent++;
            if (outcome == Outcome.CLUSTER || outcome == Outcome.CLUSTER_WITH_CAUSES
                || outcome == Outcome.ALTERNATIVE) cluster++;
            if (outcome == Outcome.CLUSTER_WITH_CAUSES || outcome == Outcome.ALTERNATIVE) withCauses++;
            if (outcome == Outcome.ALTERNATIVE) {
                alternative++;
                if (reject) alternativeAndRejected++;
                else alternativeAndKept++;
            }
            graphs.merge(signature(graph), 1, Integer::sum);
        }

        OUT.printf(Locale.US, "  n = %d, %s%n", n, padding.describe());
        OUT.printf(Locale.US, "    BOSS returned every direct edge in question: %s%n", pct(allEdges, reps));
        OUT.printf(Locale.US, "    Rank test rejected:                          %s%n", pct(rejected, reps));
        OUT.printf(Locale.US, "    Trek-MIMIC, cluster of mediators and Y:      %s%n", pct(cluster, reps));
        OUT.printf(Locale.US, "      ... with every cause a parent:             %s%n", pct(withCauses, reps));
        OUT.printf(Locale.US, "      ... and no other parent (the alternative): %s%n", pct(alternative, reps));
        OUT.printf(Locale.US, "    Trek-MIMIC, no latent at all:                %s%n", pct(noLatent, reps));
        if (errors > 0) {
            OUT.printf(Locale.US, "    Trek-MIMIC threw:                            %s  %s%n", pct(errors, reps),
                    errorMessages);
        }
        OUT.printf(Locale.US, "    Alternative returned when the test did not reject: %d of %d;"
                              + " when it rejected: %d of %d%n",
                alternativeAndKept, reps - rejected, alternativeAndRejected, rejected);

        graphs.entrySet().stream()
                .sorted((a, b) -> b.getValue() - a.getValue())
                .limit(3)
                .forEach(e -> OUT.printf(Locale.US, "    %5s  %s%n", pct(e.getValue(), reps), e.getKey()));
    }

    // ---------------------------------------------------------------------------------------------------------
    // The three procedures.

    private static boolean bossReturnsEveryDirectEdge(Design design, DataSet data, Padding padding)
            throws InterruptedException {
        Boss boss = new Boss(new SemBicScore(data, 1.0, true));
        boss.setUseBes(true);
        boss.setNumStarts(1);
        boss.setNumThreads(1);
        boss.setVerbose(false);

        Knowledge knowledge = new Knowledge();
        for (int tier = 0; tier < design.timeOrder.length; tier++) {
            for (String name : design.timeOrder[tier]) knowledge.addToTier(tier, name);
        }
        for (int i = 1; i <= padding.independent; i++) knowledge.addToTier(0, "Z" + i);

        PermutationSearch search = new PermutationSearch(boss);
        search.setKnowledge(knowledge);

        Graph graph;
        System.setOut(SILENT);
        try {
            graph = search.search();
        } finally {
            System.setOut(OUT);
        }

        Node y = graph.getNode(design.y);
        for (String cause : design.directEdgeCauses) {
            if (!graph.isAdjacentTo(graph.getNode(cause), y)) return false;
        }
        return true;
    }

    /**
     * The note's test: the p-value for rank at most k, k the number of mediators, of the cross-covariance block
     * between the causes and the recorded mediators together with Y.
     */
    private static double rankTestPValue(Design design, DataSet data) {
        List<String> names = data.getVariableNames();
        int[] x = new int[design.causes.length];
        for (int i = 0; i < x.length; i++) x[i] = names.indexOf(design.causes[i]);

        int k = design.mediators.length;
        int[] y = new int[k + 1];
        for (int i = 0; i < k; i++) y[i] = names.indexOf(design.mediators[i]);
        y[k] = names.indexOf(design.y);

        return RankTests.rankLeByWilks(covariance(data), x, y, data.getNumRows(), k);
    }

    private static Graph trekMimic(Design design, DataSet data, Padding padding, double alpha)
            throws InterruptedException {
        Knowledge knowledge = new Knowledge();
        for (String name : design.causes) knowledge.addToTier(0, name);
        for (int i = 1; i <= padding.independent; i++) knowledge.addToTier(0, "Z" + i);
        for (String name : design.mediators) knowledge.addToTier(1, name);
        knowledge.addToTier(1, design.y);

        Parameters parameters = new Parameters();
        parameters.set(Params.ALPHA, alpha);

        // A new wrapper for each sample: the wrapper keeps the input and output names it reads from the tiers.
        TrekMimic algorithm = new TrekMimic();
        algorithm.setKnowledge(knowledge);

        System.setOut(SILENT);
        try {
            return algorithm.search(data, parameters);
        } finally {
            System.setOut(OUT);
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Reading Trek-MIMIC's graph.

    private enum Outcome {NO_LATENT, CLUSTER, CLUSTER_WITH_CAUSES, ALTERNATIVE, OTHER}

    private static Outcome classify(Design design, Graph graph) {
        Set<String> wantedChildren = new TreeSet<>(Arrays.asList(design.mediators));
        wantedChildren.add(design.y);
        Set<String> wantedParents = new TreeSet<>(Arrays.asList(design.causes));

        boolean anyLatent = false;
        Outcome best = Outcome.OTHER;

        for (Node node : graph.getNodes()) {
            if (node.getNodeType() != NodeType.LATENT) continue;
            anyLatent = true;

            Set<String> children = measuredNames(graph.getChildren(node));
            if (!children.equals(wantedChildren)) continue;

            Set<String> parents = measuredNames(graph.getParents(node));
            if (parents.equals(wantedParents)) return Outcome.ALTERNATIVE;
            best = parents.containsAll(wantedParents) ? Outcome.CLUSTER_WITH_CAUSES
                    : best == Outcome.OTHER ? Outcome.CLUSTER : best;
        }

        return anyLatent ? best : Outcome.NO_LATENT;
    }

    private static Set<String> measuredNames(List<Node> nodes) {
        Set<String> names = new TreeSet<>();
        for (Node node : nodes) {
            if (node.getNodeType() == NodeType.MEASURED) names.add(node.getName());
        }
        return names;
    }

    private static String signature(Graph graph) {
        Set<String> edges = new TreeSet<>();
        for (Edge edge : graph.getEdges()) edges.add(edge.toString());
        return edges.isEmpty() ? "(no edges)" : String.join("; ", edges);
    }

    // ---------------------------------------------------------------------------------------------------------
    // The structures.

    /**
     * Variables added to the data that have nothing to do with the structure.
     *
     * @param independent the number of mutually independent variables Z1, Z2, ..., placed in tier 0.
     * @param indicators  the number of indicators W1, W2, ... of one unrelated factor, loading .7, in no tier.
     */
    private record Padding(int independent, int indicators) {
        static Padding parse(String token) {
            String t = token.trim().toLowerCase(Locale.ROOT);
            return t.startsWith("f") ? new Padding(0, Integer.parseInt(t.substring(1)))
                    : new Padding(Integer.parseInt(t), 0);
        }

        String describe() {
            if (indicators > 0) return indicators + " indicators of an unrelated factor added";
            return independent == 0 ? "no variables added"
                    : independent + " unrelated independent variable" + (independent == 1 ? "" : "s") + " added";
        }
    }

    @FunctionalInterface
    private interface RowGenerator {
        double[] row(Random random);
    }

    /**
     * One structure of the note's table.
     *
     * @param name             the structure, in words.
     * @param columns          the names of the data columns, in the order the generator returns them.
     * @param causes           the "causes" of the rank test, also Trek-MIMIC's inputs.
     * @param mediators        the recorded mediators of the rank test; with Y, Trek-MIMIC's outputs.
     * @param y                the outcome.
     * @param directEdgeCauses the causes whose direct edge into Y is the one in question for the BOSS column.
     * @param timeOrder        the tiers given to BOSS.
     * @param generator        draws one row.
     */
    private record Design(String name, String[] columns, String[] causes, String[] mediators, String y,
                          String[] directEdgeCauses, String[][] timeOrder, RowGenerator generator) {
    }

    private static List<Design> designs() {
        String[] one = {"X1", "X2", "M", "Y"};
        String[] x12 = {"X1", "X2"};
        String[] m = {"M"};
        String[][] oneOrder = {{"X1", "X2"}, {"M"}, {"Y"}};

        String[] series = {"X", "M1", "M2", "Y"};
        String[][] seriesOrder = {{"X"}, {"M1"}, {"M2"}, {"Y"}};

        String[] parallel = {"X1", "X2", "X3", "M1", "M2", "Y"};
        String[] x123 = {"X1", "X2", "X3"};
        String[] m12 = {"M1", "M2"};
        String[][] parallelOrder = {{"X1", "X2", "X3"}, {"M1", "M2"}, {"Y"}};

        List<Design> list = new ArrayList<>();
        list.add(new Design("One mediator, no error, no direct edge", one, x12, m, "Y", x12, oneOrder,
                r -> oneMediator(r, false, 1.0, 0.0, 0.0, 0.0, 0.0)));
        list.add(new Design("One mediator, error in M", one, x12, m, "Y", x12, oneOrder,
                r -> oneMediator(r, true, 1.0, 0.0, 0.0, 0.0, 0.0)));
        list.add(new Design("Error in M, and error in X1 and X2 (reliability .8)", one, x12, m, "Y", x12, oneOrder,
                r -> oneMediator(r, true, 0.8, 0.0, 0.0, 0.0, 0.0)));
        list.add(new Design("Error in M, and X1 -> Y (.25)", one, x12, m, "Y", x12, oneOrder,
                r -> oneMediator(r, true, 1.0, 0.25, 0.0, 0.0, 0.0)));
        list.add(new Design("Error in M, and direct effects proportional to the effects on M (.25, .20)", one, x12,
                m, "Y", x12, oneOrder, r -> oneMediator(r, true, 1.0, 0.25, 0.20, 0.0, 0.0)));
        list.add(new Design("M without error; M and Y share an unmeasured cause (.5, .5)", one, x12, m, "Y", x12,
                oneOrder, r -> oneMediator(r, false, 1.0, 0.0, 0.0, 0.5, 0.0)));
        list.add(new Design("Error in M; X1 and Y share an unmeasured cause (.5, .5)", one, x12, m, "Y", x12,
                oneOrder, r -> oneMediator(r, true, 1.0, 0.0, 0.0, 0.0, 0.5)));
        list.add(new Design("Two mediators in series, both with error", series, new String[]{"X", "M1"},
                new String[]{"M2"}, "Y", new String[]{"X"}, seriesOrder, r -> series(r, 0.0)));
        list.add(new Design("Two mediators in series, both with error, and X -> Y (.25)", series,
                new String[]{"X", "M1"}, new String[]{"M2"}, "Y", new String[]{"X"}, seriesOrder,
                r -> series(r, 0.25)));
        list.add(new Design("Two mediators in parallel, both with error", parallel, x123, m12, "Y", x123,
                parallelOrder, r -> parallel(r, 0.0)));
        list.add(new Design("Two mediators in parallel, both with error, and X2 -> Y (.30)", parallel, x123, m12,
                "Y", x123, parallelOrder, r -> parallel(r, 0.30)));
        return list;
    }

    /**
     * Structures 1 to 7. X1 and X2 have variance 1 and correlation .3. M = .5 X1 + .4 X2 + error of variance .47.
     * Y = .7 M + error of variance .51. Structure 6 adds .5 U to both M and Y, U of variance 1, with M recorded
     * without error. Structure 7 adds .5 W to both X1 and Y, W of variance 1; X1 then has variance 1.25, and M is
     * computed from that X1.
     *
     * @param errorInM     whether M is recorded with error, at reliability .7.
     * @param xReliability reliability of the recorded causes; 1 for none.
     * @param direct1      direct effect of X1 on Y.
     * @param direct2      direct effect of X2 on Y.
     * @param u            effect on M, and on Y, of an unmeasured common cause of M and Y.
     * @param w            effect on X1, and on Y, of an unmeasured common cause of X1 and Y.
     */
    private static double[] oneMediator(Random r, boolean errorInM, double xReliability, double direct1,
                                        double direct2, double u, double w) {
        double commonOfMAndY = r.nextGaussian();
        double commonOfX1AndY = r.nextGaussian();
        double x1Before = r.nextGaussian();
        double x2 = 0.3 * x1Before + Math.sqrt(0.91) * r.nextGaussian();
        double x1 = x1Before + w * commonOfX1AndY;
        double m = 0.5 * x1 + 0.4 * x2 + u * commonOfMAndY + Math.sqrt(0.47) * r.nextGaussian();
        double y = 0.7 * m + direct1 * x1 + direct2 * x2 + u * commonOfMAndY + w * commonOfX1AndY
                   + Math.sqrt(0.51) * r.nextGaussian();

        // Var(M) = .25 Var(X1) + .16 + 2(.5)(.4)(.3) + u^2 + .47, with Var(X1) = 1 + w^2.
        double varianceOfM = 0.25 * (1.0 + w * w) + 0.16 + 0.12 + u * u + 0.47;
        double recordedM = errorInM ? m + errorSd(varianceOfM, 0.7) * r.nextGaussian() : m;
        double recordedX1 = xReliability < 1.0 ? x1 + errorSd(1.0 + w * w, xReliability) * r.nextGaussian() : x1;
        double recordedX2 = xReliability < 1.0 ? x2 + errorSd(1.0, xReliability) * r.nextGaussian() : x2;

        return new double[]{recordedX1, recordedX2, recordedM, y};
    }

    /**
     * Structures 8 and 9. X has variance 1. M1 = .6 X + error of variance .64. M2 = .7 M1 + error of variance .51.
     * Y = .7 M2 + error of variance .51, plus the direct effect of X in structure 9. Both mediators have variance 1
     * and are recorded at reliability .7.
     */
    private static double[] series(Random r, double direct) {
        double x = r.nextGaussian();
        double m1 = 0.6 * x + Math.sqrt(0.64) * r.nextGaussian();
        double m2 = 0.7 * m1 + Math.sqrt(0.51) * r.nextGaussian();
        double y = 0.7 * m2 + direct * x + Math.sqrt(0.51) * r.nextGaussian();
        double sd = errorSd(1.0, 0.7);
        return new double[]{x, m1 + sd * r.nextGaussian(), m2 + sd * r.nextGaussian(), y};
    }

    /**
     * Structures 10 and 11. X1, X2, X3 are independent with variance 1. M1 = .6 X1 + .3 X2 + .1 X3 + error of
     * variance .5. M2 = .1 X1 + .3 X2 + .6 X3 + error of variance .5. Y = .6 M1 + .5 M2 + error of variance .5, plus
     * the direct effect of X2 in structure 11. Each mediator has variance .96 and is recorded at reliability .7.
     */
    private static double[] parallel(Random r, double direct2) {
        double x1 = r.nextGaussian();
        double x2 = r.nextGaussian();
        double x3 = r.nextGaussian();
        double m1 = 0.6 * x1 + 0.3 * x2 + 0.1 * x3 + Math.sqrt(0.5) * r.nextGaussian();
        double m2 = 0.1 * x1 + 0.3 * x2 + 0.6 * x3 + Math.sqrt(0.5) * r.nextGaussian();
        double y = 0.6 * m1 + 0.5 * m2 + direct2 * x2 + Math.sqrt(0.5) * r.nextGaussian();
        double sd = errorSd(0.96, 0.7);
        return new double[]{x1, x2, x3, m1 + sd * r.nextGaussian(), m2 + sd * r.nextGaussian(), y};
    }

    /**
     * The standard deviation of the measurement error that gives a variable of the given variance the given
     * reliability, reliability being the variance of the variable over the variance of its record.
     */
    private static double errorSd(double variance, double reliability) {
        return Math.sqrt(variance * (1.0 / reliability - 1.0));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Data.

    private static DataSet sample(Design design, int n, Padding padding, Random random) {
        int p = design.columns.length;
        double[][] rows = new double[n][];
        for (int i = 0; i < n; i++) {
            rows[i] = Arrays.copyOf(design.generator.row(random), p + padding.independent + padding.indicators);
            int column = p;
            for (int j = 0; j < padding.independent; j++) rows[i][column++] = random.nextGaussian();
            double factor = random.nextGaussian();
            for (int j = 0; j < padding.indicators; j++) {
                rows[i][column++] = 0.7 * factor + Math.sqrt(0.51) * random.nextGaussian();
            }
        }

        List<Node> variables = new ArrayList<>();
        for (String name : design.columns) variables.add(new ContinuousVariable(name));
        for (int j = 1; j <= padding.independent; j++) variables.add(new ContinuousVariable("Z" + j));
        for (int j = 1; j <= padding.indicators; j++) variables.add(new ContinuousVariable("W" + j));
        return new BoxDataSet(new DoubleDataBox(rows), variables);
    }

    private static SimpleMatrix covariance(DataSet data) {
        int n = data.getNumRows();
        int p = data.getNumColumns();
        double[] mean = new double[p];
        for (int i = 0; i < n; i++) for (int j = 0; j < p; j++) mean[j] += data.getDouble(i, j) / n;

        SimpleMatrix s = new SimpleMatrix(p, p);
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < p; j++) {
                double dj = data.getDouble(i, j) - mean[j];
                for (int k = j; k < p; k++) {
                    s.set(j, k, s.get(j, k) + dj * (data.getDouble(i, k) - mean[k]) / (n - 1));
                }
            }
        }
        for (int j = 0; j < p; j++) for (int k = 0; k < j; k++) s.set(j, k, s.get(k, j));
        return s;
    }

    /**
     * Prints large-sample correlations for structures 2 and 4 beside the note's table, as a check that the note's
     * coefficients were recovered.
     */
    private static void printCalibration(List<Design> designs) {
        OUT.println("Check of the coefficients against the note's table of population correlations (400,000 rows):");
        double[][] note = {{.518, .460, .434, .385}, {.518, .460, .604, .406}};
        int[] which = {1, 3};
        for (int i = 0; i < which.length; i++) {
            DataSet data = sample(designs.get(which[i]), 400_000, Padding.parse("0"), new Random(77L + i));
            SimpleMatrix s = covariance(data);
            double[] r = {corr(s, 0, 2), corr(s, 1, 2), corr(s, 0, 3), corr(s, 1, 3)};
            OUT.printf(Locale.US, "  %-32s r(X1,M) %.3f (%.3f)  r(X2,M) %.3f (%.3f)  r(X1,Y) %.3f (%.3f)"
                                  + "  r(X2,Y) %.3f (%.3f)%n",
                    which[i] == 1 ? "Error in M only:" : "Error in M, and X1 -> Y:",
                    r[0], note[i][0], r[1], note[i][1], r[2], note[i][2], r[3], note[i][3]);
        }
        OUT.println("  (the note's value in parentheses; M here is the recorded mediator)");
    }

    private static double corr(SimpleMatrix s, int i, int j) {
        return s.get(i, j) / Math.sqrt(s.get(i, i) * s.get(j, j));
    }

    private static String pct(int count, int total) {
        return String.format(Locale.US, "%3.0f%%", 100.0 * count / total);
    }
}
