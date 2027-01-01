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
///////////////////////////////////////////////////////////////////////////////

package edu.cmu.tetrad.search.test;

import edu.cmu.tetrad.data.*;
import edu.cmu.tetrad.data.missing.MissingDataSpec;
import edu.cmu.tetrad.data.missing.MissingDataUtils;
import edu.cmu.tetrad.data.missing.MissingValueSupport;
import edu.cmu.tetrad.data.missing.TestwiseCovariance;
import edu.cmu.tetrad.graph.IndependenceFact;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.RawMarginalIndependenceTest;
import edu.cmu.tetrad.search.blocks.BlockSpec;
import edu.cmu.tetrad.search.utils.Embedding;
import edu.cmu.tetrad.util.EffectiveSampleSizeSettable;
import edu.cmu.tetrad.util.TMath;
import org.apache.commons.math3.distribution.ChiSquaredDistribution;
import org.ejml.simple.SimpleMatrix;
import org.ejml.simple.SimpleSVD;

import java.util.*;

/**
 * <p>
 * Basis–function independence test using block–structured Wilks statistics.
 * This class:
 * </p>
 *
 * <ul>
 *   <li>Applies a per-variable truncated basis expansion (via {@code Embedding}) to
 *       produce an embedded dataset.</li>
 *   <li>Builds a block mapping from each <em>original</em> variable to the list of
 *       embedded columns that belong to that variable.</li>
 *   <li>Delegates conditional-independence testing to
 *       {@code IndTestBlocksWilkes}, using a {@code BlockSpec} constructed from the
 *       embedded dataset, the block mapping, and the original variable nodes.</li>
 * </ul>
 *
 * <p>
 * <strong>Subsampling support:</strong>
 * This class implements {@code RowsSettable}. Whenever {@code setRows(...)} is
 * called:
 * </p>
 *
 * <ul>
 *   <li>If {@code rows == null}, the test reverts to using the full embedded dataset.</li>
 *   <li>If a non-null list of row indices is provided, a <em>row-subsetted</em>
 *       embedded dataset is constructed, and the internal
 *       {@code IndTestBlocksWilkes} delegate is rebuilt on that subsample.</li>
 * </ul>
 *
 * <p>
 * This guarantees that:
 * </p>
 *
 * <ul>
 *   <li>The block structure remains identical across subsamples.</li>
 *   <li>All independence tests are run on the subsampled data when used inside
 *       tools such as the Markov Checker.</li>
 *   <li>Node identity is preserved (the same {@code Node} instances are passed
 *       through to the delegate).</li>
 * </ul>
 *
 * <p>
 * <strong>Contract:</strong>
 * {@code blocks.get(v)} returns the list of embedded column indices corresponding
 * exactly to original variable {@code v}, for {@code v = 0, ..., V-1}.
 * </p>
 */
public class IndTestBasisFunctionBlocks implements IndependenceTest, RawMarginalIndependenceTest,
        EffectiveSampleSizeSettable, RowsSettable {

    // ---- Source data ----
    private final DataSet dataSet;
    private final List<Node> variables;   // the block-level variables (exactly the caller's originals)

    // ---- Derived (embedded) ----
    private final List<List<Integer>> blocks;        // mapping original var -> embedded column indices
    private final int truncationLimit;
    private final DataSet embeddedDataSetFull;
    private IndTestBlocksWilkes blocksTest;          // delegate
    private int sampleSize;

    /**
     * The missing-data specification, handed to every delegate rebuild (null: the data set is complete).
     */
    private final MissingDataSpec missingSpec;
    private final int basisType;
    /**
     * If true, uninformative higher-order basis columns were pruned from the blocks at construction; remembered so
     * that marginal tests built by computePValue use the same behavior.
     */
    private final boolean adaptiveBasisSelection;
    // ---- Knobs ----
    private double alpha = 0.01;
    private int nEff;
    /**
     * The caller-requested effective sample size (-1 = default). Remembered so that it
     * survives setRows; see setEffectiveSampleSize.
     */
    private int userNEff = -1;

    /**
     * Under EM_COVARIANCE, the effective sample size the spec's mode implies for the raw data (-1 for FULL_N), used
     * when the caller has not set one. Computed on the raw variables, not the embedding; see the constructor.
     */
    private final int emNEff;

    // Optional row subset (null = use all rows)
    private List<Integer> rows;
    /**
     * True if the covariance of the embedded columns is estimated (EM or pairwise) instead of rows being deleted.
     */
    private final boolean emCovariance;
    /**
     * True if only cross-moments that involve a raw variable are tested. See {@link #setDoOneEquationOnly(boolean)}.
     */
    private boolean doOneEquationOnly = false;
    /**
     * The embedded data as a row-major array, built when the one-equation test first needs it.
     */
    private volatile double[][] embeddedMatrix;
    /**
     * The estimated correlation matrix of the embedded columns for the current rows, built when the one-equation
     * test first needs it under an estimated-covariance missing-data policy.
     */
    private volatile SimpleMatrix estimatedCorrelation;
    /**
     * P-values of the one-equation test, by fact.
     */
    private final Map<IndependenceFact, Double> oneEquationPValues = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Constructs an instance of IndTestBasisFunctionBlocks. This class is designed to perform independence
     * tests based on basis function transformations of the provided dataset, using specified degree and basis type.
     *
     * @param dataSet the input dataset, which provides the raw data to be analyzed. Cannot be null.
     * @param truncationLimit the degree of the basis function transformation. Must be a non-negative integer.
     * @param basisType the type of basis functions to use for transformations (e.g., polynomial, Fourier, etc.).
     *                  This value determines the embedding style and configuration specifics.
     * @throws IllegalArgumentException if the raw dataset is null or if the degree is negative.
     */
    public IndTestBasisFunctionBlocks(DataSet dataSet, int truncationLimit, int basisType) {
        this(dataSet, truncationLimit, basisType, false);
    }

    /**
     * Constructs an instance of IndTestBasisFunctionBlocks, optionally with adaptive basis selection.
     *
     * @param dataSet                the input dataset, which provides the raw data to be analyzed. Cannot be null.
     * @param truncationLimit        the degree of the basis function transformation. Must be a non-negative integer.
     * @param basisType              the type of basis functions to use for transformations.
     * @param adaptiveBasisSelection if true, basis columns beyond the linear term that fail a BIC-crossing screen
     *                               against every other variable's embedded block are dropped from the blocks before
     *                               testing, so that the effective truncation is chosen by the data and the test's
     *                               behavior converges as the truncation limit is raised past the data-supported
     *                               order. The screen is computed once, from the full-sample embedded correlation
     *                               matrix, and the same pruned blocks are used for every test and every row subset
     *                               (so bootstrap subsamples share one fixed block structure). Wilks degrees of
     *                               freedom shrink accordingly.
     * @throws IllegalArgumentException if the raw dataset is null or if the degree is negative.
     * @see Embedding#pruneUninformativeBasisColumns(DataSet, Map, edu.cmu.tetrad.data.ICovarianceMatrix)
     */
    public IndTestBasisFunctionBlocks(DataSet dataSet, int truncationLimit, int basisType,
                                      boolean adaptiveBasisSelection) {
        this(dataSet, truncationLimit, basisType, adaptiveBasisSelection, null);
    }

    /**
     * As the four-argument constructor, with an explicit missing-data specification. On a data set with missing
     * values the supported policies are LISTWISE, TESTWISE and EM_COVARIANCE. In both of the last two the embedding
     * carries NaN in every derived column of a variable wherever that variable is missing, and the adaptive screen
     * (if any) uses pairwise-deletion correlations. Under TESTWISE the delegate blocks test computes each test's
     * correlation matrix over the rows complete on the columns it uses. Under EM_COVARIANCE it estimates one
     * correlation matrix of the embedded columns by EM, under a jointly Gaussian working model, and the spec's
     * effective-sample-size mode sets the sample size unless the caller sets one. As for the basis-function BIC
     * score, this working model ignores the exact relations among a continuous variable's basis columns (the
     * quadratic column is the square of the linear one), so the EM path is offered for comparison, not as the
     * default. A null spec on missing data throws.
     *
     * @param dataSet                the input dataset.
     * @param truncationLimit        the degree of the basis function transformation.
     * @param basisType              the type of basis functions.
     * @param adaptiveBasisSelection see the four-argument constructor.
     * @param spec                   the missing-data specification, or null.
     */
    public IndTestBasisFunctionBlocks(DataSet dataSet, int truncationLimit, int basisType,
                                      boolean adaptiveBasisSelection, MissingDataSpec spec) {
        if (dataSet == null) throw new IllegalArgumentException("raw == null");
        if (truncationLimit < 0) throw new IllegalArgumentException("degree must be >= 0");

        // Decided before the deletion gate, which rejects EM_COVARIANCE: under EM no rows are deleted, and the
        // delegate estimates the covariance of the embedded columns.
        boolean emCovariance = spec != null && spec.getPolicy().estimatesCovariance()
                               && dataSet.existsMissingValue();

        // On the raw variables: MIN_PAIRWISE is the same before and after embedding, but MEAN_PAIRWISE is not,
        // since averaging over embedded columns would weight each variable by the width of its block.
        this.emNEff = emCovariance ? MissingDataUtils.effectiveSampleSize(dataSet, spec) : -1;

        if (!emCovariance) {
            dataSet = MissingDataUtils.resolveDeletionPolicy(dataSet, spec, "IndTestBasisFunctionBlocks");
        }
        this.missingSpec = spec;
        this.emCovariance = emCovariance;
        this.dataSet = dataSet;
        this.truncationLimit = truncationLimit;
        this.basisType = basisType;
        this.adaptiveBasisSelection = adaptiveBasisSelection;
        // Keep the exact Node instances from the caller's dataset
        this.variables = new ArrayList<>(dataSet.getVariables());

        Embedding.EmbeddedData embeddedData = Objects.requireNonNull(
                Embedding.getEmbeddedData(dataSet, truncationLimit, basisType, 1),
                "Embedding.getEmbeddedData returned null");

        // Column embedding: which embedded columns correspond to each original variable

        // Keep the full embedded DataSet so we can subset rows later
        this.embeddedDataSetFull = embeddedData.embeddedData();

        // With adaptive basis selection, prune uninformative higher-order basis columns once, on the full sample.
        // The pruned map is used to build the blocks below and persists across setRows rebuilds, so the block
        // structure is identical across subsamples (as required by the class contract).
        Map<Integer, List<Integer>> embeddingMap = adaptiveBasisSelection
                ? Embedding.pruneUninformativeBasisColumns(dataSet, embeddedData.embedding(),
                this.embeddedDataSetFull.existsMissingValue()
                        ? new CorrelationMatrix(new TestwiseCovariance(this.embeddedDataSetFull.getDoubleData())
                        .pairwiseCovarianceMatrix(this.embeddedDataSetFull.getVariables()))
                        : new CorrelationMatrix(this.embeddedDataSetFull))
                : embeddedData.embedding();

        // blocks: one per ORIGINAL variable, in the same order
        this.blocks = new ArrayList<>(dataSet.getNumColumns());
        for (int i = 0; i < dataSet.getNumColumns(); i++) {
            this.blocks.add(embeddingMap.get(i));
        }

        // Default: all rows
        this.rows = null;
        this.sampleSize = dataSet.getNumRows();

        // Delegate CI testing to IndTestBlocks over the full embedded data
        this.blocksTest = new IndTestBlocksWilkes(
                new BlockSpec(this.embeddedDataSetFull, this.blocks, this.variables), this.missingSpec);
        applyEffectiveSampleSize();
    }

    // ====== IndependenceTest API ======

    private static DataSet twoColumnDataSet(String nameX, double[] x,
                                            String nameY, double[] y) {
        int n = x.length;
        double[][] m = new double[n][2];
        for (int i = 0; i < n; i++) {
            m[i][0] = x[i];
            m[i][1] = y[i];
        }
        List<Node> vars = new ArrayList<>(2);
        vars.add(new ContinuousVariable(nameX));
        vars.add(new ContinuousVariable(nameY));

        DoubleDataBox dataBox = new DoubleDataBox(m);

        return new BoxDataSet(dataBox, vars);
    }

    /**
     * Checks for statistical independence between two given variables (nodes), conditioned on a set of other
     * variables.
     *
     * @param x the first variable (node) to test for independence
     * @param y the second variable (node) to test for independence
     * @param z the set of conditioning variables (nodes) for the independence test
     * @return an IndependenceResult containing details about the test result, including whether the variables are
     * independent, the p-value, and the significance level used
     */
    @Override
    public IndependenceResult checkIndependence(Node x, Node y, Set<Node> z) {
//        if (DiscreteIndependenceUtils.isAllDiscrete(x, y, new HashSet<>(z))) {
//            return DiscreteIndependenceUtils.conditionalChiSquare(
//                    (DataSet) getData(), variables, null,
//                    x, y, new ArrayList<>(z),
//                    new IndependenceFact(x, y, z),
//                    alpha);
//        }

        // Delegate to the block test to get the p-value, then apply this class's alpha.
        double p;

        if (this.doOneEquationOnly) {
            p = oneEquationPValue(x, y, z);
        } else {
            IndependenceResult r = this.blocksTest.checkIndependence(x, y, z);
            p = r.getPValue();
        }

        boolean indep = p > alpha;
        return new IndependenceResult(new IndependenceFact(x, y, z), indep, p, alpha - p);
    }

    /**
     * Retrieves the list of nodes (variables) associated with this instance. The nodes returned are exactly the ones
     * used internally by the delegate, ensuring identity consistency and preventing "unknown node" issues.
     *
     * @return a list of nodes representing the variables
     */
    @Override
    public List<Node> getVariables() {
        // Return exactly the variables the delegate was constructed with
        return new ArrayList<>(variables);
    }

    /**
     * Retrieves the original dataset represented by this instance.
     *
     * @return the underlying data as a {@link DataModel} object
     */
    @Override
    public DataModel getData() {
        return dataSet;
    }

    /**
     * Indicates whether this instance is operating in verbose mode. Verbose mode allows for detailed output or logging
     * to assist in debugging or monitoring execution.
     *
     * @return true if verbose mode is enabled; false otherwise
     */
    @Override
    public boolean isVerbose() {
        return this.blocksTest.isVerbose();
    }

    /**
     * Sets the verbosity mode for this instance. Enabling verbosity allows for more detailed output or logging during
     * execution.
     *
     * @param verbose true to enable verbose output, false to disable it
     */
    @Override
    public void setVerbose(boolean verbose) {
        this.blocksTest.setVerbose(verbose);
    }

    @Override
    public double computePValue(double[] x, double[] y) throws InterruptedException {
        if (x == null || y == null) return 1.0;
        int n = x.length;
        if (y.length != n || n < 3) return 1.0;

        // Build a tiny 2-column dataset for BFIT
        DataSet ds = twoColumnDataSet("X", x, "Y", y);

        // Build the BFIT test bound to this dataset
        IndTestBasisFunctionBlocks test = new IndTestBasisFunctionBlocks(ds, truncationLimit, basisType, adaptiveBasisSelection);

        // Resolve nodes and run the marginal test
        Node X = ds.getVariable("X");
        Node Y = ds.getVariable("Y");

        IndependenceResult r = test.checkIndependence(X, Y, Collections.emptySet());
        double p = (r != null) ? r.getPValue() : 1.0;

        // Clamp for numeric robustness
        if (!Double.isFinite(p)) return 1.0;
        return TMath.max(0.0, TMath.min(p, 1.0));
    }

    // --- helper: build a 2-column continuous DataSet (rows = samples) ---

    /**
     * Default multivariate fallback: run BFIT on each column of Y and combine with Fisher. If you later add a true
     * multivariate BFIT, override this to call it directly.
     */
    @Override
    public double computePValue(double[] x, double[][] Y) throws InterruptedException {
        if (Y == null || Y.length == 0) return 1.0;
        final int n = x.length;
        if (Y.length != n) return 1.0;

        double stat = 0.0;
        int k = 0;

        int m = Y[0].length;
        for (int j = 0; j < m; j++) {
            double[] yj = new double[n];
            for (int i = 0; i < n; i++) yj[i] = Y[i][j];
            double pj = computePValue(x, yj);
            if (Double.isNaN(pj)) continue;
            double pc = TMath.max(pj, 1e-300); // avoid log(0)
            stat += -2.0 * TMath.log(pc);
            k++;
        }
        if (k == 0) return 1.0;

        int df = 2 * k;
        // Chi-square upper tail CDF (use Apache Commons if on classpath)
        org.apache.commons.math3.distribution.ChiSquaredDistribution chi2 =
                new org.apache.commons.math3.distribution.ChiSquaredDistribution(df);
        double cdf = chi2.cumulativeProbability(stat);
        double p = 1.0 - cdf;
        if (!Double.isFinite(p)) return 1.0;
        if (p < 0.0) return 0.0;
        return TMath.min(p, 1.0);
    }

    /**
     * Retrieves the alpha value currently set for this instance. The alpha value is typically used as a threshold or
     * parameter in statistical tests or computations.
     *
     * @return the alpha value, which is a double strictly between 0 and 1
     */
    public double getAlpha() {
        return alpha;
    }

    /**
     * Sets the alpha value used as a threshold or parameter for statistical tests or computations. The alpha value must
     * be within the range (0, 1), exclusive.
     *
     * @param alpha the desired alpha value, strictly between 0 and 1
     * @throws IllegalArgumentException if alpha is less than or equal to 0 or greater than or equal to 1
     */
    public void setAlpha(double alpha) {
        if (alpha <= 0 || alpha >= 1) throw new IllegalArgumentException("alpha in (0,1)");
        this.alpha = alpha;
    }

    @Override
    public List<Integer> getRows() {
        return rows;
    }

    @Override
    public void setRows(List<Integer> rows) {
        if (dataSet == null) {
            this.rows = null;
            return;
        }

        // rows == null => use all rows
        this.oneEquationPValues.clear();
        this.estimatedCorrelation = null;

        if (rows == null) {
            this.rows = null;
            this.sampleSize = dataSet.getNumRows();

            // Rebuild delegate on the full embedded data
            this.blocksTest = new IndTestBlocksWilkes(
                    new BlockSpec(this.embeddedDataSetFull, this.blocks, this.variables), this.missingSpec);
            applyEffectiveSampleSize();
            return;
        }

        // Validate row indices
        for (int i = 0; i < rows.size(); i++) {
            Integer r = rows.get(i);
            if (r == null) {
                throw new NullPointerException("Row " + i + " is null.");
            }
            if (r < 0 || r >= dataSet.getNumRows()) {
                throw new IllegalArgumentException(
                        "Row " + i + " is out of range: " + r);
            }
        }

        this.rows = new ArrayList<>(rows);
        this.sampleSize = rows.size();

        // Build an embedded DataSet with only the selected rows
        DataSet subEmbedded = subsetRows(embeddedDataSetFull, this.rows);

        // Rebuild delegate on the subsampled embedded data
        this.blocksTest = new IndTestBlocksWilkes(
                new BlockSpec(subEmbedded, this.blocks, this.variables), this.missingSpec);
        applyEffectiveSampleSize();
    }

    /**
     * Create a row-subset of the given DataSet (same variables, only selected rows).
     */
    private DataSet subsetRows(DataSet ds, List<Integer> rows) {
        int m = rows.size();
        int p = ds.getNumColumns();
        double[][] data = new double[m][p];

        for (int i = 0; i < m; i++) {
            int r = rows.get(i);
            for (int j = 0; j < p; j++) {
                data[i][j] = ds.getDouble(r, j);
            }
        }

        DoubleDataBox box = new DoubleDataBox(data);
        return new BoxDataSet(box, ds.getVariables());
    }

    /**
     * Returns true if only cross-moments that involve a raw variable are tested.
     *
     * @return true if the one-equation test is in use.
     * @see #setDoOneEquationOnly(boolean)
     */
    public boolean isDoOneEquationOnly() {
        return this.doOneEquationOnly;
    }

    /**
     * Sets whether only cross-moments that involve a raw variable are tested. The default is false.
     * <p>
     * By default the test is a Gaussian likelihood ratio test of every embedded column of X against every embedded
     * column of Y, given the embedded columns of Z. That test needs the conditional mean of each higher-order column
     * of X and of Y, given Z, to be additive in the basis of Z. It is not, in general: if X = a Z1 + b Z2 + e, then
     * the second-order column of X contains the product Z1 Z2, which no sum of functions of Z1 and of Z2 can
     * represent. So when X and Y share two or more variables in Z, their higher-order columns stay correlated given
     * Z, and the default test rejects true independence, even for linear, Gaussian data. With one variable in Z the
     * means are right for linear data, but the higher-order residuals are heteroskedastic, and the test still
     * over-rejects.
     * <p>
     * With this option the test uses only the residual cross-moments in which at least one of the two columns is a
     * raw variable: the first basis column of a continuous variable, or an indicator column of a discrete variable.
     * Under conditional independence, the cross-moment of the residuals of f(X) and g(Y) has mean zero as soon as
     * one of the two regressions on Z is correctly specified, whatever the other is, so these moments are valid
     * whenever the conditional means of the raw X and the raw Y given Z are additive in the basis of Z. The
     * statistic is the quadratic form of the mean residual products in the inverse of their empirical covariance,
     * referred to a chi-square distribution on as many degrees of freedom as there are moments, which makes the test
     * robust to heteroskedasticity. This is the two-sided counterpart of the one-equation basis function score: it
     * asks whether the basis of Y helps to predict the raw X given Z, and whether the basis of X helps to predict
     * the raw Y given Z.
     * <p>
     * Under a missing-data policy that estimates a covariance matrix, there are no complete rows from which to form
     * residual products. The covariance of the moments is then taken from the estimated covariance matrix, assuming
     * homoskedastic residuals, so the test is not robust to heteroskedasticity in that case.
     * <p>
     * What this option gives up: it has no power against dependence that changes only the variance, or other
     * higher moments, of one variable given the other. It does not make the test valid when the conditional mean of
     * X or of Y given Z has interactions among the variables in Z, or needs more basis terms than the truncation
     * limit provides.
     *
     * @param doOneEquationOnly true if only cross-moments that involve a raw variable should be tested.
     */
    public void setDoOneEquationOnly(boolean doOneEquationOnly) {
        this.doOneEquationOnly = doOneEquationOnly;
        this.oneEquationPValues.clear();
    }

    /**
     * The p-value of the one-equation test for X _||_ Y | Z.
     */
    private double oneEquationPValue(Node x, Node y, Set<Node> z) {
        IndependenceFact fact = new IndependenceFact(x, y, z);
        Double cached = this.oneEquationPValues.get(fact);
        if (cached != null) return cached;

        int xi = this.variables.indexOf(x);
        int yi = this.variables.indexOf(y);
        if (xi < 0 || yi < 0) throw new IllegalArgumentException("Unknown node(s): " + x + ", " + y);

        // Order the pair by index so that the p-value does not depend on the order of the arguments.
        if (xi > yi) {
            int t = xi;
            xi = yi;
            yi = t;
        }

        List<Integer> zVars = new ArrayList<>();
        for (Node zn : z) {
            int zi = this.variables.indexOf(zn);
            if (zi < 0) throw new IllegalArgumentException("Unknown conditioning node: " + zn);
            if (zi == xi || zi == yi) throw new IllegalArgumentException("Conditioning set contains " + zn);
            zVars.add(zi);
        }
        Collections.sort(zVars);

        int[] xCols = toArray(this.blocks.get(xi));
        int[] yCols = toArray(this.blocks.get(yi));
        List<Integer> zList = new ArrayList<>();
        for (int zi : zVars) zList.addAll(this.blocks.get(zi));
        int[] zCols = toArray(zList);

        double p;
        if (xCols.length == 0 || yCols.length == 0) {
            p = 1.0;
        } else {
            // The moments tested: (a, b) with column a of X raw or column b of Y raw.
            boolean xDiscrete = this.variables.get(xi) instanceof DiscreteVariable;
            boolean yDiscrete = this.variables.get(yi) instanceof DiscreteVariable;
            List<int[]> cells = new ArrayList<>();
            for (int a = 0; a < xCols.length; a++) {
                for (int b = 0; b < yCols.length; b++) {
                    if (xDiscrete || yDiscrete || a == 0 || b == 0) cells.add(new int[]{a, b});
                }
            }

            p = this.emCovariance ? oneEquationFromCovariance(xCols, yCols, zCols, cells)
                    : oneEquationFromRows(xCols, yCols, zCols, cells);
            if (!Double.isFinite(p)) p = 1.0;
            p = TMath.max(0.0, TMath.min(1.0, p));
        }

        if (this.oneEquationPValues.size() > 400_000) this.oneEquationPValues.clear();
        this.oneEquationPValues.put(fact, p);
        return p;
    }

    private static int[] toArray(List<Integer> list) {
        int[] a = new int[list.size()];
        for (int i = 0; i < a.length; i++) a[i] = list.get(i);
        return a;
    }

    /**
     * The heteroskedasticity-robust form: residual products over the rows that are complete for the columns used.
     */
    private double oneEquationFromRows(int[] xCols, int[] yCols, int[] zCols, List<int[]> cells) {
        double[][] data = this.embeddedMatrix;
        if (data == null) {
            data = this.embeddedDataSetFull.getDoubleData().toArray();
            this.embeddedMatrix = data;
        }

        int px = xCols.length, py = yCols.length, pz = zCols.length;
        int[] cols = new int[px + py + pz];
        System.arraycopy(xCols, 0, cols, 0, px);
        System.arraycopy(yCols, 0, cols, px, py);
        System.arraycopy(zCols, 0, cols, px + py, pz);

        // The rows to use: the current rows, less any with a missing value in a column used.
        List<Integer> current = this.rows;
        int total = current == null ? data.length : current.size();
        int[] use = new int[total];
        int m = 0;
        for (int i = 0; i < total; i++) {
            int r = current == null ? i : current.get(i);
            boolean complete = true;
            for (int c : cols) {
                if (Double.isNaN(data[r][c])) {
                    complete = false;
                    break;
                }
            }
            if (complete) use[m++] = r;
        }

        if (m < cols.length + 2) return 1.0;

        double[] mean = new double[cols.length];
        for (int i = 0; i < m; i++) {
            double[] row = data[use[i]];
            for (int c = 0; c < cols.length; c++) mean[c] += row[cols[c]];
        }
        for (int c = 0; c < cols.length; c++) mean[c] /= m;

        // Residuals of the columns of X and of Y on the columns of Z, with an intercept.
        SimpleMatrix response = new SimpleMatrix(m, px + py);
        SimpleMatrix design = new SimpleMatrix(m, pz);
        for (int i = 0; i < m; i++) {
            double[] row = data[use[i]];
            for (int c = 0; c < px + py; c++) response.set(i, c, row[cols[c]] - mean[c]);
            for (int c = 0; c < pz; c++) design.set(i, c, row[cols[px + py + c]] - mean[px + py + c]);
        }

        SimpleMatrix residuals = response;
        if (pz > 0) {
            SimpleMatrix gram = design.transpose().mult(design);
            SimpleMatrix coefficients = gram.pseudoInverse().mult(design.transpose().mult(response));
            residuals = response.minus(design.mult(coefficients));
        }

        int d = cells.size();
        double[] sum = new double[d];
        double[][] sumSq = new double[d][d];
        double[] v = new double[d];
        for (int i = 0; i < m; i++) {
            for (int c = 0; c < d; c++) {
                v[c] = residuals.get(i, cells.get(c)[0]) * residuals.get(i, px + cells.get(c)[1]);
            }
            for (int a = 0; a < d; a++) {
                sum[a] += v[a];
                for (int b = a; b < d; b++) sumSq[a][b] += v[a] * v[b];
            }
        }

        SimpleMatrix g = new SimpleMatrix(d, 1);
        SimpleMatrix V = new SimpleMatrix(d, d);
        for (int a = 0; a < d; a++) g.set(a, 0, sum[a] / m);
        for (int a = 0; a < d; a++) {
            for (int b = a; b < d; b++) {
                double value = sumSq[a][b] / m - g.get(a, 0) * g.get(b, 0);
                V.set(a, b, value);
                V.set(b, a, value);
            }
        }

        // The usual small-sample correction for a robust variance after fitting pz + 1 coefficients.
        double scale = (m - 1 - pz) * (this.nEff / (double) this.sampleSize);
        return quadraticFormPValue(g, V, scale);
    }

    /**
     * The form used when only an estimated covariance matrix is available: the covariance of the residual product
     * of columns (a, b) with that of columns (c, d) is taken to be S_xx|z(a, c) * S_yy|z(b, d).
     */
    private double oneEquationFromCovariance(int[] xCols, int[] yCols, int[] zCols, List<int[]> cells) {
        SimpleMatrix S = this.estimatedCorrelation;
        if (S == null) {
            DataSet embedded = this.rows == null ? this.embeddedDataSetFull
                    : subsetRows(this.embeddedDataSetFull, this.rows);
            S = new CorrelationMatrix(MissingDataUtils.estimateCovariance(embedded, this.missingSpec))
                    .getMatrix().getSimpleMatrix();
            this.estimatedCorrelation = S;
        }

        int pz = zCols.length;
        SimpleMatrix sxx = block(S, xCols, xCols);
        SimpleMatrix syy = block(S, yCols, yCols);
        SimpleMatrix sxy = block(S, xCols, yCols);

        if (pz > 0) {
            SimpleMatrix szzInv = block(S, zCols, zCols).pseudoInverse();
            SimpleMatrix sxz = block(S, xCols, zCols);
            SimpleMatrix syz = block(S, yCols, zCols);
            sxx = sxx.minus(sxz.mult(szzInv).mult(sxz.transpose()));
            syy = syy.minus(syz.mult(szzInv).mult(syz.transpose()));
            sxy = sxy.minus(sxz.mult(szzInv).mult(syz.transpose()));
        }

        int d = cells.size();
        SimpleMatrix g = new SimpleMatrix(d, 1);
        SimpleMatrix V = new SimpleMatrix(d, d);
        for (int i = 0; i < d; i++) {
            int[] ci = cells.get(i);
            g.set(i, 0, sxy.get(ci[0], ci[1]));
            for (int j = 0; j < d; j++) {
                int[] cj = cells.get(j);
                V.set(i, j, sxx.get(ci[0], cj[0]) * syy.get(ci[1], cj[1]));
            }
        }

        return quadraticFormPValue(g, V, this.nEff - 1 - pz);
    }

    private static SimpleMatrix block(SimpleMatrix S, int[] rows, int[] cols) {
        SimpleMatrix m = new SimpleMatrix(rows.length, cols.length);
        for (int i = 0; i < rows.length; i++) {
            for (int j = 0; j < cols.length; j++) m.set(i, j, S.get(rows[i], cols[j]));
        }
        return m;
    }

    /**
     * The upper tail probability of scale * g' V^+ g under a chi-square distribution on rank(V) degrees of freedom.
     */
    private static double quadraticFormPValue(SimpleMatrix g, SimpleMatrix V, double scale) {
        if (!(scale > 0.0)) return 1.0;
        for (int i = 0; i < V.getNumElements(); i++) {
            if (!Double.isFinite(V.get(i))) return 1.0;
        }

        SimpleSVD<SimpleMatrix> svd = V.svd();
        SimpleMatrix U = svd.getU();
        int d = V.getNumRows();
        double largest = 0.0;
        for (int i = 0; i < d; i++) largest = TMath.max(largest, svd.getSingleValue(i));
        if (!(largest > 0.0)) return 1.0;

        double stat = 0.0;
        int df = 0;
        for (int i = 0; i < d; i++) {
            double sv = svd.getSingleValue(i);
            if (sv <= 1e-10 * largest) continue;
            double proj = 0.0;
            for (int k = 0; k < d; k++) proj += U.get(k, i) * g.get(k, 0);
            stat += proj * proj / sv;
            df++;
        }

        if (df == 0) return 1.0;
        return 1.0 - new ChiSquaredDistribution(df).cumulativeProbability(scale * stat);
    }

    /**
     * Retrieves the list of blocks, where each block is represented as a list of integers. These blocks may correspond
     * to partitions or groupings derived from the data or configuration.
     *
     * @return a list of blocks, with each block being a list of integers
     */
    public List<List<Integer>> getBlocks() {
        return blocks;
    }

    @Override
    public int getEffectiveSampleSize() {
        return this.nEff;
    }

    /**
     * Sets the effective sample size. The value is remembered and survives subsequent
     * {@code setRows} calls.
     * <p>
     * Changes from the pre-2026-8 implementation: previously, {@code setRows} reset the
     * effective sample size to the row count when it rebuilt the internal delegate, so a
     * caller-set value was silently discarded by any tool that subsamples or shuffles rows --
     * in particular the Markov Checker, which calls {@code setRows} on every run (even with
     * resample fraction 1). The requested value is now stored and re-applied whenever the row
     * set changes. Under a proper row subset, the applied effective sample size is rescaled
     * proportionally: if the caller declares that the full data of N rows carry nEff
     * independent observations' worth of information, a subset of m rows is treated as
     * carrying nEff * m / N (floored at 1). Passing a negative value restores the default
     * (effective sample size = current row count).
     *
     * @param nEff the effective sample size, or a negative value for the default.
     */
    @Override
    public void setEffectiveSampleSize(int nEff) {
        this.userNEff = nEff < 0 ? -1 : nEff;
        applyEffectiveSampleSize();
    }

    /**
     * Applies the remembered effective-sample-size request to the current row set and forwards
     * the result to the delegate, which performs the actual rank and p-value computations.
     * (The delegate is null only during construction; the constructor calls this method after
     * creating the delegate.)
     */
    private void applyEffectiveSampleSize() {
        int applied;

        // A caller's value wins; failing that, under EM, the spec's effective-sample-size mode.
        int requested = this.userNEff >= 0 ? this.userNEff : this.emNEff;

        if (requested < 0) {
            applied = -1; // default: delegate uses its own row count
            this.nEff = this.sampleSize;
        } else if (this.rows == null) {
            applied = requested;
            this.nEff = applied;
        } else {
            // Proportional rescaling under a row subset; see setEffectiveSampleSize.
            int total = this.dataSet.getNumRows();
            applied = TMath.max(1, (int) TMath.round(
                    requested * (double) this.sampleSize / (double) total));
            this.nEff = applied;
        }

        if (this.blocksTest != null) {
            this.blocksTest.setEffectiveSampleSize(applied);
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * TESTWISE: constructed with {@code MissingDataSpec.testwise()}, each test uses the rows complete on the
     * embedded columns of x, y, and z.
     */
    @Override
    public MissingValueSupport getMissingValueSupport() {
        return MissingValueSupport.TESTWISE;
    }
}
