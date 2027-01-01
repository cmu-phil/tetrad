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

package edu.cmu.tetrad.search.score;

import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.missing.MissingDataPolicy;
import edu.cmu.tetrad.data.missing.MissingDataSpec;
import edu.cmu.tetrad.data.missing.MissingValueSupport;
import edu.cmu.tetrad.data.missing.MissingDataUtils;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.utils.Embedding;
import edu.cmu.tetrad.util.EffectiveSampleSizeSettable;
import org.apache.commons.math3.distribution.ChiSquaredDistribution;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;


/**
 * =This implements the degenerate Gaussian BIC score for FGES. The degenerate Gaussian score replaces each discrete
 * variable in the data with a list of 0/1 continuous indicator columns for each of the categories but one (the last one
 * implied). This data, now all continuous, is given to the SEM BIC score and methods used to help determine conditional
 * independence for the mixed continuous/discrete case from this information. The reference is as follows:
 * <p>
 * Andrews, B., Ramsey, J., &amp; Cooper, G. F. (2019, July). Learning high-dimensional directed acyclic graphs with
 * mixed data-types. In The 2019 ACM SIGKDD Workshop on Causal Discovery (pp. 4-21). PMLR.
 * <p>
 * As for all scores in Tetrad, higher scores mean more dependence, and negative scores indicate independence.
 * <p>
 * The penalty. By default this is BIC as published: twice the log likelihood less c ln n for each parameter, c being
 * the penalty discount. An edge between a variable of px embedded columns and one of py has px * py parameters, so
 * it is added only if the likelihood ratio statistic exceeds c * px * py * ln n. Under independence that statistic
 * is chi-square with px * py degrees of freedom, so the chance of a false addition falls very fast with the number
 * of categories: at n = 1000 and c = 1 it is about 0.009 for two continuous variables and about 5e-10 for two
 * discrete variables of four categories each. Edges between discrete variables are held to much stronger evidence
 * than edges between continuous ones, and are missed more often.
 * <p>
 * With {@link #setPenaltyPerEdge(boolean)} on, the penalty is charged for each edge instead: the chi-square quantile,
 * for the edge's px * py degrees of freedom, at the level that c ln n is the quantile of for one degree of freedom.
 * Every edge is then held to the same level of evidence, and to the level of a DG-LRT test at that alpha. For two
 * variables of one column each the penalty is c ln n, exactly as before, so on all-continuous data the score is
 * unchanged. PROVED: the score remains score-equivalent, since the likelihood is that of a Gaussian model and the
 * penalty is the same whichever way an edge points. ARGUED, not proved: it remains consistent, since the penalty
 * for an edge still grows without bound with n and more slowly than n. MEASURED 2026-12-02 on simulated mixed data
 * (Lee and Hastie model, 15 variables, half discrete with 3 to 6 categories, N = 1000, 40 data sets, BOSS): at
 * c = 2, adjacency precision 0.993 and recall 0.737 per edge against 0.997 and 0.573 per parameter, and the result
 * failed the Markov checker with DG-LRT in 2 data sets against 30. Not part of the published score; off by default.
 *
 * @author Bryan Andrews
 * @version $Id: $Id
 */
public class DegenerateGaussianScore implements Score, EffectiveSampleSizeSettable {
    // The mixed variables of the original dataset.
    private final List<Node> variables;
    // The embedding map.
    private final Map<Integer, List<Integer>> embedding;
    // The SEM BIC score.
    private final SemBicScore bic;
    private final int sampleSize;
    private int nEff;
    // The penalty discount as the user set it. Under the per-edge penalty the inner BIC score is run with a penalty
    // discount of zero, giving twice the log likelihood, and the penalty is applied here.
    private double penaltyDiscount = 1.0;
    private boolean penaltyPerEdge = false;
    // Per-edge penalties by degrees of freedom, for the current penalty discount and effective sample size.
    private final Map<Integer, Double> edgePenalties = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Constructs the score using a dataset.
     *
     * @param dataSet               The dataset.
     * @param precomputeCovariances True if covariances should be precomputed.
     * @param lambda                Singularity lambda
     */
    public DegenerateGaussianScore(DataSet dataSet, boolean precomputeCovariances, double lambda) {
        this(dataSet, precomputeCovariances, lambda, null);
    }

    /**
     * Constructs the score from a dataset with an explicit missing-data specification. Supported policies on a
     * dataset with missing values are LISTWISE (complete cases only), TESTWISE and EM_COVARIANCE. Under TESTWISE
     * the embedding propagates a missing source entry to NaN in every derived column of that variable, and the
     * underlying {@link SemBicScore} then computes each family's covariance over the rows complete on that
     * family's embedded columns. Under EM_COVARIANCE the EM estimate is taken of the embedded matrix, not of the
     * raw mixed data: this score's founding assumption is already that the indicator columns may be treated as
     * jointly Gaussian for scoring, nothing downstream inspects a filled-in indicator, and the reference category
     * is dropped, so an indicator block is full rank. The caveat is that the implied category probabilities need
     * not be coherent, and the size of that looseness grows with the missingness rate. A null spec on missing data
     * is treated as FAIL, matching the behavior since the Phase 1 refactor (before which missing data silently
     * produced statistically undefined scores).
     * <p>
     * Do not use TESTWISE with a score search (BOSS, GRaSP, SP, FGES). Under TESTWISE two parent sets of one
     * child are fit on different rows whenever they differ in a variable with missing values, and the difference
     * of their scores then carries the sampling difference between the two row sets, which is of order root n
     * where the BIC penalty is of order log n. MEASURED 2026-12-03 on the chain a --&gt; b --&gt; c --&gt; d with d
     * binary and 10 percent of b missing completely at random, BOSS with BES, penalty discount 1, 100 data sets at
     * each sample size: a false edge in 38, 29, 40 and 50 of 100 at n = 1,000, 3,000, 10,000 and 30,000 under
     * TESTWISE, against 8, 2, 2 and 0 under PAIRWISE_COVARIANCE. The effective-sample-size mode does not cure it:
     * 33, 29, 39 and 49 with MIN_PAIRWISE. ARGUED, not proved: the rate tends to one half per affected comparison
     * as n grows. The October 2026 missing-value studies found the same for SEM BIC with BOSS, FGES and GRaSP.
     * Use PAIRWISE_COVARIANCE or EM_COVARIANCE for such searches. TESTWISE remains sound for a decision made on
     * one set of rows, as in an independence test.
     *
     * @param dataSet               The dataset.
     * @param precomputeCovariances True if covariances should be precomputed.
     * @param lambda                Singularity lambda
     * @param spec                  The missing-data specification, or null (equivalent to FAIL on missing data).
     * @throws IllegalArgumentException      If the dataset has missing values and the policy is FAIL.
     * @throws UnsupportedOperationException If the policy is MULTIPLE_IMPUTATION (handled by a search wrapper, not
     *                                       by a single score; see Phase 3).
     */
    public DegenerateGaussianScore(DataSet dataSet, boolean precomputeCovariances, double lambda,
                                   MissingDataSpec spec) {
        if (dataSet == null) {
            throw new NullPointerException();
        }

        boolean testwise = false;
        boolean emCovariance = false;

        // Held before any deletion or embedding: the effective sample size is a fact about the raw variables.
        // Computing it after embedding would be wrong for MEAN_PAIRWISE, which averages over pairs and so would
        // weight each variable by the width of its embedding block -- a five-category discrete variable counting
        // twenty-five times a continuous one. MIN_PAIRWISE is invariant under embedding, since a missing source
        // entry becomes NaN in every derived column of that variable, so the minimum over embedded pairs equals
        // the minimum over variable pairs; but it costs nothing to compute both on the raw data.
        DataSet rawData = dataSet;

        if (dataSet.existsMissingValue()) {
            MissingDataPolicy policy = spec == null ? MissingDataPolicy.FAIL : spec.getPolicy();

            switch (policy) {
                case LISTWISE -> dataSet = MissingDataUtils.listwiseDelete(dataSet);
                case TESTWISE -> testwise = true;
                case EM_COVARIANCE, PAIRWISE_COVARIANCE -> emCovariance = true;
                case MULTIPLE_IMPUTATION -> throw new UnsupportedOperationException(
                        "DegenerateGaussianScore: MULTIPLE_IMPUTATION is handled by a search wrapper over imputed "
                                + "datasets, not by a single score.");
                default -> throw new IllegalArgumentException(
                        "DegenerateGaussianScore: The dataset contains missing values and the missing-data policy "
                                + "is " + policy + ". This score supports LISTWISE, TESTWISE, EM_COVARIANCE and PAIRWISE_COVARIANCE on "
                                + "missing data. " + MissingDataUtils.briefSummary(dataSet));
            }
        }

        this.variables = dataSet.getVariables();
        this.sampleSize = dataSet.getNumRows();

        // Expand the discrete columns to give indicators for each category. For the continuous variables, we
        // wet the truncation limit to 1, on the contrqact that the first polynomial for any basis will be just
        // x itself. These are asssumed to be Gaussian for this test. Basis scale -1 will do no scaling.
        Embedding.EmbeddedData embeddedData = Embedding.getEmbeddedData(
                dataSet, 1, 1, -1);
        DataSet convertedData = embeddedData.embeddedData();
        this.embedding = embeddedData.embedding();

        // Under TESTWISE the embedded data carries NaN wherever the source was missing, and SemBicScore's own
        // test-wise path takes over; the explicit spec avoids its legacy-default warning.
        //
        // Under EM_COVARIANCE the EM estimate is taken of the *embedded* matrix, which is the right place for it:
        // this score's founding assumption is already that the indicator columns may be treated as jointly
        // Gaussian for scoring, and EM under that same working model is not an additional assumption but the
        // existing one carried through to incomplete data. Nothing downstream ever inspects a filled-in
        // indicator -- EM yields sufficient statistics and this score consumes only a covariance -- and what EM
        // accumulates for an indicator column is E[1{V = c} | observed], a conditional category probability. The
        // embedding drops a reference category, so an indicator block is full rank and the estimate is not
        // degenerate by construction.
        //
        // The honest caveat: under a Gaussian conditional those expectations can fall outside [0, 1], so the
        // implied category probabilities need not be coherent. That is the same approximation the score already
        // makes on complete data, but here it also applies to the filled-in portion, so its size grows with the
        // missingness rate rather than staying fixed. Compare against TESTWISE on real data rather than assuming
        // either dominates.
        if (emCovariance) {
            // EM_COVARIANCE or PAIRWISE_COVARIANCE; see MissingDataUtils.estimateCovariance.
            edu.cmu.tetrad.data.ICovarianceMatrix estimated = MissingDataUtils.estimateCovariance(convertedData, spec);
            this.bic = new SemBicScore(estimated);
        } else if (testwise) {
            this.bic = new SemBicScore(convertedData, precomputeCovariances, MissingDataSpec.testwise());
        } else {
            this.bic = new SemBicScore(convertedData, precomputeCovariances);
        }
        this.bic.setEffectiveSampleSize(this.nEff);
        this.bic.setLambda(lambda);
        this.bic.setStructurePrior(0);
        this.penaltyDiscount = this.bic.getPenaltyDiscount();

        // Under test-wise deletion the penalty already scales with each family's own row count, but the
        // likelihood term is multiplied by nEff, which defaults to the full row count. An ESS mode other than
        // FULL_N discounts the likelihood. That does not remove the false edges test-wise deletion gives in a
        // score search, which come from comparing fits on different rows and not from the sample size
        // credited; see the constructor's comment for the measurement. Not applied under LISTWISE,
        // which has already reduced the data to complete cases, whose row count is the honest sample size for
        // every family.
        setEffectiveSampleSize(testwise || emCovariance
                ? MissingDataUtils.effectiveSampleSize(rawData, spec) : -1);
    }

    /**
     * Calculates the sample likelihood and BIC score for i given its parents in a simple SEM model.
     *
     * @param i       The child indes.
     * @param parents The indices of the parents.
     * @return a double
     */
    public double localScore(int i, int... parents) {
        double score = 0;

        List<Integer> A = new ArrayList<>(this.embedding.get(i));
        List<Integer> B = new ArrayList<>();
        for (int i_ : parents) {
            B.addAll(this.embedding.get(i_));
        }

        for (Integer i_ : A) {
            int[] parents_ = new int[B.size()];
            for (int i__ = 0; i__ < B.size(); i__++) {
                parents_[i__] = B.get(i__);
            }
            score += this.bic.localScore(i_, parents_);
            B.add(i_);
        }

        if (this.penaltyPerEdge) {
            int width = A.size();
            for (int parent : parents) {
                score -= edgePenalty(width * this.embedding.get(parent).size());
            }
        }

        return score;
    }

    /**
     * The penalty for an edge of the given degrees of freedom under the per-edge penalty: the chi-square quantile at
     * the level that c ln n is the quantile of for one degree of freedom, n being the effective sample size. For one
     * degree of freedom it is c ln n itself.
     */
    private double edgePenalty(int df) {
        return this.edgePenalties.computeIfAbsent(df, d -> {
            double threshold = this.penaltyDiscount * Math.log(this.nEff);
            if (d == 1 || !(threshold > 0.0)) return Math.max(0.0, threshold) * d;

            double level = 1.0 - new ChiSquaredDistribution(1).cumulativeProbability(threshold);

            // Far enough out that the level is not representable, the quantile is not either; fall back to the
            // per-parameter penalty, which is what it tends to from below.
            if (!(level > 1e-300)) return threshold * d;

            double quantile = new ChiSquaredDistribution(d).inverseCumulativeProbability(1.0 - level);
            return Double.isFinite(quantile) ? Math.min(quantile, threshold * d) : threshold * d;
        });
    }

    /**
     * Calculates localScore(y | z, x) - localScore(z).
     *
     * @param x A node.
     * @param y TAhe node.
     * @param z A set of nodes.
     * @return The score difference.
     */
    public double localScoreDiff(int x, int y, int[] z) {
        return localScore(y, append(z, x)) - localScore(y, z);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Returns the list of variables.
     */
    @Override
    public List<Node> getVariables() {
        return this.variables;
    }

    /**
     * {@inheritDoc}
     * <p>
     * True if an edge with the given bump is an effect edge.
     */
    @Override
    public boolean isEffectEdge(double bump) {
        return this.bic.isEffectEdge(bump);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Returns the sample sizE.
     */
    @Override
    public int getSampleSize() {
        return this.bic.getSampleSize();
    }

    /**
     * {@inheritDoc}
     * <p>
     * Returns the max degree.
     */
    @Override
    public int getMaxDegree() {
        return this.bic.getMaxDegree();
    }

    /**
     * {@inheritDoc}
     * <p>
     * Returns a string for this object.
     */
    @Override
    public String toString() {
        NumberFormat nf = new DecimalFormat("0.00");
        return "Degenerate Gaussian Score Penalty " + nf.format(this.penaltyDiscount)
               + (this.penaltyPerEdge ? " per edge" : "");
    }

    /**
     * Returns the penalty discount.
     *
     * @return The penalty discount.
     */
    public double getPenaltyDiscount() {
        return this.penaltyDiscount;
    }

    /**
     * Sets the penalty discount.
     *
     * @param penaltyDiscount The penalty discount.
     */
    public void setPenaltyDiscount(double penaltyDiscount) {
        this.penaltyDiscount = penaltyDiscount;
        applyPenalty();
    }

    /**
     * Reports whether the penalty is charged per edge; see the class comment.
     *
     * @return True if the penalty is charged per edge, false if per parameter (BIC, the default).
     */
    public boolean isPenaltyPerEdge() {
        return this.penaltyPerEdge;
    }

    /**
     * Sets whether the penalty is charged per edge, at one level of evidence for every edge, instead of per
     * parameter; see the class comment. Default false, which is BIC as published.
     *
     * @param penaltyPerEdge True for the per-edge penalty.
     */
    public void setPenaltyPerEdge(boolean penaltyPerEdge) {
        this.penaltyPerEdge = penaltyPerEdge;
        applyPenalty();
    }

    private void applyPenalty() {
        this.bic.setPenaltyDiscount(this.penaltyPerEdge ? 0.0 : this.penaltyDiscount);
        this.edgePenalties.clear();
    }

    @Override
    public int getEffectiveSampleSize() {
        return nEff;
    }

    @Override
    public void setEffectiveSampleSize(int nEff) {
        this.nEff = nEff < 0 ? this.sampleSize : nEff;
        if (bic == null) {
            throw new IllegalStateException("bic is null");
        }
        this.bic.setEffectiveSampleSize(this.nEff);
        this.edgePenalties.clear();
    }

    /**
     * {@inheritDoc}
     * <p>
     * TESTWISE: the embedding propagates missing source entries to every derived column, and the underlying
     * SemBicScore then computes each family's statistics over the rows complete on that family.
     */
    @Override
    public MissingValueSupport getMissingValueSupport() {
        return MissingValueSupport.TESTWISE;
    }
}
