/// ////////////////////////////////////////////////////////////////////////////
// For information as to what this class does, see the Javadoc, below.       //
//                                                                           //
// Copyright (C) 2026 by Joseph Ramsey, Peter Spirtes, Clark Glymour,        //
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

import edu.cmu.tetrad.annotation.Experimental;
import edu.cmu.tetrad.data.ICovarianceMatrix;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.search.utils.TeyssierScorer;
import edu.cmu.tetrad.util.MillisecondTimes;
import edu.cmu.tetrad.util.TetradLogger;

import java.util.*;

/**
 * LV-SP: a latent-variable search with no independence test from data, in two passes over every order of the
 * variables. The design is Bryan Andrews's. It is the exhaustive counterpart of {@link LvGrasp}, as SP is of
 * GRaSP, and is limited to {@value #MAX_VARIABLES} variables.
 *
 * <p><b>Pass one</b> scores the DAG of every order and keeps the orders whose DAG has the best score: from an
 * oracle, the fewest edges.</p>
 *
 * <p><b>Pass two</b> projects each of those orders to a MAG, as {@link LvGrasp} does, and keeps the MAG with the
 * best score. Its PAG is returned.</p>
 *
 * <p><b>What is established.</b> From an independence oracle, with no background knowledge, stages that are not
 * greedy and no cap reached, the PAG returned is the true PAG. Nothing beyond the Markov and faithfulness
 * assumptions is needed, because the orders with the sparsest DAGs are found by trying every order. The argument
 * is in the project notes. All of it is machine-checked in Lean up to three cited results, the step that joins
 * its parts included: library {@code Search}, theorem {@code search_correct_cuts}. Lean's conclusion is that the
 * MAG kept is in the true class; the conversion of that MAG to a PAG is not covered. Nor does Lean check that
 * this code is the procedure the theorem is about; the two were compared by reading. With greedy stages nothing
 * is proved. From data nothing is proved.</p>
 *
 * <p>Background knowledge leaves out the orders that go against it, is kept by every deletion of a stage, and is
 * used in the conversion to a PAG. With no knowledge none of that does anything.</p>
 *
 * @author Claude
 * @see LvGrasp
 * @see BossMagDescent
 */
@Experimental
public final class LvSp implements IGraphSearch {

    /**
     * The most variables the search takes. Every order is tried, and nine variables have 362,880.
     */
    public static final int MAX_VARIABLES = 9;

    private final LvProjector projector;
    private boolean greedyStage = false;
    private int maxGraphsPerStage = 100000;
    private boolean skipRepeatedDags = true;
    private boolean stageCache = true;
    private Knowledge knowledge = new Knowledge();
    private boolean verbose = false;

    private List<Node> bestOrder = new ArrayList<>();
    private Graph finalMag;
    private double finalScore = Double.NaN;
    private long ordersScored;
    private long sparsestOrders;
    private long dagsProjected;
    private int stagesCapped;
    private long millis;

    /**
     * Constructs the search for a score. DAGs are scored by the score, and MAGs by the imset MAG score built
     * from it.
     *
     * @param score a decomposable score over the variables to search.
     */
    public LvSp(Score score) {
        this.projector = new LvProjector(score);
    }

    /**
     * Constructs the search for a covariance matrix, with the exact Gaussian MAG BIC. DAGs are scored by the
     * linear Gaussian BIC at the same penalty discount.
     *
     * @param cov             the covariance matrix, with its sample size.
     * @param penaltyDiscount the penalty discount of both scores.
     */
    public LvSp(ICovarianceMatrix cov, double penaltyDiscount) {
        this.projector = new LvProjector(cov, penaltyDiscount);
    }

    /**
     * Constructs the search for an oracle: no data, every decision made by m-separation in a true graph.
     *
     * @param trueGraph the truth: a DAG, which may have latent variables, or a MAG over measured variables.
     */
    public LvSp(Graph trueGraph) {
        this.projector = new LvProjector(trueGraph);
    }

    /**
     * Runs the search.
     *
     * @return the PAG of the best MAG found.
     * @throws InterruptedException     if the search is interrupted.
     * @throws IllegalArgumentException if there are more than {@value #MAX_VARIABLES} variables.
     */
    @Override
    public Graph search() throws InterruptedException {
        List<Node> variables = this.projector.variables();
        int n = variables.size();

        if (n > MAX_VARIABLES) {
            throw new IllegalArgumentException("LV-SP tries every order of the variables, so it takes at most "
                    + MAX_VARIABLES + " variables; this problem has " + n + ". Use LV-GRaSP.");
        }

        long start = MillisecondTimes.timeMillis();
        this.projector.configure(this.greedyStage, this.maxGraphsPerStage, this.stageCache, this.knowledge);
        TeyssierScorer scorer = this.projector.scorer();

        // Pass one: the orders whose DAG has the best score.
        List<List<Node>> sparsest = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        double bestDagScore = Double.NEGATIVE_INFINITY;
        this.ordersScored = 0;
        this.sparsestOrders = 0;

        int[] perm = new int[n];
        for (int i = 0; i < n; i++) perm[i] = i;
        boolean more = n > 0;

        while (more) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();

            List<Node> order = new ArrayList<>(n);
            for (int i : perm) order.add(variables.get(i));

            if (!this.projector.violatesKnowledge(order)) {
                double score = scorer.score(order);
                this.ordersScored++;
                // Markov equivalent DAGs have the same score up to rounding.
                double tolerance = Double.isInfinite(bestDagScore) ? 0.0
                        : 1e-8 * Math.max(1.0, Math.abs(bestDagScore));

                if (score > bestDagScore + tolerance) {
                    bestDagScore = score;
                    sparsest.clear();
                    seen.clear();
                    this.sparsestOrders = 0;
                }

                if (score >= bestDagScore - tolerance) {
                    this.sparsestOrders++;
                    String key = this.skipRepeatedDags ? this.projector.dagKey() : this.projector.orderKey(order);
                    if (seen.add(key)) sparsest.add(order);
                }
            }

            more = nextPermutation(perm);
        }

        if (sparsest.isEmpty()) {
            throw new IllegalArgumentException("LV-SP: every order of the variables goes against the knowledge.");
        }

        // Pass two: each of those orders projected to a MAG.
        LvProjector.Projection best = null;
        this.stagesCapped = 0;

        for (List<Node> order : sparsest) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();

            scorer.score(order);
            LvProjector.Projection projection = this.projector.project();
            this.stagesCapped += projection.stagesCapped();

            if (this.verbose) {
                TetradLogger.getInstance().log("LV-SP: order " + order + ": DAG with " + scorer.getNumEdges()
                        + " edges, MAG with " + projection.mag().getNumEdges() + " edges, score "
                        + String.format(Locale.ROOT, "%.3f", projection.score()) + ".");
            }

            if (best == null || projection.score() > best.score()) best = projection;
        }

        this.bestOrder = best.order();
        this.finalMag = best.mag();
        this.finalScore = best.score();
        this.dagsProjected = this.projector.projections();
        this.millis = MillisecondTimes.timeMillis() - start;

        TetradLogger.getInstance().log("LV-SP: " + this.ordersScored + " order(s) scored; " + this.sparsestOrders
                + " with a best-scoring DAG; " + this.dagsProjected + " projected to a MAG in " + this.millis
                + " ms. Kept a MAG with " + this.finalMag.getNumEdges() + " edges. Stages taken from the cache: "
                + this.projector.engine().getStageCacheHits() + "."
                + (this.stagesCapped > 0 ? " Stages stopped at the cap on graphs: " + this.stagesCapped
                + "; the correctness argument does not cover this run." : ""));

        return this.projector.toPag(this.finalMag);
    }

    /**
     * Steps an array to the next permutation in dictionary order.
     *
     * @return false if the array was the last permutation.
     */
    private static boolean nextPermutation(int[] a) {
        int i = a.length - 2;
        while (i >= 0 && a[i] >= a[i + 1]) i--;
        if (i < 0) return false;
        int j = a.length - 1;
        while (a[j] <= a[i]) j--;
        int t = a[i];
        a[i] = a[j];
        a[j] = t;

        for (int l = i + 1, r = a.length - 1; l < r; l++, r--) {
            t = a[l];
            a[l] = a[r];
            a[r] = t;
        }

        return true;
    }

    /**
     * Sets whether a stage is greedy: takes only the best graph one deletion away, and not every improving one.
     *
     * @param greedyStage true for greedy stages; false, the default, for stages that follow every improving
     *                    deletion.
     */
    public void setGreedyStage(boolean greedyStage) {
        this.greedyStage = greedyStage;
    }

    /**
     * Sets the most graphs a stage that is not greedy goes on from.
     *
     * @param maxGraphsPerStage at least 1; the default is 100000.
     */
    public void setMaxGraphsPerStage(int maxGraphsPerStage) {
        if (maxGraphsPerStage < 1) throw new IllegalArgumentException("The cap must be at least 1.");
        this.maxGraphsPerStage = maxGraphsPerStage;
    }

    /**
     * Sets whether an order whose DAG has already been kept is passed over.
     *
     * @param skipRepeatedDags true, the default, to project each best-scoring DAG once; false to project every
     *                         order that has one.
     */
    public void setSkipRepeatedDags(boolean skipRepeatedDags) {
        this.skipRepeatedDags = skipRepeatedDags;
    }

    /**
     * Sets whether the results of stages are reused between orders that begin alike. On by default; turning it
     * off changes the time taken and not the result.
     *
     * @param stageCache true to reuse.
     */
    public void setStageCache(boolean stageCache) {
        this.stageCache = stageCache;
    }

    /**
     * Sets the knowledge.
     *
     * @param knowledge the knowledge; null for none.
     */
    public void setKnowledge(Knowledge knowledge) {
        this.knowledge = knowledge == null ? new Knowledge() : new Knowledge(knowledge);
    }

    /**
     * Sets whether each order projected is logged.
     *
     * @param verbose true to log.
     */
    public void setVerbose(boolean verbose) {
        this.verbose = verbose;
    }

    /**
     * Returns the order whose MAG was kept in the last run.
     *
     * @return the order.
     */
    public List<Node> getBestOrder() {
        return new ArrayList<>(this.bestOrder);
    }

    /**
     * Returns the MAG kept in the last run.
     *
     * @return the MAG; null before a run.
     */
    public Graph getFinalMag() {
        return this.finalMag;
    }

    /**
     * Returns the score of the MAG kept in the last run.
     *
     * @return the score.
     */
    public double getFinalScore() {
        return this.finalScore;
    }

    /**
     * Returns how many orders had their DAG scored in the last run.
     *
     * @return the count.
     */
    public long getOrdersScored() {
        return this.ordersScored;
    }

    /**
     * Returns how many orders had a best-scoring DAG in the last run.
     *
     * @return the count.
     */
    public long getSparsestOrders() {
        return this.sparsestOrders;
    }

    /**
     * Returns how many orders were projected to a MAG in the last run.
     *
     * @return the count.
     */
    public long getDagsProjected() {
        return this.dagsProjected;
    }

    /**
     * Returns how many stages stopped at the cap on graphs in the last run. A run in which this is not zero is
     * outside the correctness argument.
     *
     * @return the count.
     */
    public int getStagesCapped() {
        return this.stagesCapped;
    }
}
