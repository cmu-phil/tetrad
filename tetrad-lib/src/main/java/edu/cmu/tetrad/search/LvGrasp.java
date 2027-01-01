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
import edu.cmu.tetrad.search.utils.BesPermutation;
import edu.cmu.tetrad.search.utils.RequiredEdgeOrder;
import edu.cmu.tetrad.search.utils.TeyssierScorer;
import edu.cmu.tetrad.util.MillisecondTimes;
import edu.cmu.tetrad.util.TetradLogger;

import java.util.*;

/**
 * LV-GRaSP: a latent-variable search with no independence test from data, in two phases. The design is Bryan
 * Andrews's.
 *
 * <p><b>Phase one</b> is GRaSP as published, on the score of the DAG of an order. It ends at an order. BOSS may
 * be run in its place; see {@link #setStartWithBoss(boolean)}. The backward step of GES is then run on the DAG
 * of that order, and phase two starts from a causal order of the result; see {@link #setUseBes(boolean)}. What
 * the argument below needs of phase one is that no DAG Markov equivalent to its DAG has an edge whose removal
 * leaves an I-map, and the backward step runs until that is so, from GRaSP's order or from BOSS's.</p>
 *
 * <p><b>Phase two</b> goes on from that order by covered tucks. A covered tuck reverses one covered edge of the
 * order's DAG, so every order it reaches has a DAG Markov equivalent to GRaSP's, with the same DAG score. Each
 * order reached is <i>projected</i> to a MAG: the variables enter one at a time in the order, each with arrows
 * from its parents in the order's DAG, and edges at the new variable are then deleted, the marks being rebuilt by
 * the orientation rules after each deletion. The MAG with the best score is kept, and its PAG is returned.</p>
 *
 * <p>The projection is the stage of {@link BossMagDescent} run by the rules, and is used here as it stands. A
 * stage either follows every graph that improves on the one it was built from, which is the default, or is
 * greedy and takes only the best; see {@link #setGreedyStage(boolean)}.</p>
 *
 * <p><b>What is established.</b> From an independence oracle, with no background knowledge, stages that are not
 * greedy, no bound on the covered tucks and no cap reached: if no DAG Markov equivalent to the DAG phase two
 * starts from has an edge whose removal leaves an I-map, the PAG returned is the true PAG. With the backward
 * step on, which is the default, phase one ends there. A DAG with the fewest edges of any order's is a case of
 * it, but no search can certify that it has found one; with the backward step off, GRaSP with bounded depths
 * or BOSS can stop at an order for which the condition fails. The argument is in the project notes. All of it
 * is machine-checked in Lean up to three cited results, the step that joins its parts included: library
 * {@code Search}, theorem {@code search_correct_cuts_stable}. Lean states the condition for orders; reading
 * it as the stopping point of the backward step uses standard facts about DAGs that are not in Lean, and that
 * this code's backward step always reaches that point was checked by runs and is not proved. Lean's conclusion
 * is that the MAG kept is in the true
 * class; the conversion of that MAG to a PAG is not covered. Nor does Lean check that this code is the procedure
 * the theorem is about; the two were compared by reading. With a bound on the covered tucks, or with greedy
 * stages, nothing is proved. From data nothing is proved.</p>
 *
 * <p>Only covered tucks are used in phase two. Singular and general tucks change the DAG score, and the rule for
 * accepting them there has not been settled; the method {@code tucks} is where they would be added.</p>
 *
 * <p>Background knowledge is given to GRaSP, keeps phase two to orders that do not go against it, is kept by
 * every deletion of a stage, and is used in the conversion to a PAG. With no knowledge none of that does
 * anything.</p>
 *
 * @author Claude
 * @see LvSp
 * @see BossMagDescent
 */
@Experimental
public final class LvGrasp implements IGraphSearch {

    private final LvProjector projector;
    private boolean greedyStage = false;
    private int maxGraphsPerStage = 100000;
    private int coveredDepth = -1;
    private boolean skipRepeatedDags = true;
    private boolean stageCache = true;
    private Knowledge knowledge = new Knowledge();
    private boolean verbose = false;
    private int graspDepth = 3;
    private int graspSingularDepth = 1;
    private int graspNonSingularDepth = 1;
    private boolean graspOrdered = false;
    private int numStarts = 1;
    private boolean useDataOrder = true;
    private boolean startWithBoss = false;
    private boolean useBes = true;

    private List<Node> graspOrder = new ArrayList<>();
    private List<Node> bestOrder = new ArrayList<>();
    private Graph finalMag;
    private double finalScore = Double.NaN;
    private long dagsProjected;
    private int stagesCapped;
    private long millis;

    /**
     * Constructs the search for a score. GRaSP runs on the score, and MAGs are scored by the imset MAG score
     * built from it.
     *
     * @param score a decomposable score over the variables to search.
     */
    public LvGrasp(Score score) {
        this.projector = new LvProjector(score);
    }

    /**
     * Constructs the search for a covariance matrix, with the exact Gaussian MAG BIC. GRaSP runs on the linear
     * Gaussian BIC at the same penalty discount.
     *
     * @param cov             the covariance matrix, with its sample size.
     * @param penaltyDiscount the penalty discount of both scores.
     */
    public LvGrasp(ICovarianceMatrix cov, double penaltyDiscount) {
        this.projector = new LvProjector(cov, penaltyDiscount);
    }

    /**
     * Constructs the search for an oracle: no data, every decision made by m-separation in a true graph.
     *
     * @param trueGraph the truth: a DAG, which may have latent variables, or a MAG over measured variables.
     */
    public LvGrasp(Graph trueGraph) {
        this.projector = new LvProjector(trueGraph);
    }

    /**
     * Runs the search.
     *
     * @return the PAG of the best MAG found.
     * @throws InterruptedException if the search is interrupted.
     */
    @Override
    public Graph search() throws InterruptedException {
        long start = MillisecondTimes.timeMillis();
        this.projector.configure(this.greedyStage, this.maxGraphsPerStage, this.stageCache, this.knowledge);

        // Phase one: GRaSP on the DAG score, or BOSS in its place.
        List<Node> order = this.startWithBoss ? bossOrder() : graspOrder();
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if (order == null) order = new ArrayList<>(this.projector.variables());
        if (this.useBes) order = besOrder(order);
        this.graspOrder = new ArrayList<>(order);

        // Phase two: covered tucks from that order, each order projected to a MAG.
        TeyssierScorer scorer = this.projector.scorer();
        scorer.score(order);

        Set<String> seen = new HashSet<>();
        seen.add(key(order));
        LvProjector.Projection best = this.projector.project();
        this.stagesCapped = best.stagesCapped();

        if (this.verbose) {
            TetradLogger.getInstance().log("LV-GRaSP: " + (this.startWithBoss ? "BOSS" : "GRaSP") + "'s order " + order + ": DAG with "
                    + scorer.getNumEdges() + " edges, MAG with " + best.mag().getNumEdges() + " edges, score "
                    + String.format(Locale.ROOT, "%.3f", best.score()) + ".");
        }

        Deque<List<Node>> queue = new ArrayDeque<>();
        Deque<Integer> depths = new ArrayDeque<>();
        queue.add(order);
        depths.add(0);

        while (!queue.isEmpty()) {
            List<Node> from = queue.remove();
            int depth = depths.remove();
            if (this.coveredDepth >= 0 && depth >= this.coveredDepth) continue;

            for (List<Node> next : tucks(from, depth)) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();

                scorer.score(next);
                if (!seen.add(key(next))) continue;

                LvProjector.Projection projection = this.projector.project();
                this.stagesCapped += projection.stagesCapped();

                if (this.verbose) {
                    TetradLogger.getInstance().log("LV-GRaSP: " + (depth + 1) + " covered tuck(s) deep, order " + next
                            + ": MAG with " + projection.mag().getNumEdges() + " edges, score "
                            + String.format(Locale.ROOT, "%.3f", projection.score()) + ".");
                }

                if (projection.score() > best.score()) best = projection;
                queue.add(next);
                depths.add(depth + 1);
            }
        }

        this.bestOrder = best.order();
        this.finalMag = best.mag();
        this.finalScore = best.score();
        this.dagsProjected = this.projector.projections();
        this.millis = MillisecondTimes.timeMillis() - start;

        TetradLogger.getInstance().log("LV-GRaSP: phase one by " + (this.startWithBoss ? "BOSS" : "GRaSP") + "; "
                + this.dagsProjected + " order(s) projected to a MAG"
                + (this.coveredDepth < 0 ? " (covered tucks without bound)" : " (covered tucks to depth "
                + this.coveredDepth + ")") + " in " + this.millis + " ms. Kept a MAG with "
                + this.finalMag.getNumEdges() + " edges. Stages taken from the cache: "
                + this.projector.engine().getStageCacheHits() + "."
                + (this.stagesCapped > 0 ? " Stages stopped at the cap on graphs: " + this.stagesCapped
                + "; the correctness argument does not cover this run." : ""));

        return this.projector.toPag(this.finalMag);
    }

    private List<Node> graspOrder() throws InterruptedException {
        Grasp grasp = this.projector.isOracle()
                ? new Grasp(this.projector.dagTest(), this.projector.dagScore())
                : new Grasp(this.projector.dagScore());
        grasp.setDepth(this.graspDepth);
        grasp.setUncoveredDepth(this.graspSingularDepth);
        grasp.setNonSingularDepth(this.graspNonSingularDepth);
        grasp.setOrdered(this.graspOrdered);
        grasp.setNumStarts(this.numStarts);
        grasp.setUseDataOrder(this.useDataOrder);
        grasp.setKnowledge(this.knowledge);
        grasp.setVerbose(false);
        return grasp.bestOrder(this.projector.variables());
    }

    /**
     * The order after the backward step of GES (BES) on the DAG of the given order: a causal order of what BES
     * returns. BES removes every edge that some DAG of the class can lose and still score no worse, so with an
     * oracle phase two starts from a class in which no DAG has an edge to spare. That is the start for which a
     * consistent order is proved to be among the class's causal orders; an order from GRaSP or BOSS alone need
     * not be one. If BES deletes nothing, the order is returned as it was.
     */
    private List<Node> besOrder(List<Node> order) throws InterruptedException {
        TeyssierScorer scorer = this.projector.scorer();
        scorer.score(order);
        Graph graph = scorer.getGraph(true);
        int before = graph.getNumEdges();

        BesPermutation bes = new BesPermutation(this.projector.dagScore());
        bes.setKnowledge(this.knowledge);
        bes.setVerbose(false);
        bes.bes(graph, new ArrayList<>(order), new ArrayList<>(order));

        if (graph.getNumEdges() == before) return order;

        List<Node> after = new ArrayList<>(order);
        graph.paths().makeValidOrder(after);
        RequiredEdgeOrder.repair(after, this.knowledge);

        if (this.verbose) {
            TetradLogger.getInstance().log("LV-GRaSP: the backward step took the DAG from " + before + " to "
                    + graph.getNumEdges() + " edges; phase two starts from the order " + after + ".");
        }

        return after;
    }

    /**
     * BOSS's order. BOSS's own backward step is left off: the backward step is run on the order afterwards, for
     * GRaSP and BOSS alike, when {@link #setUseBes(boolean)} is on.
     */
    private List<Node> bossOrder() throws InterruptedException {
        Boss boss = new Boss(this.projector.dagScore());
        boss.setUseBes(false);
        boss.setNumStarts(this.numStarts);
        boss.setUseDataOrder(this.useDataOrder);
        boss.setNumThreads(this.projector.isOracle() ? 1 : Runtime.getRuntime().availableProcessors());
        boss.setVerbose(false);

        PermutationSearch permutationSearch = new PermutationSearch(boss);
        permutationSearch.setKnowledge(this.knowledge);
        permutationSearch.search(false);
        List<Node> order = permutationSearch.getOrder();
        return order == null ? null : new ArrayList<>(order);
    }

    /**
     * The orders one tuck away from an order that phase two may go to. Only covered tucks, at any depth: for each
     * covered edge x --> y of the order's DAG, y is moved to just before x. An order that goes against the
     * knowledge is left out.
     *
     * <p>Singular and general tucks would be added here, each with its own depth, together with a rule in
     * {@link #search()} for when an order whose DAG score differs is gone on from.</p>
     *
     * @param order the order.
     * @param depth how many tucks deep the order is; not used while only covered tucks are made.
     * @return the orders, each a new list.
     */
    private List<List<Node>> tucks(List<Node> order, int depth) throws InterruptedException {
        TeyssierScorer scorer = this.projector.scorer();
        scorer.score(order);
        List<List<Node>> out = new ArrayList<>();

        for (Node y : order) {
            for (Node x : new ArrayList<>(scorer.getParents(y))) {
                if (!scorer.coveredEdge(x, y)) continue;

                List<Node> next = new ArrayList<>(order);
                next.remove(y);
                next.add(next.indexOf(x), y);
                if (!this.projector.violatesKnowledge(next)) out.add(next);
            }
        }

        return out;
    }

    private String key(List<Node> order) {
        return this.skipRepeatedDags ? this.projector.dagKey() : this.projector.orderKey(order);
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
     * Sets how many covered tucks deep phase two goes.
     *
     * @param coveredDepth the depth; -1, the default, for no bound; 0 to project GRaSP's order alone.
     */
    public void setCoveredDepth(int coveredDepth) {
        if (coveredDepth < -1) throw new IllegalArgumentException("The depth is -1 or more.");
        this.coveredDepth = coveredDepth;
    }

    /**
     * Sets whether an order whose DAG has already been projected is passed over.
     *
     * @param skipRepeatedDags true, the default, to project each DAG once; false to project every order reached.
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
     * Sets whether phase one is BOSS in place of GRaSP. With BOSS, GRaSP's depths and its choice of forms are
     * not used; the number of starts and the use of the data order are.
     *
     * @param startWithBoss true for BOSS; false, the default, for GRaSP.
     */
    public void setStartWithBoss(boolean startWithBoss) {
        this.startWithBoss = startWithBoss;
    }

    /**
     * Sets whether the backward step of GES is run on the DAG of phase one's order, with phase two starting from
     * a causal order of the result.
     *
     * @param useBes true, the default, to run it.
     */
    public void setUseBes(boolean useBes) {
        this.useBes = useBes;
    }

    /**
     * Sets GRaSP's depth for phase one.
     *
     * @param graspDepth the depth.
     */
    public void setGraspDepth(int graspDepth) {
        this.graspDepth = graspDepth;
    }

    /**
     * Sets GRaSP's depth for singular tucks in phase one.
     *
     * @param graspSingularDepth the depth.
     */
    public void setGraspSingularDepth(int graspSingularDepth) {
        this.graspSingularDepth = graspSingularDepth;
    }

    /**
     * Sets GRaSP's depth for tucks that are not singular in phase one.
     *
     * @param graspNonSingularDepth the depth.
     */
    public void setGraspNonSingularDepth(int graspNonSingularDepth) {
        this.graspNonSingularDepth = graspNonSingularDepth;
    }

    /**
     * Sets whether GRaSP in phase one runs its three forms in order.
     *
     * @param graspOrdered true if so.
     */
    public void setGraspOrdered(boolean graspOrdered) {
        this.graspOrdered = graspOrdered;
    }

    /**
     * Sets the number of starts of GRaSP in phase one.
     *
     * @param numStarts at least 1.
     */
    public void setNumStarts(int numStarts) {
        this.numStarts = numStarts;
    }

    /**
     * Sets whether GRaSP's first start in phase one uses the order of the variables as given.
     *
     * @param useDataOrder true if so.
     */
    public void setUseDataOrder(boolean useDataOrder) {
        this.useDataOrder = useDataOrder;
    }

    /**
     * Returns the order phase one ended at in the last run, GRaSP's or BOSS's.
     *
     * @return the order.
     */
    public List<Node> getGraspOrder() {
        return new ArrayList<>(this.graspOrder);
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

    /**
     * Returns how many stages were taken from the cache in the last run.
     *
     * @return the count.
     */
    public long getStageCacheHits() {
        return this.projector.engine().getStageCacheHits();
    }
}
