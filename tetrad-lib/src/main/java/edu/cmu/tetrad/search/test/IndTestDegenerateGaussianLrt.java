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

package edu.cmu.tetrad.search.test;

import edu.cmu.tetrad.data.*;
import edu.cmu.tetrad.data.missing.MissingDataPolicy;
import edu.cmu.tetrad.data.missing.MissingDataSpec;
import edu.cmu.tetrad.data.missing.MissingDataUtils;
import edu.cmu.tetrad.data.missing.MissingValueSupport;
import edu.cmu.tetrad.data.missing.TestwiseCovariance;
import edu.cmu.tetrad.graph.IndependenceFact;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.utils.Embedding;
import edu.cmu.tetrad.util.*;
import org.apache.commons.math3.distribution.ChiSquaredDistribution;
import org.ejml.simple.SimpleEVD;
import org.ejml.simple.SimpleMatrix;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.*;

import static java.lang.Double.NaN;

/**
 * Implements degenerate Gaussian test as a likelihood ratio test.
 * <p>
 * Reference: Andrews, B., Ramsey, J., &amp; Cooper, G. F. (2019). Learning high-dimensional DAGs with mixed data-types.
 * <p>
 * The statistic. A discrete variable with k categories is embedded as k - 1 indicator columns, a continuous one as
 * itself. For x with px columns, y with py and conditioning columns z, the statistic is the Gaussian likelihood
 * ratio n * (log det S(x | z) - log det S(x | y, z)), where S(a | b) is the residual covariance of a on b, referred
 * to chi-square with px * py degrees of freedom. This is the likelihood the Degenerate Gaussian score uses, so the
 * test and DG-BIC judge the same quantity. It is the same for (x, y) as for (y, x), and does not depend on which
 * category of a discrete variable is the one left out.
 * <p>
 * Before 2026-12-02 the statistic for x of several columns was n times the log of the ratio of the traces of the two
 * residual covariances, with py degrees of freedom. With one column for x the two forms are identical. With several,
 * the trace form was not symmetric in x and y, changed with the order of a variable's categories, gave p-values
 * that were not uniform under independence (too few small ones and too few large ones), and had less power.
 * MEASURED 2026-12-02 on simulated mixed data (Lee and Hastie model, 15 variables, half discrete with 3 to 6
 * categories, N = 1000, 40 data sets, the implied independencies of the true DAG): rejections at 0.01 for two
 * discrete variables 0.1% before and 0.9% now; edges detected at 0.01 for two discrete variables 65% before and 75%
 * now; the true DAG failed the Markov checker's uniformity tests in 26 of the 40 data sets before and 3 now.
 * <p>
 * Row-subsetting support: If RowsSettable.setRows(...) is used, the covariance matrix is recomputed over the embedded
 * data restricted to those rows, and the effective sample size defaults to the subset size (unless explicitly
 * overridden).
 *
 * @author Bryan Andrews
 * @author Joseph Ramsey refactoring 2024-12-26; RowsSettable update 2025-12-12
 * @author Claude (determinant form of the statistic, 2026-12-02)
 */
public class IndTestDegenerateGaussianLrt implements IndependenceTest, EffectiveSampleSizeSettable, RowsSettable {

    // ---- Source data ----
    private final DataSet dataSet;
    private final List<Node> variables;
    private final Map<Node, Integer> nodeHash;

    // ---- Embedded ----
    private final Map<Integer, List<Integer>> embedding;
    private final DataSet embeddedDataSetFull;   // full embedded dataset (all rows)
    // ---- Params / state ----
    private final int sampleSizeFull;
    private SimpleMatrix covarianceMatrix;       // covariance of embedded data (full or subset); null under test-wise
    private final TestwiseCovariance testwise;   // per-test covariance over complete rows; null unless test-wise
    // ---- Row subset ----
    private List<Integer> rows = null;           // null => all rows
    private int sampleSize;                      // current sample size (full or subset)
    private int nEff;
    // The spec's effective-sample-size mode, computed on the raw variables under TESTWISE, EM_COVARIANCE or
    // PAIRWISE_COVARIANCE; -1 otherwise. Used as the default when no explicit effective sample size is set.
    private final int specNEff;
    private final MissingDataSpec spec;          // non-null only under EM_COVARIANCE or PAIRWISE_COVARIANCE

    private double lambda = 0.0;
    private double alpha = 0.01;
    private double pValue = NaN;
    private boolean verbose;

    /**
     * Constructs the test using the given (mixed) data set.
     *
     * @param dataSet The data being analyzed.
     */
    public IndTestDegenerateGaussianLrt(DataSet dataSet) {
        this(dataSet, null);
    }

    /**
     * Constructs the test with an explicit missing-data specification. On a data set with missing values the
     * supported policies are LISTWISE, TESTWISE, EM_COVARIANCE and PAIRWISE_COVARIANCE. Under TESTWISE the embedding
     * carries NaN in every derived column of a variable wherever that variable is missing, and each test computes
     * the covariance of the embedded columns of x, y, and z over the rows complete on all of them, using the number
     * of such rows as the sample size of the likelihood ratio statistic (an explicit effective sample size acts as a
     * deflation factor). Under EM_COVARIANCE or PAIRWISE_COVARIANCE one covariance matrix of the embedded columns is
     * estimated from the incomplete data (see {@link MissingDataUtils#estimateCovariance}), as the degenerate
     * Gaussian score does, and every test reads it; the sample size of the statistic is then the spec's
     * effective-sample-size mode on the raw variables, unless an explicit effective sample size is set. A null spec
     * on missing data is treated as FAIL.
     *
     * @param dataSet The data being analyzed.
     * @param spec    The missing-data specification, or null.
     */
    public IndTestDegenerateGaussianLrt(DataSet dataSet, MissingDataSpec spec) {
        if (dataSet == null) throw new NullPointerException("dataSet == null");

        // Decided before the deletion gate, which rejects the covariance-estimating policies: under them no rows are
        // deleted, and the covariance of the embedded columns is estimated from the incomplete data.
        boolean emCovariance = spec != null && spec.getPolicy().estimatesCovariance()
                               && dataSet.existsMissingValue();
        boolean testwise = !emCovariance && spec != null && spec.getPolicy() == MissingDataPolicy.TESTWISE
                           && dataSet.existsMissingValue();

        // On the raw variables: MIN_PAIRWISE is the same before and after embedding, but MEAN_PAIRWISE is not,
        // since averaging over embedded columns would weight each variable by the width of its block.
        this.specNEff = (emCovariance || testwise) ? MissingDataUtils.effectiveSampleSize(dataSet, spec) : -1;
        this.spec = emCovariance ? spec : null;

        if (!emCovariance) {
            dataSet = MissingDataUtils.resolveDeletionPolicy(dataSet, spec, "IndTestDegenerateGaussianLrt");
        }

        this.dataSet = dataSet;
        this.variables = dataSet.getVariables();

        Map<Node, Integer> nodesHash = new HashMap<>();
        for (int j = 0; j < this.variables.size(); j++) nodesHash.put(this.variables.get(j), j);
        this.nodeHash = nodesHash;

        // Expand discrete columns -> indicators; continuous get truncation=1 (contract: first basis term is x).
        // basis scale = -1 => no scaling.
        Embedding.EmbeddedData embeddedData = Objects.requireNonNull(Embedding.getEmbeddedData(dataSet, 1, 1, -1), "Embedding.getEmbeddedData returned null");

        this.embedding = embeddedData.embedding();
        this.embeddedDataSetFull = embeddedData.embeddedData();

        this.sampleSizeFull = dataSet.getNumRows();
        this.sampleSize = sampleSizeFull;
        setEffectiveSampleSize(-1);

        if (emCovariance) {
            // EM_COVARIANCE or PAIRWISE_COVARIANCE: one covariance of the embedded columns, estimated from the
            // incomplete embedded data. As for DegenerateGaussianScore, the working model is the one the test
            // already assumes on complete data, carried through to the incomplete rows.
            this.testwise = null;
            this.covarianceMatrix = estimatedCovariance(this.embeddedDataSetFull);
        } else if (this.embeddedDataSetFull.existsMissingValue()) {
            // Test-wise: no single covariance matrix; each test computes its own over its complete rows.
            this.testwise = new TestwiseCovariance(this.embeddedDataSetFull.getDoubleData());
            this.covarianceMatrix = null;
        } else {
            // Default: covariance on full embedded data.
            this.testwise = null;
            this.covarianceMatrix = DataUtils.cov(this.embeddedDataSetFull.getDoubleData().getSimpleMatrix());
        }

        // Keep lambda behavior as before.
        this.setLambda(lambda);
    }

    // -------------------------------------------------------------------------
    // IndependenceTest
    // -------------------------------------------------------------------------

//    @Override
//    public IndependenceResult checkIndependence(Node x, Node y, Set<Node> z) {
//        double pValue = getPValue(x, y, z);
//        boolean independent = pValue > alpha;
//        return new IndependenceResult(new IndependenceFact(x, y, z), independent, pValue, alpha - pValue);
//    }

    @Override
    public IndependenceResult checkIndependence(Node x, Node y, Set<Node> z) {
        // If all variables are discrete, fall back to chi-square
//        if (DiscreteIndependenceUtils.isAllDiscrete(x, y, new HashSet<>(z))) {
//            return DiscreteIndependenceUtils.conditionalChiSquare(
//                    (DataSet) getData(), variables, null,
//                    x, y, z != null ? new ArrayList<>(z) : new ArrayList<>(),
//                    new IndependenceFact(x, y, z != null ? z : new HashSet<>()),
//                    alpha);
//        }

        double pValue = getPValue(x, y, z);
        boolean independent = pValue > alpha;
        return new IndependenceResult(new IndependenceFact(x, y, z), independent, pValue, alpha - pValue);
    }

    private double getPValue(Node x, Node y, Set<Node> z) {
        List<Node> zList = new ArrayList<>(z);
        zList.sort(NaturalSort.naturalComparator());

        Integer _xObj = this.nodeHash.get(x);
        Integer _yObj = this.nodeHash.get(y);
        if (_xObj == null || _yObj == null) {
            // Unknown node: be conservative.
            this.pValue = 1.0;
            return 1.0;
        }

        int _x = _xObj;
        int _y = _yObj;

        int[] _z = new int[zList.size()];
        for (int i = 0; i < zList.size(); i++) {
            Integer zi = this.nodeHash.get(zList.get(i));
            if (zi == null) {
                this.pValue = 1.0;
                return 1.0;
            }
            _z[i] = zi;
        }

        // Embedded indices for X, Y, Z.
        List<Integer> embedded_x = embedding.get(_x);
        List<Integer> embedded_y = embedding.get(_y);
        if (embedded_x == null || embedded_y == null) {
            this.pValue = 1.0;
            return 1.0;
        }

        List<Integer> embedded_z = new ArrayList<>();
        for (int value : _z) {
            List<Integer> embeddedValues = embedding.get(value);
            if (embeddedValues != null) embedded_z.addAll(embeddedValues);
        }

        int[] xIndices = embedded_x.stream().mapToInt(Integer::intValue).toArray();
        int[] yIndices = embedded_y.stream().mapToInt(Integer::intValue).toArray();
        int[] zIndices = embedded_z.stream().mapToInt(Integer::intValue).toArray();

        // Guardrails
        if (xIndices.length == 0 || yIndices.length == 0) {
            this.pValue = 1.0;
            return 1.0;
        }

        // Log determinants of the residual covariance of x, given z and given y and z.
        double logDet0;
        double logDet1;
        double n;

        if (this.testwise == null) {
            logDet0 = residualLogDet(xIndices, zIndices, this.covarianceMatrix);
            logDet1 = residualLogDet(xIndices, concatArrays(yIndices, zIndices), this.covarianceMatrix);
            n = nEff;
        } else {
            // Test-wise: covariance of all embedded columns of x, y, z over the rows complete on them (within the
            // current row subset, if any), with indices remapped into that family covariance.
            int[] all = concatArrays(concatArrays(xIndices, yIndices), zIndices);
            TestwiseCovariance.Family fam = this.testwise.family(all, this.rows);

            if (fam.n() < 3) {
                this.pValue = 1.0;
                return 1.0;
            }

            SimpleMatrix famCov = new SimpleMatrix(fam.cov().toArray());
            int[] xPos = positions(0, xIndices.length);
            int[] yPos = positions(xIndices.length, yIndices.length);
            int[] zPos = positions(xIndices.length + yIndices.length, zIndices.length);

            logDet0 = residualLogDet(xPos, zPos, famCov);
            logDet1 = residualLogDet(xPos, concatArrays(yPos, zPos), famCov);
            n = fam.n() * (nEff / (double) this.sampleSize);
        }

        // The Gaussian likelihood ratio statistic for x and y given z, in the embedded columns; see the class
        // comment. One parameter is freed for each pair of a column of x and a column of y.
        double LR_stat = n * (logDet0 - logDet1);

        int df = xIndices.length * yIndices.length;
        if (df == 0) {
            this.pValue = 1.0;
            return 1.0;
        }

        ChiSquaredDistribution chi2 = new ChiSquaredDistribution(df);
        double p = 1.0 - chi2.cumulativeProbability(LR_stat);

        // Clamp a bit for numeric weirdness
        if (!Double.isFinite(p)) p = 1.0;
        if (p < 0.0) p = 0.0;
        if (p > 1.0) p = 1.0;

        this.pValue = p;
        return p;
    }

    /**
     * Computes the variance of residuals given the indices of predictors.
     */
    /**
     * The covariance of the given (possibly incomplete) embedded data under the covariance-estimating policy.
     */
    private SimpleMatrix estimatedCovariance(DataSet embedded) {
        return MissingDataUtils.estimateCovariance(embedded, this.spec).getMatrix().getSimpleMatrix();
    }

    private static int[] positions(int start, int length) {
        int[] pos = new int[length];
        for (int i = 0; i < length; i++) pos[i] = start + i;
        return pos;
    }

    /**
     * Computes the variance of residuals given the indices of predictors, from the given covariance matrix.
     */
    /**
     * The log determinant of the residual covariance of the x columns given the predictor columns. Each eigenvalue
     * is held at a small positive floor, so that a column with no variance left (a category with no cases, or a
     * variable determined by the predictors) cannot send the logarithm to minus infinity. For one x column this is
     * the log of its residual variance.
     */
    private double residualLogDet(int[] xIndices, int[] predictorIndices, SimpleMatrix covarianceMatrix) {
        final double eps = 1e-10;

        SimpleMatrix residual = StatUtils.extractSubMatrix(covarianceMatrix, xIndices, xIndices);

        if (predictorIndices.length > 0) {
            SimpleMatrix Sigma_XP = StatUtils.extractSubMatrix(covarianceMatrix, xIndices, predictorIndices);
            SimpleMatrix Sigma_PP = StatUtils.extractSubMatrix(covarianceMatrix, predictorIndices, predictorIndices);

            // OLS estimate of X given predictors P (with chosen inverse)
            SimpleMatrix beta = (new Matrix(Sigma_PP).chooseInverse(lambda)).getData().mult(Sigma_XP.transpose());
            residual = residual.minus(Sigma_XP.mult(beta));
        }

        if (xIndices.length == 1) {
            return TMath.log(TMath.max(eps, residual.get(0, 0)));
        }

        // Symmetric by construction up to rounding; make it exactly so for the eigenvalues.
        residual = residual.plus(residual.transpose()).scale(0.5);

        SimpleEVD<SimpleMatrix> evd = residual.eig();
        double logDet = 0.0;

        for (int i = 0; i < evd.getNumberOfEigenvalues(); i++) {
            logDet += TMath.log(TMath.max(eps, evd.getEigenvalue(i).getReal()));
        }

        return logDet;
    }

    private int[] concatArrays(int[] first, int[] second) {
        int[] result = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    // -------------------------------------------------------------------------
    // RowsSettable
    // -------------------------------------------------------------------------

    /**
     * Retrieves the list of rows used for the independence test.
     *
     * @return The list of row indices, or null if all rows are used.
     */
    @Override
    public List<Integer> getRows() {
        return rows;
    }

    /**
     * Sets the rows to use for the test. Can be null to use all rows.
     *
     * @param rows The rows to use for the test. Can be null.
     */
    @Override
    public void setRows(List<Integer> rows) {
        // rows == null => use all rows
        if (rows == null) {
            this.rows = null;
            this.sampleSize = sampleSizeFull;
            setEffectiveSampleSize(-1);
            if (this.spec != null) {
                this.covarianceMatrix = estimatedCovariance(this.embeddedDataSetFull);
            } else if (this.testwise == null) {
                this.covarianceMatrix = DataUtils.cov(this.embeddedDataSetFull.getDoubleData().getSimpleMatrix());
            }
            return;
        }

        // Validate
        int n0 = dataSet.getNumRows();
        for (int i = 0; i < rows.size(); i++) {
            Integer r = rows.get(i);
            if (r == null) throw new NullPointerException("Row " + i + " is null.");
            if (r < 0 || r >= n0) throw new IllegalArgumentException("Row " + i + " out of range: " + r);
        }

        this.rows = new ArrayList<>(rows);
        this.sampleSize = this.rows.size();
        setEffectiveSampleSize(-1);

        if (this.spec != null) {
            // Re-estimate on the row subset; the subset carries the same missing cells.
            this.covarianceMatrix = estimatedCovariance(subsetRows(this.embeddedDataSetFull, this.rows));
        } else if (this.testwise == null) {
            DataSet subEmbedded = subsetRows(this.embeddedDataSetFull, this.rows);
            this.covarianceMatrix = DataUtils.cov(subEmbedded.getDoubleData().getSimpleMatrix());
        }
    }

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

    // -------------------------------------------------------------------------
    // Getters/setters + boilerplate
    // -------------------------------------------------------------------------

    /**
     * Retrieves the p-value of the independence test.
     *
     * @return The p-value of the test.
     */
    public double getPValue() {
        return this.pValue;
    }

    /**
     * Retrieves the list of variables involved in the independence test.
     *
     * @return A list of Node objects representing the variables.
     */
    @Override
    public List<Node> getVariables() {
        return new ArrayList<>(this.variables);
    }

    /**
     * Retrieves the data set used for the independence test.
     *
     * @return A copy of the data set used for the test.
     */
    @Override
    public DataSet getData() {
        return this.dataSet.copy();
    }

    /**
     * Retrieves the significance level (alpha) used for the independence test.
     *
     * @return The significance level (alpha) of the test.
     */
    public double getAlpha() {
        return this.alpha;
    }

    /**
     * Sets the significance level (alpha) for the independence test.
     *
     * @param alpha The significance level (alpha) to set. Must be between 0 and 1.
     */
    public void setAlpha(double alpha) {
        if (alpha <= 0 || alpha >= 1) throw new IllegalArgumentException("Alpha must be between 0 and 1.");
        this.alpha = alpha;
    }

    /**
     * Retrieves the verbosity setting for the independence test.
     *
     * @return True if verbose output is enabled, false otherwise.
     */
    @Override
    public boolean isVerbose() {
        return this.verbose;
    }

    /**
     * Sets the verbosity for the independence test.
     *
     * @param verbose True, if so.
     */
    @Override
    public void setVerbose(boolean verbose) {
        this.verbose = verbose;
    }

    /**
     * Sets the lambda parameter for the independence test.
     *
     * @param lambda The lambda parameter to set. Must be non-negative.
     */
    public void setLambda(double lambda) {
        this.lambda = lambda;
    }

    /**
     * Retrieves the effective sample size used for the independence test.
     *
     * @return The effective sample size, or the actual sample size if not set.
     */
    @Override
    public int getEffectiveSampleSize() {
        return this.nEff;
    }

    /**
     * Sets the effective sample size for the independence test.
     *
     * @param nEff the effective sample size. If negative, defaults to the spec's effective-sample-size mode on the
     *             raw variables (under TESTWISE, EM_COVARIANCE or PAIRWISE_COVARIANCE), rescaled proportionally
     *             under a row subset, and otherwise to the actual sample size.
     */
    @Override
    public void setEffectiveSampleSize(int nEff) {
        if (nEff >= 0) {
            this.nEff = nEff;
        } else if (this.specNEff >= 0) {
            this.nEff = this.rows == null ? this.specNEff
                    : (int) Math.round(this.specNEff * (this.sampleSize / (double) this.sampleSizeFull));
        } else {
            this.nEff = this.sampleSize;
        }
    }

    /**
     * Returns a string representation of the degenerate Gaussian likelihood ratio test.
     * The string includes the significance level (alpha) formatted to four decimal places.
     *
     * @return A string representing the test instance, including the value of alpha.
     */
    @Override
    public String toString() {
        NumberFormat nf = new DecimalFormat("0.0000");
        return "Degenerate Gaussian, alpha = " + nf.format(getAlpha());
    }

    // Not implemented in the original; keep as-is.
    @Override
    public IndependenceTest indTestSubset(List<Node> vars) {
        throw new UnsupportedOperationException("This method is not implemented.");
    }

    /**
     * {@inheritDoc}
     * <p>
     * TESTWISE: constructed with {@code MissingDataSpec.testwise()}, each test uses the rows complete on the
     * embedded columns of x, y, and z. Constructed with an EM_COVARIANCE or PAIRWISE_COVARIANCE spec, all tests read
     * one covariance estimated from the incomplete data.
     */
    @Override
    public MissingValueSupport getMissingValueSupport() {
        return MissingValueSupport.TESTWISE;
    }
}
