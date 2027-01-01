package edu.cmu.tetrad.study;

import edu.cmu.tetrad.data.BoxDataSet;
import edu.cmu.tetrad.data.ContinuousVariable;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DoubleDataBox;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.unmix.CausalUnmixer;
import edu.cmu.tetrad.search.unmix.UnmixResult;
import edu.cmu.tetrad.util.RandomUtil;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Causal unmixing with background knowledge: does restricting each variable's regressors to those the knowledge
 * allows as its parents give a better division of the rows? A hand-run study; not a test.
 *
 * <p>For each seed, a random DAG over the variables in a random causal order, and two linear models on it that
 * differ at a fraction of the variables. The rows of the two are stacked, 35 percent from the first, and given to
 * {@link CausalUnmixer} at its defaults, once with two components asked for and once with the number chosen by BIC
 * from 1 to 4. The division is scored against the truth by the adjusted Rand index. A second data set from the first
 * model alone, the same number of rows, is unmixed with the number chosen by BIC, to see how often one population is
 * divided; to save time this is done only with no knowledge and with the full order.</p>
 *
 * <p>The ways the two models differ:</p>
 * <ul>
 * <li>{@code coef}: the coefficients into the changed variables are drawn again;</li>
 * <li>{@code noise}: the error standard deviations of the changed variables are doubled;</li>
 * <li>{@code edges}: each parent of a changed variable is dropped with probability one half, and as many new
 * parents are drawn from the variables before it in the order;</li>
 * <li>{@code shift}: as {@code coef}, and the changed variables' intercepts move by one error standard
 * deviation.</li>
 * </ul>
 *
 * <p>The knowledge given, each true of both models:</p>
 * <ul>
 * <li>{@code none}: no knowledge, the unmixer as it was;</li>
 * <li>{@code path5}: five variables along one directed path of the DAG, each in its own tier, the rest in no tier;
 * this is the kind of knowledge a short run of exams gives;</li>
 * <li>{@code tiers4}: every variable, in four tiers by quarters of the causal order;</li>
 * <li>{@code order}: every variable in its own tier, in the causal order;</li>
 * <li>{@code parents}: every variable that is a parent in neither model forbidden, and every parent required, so
 * that each variable is regressed on its true parents exactly. No user has this; it shows where the direction
 * leads.</li>
 * </ul>
 *
 * <p>Arguments, all optional, in order: runs (30); variables (40); rows (785); average degree (4); fraction of
 * variables changed (0.3); errors, {@code gauss} or {@code skew} for centered exponential (gauss); first seed
 * (4100); the differences to run, separated by commas (coef,noise,edges,shift).</p>
 */
public class UnmixKnowledgeStudy {

    private static final String[] ARMS = {"none", "path5", "tiers4", "order", "parents"};

    /**
     * Makes the study; it has only static methods.
     */
    private UnmixKnowledgeStudy() {
    }

    /**
     * Runs the study.
     *
     * @param args see the class comment.
     */
    public static void main(String[] args) {
        int runs = args.length > 0 ? Integer.parseInt(args[0]) : 10;
        int p = args.length > 1 ? Integer.parseInt(args[1]) : 20;
        int n = args.length > 2 ? Integer.parseInt(args[2]) : 785;
        double avgDegree = args.length > 3 ? Double.parseDouble(args[3]) : 4.0;
        double fractionChanged = args.length > 4 ? Double.parseDouble(args[4]) : 0.3;
        boolean skew = args.length > 5 && args[5].equalsIgnoreCase("skew");
        long seedBase = args.length > 6 ? Long.parseLong(args[6]) : 4100L;
        String[] differences = (args.length > 7 ? args[7] : "coef,noise,edges,shift").split(",");

        // The unmixer may log; keep the table readable.
        final PrintStream out = System.out;
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));

        out.printf(Locale.ROOT, "Causal unmixing with knowledge. runs = %d, variables = %d, rows = %d (35%% from the "
                                + "first model), average degree = %.1f, fraction changed = %.2f, errors = %s, "
                                + "first seed = %d%n%n", runs, p, n, avgDegree, fractionChanged,
                skew ? "skew" : "gauss", seedBase);
        out.println("Per run: difference,seed,arm,ARI at K=2,K by BIC,ARI at that K,K by BIC on one population (0 if not run)");

        for (String difference : differences) {
            double[][] ari2 = new double[ARMS.length][runs];
            double[][] ariBic = new double[ARMS.length][runs];
            int[][] kBic = new int[ARMS.length][runs];
            int[][] kNull = new int[ARMS.length][runs];

            for (int r = 0; r < runs; r++) {
                long seed = seedBase + r;
                Mixture mixture = new Mixture(p, avgDegree, fractionChanged, difference.strip(), skew, seed);
                int n1 = (int) Math.round(0.35 * n);
                int[] truth = new int[n];
                DataSet mixed = mixture.sample(n1, n - n1, truth, new Random(seed * 31 + 1));
                DataSet single = mixture.sample(n, 0, new int[n], new Random(seed * 31 + 2));

                for (int a = 0; a < ARMS.length; a++) {
                    Knowledge knowledge = mixture.knowledge(ARMS[a], new Random(seed * 31 + 3));

                    UnmixResult two = unmix(mixed, knowledge, 2, seed);
                    UnmixResult byBic = unmix(mixed, knowledge, null, seed);
                    boolean onePopulation = ARMS[a].equals("none") || ARMS[a].equals("order");
                    UnmixResult onOne = onePopulation ? unmix(single, knowledge, null, seed) : null;

                    ari2[a][r] = adjustedRand(truth, two.labels);
                    ariBic[a][r] = adjustedRand(truth, byBic.labels);
                    kBic[a][r] = byBic.K;
                    kNull[a][r] = onOne == null ? 0 : onOne.K;

                    out.printf(Locale.ROOT, "%s,%d,%s,%.3f,%d,%.3f,%d%n", difference.strip(), seed, ARMS[a],
                            ari2[a][r], kBic[a][r], ariBic[a][r], kNull[a][r]);
                }
            }

            out.printf(Locale.ROOT, "%nDifference: %s%n", difference.strip());
            out.println("  arm       ARI, K=2 (se)    minus none (se)   better/worse   BIC K=2   ARI, BIC K (se)"
                        + "   one population kept whole");

            for (int a = 0; a < ARMS.length; a++) {
                double[] diff = new double[runs];
                int better = 0, worse = 0, bicTwo = 0, whole = 0;

                for (int r = 0; r < runs; r++) {
                    diff[r] = ari2[a][r] - ari2[0][r];
                    if (diff[r] > 0.02) better++;
                    if (diff[r] < -0.02) worse++;
                    if (kBic[a][r] == 2) bicTwo++;
                    if (kNull[a][r] == 1) whole++;
                }

                out.printf(Locale.ROOT, "  %-8s  %.3f (%.3f)    %+.3f (%.3f)    %2d / %-2d       %2d/%d     "
                                        + "%.3f (%.3f)     %s%n", ARMS[a], mean(ari2[a]), se(ari2[a]),
                        mean(diff), se(diff), better, worse, bicTwo, runs, mean(ariBic[a]), se(ariBic[a]),
                        kNull[a][0] == 0 ? "not run" : whole + "/" + runs);
            }

            out.println();
        }
    }

    /**
     * Unmixes. The unmixer starts its mixture fits from rows drawn with the shared random number generator, and
     * its division of the same data differs a little from call to call; the generator is set here so that a run
     * of the study can be repeated, and so that every arm starts from the same draws.
     */
    private static UnmixResult unmix(DataSet data, Knowledge knowledge, Integer k, long seed) {
        RandomUtil.getInstance().setSeed(seed * 31 + 7);
        CausalUnmixer.Config config = CausalUnmixer.defaults();
        config.K = k;
        config.knowledge = knowledge;
        return CausalUnmixer.getUnmixedResult(data, config);
    }

    private static double mean(double[] x) {
        double sum = 0.0;
        for (double v : x) sum += v;
        return sum / x.length;
    }

    private static double se(double[] x) {
        if (x.length < 2) return Double.NaN;
        double m = mean(x), ss = 0.0;
        for (double v : x) ss += (v - m) * (v - m);
        return Math.sqrt(ss / (x.length - 1) / x.length);
    }

    /**
     * The adjusted Rand index of two labelings of the same rows: 1 for the same division, about 0 for unrelated
     * ones.
     */
    static double adjustedRand(int[] a, int[] b) {
        int ka = 0, kb = 0;
        for (int v : a) ka = Math.max(ka, v + 1);
        for (int v : b) kb = Math.max(kb, v + 1);

        long[][] table = new long[ka][kb];
        long[] rows = new long[ka], cols = new long[kb];

        for (int i = 0; i < a.length; i++) {
            table[a[i]][b[i]]++;
            rows[a[i]]++;
            cols[b[i]]++;
        }

        double sumCells = 0.0, sumRows = 0.0, sumCols = 0.0;
        for (long[] row : table) for (long c : row) sumCells += c * (c - 1) / 2.0;
        for (long c : rows) sumRows += c * (c - 1) / 2.0;
        for (long c : cols) sumCols += c * (c - 1) / 2.0;

        double pairs = a.length * (a.length - 1) / 2.0;
        double expected = sumRows * sumCols / pairs;
        double max = 0.5 * (sumRows + sumCols);

        return max == expected ? 0.0 : (sumCells - expected) / (max - expected);
    }

    /**
     * Two linear models on one causal order that differ at some of the variables.
     */
    private static final class Mixture {
        private final int p;
        private final boolean skew;
        private final List<Node> variables = new ArrayList<>();
        // Position in the data set of the variable at each place in the causal order.
        private final int[] order;
        // Coefficients by model: b[m][child][parent], in data set positions. Zero for no edge.
        private final double[][][] b;
        private final double[][] sd;
        private final double[][] intercept;

        Mixture(int p, double avgDegree, double fractionChanged, String difference, boolean skew, long seed) {
            this.p = p;
            this.skew = skew;
            Random random = new Random(seed);

            for (int i = 0; i < p; i++) variables.add(new ContinuousVariable("X" + (i + 1)));

            order = new int[p];
            for (int i = 0; i < p; i++) order[i] = i;
            for (int i = p - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                int t = order[i];
                order[i] = order[j];
                order[j] = t;
            }

            b = new double[2][p][p];
            sd = new double[2][p];
            intercept = new double[2][p];
            double edgeProbability = Math.min(1.0, avgDegree / (p - 1));

            for (int i = 0; i < p; i++) {
                int child = order[i];
                sd[0][child] = 0.7 + 0.6 * random.nextDouble();

                for (int j = 0; j < i; j++) {
                    if (random.nextDouble() < edgeProbability) b[0][child][order[j]] = coefficient(random);
                }
            }

            for (int v = 0; v < p; v++) {
                b[1][v] = b[0][v].clone();
                sd[1][v] = sd[0][v];
            }

            boolean changedAny = false;

            for (int i = 0; i < p; i++) {
                int child = order[i];
                boolean last = i == p - 1;

                // At least one variable is changed, so that there are two models.
                if (!(random.nextDouble() < fractionChanged) && !(last && !changedAny)) continue;
                changedAny = true;

                switch (difference) {
                    case "coef", "shift" -> {
                        for (int j = 0; j < i; j++) {
                            if (b[0][child][order[j]] != 0.0) b[1][child][order[j]] = coefficient(random);
                        }

                        if (difference.equals("shift")) {
                            intercept[1][child] = (random.nextBoolean() ? 1.0 : -1.0) * sd[0][child];
                        }
                    }
                    case "noise" -> sd[1][child] = 2.0 * sd[0][child];
                    case "edges" -> {
                        int dropped = 0;

                        for (int j = 0; j < i; j++) {
                            if (b[0][child][order[j]] != 0.0 && random.nextBoolean()) {
                                b[1][child][order[j]] = 0.0;
                                dropped++;
                            }
                        }

                        // A variable with no parents to drop gains one, if it can.
                        int toAdd = Math.max(dropped, 1);

                        for (int tries = 0; tries < 20 * p && toAdd > 0 && i > 0; tries++) {
                            int parent = order[random.nextInt(i)];

                            if (b[0][child][parent] == 0.0 && b[1][child][parent] == 0.0) {
                                b[1][child][parent] = coefficient(random);
                                toAdd--;
                            }
                        }
                    }
                    default -> throw new IllegalArgumentException("Not a difference: " + difference);
                }
            }
        }

        private static double coefficient(Random random) {
            return (random.nextBoolean() ? 1.0 : -1.0) * (0.4 + 0.6 * random.nextDouble());
        }

        /**
         * Draws rows from the first model and then from the second, records which model each row came from, and
         * shuffles the rows.
         */
        DataSet sample(int n1, int n2, int[] labels, Random random) {
            int n = n1 + n2;
            double[][] rows = new double[n][p];
            int[] model = new int[n];

            for (int r = 0; r < n; r++) model[r] = r < n1 ? 0 : 1;

            for (int r = n - 1; r > 0; r--) {
                int j = random.nextInt(r + 1);
                int t = model[r];
                model[r] = model[j];
                model[j] = t;
            }

            for (int r = 0; r < n; r++) {
                int m = model[r];
                labels[r] = m;

                for (int i = 0; i < p; i++) {
                    int child = order[i];
                    double e = skew ? -Math.log(1.0 - random.nextDouble()) - 1.0 : random.nextGaussian();
                    double value = intercept[m][child] + sd[m][child] * e;

                    for (int j = 0; j < i; j++) {
                        double coefficient = b[m][child][order[j]];
                        if (coefficient != 0.0) value += coefficient * rows[r][order[j]];
                    }

                    rows[r][child] = value;
                }
            }

            return new BoxDataSet(new DoubleDataBox(rows), variables);
        }

        Knowledge knowledge(String arm, Random random) {
            Knowledge knowledge = new Knowledge();

            switch (arm) {
                case "none" -> {
                    return null;
                }
                case "path5" -> {
                    List<Integer> path = longPath(random);

                    for (int t = 0; t < path.size(); t++) {
                        knowledge.addToTier(t, variables.get(path.get(t)).getName());
                    }
                }
                case "tiers4" -> {
                    for (int i = 0; i < p; i++) {
                        knowledge.addToTier(Math.min(3, 4 * i / p), variables.get(order[i]).getName());
                    }
                }
                case "order" -> {
                    for (int i = 0; i < p; i++) knowledge.addToTier(i, variables.get(order[i]).getName());
                }
                case "parents" -> {
                    for (int child = 0; child < p; child++) {
                        for (int parent = 0; parent < p; parent++) {
                            if (parent == child) continue;
                            String from = variables.get(parent).getName(), to = variables.get(child).getName();

                            if (b[0][child][parent] != 0.0 || b[1][child][parent] != 0.0) {
                                knowledge.setRequired(from, to);
                            } else {
                                knowledge.setForbidden(from, to);
                            }
                        }
                    }
                }
                default -> throw new IllegalArgumentException("Not an arm: " + arm);
            }

            return knowledge;
        }

        /**
         * A directed path of five variables in the first model's DAG, or the longest found if there is none of
         * five, from random starts.
         */
        private List<Integer> longPath(Random random) {
            List<Integer> best = new ArrayList<>();

            for (int tries = 0; tries < 200 && best.size() < 5; tries++) {
                List<Integer> path = new ArrayList<>();
                int at = random.nextInt(p);
                path.add(order[at]);

                while (path.size() < 5) {
                    List<Integer> children = new ArrayList<>();

                    for (int i = at + 1; i < p; i++) {
                        if (b[0][order[i]][order[at]] != 0.0) children.add(i);
                    }

                    if (children.isEmpty()) break;
                    at = children.get(random.nextInt(children.size()));
                    path.add(order[at]);
                }

                if (path.size() > best.size()) best = path;
            }

            return best;
        }
    }
}
