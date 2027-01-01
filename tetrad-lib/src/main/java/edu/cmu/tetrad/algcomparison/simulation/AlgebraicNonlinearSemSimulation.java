///////////////////////////////////////////////////////////////////////////////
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
///////////////////////////////////////////////////////////////////////////////

package edu.cmu.tetrad.algcomparison.simulation;

import edu.cmu.tetrad.algcomparison.graph.RandomGraph;
import edu.cmu.tetrad.algcomparison.graph.SingleGraph;
import edu.cmu.tetrad.calculator.expression.Expression;
import edu.cmu.tetrad.calculator.parser.ExpressionParser;
import edu.cmu.tetrad.data.*;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.LayoutUtil;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.sem.GeneralizedSemIm;
import edu.cmu.tetrad.sem.GeneralizedSemPm;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import edu.cmu.tetrad.util.TMath;

import java.io.Serial;
import java.math.BigDecimal;
import java.math.MathContext;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nonlinear additive-noise SEM whose structural functions are built from user-listed algebraic functions of one
 * variable, in the style of the nonlinear simulations common in the causal discovery literature.
 *
 * <p>For each variable X with parents P1..Pk the structural equation is</p>
 *
 * <pre>
 *     X = sqrt(1 - r) * S + sqrt(r) * E,
 *     S = standardize( sum_j w_j * standardize(g_j(P_j)) + sum_(i,j) w_ij * standardize(g_i(P_i) * h_j(P_j)) ),
 * </pre>
 *
 * <p>where each g is drawn at random from the function list (a function of x), each weight w is drawn uniformly
 * from [low, high] with a random sign, a product term is added for each pair of parents with the interaction
 * probability, E is a standardized draw from an error distribution chosen at random (per variable) from the error
 * list, and the noise fraction r is drawn uniformly per variable from [noise fraction low, noise fraction high].
 * Root variables are E alone.</p>
 *
 * <p>All centering and scaling constants are estimated once per model on a separate calibration sample and then
 * held fixed, so each run is a fixed structural model, not one rescaled by its own data. Consequences, by
 * construction (up to calibration error):</p>
 * <ul>
 *     <li>Every variable has mean 0 and variance 1, so marginal variances carry no information about causal
 *     order (no varsortability).</li>
 *     <li>The population R-squared of each variable on its parents is 1 - r, at most 1 - (noise fraction low).
 *     This is the guard against determinism.</li>
 *     <li>For any two variables, the squared correlation is at most 1 - (noise fraction low), since the later
 *     one in causal order carries an independent noise share of at least that fraction. This is the guard against
 *     near-perfect correlation.</li>
 *     <li>Each function is applied to its parent clipped to [-c, c] in standard units (c = input clip), so every
 *     signal is bounded and a variable's tails are no heavier than its own error's. Without this, functions such
 *     as x^3 compound tails down a chain until a handful of rows decide every correlation.</li>
 * </ul>
 *
 * <p>Not guarded: even functions such as x^2 make a child linearly uncorrelated with a parent whose distribution
 * is symmetric, so tests and scores that look only at correlation will miss such edges. That is a property of the
 * functions chosen, not a defect.</p>
 *
 * @author josephramsey
 * @author Claude (Anthropic)
 */
public class AlgebraicNonlinearSemSimulation implements Simulation {
    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * Size of the calibration sample used to fix centering and scaling constants.
     */
    private static final int CALIBRATION_SIZE = 20000;

    /**
     * The random graph generator.
     */
    private final RandomGraph randomGraph;

    /**
     * The data sets.
     */
    private List<DataSet> dataSets = new ArrayList<>();

    /**
     * The graphs.
     */
    private List<Graph> graphs = new ArrayList<>();

    /**
     * The generalized SEM IMs, one per run, whose equations and parameter values reproduce the simulated model, so
     * that a Generalized SEM PM or IM box can be made from this simulation.
     */
    private List<GeneralizedSemIm> ims = new ArrayList<>();

    /**
     * Constructs the simulation with the given random graph generator.
     *
     * @param graph the RandomGraph used for simulation.
     * @throws NullPointerException if graph is null.
     */
    public AlgebraicNonlinearSemSimulation(RandomGraph graph) {
        if (graph == null) throw new NullPointerException("Graph is null.");
        this.randomGraph = graph;
    }

    /**
     * Splits a list of expressions on semicolons, or on commas that are not inside parentheses, so that both
     * "Exp(1); U(-1, 1)" and "x^2, tanh(x)" work.
     *
     * @param spec the list as typed.
     * @return the trimmed, non-empty entries.
     */
    static List<String> splitList(String spec) {
        List<String> out = new ArrayList<>();
        if (spec == null) return out;
        StringBuilder cur = new StringBuilder();
        int depth = 0;
        for (char c : spec.toCharArray()) {
            if (c == '(') depth++;
            if (c == ')') depth--;
            if (c == ';' || (c == ',' && depth == 0)) {
                if (!cur.toString().isBlank()) out.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        if (!cur.toString().isBlank()) out.add(cur.toString().trim());
        return out;
    }

    private static List<Expression> parseFunctions(String spec, Map<Expression, String> text) {
        List<String> items = splitList(spec);
        if (items.isEmpty()) {
            throw new IllegalArgumentException("The list of algebraic functions is empty. Give functions of x, "
                                               + "separated by semicolons, e.g. x; tanh(x); x^2.");
        }
        List<Expression> out = new ArrayList<>();
        for (String s : items) {
            try {
                Expression e = new ExpressionParser(List.of("x"), ExpressionParser.RestrictionType.MAY_ONLY_CONTAIN)
                        .parseExpression(s);
                out.add(e);
                text.put(e, s);
            } catch (ParseException | RuntimeException e) {
                throw new IllegalArgumentException("Could not read the function \"" + s
                                                   + "\". Functions must be of the single variable x. " + e.getMessage());
            }
        }
        return out;
    }

    private static List<Expression> parseErrors(String spec, Map<Expression, String> text) {
        List<String> items = splitList(spec);
        if (items.isEmpty()) {
            throw new IllegalArgumentException("The list of error distributions is empty. Give distributions "
                                               + "separated by semicolons, e.g. Exp(1); Laplace(0, 1); U(-1, 1).");
        }
        List<Expression> out = new ArrayList<>();
        for (String s : items) {
            try {
                Expression e = new ExpressionParser(List.of(), ExpressionParser.RestrictionType.MAY_ONLY_CONTAIN)
                        .parseExpression(s);
                out.add(e);
                text.put(e, s);
            } catch (ParseException | RuntimeException e) {
                throw new IllegalArgumentException("Could not read the error distribution \"" + s
                                                   + "\". Error distributions may not mention variables. " + e.getMessage());
            }
        }
        return out;
    }

    private static double evalAt(Expression f, double x) {
        return f.evaluate(name -> x);
    }

    private static double clip(double z, double c) {
        if (c <= 0) return z;
        return z > c ? c : (z < -c ? -c : z);
    }

    private static double[] meanSd(double[] v) {
        double m = 0;
        for (double d : v) m += d;
        m /= v.length;
        double s = 0;
        for (double d : v) s += (d - m) * (d - m);
        return new double[]{m, Math.sqrt(s / (v.length - 1))};
    }

    private static double randomWeight(double low, double high) {
        double w = RandomUtil.getInstance().nextUniform(low, high);
        return RandomUtil.getInstance().nextDouble() < 0.5 ? -w : w;
    }

    /**
     * Performs post-processing on a given dataset based on the provided parameters.
     */
    private static DataSet postProcess(Parameters parameters, DataSet dataSet) {
        if (parameters.getBoolean(Params.STANDARDIZE)) {
            dataSet = DataTransforms.standardizeData(dataSet);
        }

        double variance = parameters.getDouble(Params.MEASUREMENT_VARIANCE);

        if (variance > 0) {
            for (int k = 0; k < dataSet.getNumRows(); k++) {
                for (int j = 0; j < dataSet.getNumColumns(); j++) {
                    double d = dataSet.getDouble(k, j);
                    double norm = RandomUtil.getInstance().nextGaussian(0, TMath.sqrt(variance));
                    dataSet.setDouble(k, j, d + norm);
                }
            }
        }

        if (parameters.getBoolean(Params.RANDOMIZE_COLUMNS)) {
            dataSet = DataTransforms.shuffleColumns(dataSet);
        }

        if (parameters.getDouble(Params.PROB_REMOVE_COLUMN) > 0) {
            dataSet = DataTransforms.removeRandomColumns(dataSet, parameters.getDouble(Params.PROB_REMOVE_COLUMN));
        }

        if (!parameters.getBoolean(Params.SAVE_LATENT_VARS)) {
            dataSet = DataTransforms.restrictToMeasured(dataSet);
        }

        return dataSet;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void createData(Parameters parameters, boolean newModel) {
        if (parameters.getLong(Params.SEED) != -1L) {
            RandomUtil.getInstance().setSeed(parameters.getLong(Params.SEED));
        }

        Map<Expression, String> text = new IdentityHashMap<>();
        List<Expression> functions = parseFunctions(parameters.getString(Params.ALGEBRAIC_FUNCTIONS), text);
        List<Expression> errors = parseErrors(parameters.getString(Params.ALGEBRAIC_ERRORS), text);

        double rLow = parameters.getDouble(Params.ALGEBRAIC_NOISE_FRACTION_LOW);
        double rHigh = parameters.getDouble(Params.ALGEBRAIC_NOISE_FRACTION_HIGH);
        if (!(rLow >= 0 && rLow <= rHigh && rHigh <= 1)) {
            throw new IllegalArgumentException("Noise fractions must satisfy 0 <= low <= high <= 1; got low = "
                                               + rLow + ", high = " + rHigh + ".");
        }

        double wLow = parameters.getDouble(Params.ALGEBRAIC_WEIGHT_LOW);
        double wHigh = parameters.getDouble(Params.ALGEBRAIC_WEIGHT_HIGH);
        if (!(wLow > 0 && wLow <= wHigh)) {
            throw new IllegalArgumentException("Term weights must satisfy 0 < low <= high; got low = "
                                               + wLow + ", high = " + wHigh + ".");
        }

        double interactionProb = parameters.getDouble(Params.ALGEBRAIC_INTERACTION_PROB);
        double clip = parameters.getDouble(Params.ALGEBRAIC_INPUT_CLIP);

        this.dataSets = new ArrayList<>();
        this.graphs = new ArrayList<>();
        this.ims = new ArrayList<>();

        Graph graph = this.randomGraph.createGraph(parameters);

        for (int run = 0; run < parameters.getInt(Params.NUM_RUNS); run++) {
            if (run > 0 && parameters.getBoolean(Params.DIFFERENT_GRAPHS)) {
                graph = this.randomGraph.createGraph(parameters);
            }

            List<Node> continuousVars = new ArrayList<>();

            for (Node node : graph.getNodes()) {
                ContinuousVariable var = new ContinuousVariable(node.getName());
                var.setNodeType(node.getNodeType());
                continuousVars.add(var);
            }

            Graph g = GraphUtils.replaceNodes(graph, continuousVars);
            LayoutUtil.defaultLayout(g);

            Model model = new Model(g, functions, errors, rLow, rHigh, wLow, wHigh, interactionProb, clip);
            DataSet dataSet = model.sample(parameters.getInt(Params.SAMPLE_SIZE));
            this.ims.add(model.toGeneralizedSemIm(text));
            dataSet = postProcess(parameters, dataSet);
            dataSet.setName("Run" + (run + 1));

            this.graphs.add(g);
            this.dataSets.add(dataSet);
        }
    }

    /**
     * Returns the generalized SEM IMs of the last simulation, one per run. Each writes the simulated model as
     * equations over the parents and an error term, with the fitted constants as parameters, so it simulates data
     * from the same distribution as this simulation does.
     *
     * @return the IMs; empty if no data has been simulated.
     */
    public List<GeneralizedSemIm> getIms() {
        return this.ims == null ? new ArrayList<>() : this.ims;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Graph getTrueGraph(int index) {
        return this.graphs.get(index);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getNumDataModels() {
        return this.dataSets.size();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public DataModel getDataModel(int index) {
        return this.dataSets.get(index);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public DataType getDataType() {
        return DataType.Continuous;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Algebraic nonlinear SEM simulation using " + this.randomGraph.getDescription();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getShortName() {
        return "Algebraic Nonlinear SEM Simulation";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<String> getParameters() {
        List<String> parameters = new ArrayList<>();

        if (!(this.randomGraph instanceof SingleGraph)) {
            parameters.addAll(this.randomGraph.getParameters());
        }

        parameters.add(Params.ALGEBRAIC_FUNCTIONS);
        parameters.add(Params.ALGEBRAIC_ERRORS);
        parameters.add(Params.ALGEBRAIC_INTERACTION_PROB);
        parameters.add(Params.ALGEBRAIC_INPUT_CLIP);
        parameters.add(Params.ALGEBRAIC_WEIGHT_LOW);
        parameters.add(Params.ALGEBRAIC_WEIGHT_HIGH);
        parameters.add(Params.ALGEBRAIC_NOISE_FRACTION_LOW);
        parameters.add(Params.ALGEBRAIC_NOISE_FRACTION_HIGH);
        parameters.add(Params.NUM_RUNS);
        parameters.add(Params.SAMPLE_SIZE);
        parameters.add(Params.DIFFERENT_GRAPHS);
        parameters.add(Params.MEASUREMENT_VARIANCE);
        parameters.add(Params.PROB_REMOVE_COLUMN);
        parameters.add(Params.RANDOMIZE_COLUMNS);
        parameters.add(Params.SAVE_LATENT_VARS);
        parameters.add(Params.STANDARDIZE);
        parameters.add(Params.SEED);

        return parameters;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Class<? extends RandomGraph> getRandomGraphClass() {
        return this.randomGraph.getClass();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Class<? extends Simulation> getSimulationClass() {
        return getClass();
    }

    /**
     * One term of a structural equation: a function of one parent, or a product of functions of two parents, with
     * its weight and the calibration constants that standardize it.
     */
    private record Term(int p, Expression f, int q, Expression h, double weight, double mean, double sd) {
        double raw(double[] row, double c) {
            double v = evalAt(f, clip(row[p], c));
            if (q >= 0) v *= evalAt(h, clip(row[q], c));
            return v;
        }
    }

    /**
     * The fixed structural model for one graph. Built by calibrating on a sample of {@link #CALIBRATION_SIZE},
     * node by node in causal order.
     */
    private static final class Model {
        private final List<Node> order;
        private final int[][] parents;
        private final List<List<Term>> terms = new ArrayList<>();
        private final double[] signalMean, signalSd, noiseFraction, errorMean, errorSd;
        private final Expression[] error;
        private final Graph graph;
        private final double clip;

        Model(Graph graph, List<Expression> functions, List<Expression> errors, double rLow, double rHigh,
              double wLow, double wHigh, double interactionProb, double clip) {
            this.graph = graph;
            this.clip = clip;
            this.order = graph.paths().getValidOrder(graph.getNodes(), true);
            int p = order.size();
            Map<Node, Integer> index = new HashMap<>();
            for (int i = 0; i < p; i++) index.put(order.get(i), i);

            this.parents = new int[p][];
            for (int i = 0; i < p; i++) {
                List<Node> pa = graph.getParents(order.get(i));
                parents[i] = new int[pa.size()];
                for (int k = 0; k < pa.size(); k++) parents[i][k] = index.get(pa.get(k));
            }

            signalMean = new double[p];
            signalSd = new double[p];
            noiseFraction = new double[p];
            errorMean = new double[p];
            errorSd = new double[p];
            error = new Expression[p];

            RandomUtil r = RandomUtil.getInstance();
            int n = CALIBRATION_SIZE;
            double[][] cal = new double[n][p];

            for (int i = 0; i < p; i++) {
                String name = order.get(i).getName();

                // Error distribution for this variable, standardized on the calibration sample.
                error[i] = errors.get(r.nextInt(errors.size()));
                double[] e = new double[n];
                for (int k = 0; k < n; k++) e[k] = error[i].evaluate(v -> 0.0);
                checkFinite(e, "the error distribution chosen for " + name);
                double[] ems = meanSd(e);
                if (!(ems[1] > 1e-12)) {
                    throw new IllegalArgumentException("An error distribution has zero variance; every error "
                                                       + "distribution must be random.");
                }
                errorMean[i] = ems[0];
                errorSd[i] = ems[1];

                List<Term> ts = new ArrayList<>();
                int[] pa = parents[i];

                if (pa.length > 0) {
                    for (int j : pa) {
                        Expression f = functions.get(r.nextInt(functions.size()));
                        ts.add(calibrate(new Term(j, f, -1, null, randomWeight(wLow, wHigh), 0, 1), cal, name, clip));
                    }
                    for (int a = 0; a < pa.length; a++) {
                        for (int b = a + 1; b < pa.length; b++) {
                            if (r.nextDouble() < interactionProb) {
                                Expression f = functions.get(r.nextInt(functions.size()));
                                Expression h = functions.get(r.nextInt(functions.size()));
                                ts.add(calibrate(new Term(pa[a], f, pa[b], h, randomWeight(wLow, wHigh), 0, 1),
                                        cal, name, clip));
                            }
                        }
                    }
                }

                terms.add(ts);

                double[] s = new double[n];
                if (!ts.isEmpty()) {
                    for (int k = 0; k < n; k++) s[k] = rawSignal(ts, cal[k], clip);
                    double[] sms = meanSd(s);
                    if (!(sms[1] > 1e-12)) {
                        throw new IllegalArgumentException("The equation for " + name + " is constant in its parents. "
                                                           + "Check the function list for constant functions.");
                    }
                    signalMean[i] = sms[0];
                    signalSd[i] = sms[1];
                    noiseFraction[i] = r.nextUniform(rLow, rHigh);
                } else {
                    noiseFraction[i] = 1.0;
                }

                for (int k = 0; k < n; k++) {
                    cal[k][i] = combine(i, s[k], (e[k] - errorMean[i]) / errorSd[i]);
                }
            }
        }

        private static void checkFinite(double[] v, String what) {
            for (double d : v) {
                if (!Double.isFinite(d)) {
                    throw new IllegalArgumentException("Got a value that is not finite from " + what
                                                       + ". Use functions defined for all real x (for example "
                                                       + "log(1 + x^2) rather than log(x)) and error distributions "
                                                       + "with finite variance.");
                }
            }
        }

        private static Term calibrate(Term t, double[][] cal, String name, double clip) {
            double[] v = new double[cal.length];
            for (int k = 0; k < cal.length; k++) v[k] = t.raw(cal[k], clip);
            checkFinite(v, "a function in the equation for " + name);
            double[] ms = meanSd(v);
            if (!(ms[1] > 1e-12)) {
                // A constant term carries no dependence; keep it out of the equation rather than divide by zero.
                return new Term(t.p(), t.f(), t.q(), t.h(), 0.0, ms[0], 1.0);
            }
            return new Term(t.p(), t.f(), t.q(), t.h(), t.weight(), ms[0], ms[1]);
        }

        private static double rawSignal(List<Term> ts, double[] row, double clip) {
            double s = 0;
            for (Term t : ts) s += t.weight() * (t.raw(row, clip) - t.mean()) / t.sd();
            return s;
        }

        private double combine(int i, double rawSignal, double stdError) {
            if (terms.get(i).isEmpty()) return stdError;
            double sStd = (rawSignal - signalMean[i]) / signalSd[i];
            return Math.sqrt(1.0 - noiseFraction[i]) * sStd + Math.sqrt(noiseFraction[i]) * stdError;
        }

        /**
         * Writes this model as a generalized SEM. Expanding the standardizations, each equation is
         * X = sum_t b_t * raw_t + c + k * E_X, where raw_t is the term's function (or product of functions) of
         * clipped parents and E_X has the error distribution as written in the list. The constants b, c and k
         * become parameters whose values are the calibrated ones.
         */
        GeneralizedSemIm toGeneralizedSemIm(Map<Expression, String> text) {
            GeneralizedSemPm pm = new GeneralizedSemPm(graph);
            Map<String, Double> values = new HashMap<>();
            int[] counter = {0, 0, 0};

            try {
                for (int i = 0; i < order.size(); i++) {
                    Node node = pm.getNode(order.get(i).getName());
                    Node errorNode = pm.getErrorNode(node);
                    pm.setNodeExpression(errorNode, text.get(error[i]));
                }

                for (int i = 0; i < order.size(); i++) {
                    Node node = pm.getNode(order.get(i).getName());
                    Node errorNode = pm.getErrorNode(node);
                    StringBuilder eq = new StringBuilder();
                    double k = Math.sqrt(noiseFraction[i]) / errorSd[i];
                    double c = -Math.sqrt(noiseFraction[i]) * errorMean[i] / errorSd[i];

                    if (!terms.get(i).isEmpty()) {
                        double a = Math.sqrt(1.0 - noiseFraction[i]) / signalSd[i];
                        c -= a * signalMean[i];

                        for (Term t : terms.get(i)) {
                            if (t.weight() == 0.0) continue;
                            double b = a * t.weight() / t.sd();
                            c -= b * t.mean();
                            String bName = "b" + (++counter[0]);
                            values.put(bName, b);
                            eq.append(bName).append(" * ").append(substitute(text.get(t.f()), t.p()));
                            if (t.q() >= 0) eq.append(" * ").append(substitute(text.get(t.h()), t.q()));
                            eq.append(" + ");
                        }
                    }

                    String cName = "c" + (++counter[1]);
                    String kName = "k" + (++counter[2]);
                    values.put(cName, c);
                    values.put(kName, k);
                    eq.append(cName).append(" + ").append(kName).append(" * ").append(errorNode.getName());
                    pm.setNodeExpression(node, eq.toString());
                }

                for (String param : values.keySet()) {
                    pm.setParameterExpression(param, plain(values.get(param)));
                }
            } catch (ParseException e) {
                throw new IllegalStateException("Could not write the model as a generalized SEM: " + e.getMessage(), e);
            }

            GeneralizedSemIm im = new GeneralizedSemIm(pm);
            for (String param : values.keySet()) im.setParameterValue(param, values.get(param));
            return im;
        }

        /**
         * The function's text with x replaced by the parent, clipped as in the simulation.
         */
        private String substitute(String function, int parent) {
            String name = order.get(parent).getName();
            String arg = clip > 0
                    ? "max(" + plain(-clip) + ", min(" + plain(clip) + ", " + name + "))"
                    : name;
            Matcher m = Pattern.compile("(?<![A-Za-z0-9_.])x(?![A-Za-z0-9_])").matcher(function);
            return "(" + m.replaceAll(Matcher.quoteReplacement(arg)) + ")";
        }

        private static String plain(double v) {
            return new BigDecimal(v).round(new MathContext(12)).stripTrailingZeros().toPlainString();
        }

        DataSet sample(int n) {
            int p = order.size();
            // GraphUtils.replaceNodes can leave latent nodes as GraphNodes; the data needs ContinuousVariables.
            List<Node> vars = new ArrayList<>();
            for (Node node : graph.getNodes()) {
                if (node instanceof ContinuousVariable) {
                    vars.add(node);
                } else {
                    ContinuousVariable v = new ContinuousVariable(node.getName());
                    v.setNodeType(node.getNodeType());
                    vars.add(v);
                }
            }
            DataSet data = new BoxDataSet(new VerticalDoubleDataBox(n, p), vars);
            int[] column = new int[p];
            for (int i = 0; i < p; i++) column[i] = data.getColumnIndex(data.getVariable(order.get(i).getName()));

            double[] row = new double[p];
            for (int k = 0; k < n; k++) {
                for (int i = 0; i < p; i++) {
                    double e = (error[i].evaluate(v -> 0.0) - errorMean[i]) / errorSd[i];
                    double s = terms.get(i).isEmpty() ? 0.0 : rawSignal(terms.get(i), row, clip);
                    row[i] = combine(i, s, e);
                    data.setDouble(k, column[i], row[i]);
                }
            }
            return data;
        }
    }
}
