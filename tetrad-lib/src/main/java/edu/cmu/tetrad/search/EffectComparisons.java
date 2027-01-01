/// ////////////////////////////////////////////////////////////////////////////
// For information as to what this class does, see the Javadoc, below.       //
//                                                                           //
// Copyright (C) 2025 by Joseph Ramsey, Peter Spirtes, Clark Glymour,        //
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

package edu.cmu.tetrad.search;

import edu.cmu.tetrad.data.CovarianceMatrix;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.ICovarianceMatrix;
import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.util.Matrix;
import org.apache.commons.math3.linear.Array2DRowRealMatrix;
import org.apache.commons.math3.linear.LUDecomposition;
import org.apache.commons.math3.linear.SingularMatrixException;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.regex.Pattern;

/**
 * Compares the linear effects that an estimated DAG or CPDAG implies with those of the true model of a linear
 * Gaussian SEM simulation, for every ordered pair of variables (X, Y), for the total effect of X on Y and for the
 * direct effect of X on Y.
 *
 * <p>Three quantities are formed for each pair and effect type, all on a standardized scale (the effect times the
 * true standard deviation of X over that of Y):</p>
 * <ul>
 *   <li><b>theta</b>, the true value, from the coefficients of the true SEM IM.</li>
 *   <li><b>T</b>, the truth as the chosen reference gives it. With the true DAG as reference, T is the point theta.
 *   With the true CPDAG as reference, T is the interval from the smallest to the largest value the effect takes
 *   over the DAGs of that CPDAG, computed from the true covariance matrix.</li>
 *   <li><b>E</b>, the same interval for the estimated graph (a point if that graph is a DAG), computed either from
 *   the true covariance matrix or from the simulated data.</li>
 * </ul>
 *
 * <p>The effects over a CPDAG are found locally, as in IDA (Maathuis, Kalisch and B&uuml;hlmann 2009). An
 * <i>allowed parent set</i> of a node V is the parents of V together with a set S of its undirected neighbors such
 * that orienting S into V makes no new unshielded collider at V. The total effect of X on Y takes, for each allowed
 * parent set P of X, the coefficient of X in the regression of Y on X and P (zero if Y is in P, and zero outright if
 * there is no possibly directed path from X to Y). The direct effect of X on Y is zero if X and Y are not adjacent
 * or the edge points into X; otherwise it takes, for each allowed parent set P of Y, the coefficient of X in the
 * regression of Y on P (zero if X is not in P).</p>
 *
 * <p>Four statistics compare E with T and theta: the Hausdorff distance between E and T; the undercoverage and
 * overcoverage of T by E; whether E covers theta; and the interval score of E for theta (Gneiting and Raftery 2007),
 * which is the width of E plus lambda times the distance by which E misses theta.</p>
 *
 * <p>Latent variables and PAGs are not supported.</p>
 *
 * @author josephramsey
 */
public final class EffectComparisons {

    /**
     * Magnitudes at or below this are treated as zero.
     */
    public static final double ZERO_TOLERANCE = 1e-9;

    /**
     * The largest number of undirected neighbors of a node for which allowed parent sets are enumerated.
     */
    private static final int MAX_UNDIRECTED_NEIGHBORS = 20;

    private final List<Node> nodes;
    private final Map<String, Integer> indexOf = new HashMap<>();
    private final Graph trueDag;
    private final Graph referenceGraph;
    private final Graph estimatedGraph;
    private final Reference reference;
    private final Source source;
    private final double lambda;
    private final double[] trueSd;
    private final double[][] trueDirect;
    private final double[][] trueTotal;
    private final Engine truthEngine;
    private final Engine estimateEngine;

    /**
     * Constructs the comparison.
     *
     * @param trueIm         the true SEM IM of the simulation; it must have no latent variables and no correlated
     *                       errors.
     * @param estimatedGraph the estimated graph, a DAG or CPDAG (or other PDAG) over the measured variables of the
     *                       IM.
     * @param dataSet        the simulated data; required only if the source is {@link Source#DATA}.
     * @param reference      whether the truth is taken from the true DAG or from the true CPDAG.
     * @param source         whether the effects of the estimated graph are computed from the true covariance matrix
     *                       or from the data.
     * @param lambda         the weight of a miss in the interval score; must be nonnegative.
     */
    public EffectComparisons(SemIm trueIm, Graph estimatedGraph, DataSet dataSet, Reference reference,
                             Source source, double lambda) {
        Objects.requireNonNull(trueIm, "trueIm");
        Objects.requireNonNull(estimatedGraph, "estimatedGraph");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(source, "source");

        if (!(lambda >= 0)) {
            throw new IllegalArgumentException("Lambda must be nonnegative.");
        }

        this.reference = reference;
        this.source = source;
        this.lambda = lambda;
        this.nodes = new ArrayList<>(trueIm.getVariableNodes());

        for (Node node : this.nodes) {
            if (node.getNodeType() == NodeType.LATENT) {
                throw new IllegalArgumentException("The true model has latent variables (for example, " + node
                                                   + "); these are not supported yet.");
            }
        }

        for (int i = 0; i < this.nodes.size(); i++) {
            this.indexOf.put(this.nodes.get(i).getName(), i);
        }

        // The true DAG over the model's variables, without error terms.
        this.trueDag = new EdgeListGraph(this.nodes);

        for (Edge edge : trueIm.getSemPm().getGraph().getEdges()) {
            Node a = edge.getNode1();
            Node b = edge.getNode2();
            if (a.getNodeType() == NodeType.ERROR || b.getNodeType() == NodeType.ERROR) continue;

            if (!Edges.isDirectedEdge(edge)) {
                throw new IllegalArgumentException("The true model has an edge that is not directed (" + edge
                                                   + "); correlated errors are not supported.");
            }

            Node from = Edges.getDirectedEdgeTail(edge);
            Node to = Edges.getDirectedEdgeHead(edge);
            this.trueDag.addDirectedEdge(node(from.getName()), node(to.getName()));
        }

        // The estimated graph, over the same node objects.
        Set<String> estimatedNames = new HashSet<>();
        for (Node node : estimatedGraph.getNodes()) estimatedNames.add(node.getName());

        if (!estimatedNames.equals(this.indexOf.keySet())) {
            throw new IllegalArgumentException("The estimated graph and the true model are not over the same "
                                               + "variables.");
        }

        this.estimatedGraph = GraphUtils.replaceNodes(estimatedGraph, this.nodes);

        for (Edge edge : this.estimatedGraph.getEdges()) {
            if (!(Edges.isDirectedEdge(edge) || Edges.isUndirectedEdge(edge))) {
                throw new IllegalArgumentException("The estimated graph has an edge that is neither directed nor "
                                                   + "undirected (" + edge + "). A DAG or a CPDAG is expected; PAGs "
                                                   + "are not supported yet.");
            }
        }

        this.referenceGraph = reference == Reference.TRUE_DAG ? this.trueDag
                : GraphTransforms.dagToCpdag(this.trueDag);

        // True coefficients and total effects, raw scale. With x = Bx + e, the total effects are (I - B)^-1.
        int p = this.nodes.size();
        this.trueDirect = new double[p][p];
        double[][] iMinusB = new double[p][p];

        for (int i = 0; i < p; i++) iMinusB[i][i] = 1.0;

        for (Edge edge : this.trueDag.getEdges()) {
            Node from = Edges.getDirectedEdgeTail(edge);
            Node to = Edges.getDirectedEdgeHead(edge);
            int i = this.indexOf.get(from.getName());
            int j = this.indexOf.get(to.getName());
            double coef = trueIm.getEdgeCoef(from, to);
            this.trueDirect[i][j] = coef;
            iMinusB[j][i] = -coef;
        }

        double[][] inverse = new LUDecomposition(new Array2DRowRealMatrix(iMinusB, false)).getSolver()
                .getInverse().getData();
        this.trueTotal = new double[p][p];

        for (int i = 0; i < p; i++) {
            for (int j = 0; j < p; j++) {
                this.trueTotal[i][j] = i == j ? 0.0 : inverse[j][i];
            }
        }

        // The true covariance matrix and standard deviations.
        Matrix implied = trueIm.getImplCovar(true);
        double[][] trueCov = new double[p][p];

        for (int i = 0; i < p; i++) {
            for (int j = 0; j < p; j++) {
                trueCov[i][j] = implied.get(i, j);
            }
        }

        this.trueSd = new double[p];
        for (int i = 0; i < p; i++) this.trueSd[i] = Math.sqrt(trueCov[i][i]);

        double[][] estimateCov;

        if (source == Source.TRUE_COVARIANCE) {
            estimateCov = trueCov;
        } else {
            if (dataSet == null) {
                throw new IllegalArgumentException("A data set is needed to compute effects from data.");
            }

            ICovarianceMatrix sample = new CovarianceMatrix(dataSet);
            List<String> names = sample.getVariableNames();
            int[] at = new int[p];

            for (int i = 0; i < p; i++) {
                at[i] = names.indexOf(this.nodes.get(i).getName());

                if (at[i] == -1) {
                    throw new IllegalArgumentException("The data set has no variable named "
                                                       + this.nodes.get(i).getName() + ".");
                }
            }

            estimateCov = new double[p][p];

            for (int i = 0; i < p; i++) {
                for (int j = 0; j < p; j++) {
                    estimateCov[i][j] = sample.getValue(at[i], at[j]);
                }
            }
        }

        this.truthEngine = reference == Reference.TRUE_CPDAG ? new Engine(this.referenceGraph, trueCov) : null;
        this.estimateEngine = new Engine(this.estimatedGraph, estimateCov);
    }

    //============================== The four statistics ==============================//

    /**
     * The Hausdorff distance between two intervals: the larger of the two endpoint differences.
     *
     * @param truth    the true interval T.
     * @param estimate the estimated interval E.
     * @return the distance.
     */
    public static double hausdorff(Interval truth, Interval estimate) {
        return snap(Math.max(Math.abs(estimate.lo() - truth.lo()), Math.abs(estimate.hi() - truth.hi())));
    }

    /**
     * The undercoverage of T by E: how far E falls short of T at the two ends.
     *
     * @param truth    the true interval T.
     * @param estimate the estimated interval E.
     * @return the undercoverage.
     */
    public static double under(Interval truth, Interval estimate) {
        return snap(Math.max(0, estimate.lo() - truth.lo()) + Math.max(0, truth.hi() - estimate.hi()));
    }

    /**
     * The overcoverage of T by E: how far E extends beyond T at the two ends.
     *
     * @param truth    the true interval T.
     * @param estimate the estimated interval E.
     * @return the overcoverage.
     */
    public static double over(Interval truth, Interval estimate) {
        return snap(Math.max(0, truth.lo() - estimate.lo()) + Math.max(0, estimate.hi() - truth.hi()));
    }

    /**
     * Whether E covers the true value, within {@link #ZERO_TOLERANCE}.
     *
     * @param estimate the estimated interval E.
     * @param theta    the true value.
     * @return true if theta lies in E.
     */
    public static boolean covers(Interval estimate, double theta) {
        return theta >= estimate.lo() - ZERO_TOLERANCE && theta <= estimate.hi() + ZERO_TOLERANCE;
    }

    /**
     * The interval score of E for the true value: the width of E, plus lambda times the distance by which E misses
     * theta.
     *
     * @param estimate the estimated interval E.
     * @param theta    the true value.
     * @param lambda   the weight of a miss.
     * @return the interval score.
     */
    public static double intervalScore(Interval estimate, double theta, double lambda) {
        double below = snap(Math.max(0, estimate.lo() - theta));
        double above = snap(Math.max(0, theta - estimate.hi()));
        return snap(estimate.hi() - estimate.lo()) + lambda * (below + above);
    }

    //============================== Rows ==============================//

    /**
     * Computes the rows for all ordered pairs (x, y) with x among the given treatments, y among the given outcomes,
     * and x different from y. Each pair gives two consecutive rows: total effect, then direct effect.
     *
     * @param treatments the X variables.
     * @param outcomes   the Y variables.
     * @return the rows.
     * @throws CancellationException if the thread is interrupted.
     */
    public List<Row> compute(List<Node> treatments, List<Node> outcomes) {
        List<Row> rows = new ArrayList<>();

        for (Node xNode : treatments) {
            for (Node yNode : outcomes) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new CancellationException("Effect comparison was stopped.");
                }

                int x = index(xNode);
                int y = index(yNode);
                if (x == y) continue;

                String trueEdge = edgeLabel(this.referenceGraph, this.nodes.get(x), this.nodes.get(y));
                String estimatedEdge = edgeLabel(this.estimatedGraph, this.nodes.get(x), this.nodes.get(y));
                double scale = this.trueSd[x] / this.trueSd[y];

                for (EffectType type : EffectType.values()) {
                    double theta = snap(scale * (type == EffectType.TOTAL ? this.trueTotal[x][y]
                            : this.trueDirect[x][y]));
                    Interval truth = this.truthEngine == null ? Interval.point(theta)
                            : this.truthEngine.effects(type, x, y).scaled(scale);
                    Interval estimate = this.estimateEngine.effects(type, x, y).scaled(scale);

                    rows.add(new Row(this.nodes.get(x), this.nodes.get(y), type, trueEdge, estimatedEdge, theta,
                            truth, estimate, hausdorff(truth, estimate), under(truth, estimate),
                            over(truth, estimate), covers(estimate, theta),
                            intervalScore(estimate, theta, this.lambda)));
                }
            }
        }

        return rows;
    }

    /**
     * Summarizes the rows of one effect type.
     *
     * @param rows           the rows, as {@link #compute} returns them.
     * @param type           the effect type to summarize.
     * @param includeAllZero whether rows whose truth and estimate are both zero are counted.
     * @return the summary.
     */
    public static Summary summarize(List<Row> rows, EffectType type, boolean includeAllZero) {
        List<Row> kept = new ArrayList<>();
        int undefined = 0;

        for (Row row : rows) {
            if (row.type() != type) continue;

            if (!row.defined()) {
                undefined++;
                continue;
            }

            if (!includeAllZero && row.allZero()) continue;
            kept.add(row);
        }

        int n = kept.size();
        double[] h = new double[n], u = new double[n], o = new double[n], s = new double[n];
        int covering = 0;

        for (int i = 0; i < n; i++) {
            Row row = kept.get(i);
            h[i] = row.hausdorff();
            u[i] = row.under();
            o[i] = row.over();
            s[i] = row.intervalScore();
            if (row.covers()) covering++;
        }

        return new Summary(type, n, undefined, Stat.of(h), Stat.of(u), Stat.of(o), Stat.of(s),
                n == 0 ? Double.NaN : covering / (double) n);
    }

    /**
     * A plain text version of summaries, one block for each, suitable for pasting into email.
     *
     * @param summaries the summaries.
     * @return the text.
     */
    public static String summaryText(List<Summary> summaries) {
        StringBuilder sb = new StringBuilder();

        for (Summary summary : summaries) {
            sb.append(summary.type() == EffectType.TOTAL ? "Total effects" : "Direct effects").append(": ")
                    .append(summary.numRows()).append(" rows");

            if (summary.numUndefined() > 0) {
                sb.append(" (").append(summary.numUndefined()).append(" more could not be computed)");
            }

            sb.append('\n');

            if (summary.numRows() == 0) continue;

            sb.append(statLine("Hausdorff", summary.hausdorff()));
            sb.append(statLine("Under", summary.under()));
            sb.append(statLine("Over", summary.over()));
            sb.append(statLine("Interval score", summary.intervalScore()));
            sb.append(String.format("  %-15s %.1f%%%n", "Covers theta:", 100.0 * summary.shareCovering()));
        }

        return sb.toString();
    }

    private static String statLine(String label, Stat stat) {
        return String.format("  %-15s mean %.4f, median %.4f, max %.4f%n", label + ":", stat.mean(), stat.median(),
                stat.max());
    }

    /**
     * Resolves a list of variable names, separated by commas or spaces, against the given nodes. A name may use the
     * wildcards "*" (any run of characters) and "?" (any one character). The result keeps the order of the nodes.
     *
     * @param spec  the names; blank means all nodes.
     * @param nodes the nodes to choose from.
     * @return the matching nodes.
     * @throws IllegalArgumentException if some name matches no node.
     */
    public static List<Node> matchNodes(String spec, List<Node> nodes) {
        if (spec == null || spec.isBlank()) return new ArrayList<>(nodes);

        Set<Node> matched = new HashSet<>();
        List<String> unmatched = new ArrayList<>();

        for (String token : spec.trim().split("[,\\s]+")) {
            if (token.isEmpty()) continue;

            StringBuilder regex = new StringBuilder();

            for (char c : token.toCharArray()) {
                if (c == '*') regex.append(".*");
                else if (c == '?') regex.append('.');
                else regex.append(Pattern.quote(String.valueOf(c)));
            }

            Pattern pattern = Pattern.compile(regex.toString());
            boolean any = false;

            for (Node node : nodes) {
                if (pattern.matcher(node.getName()).matches()) {
                    matched.add(node);
                    any = true;
                }
            }

            if (!any) unmatched.add(token);
        }

        if (!unmatched.isEmpty()) {
            throw new IllegalArgumentException("No variable matches: " + String.join(", ", unmatched));
        }

        List<Node> result = new ArrayList<>();
        for (Node node : nodes) if (matched.contains(node)) result.add(node);
        return result;
    }

    //============================== Accessors ==============================//

    /**
     * Returns the variables, in the order of the true model.
     *
     * @return the variables.
     */
    public List<Node> getNodes() {
        return Collections.unmodifiableList(this.nodes);
    }

    /**
     * Returns the reference graph: the true DAG or the true CPDAG, as chosen.
     *
     * @return the reference graph.
     */
    public Graph getReferenceGraph() {
        return this.referenceGraph;
    }

    /**
     * Returns the estimated graph, over the nodes of the true model.
     *
     * @return the estimated graph.
     */
    public Graph getEstimatedGraph() {
        return this.estimatedGraph;
    }

    /**
     * Returns the reference choice.
     *
     * @return the reference choice.
     */
    public Reference getReference() {
        return this.reference;
    }

    /**
     * Returns the source of the estimated graph's effects.
     *
     * @return the source.
     */
    public Source getSource() {
        return this.source;
    }

    /**
     * Returns lambda, the weight of a miss in the interval score.
     *
     * @return lambda.
     */
    public double getLambda() {
        return this.lambda;
    }

    //============================== Private ==============================//

    private static double snap(double value) {
        return Math.abs(value) <= ZERO_TOLERANCE ? 0.0 : value;
    }

    private static String edgeLabel(Graph graph, Node x, Node y) {
        Edge edge = graph.getEdge(x, y);
        if (edge == null) return "no edge";
        if (Edges.isUndirectedEdge(edge)) return x + " --- " + y;
        return edge.pointsTowards(y) ? x + " --> " + y : x + " <-- " + y;
    }

    private Node node(String name) {
        Integer index = this.indexOf.get(name);
        if (index == null) throw new IllegalArgumentException("Unknown variable: " + name);
        return this.nodes.get(index);
    }

    private int index(Node node) {
        Integer index = this.indexOf.get(node.getName());
        if (index == null) throw new IllegalArgumentException("Unknown variable: " + node);
        return index;
    }

    //============================== Public types ==============================//

    /**
     * What the truth is taken from.
     */
    public enum Reference {
        /**
         * The true DAG: the truth is a point.
         */
        TRUE_DAG,
        /**
         * The true CPDAG: the truth is the range of the effect over the CPDAG.
         */
        TRUE_CPDAG
    }

    /**
     * What the effects of the estimated graph are computed from.
     */
    public enum Source {
        /**
         * The covariance matrix implied by the true SEM IM.
         */
        TRUE_COVARIANCE,
        /**
         * The covariance matrix of the simulated data.
         */
        DATA
    }

    /**
     * The kind of effect.
     */
    public enum EffectType {
        /**
         * The total effect of X on Y.
         */
        TOTAL,
        /**
         * The direct effect of X on Y.
         */
        DIRECT
    }

    /**
     * A closed interval of effect values; a point when the two ends agree.
     *
     * @param lo the smallest value.
     * @param hi the largest value.
     */
    public record Interval(double lo, double hi) {

        /**
         * The interval holding one value.
         *
         * @param value the value.
         * @return the point interval.
         */
        public static Interval point(double value) {
            return new Interval(value, value);
        }

        /**
         * True if the two ends agree within {@link #ZERO_TOLERANCE}.
         *
         * @return true for a point.
         */
        public boolean isPoint() {
            return this.hi - this.lo <= ZERO_TOLERANCE;
        }

        /**
         * True if both ends are zero.
         *
         * @return true for the point zero.
         */
        public boolean isZero() {
            return this.lo == 0.0 && this.hi == 0.0;
        }

        /**
         * True if the interval could be computed.
         *
         * @return false if an end is not a number.
         */
        public boolean defined() {
            return !Double.isNaN(this.lo) && !Double.isNaN(this.hi);
        }

        private Interval scaled(double scale) {
            return new Interval(snap(scale * this.lo), snap(scale * this.hi));
        }

        @Override
        public String toString() {
            if (!defined()) return "n/a";
            if (isPoint()) return String.format("%.4f", this.lo);
            return String.format("[%.4f, %.4f]", this.lo, this.hi);
        }
    }

    /**
     * One row of the comparison: one ordered pair and one effect type.
     *
     * @param x             the treatment.
     * @param y             the outcome.
     * @param type          total or direct.
     * @param trueEdge      the edge between x and y in the reference graph.
     * @param estimatedEdge the edge between x and y in the estimated graph.
     * @param theta         the true value of the effect.
     * @param truth         the truth T, as the reference gives it.
     * @param estimate      the estimate E.
     * @param hausdorff     the Hausdorff distance between E and T.
     * @param under         the undercoverage of T by E.
     * @param over          the overcoverage of T by E.
     * @param covers        whether E covers theta.
     * @param intervalScore the interval score of E for theta.
     */
    public record Row(Node x, Node y, EffectType type, String trueEdge, String estimatedEdge, double theta,
                      Interval truth, Interval estimate, double hausdorff, double under, double over,
                      boolean covers, double intervalScore) {

        /**
         * True if the true value, the truth and the estimate are all exactly zero.
         *
         * @return true for an all-zero row.
         */
        public boolean allZero() {
            return this.theta == 0.0 && this.truth.isZero() && this.estimate.isZero();
        }

        /**
         * True if the truth and the estimate could both be computed.
         *
         * @return false if a regression was singular.
         */
        public boolean defined() {
            return this.truth.defined() && this.estimate.defined();
        }
    }

    /**
     * The mean, median and maximum of one statistic.
     *
     * @param mean   the mean.
     * @param median the median.
     * @param max    the maximum.
     */
    public record Stat(double mean, double median, double max) {

        private static Stat of(double[] values) {
            if (values.length == 0) return new Stat(Double.NaN, Double.NaN, Double.NaN);

            double[] sorted = values.clone();
            Arrays.sort(sorted);
            double sum = 0;
            for (double value : sorted) sum += value;
            int n = sorted.length;
            double median = n % 2 == 1 ? sorted[n / 2] : 0.5 * (sorted[n / 2 - 1] + sorted[n / 2]);
            return new Stat(sum / n, median, sorted[n - 1]);
        }
    }

    /**
     * The summary of the rows of one effect type.
     *
     * @param type          total or direct.
     * @param numRows       the number of rows summarized.
     * @param numUndefined  the number of rows left out because they could not be computed.
     * @param hausdorff     the Hausdorff distances.
     * @param under         the undercoverages.
     * @param over          the overcoverages.
     * @param intervalScore the interval scores.
     * @param shareCovering the share of rows whose estimate covers the true value.
     */
    public record Summary(EffectType type, int numRows, int numUndefined, Stat hausdorff, Stat under, Stat over,
                          Stat intervalScore, double shareCovering) {
    }

    //============================== The effects of one graph ==============================//

    /**
     * Computes the range of an effect over one graph (a DAG or PDAG) from one covariance matrix, on the raw scale.
     */
    private final class Engine {
        private final Graph graph;
        private final double[][] cov;
        private final Map<Integer, List<int[]>> allowedParentSets = new HashMap<>();
        private final Map<Integer, BitSet> possibleDescendants = new HashMap<>();
        private final Map<Integer, List<double[]>> totalRows = new HashMap<>();
        private final Map<Integer, List<double[]>> directCoefs = new HashMap<>();

        private Engine(Graph graph, double[][] cov) {
            this.graph = graph;
            this.cov = cov;
        }

        private Interval effects(EffectType type, int x, int y) {
            return type == EffectType.TOTAL ? totalEffects(x, y) : directEffects(x, y);
        }

        private Interval totalEffects(int x, int y) {
            if (!possibleDescendants(x).get(y)) return Interval.point(0.0);

            List<int[]> parentSets = allowedParentSets(x);
            List<double[]> rows = this.totalRows.computeIfAbsent(x, k -> {
                List<double[]> list = new ArrayList<>();

                for (int[] parents : parentSets) {
                    int[] regressors = new int[parents.length + 1];
                    regressors[0] = x;
                    System.arraycopy(parents, 0, regressors, 1, parents.length);
                    double[][] inverse = inverse(regressors);
                    list.add(inverse == null ? null : inverse[0]);
                }

                return list;
            });

            double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;

            for (int s = 0; s < parentSets.size(); s++) {
                int[] parents = parentSets.get(s);
                double effect;

                if (contains(parents, y)) {
                    effect = 0.0;
                } else {
                    double[] row = rows.get(s);
                    if (row == null) return new Interval(Double.NaN, Double.NaN);

                    // The coefficient of x in the regression of y on x and the parents.
                    effect = row[0] * this.cov[x][y];
                    for (int k = 0; k < parents.length; k++) effect += row[k + 1] * this.cov[parents[k]][y];
                }

                lo = Math.min(lo, effect);
                hi = Math.max(hi, effect);
            }

            return new Interval(lo, hi);
        }

        private Interval directEffects(int x, int y) {
            Edge edge = this.graph.getEdge(nodes.get(x), nodes.get(y));

            if (edge == null || (Edges.isDirectedEdge(edge) && edge.pointsTowards(nodes.get(x)))) {
                return Interval.point(0.0);
            }

            List<int[]> parentSets = allowedParentSets(y);
            List<double[]> coefs = this.directCoefs.computeIfAbsent(y, k -> {
                List<double[]> list = new ArrayList<>();

                for (int[] parents : parentSets) {
                    if (parents.length == 0) {
                        list.add(new double[0]);
                        continue;
                    }

                    double[][] inverse = inverse(parents);

                    if (inverse == null) {
                        list.add(null);
                        continue;
                    }

                    double[] b = new double[parents.length];

                    for (int i = 0; i < parents.length; i++) {
                        for (int j = 0; j < parents.length; j++) {
                            b[i] += inverse[i][j] * this.cov[parents[j]][y];
                        }
                    }

                    list.add(b);
                }

                return list;
            });

            double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;

            for (int s = 0; s < parentSets.size(); s++) {
                int[] parents = parentSets.get(s);
                int at = positionOf(parents, x);
                double effect;

                if (at == -1) {
                    effect = 0.0;
                } else {
                    double[] b = coefs.get(s);
                    if (b == null) return new Interval(Double.NaN, Double.NaN);
                    effect = b[at];
                }

                lo = Math.min(lo, effect);
                hi = Math.max(hi, effect);
            }

            return new Interval(lo, hi);
        }

        /**
         * The parents of v together with each set S of undirected neighbors of v such that orienting S into v makes
         * no new unshielded collider at v.
         */
        private List<int[]> allowedParentSets(int v) {
            return this.allowedParentSets.computeIfAbsent(v, k -> {
                Node node = nodes.get(v);
                List<Integer> parents = new ArrayList<>();
                List<Integer> neighbors = new ArrayList<>();

                for (Edge edge : this.graph.getEdges(node)) {
                    Node other = edge.getDistalNode(node);

                    if (Edges.isUndirectedEdge(edge)) {
                        neighbors.add(index(other));
                    } else if (edge.pointsTowards(node)) {
                        parents.add(index(other));
                    }
                }

                Collections.sort(parents);
                Collections.sort(neighbors);

                if (neighbors.size() > MAX_UNDIRECTED_NEIGHBORS) {
                    throw new IllegalArgumentException("Variable " + node + " has " + neighbors.size()
                                                       + " undirected neighbors; at most " + MAX_UNDIRECTED_NEIGHBORS
                                                       + " are supported.");
                }

                List<int[]> sets = new ArrayList<>();

                SUBSET:
                for (long mask = 0; mask < (1L << neighbors.size()); mask++) {
                    List<Integer> chosen = new ArrayList<>();

                    for (int i = 0; i < neighbors.size(); i++) {
                        if ((mask & (1L << i)) != 0) chosen.add(neighbors.get(i));
                    }

                    for (int i = 0; i < chosen.size(); i++) {
                        Node s = nodes.get(chosen.get(i));

                        for (int j = i + 1; j < chosen.size(); j++) {
                            if (!this.graph.isAdjacentTo(s, nodes.get(chosen.get(j)))) continue SUBSET;
                        }

                        for (int parent : parents) {
                            if (!this.graph.isAdjacentTo(s, nodes.get(parent))) continue SUBSET;
                        }
                    }

                    int[] set = new int[parents.size() + chosen.size()];
                    int at = 0;
                    for (int parent : parents) set[at++] = parent;
                    for (int c : chosen) set[at++] = c;
                    sets.add(set);
                }

                return sets;
            });
        }

        /**
         * The nodes reachable from x along edges that are undirected or point away from the node being left.
         */
        private BitSet possibleDescendants(int x) {
            return this.possibleDescendants.computeIfAbsent(x, k -> {
                BitSet reached = new BitSet(nodes.size());
                Deque<Integer> queue = new ArrayDeque<>();
                queue.add(x);
                reached.set(x);

                while (!queue.isEmpty()) {
                    Node a = nodes.get(queue.remove());

                    for (Edge edge : this.graph.getEdges(a)) {
                        Node b = edge.getDistalNode(a);
                        if (!(Edges.isUndirectedEdge(edge) || edge.pointsTowards(b))) continue;
                        int j = index(b);

                        if (!reached.get(j)) {
                            reached.set(j);
                            queue.add(j);
                        }
                    }
                }

                return reached;
            });
        }

        private double[][] inverse(int[] indices) {
            double[][] sub = new double[indices.length][indices.length];

            for (int i = 0; i < indices.length; i++) {
                for (int j = 0; j < indices.length; j++) {
                    sub[i][j] = this.cov[indices[i]][indices[j]];
                }
            }

            try {
                return new LUDecomposition(new Array2DRowRealMatrix(sub, false)).getSolver().getInverse().getData();
            } catch (SingularMatrixException e) {
                return null;
            }
        }

        private static boolean contains(int[] array, int value) {
            return positionOf(array, value) != -1;
        }

        private static int positionOf(int[] array, int value) {
            for (int i = 0; i < array.length; i++) {
                if (array[i] == value) return i;
            }

            return -1;
        }
    }
}
