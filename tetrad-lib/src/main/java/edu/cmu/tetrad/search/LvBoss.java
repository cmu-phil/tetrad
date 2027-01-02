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
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.Edges;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.util.MillisecondTimes;
import edu.cmu.tetrad.util.TetradLogger;

import java.util.List;
import java.util.Locale;

/**
 * LV-BOSS: a latent-variable search with no independence test from data. It is the staged search of
 * {@link BossMagDescent} with its stages run by the orientation rules, under a short list of settings.
 *
 * <p>BOSS is run on the score of a DAG and ends at a DAG and an order. The DAG is <i>projected</i> to a MAG: the
 * variables enter one at a time in the order, each with arrows from its parents in the DAG, and edges at the new
 * variable are then deleted, the marks being rebuilt by the orientation rules after each deletion. The same may
 * be done from further DAGs Markov equivalent to BOSS's, found by reversing covered edges; the MAG with the best
 * score is kept, and its PAG is returned.</p>
 *
 * <p>This differs from {@link LvGrasp} with BOSS in its first phase in three ways. The DAG projected is BOSS's
 * own, after its backward step if that is on, and not the DAG rebuilt from BOSS's order. The further DAGs are
 * found by reversing covered edges of the DAG, up to a number, and not by covered tucks of the order, up to a
 * depth. And every stage follows BOSS's order as far as each DAG allows.</p>
 *
 * <p><b>What is established.</b> From an independence oracle, with no background knowledge, stages that are not
 * greedy, every DAG of the class projected and no cap reached: if no DAG Markov equivalent to BOSS's has an
 * edge whose removal leaves an I-map, the PAG returned is the true PAG. BOSS's backward step, which is on by
 * default, runs until that is so; see {@link #setUseBes(boolean)}. A DAG with the fewest edges of any order's
 * is a case of it, but no search can certify that it has found one, and with the backward step off BOSS can
 * stop at an order for which the condition fails. The argument is the one given for {@link LvGrasp}, with what
 * is and is not machine-checked as said there. One step of it is particular to this search: each variable's
 * parents are taken from the DAG projected, where the theorem takes them from the DAG of the order. Under the
 * condition the two are the same, since a DAG with an edge beyond those of its order's DAG could lose that
 * edge. With fewer DAGs, or with greedy stages, nothing is proved. From data nothing is proved. Every DAG of the
 * class is the
 * default; a class can hold a very large number of DAGs, so on a large problem set a number.</p>
 *
 * @author Claude
 * @see LvGrasp
 * @see LvSp
 * @see BossMagDescent
 */
@Experimental
public final class LvBoss implements IGraphSearch {

    private final BossMagDescent engine;
    private final String scoreDescription;
    private boolean greedyStage = false;
    private int maxGraphsPerStage = 100000;
    private int numDags = 0;
    private boolean useBes = true;
    private int numStarts = 1;
    private Knowledge knowledge = new Knowledge();
    private boolean verbose = false;
    private long millis;

    /**
     * Constructs the search for a score. BOSS runs on the score, and MAGs are scored by the imset MAG score
     * built from it.
     *
     * @param score a decomposable score over the variables to search.
     */
    public LvBoss(Score score) {
        this.engine = new BossMagDescent(score);
        this.scoreDescription = "the imset MAG score built from " + score.getClass().getSimpleName();
    }

    /**
     * Constructs the search for a covariance matrix, with the exact Gaussian MAG BIC. BOSS runs on the linear
     * Gaussian BIC at the same penalty discount.
     *
     * @param cov             the covariance matrix, with its sample size.
     * @param penaltyDiscount the penalty discount of both scores.
     */
    public LvBoss(ICovarianceMatrix cov, double penaltyDiscount) {
        this.engine = new BossMagDescent(cov);
        this.engine.setPenaltyDiscount(penaltyDiscount);
        this.scoreDescription = "the exact Gaussian MAG BIC, penalty discount " + penaltyDiscount + ", sample size "
                + cov.getSampleSize();
    }

    /**
     * Constructs the search for an oracle: no data, every decision made by m-separation in a true graph.
     *
     * @param trueGraph the truth: a DAG, which may have latent variables, or a MAG over measured variables.
     */
    public LvBoss(Graph trueGraph) {
        this.engine = new BossMagDescent(trueGraph);
        this.scoreDescription = "an oracle (m-separation in a true graph)";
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

        this.engine.setStaged(true);
        this.engine.setStagedByRules(true);
        this.engine.setStagedAllCompletions(false);
        this.engine.setStagedDags(this.numDags);
        this.engine.setStagedExhaustive(!this.greedyStage);
        this.engine.setMaxStatesPerPass(this.maxGraphsPerStage);
        this.engine.setUseBes(this.useBes);
        this.engine.setNumStarts(this.numStarts);
        this.engine.setKnowledge(this.knowledge);
        // DAGs of one class begin alike in many orders, so their stages are reused. With one DAG there is
        // nothing to reuse.
        this.engine.setStageCache(this.numDags != 1);
        this.engine.setQuiet(true);
        this.engine.setVerbose(this.verbose);
        this.engine.setLogName("LV-BOSS");

        if (this.verbose) {
            TetradLogger.getInstance().log("LV-BOSS: scoring MAGs by " + this.scoreDescription + ".");
            TetradLogger.getInstance().log("LV-BOSS: " + (this.greedyStage ? "greedy stages (the best graph one "
                    + "deletion away)" : "stages that follow every improving deletion") + "; "
                    + (this.numDags == 0 ? "every DAG of BOSS's class" : "at most " + this.numDags
                    + " DAG(s) of BOSS's class") + "; at most " + this.maxGraphsPerStage + " graphs followed in a "
                    + "stage; BOSS with " + this.numStarts + " start(s)" + (this.useBes ? " and BES" : ", no BES")
                    + (this.knowledge.isEmpty() ? "" : "; with knowledge") + "."
                    + (this.greedyStage || this.numDags != 0 ? " These are not the settings the correctness "
                    + "theorem is about." : ""));
        }

        Graph pag = this.engine.search();
        this.millis = MillisecondTimes.timeMillis() - start;

        if (this.verbose) logSummary(pag);

        int capped = getStagesCapped();
        TetradLogger.getInstance().log("LV-BOSS: " + getDagsProjected() + " DAG(s) projected to a MAG"
                + (this.numDags == 0 ? " (every DAG of BOSS's class)" : " (at most " + this.numDags + ")") + " in "
                + this.millis + " ms. Kept a MAG with " + getFinalMag().getNumEdges() + " edges."
                + (capped > 0 ? " Stages stopped at the cap on graphs: " + capped
                + "; the correctness argument does not cover this run." : ""));

        return pag;
    }

    /**
     * The closing lines of a verbose run: the order of the stages, what the search did to BOSS's DAG, and the
     * edges of the PAG by kind.
     */
    private void logSummary(Graph pag) {
        StringBuilder order = new StringBuilder();
        for (Node node : this.engine.getStageOrder()) {
            if (order.length() > 0) order.append(", ");
            order.append(node.getName());
        }
        TetradLogger.getInstance().log("LV-BOSS: order of the stages: " + order + ".");

        Graph mag = this.engine.getFinalMag();
        int before = this.engine.getStartGraph().getNumEdges();
        double gain = this.engine.getFinalScore() - this.engine.getStartScore();
        TetradLogger.getInstance().log(String.format(Locale.ROOT, "LV-BOSS: BOSS's DAG had %d edges, the MAG has "
                        + "%d. Score %.3f" + (gain > 0 ? " up to %.3f (+%.3f)" : ", unchanged")
                        + ". MAGs built %d, scored %d; stages reused %d.", gain > 0
                        ? new Object[]{before, mag.getNumEdges(), this.engine.getStartScore(),
                        this.engine.getFinalScore(), gain, this.engine.getRuleLeaves(),
                        this.engine.getCandidatesScored(), this.engine.getStageCacheHits()}
                        : new Object[]{before, mag.getNumEdges(), this.engine.getStartScore(),
                        this.engine.getRuleLeaves(), this.engine.getCandidatesScored(),
                        this.engine.getStageCacheHits()}));

        int directed = 0, bidirected = 0, partial = 0, nondirected = 0, other = 0;
        for (Edge edge : pag.getEdges()) {
            if (Edges.isDirectedEdge(edge)) directed++;
            else if (Edges.isBidirectedEdge(edge)) bidirected++;
            else if (Edges.isPartiallyOrientedEdge(edge)) partial++;
            else if (Edges.isNondirectedEdge(edge)) nondirected++;
            else other++;
        }
        TetradLogger.getInstance().log("LV-BOSS: the PAG has " + pag.getNumEdges() + " edges: " + directed
                + " directed (-->), " + bidirected + " bidirected (<->), " + partial + " partially oriented (o->), "
                + nondirected + " nondirected (o-o)" + (other > 0 ? ", " + other + " other" : "") + ".");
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
     * Sets how many DAGs of BOSS's Markov equivalence class are projected, BOSS's own first.
     *
     * @param numDags 0, the default, for every DAG of the class; 1 for BOSS's own alone; otherwise the most to
     *                project.
     */
    public void setNumDags(int numDags) {
        if (numDags < 0) throw new IllegalArgumentException("The number of DAGs is 0 or more.");
        this.numDags = numDags;
    }

    /**
     * Sets whether BOSS runs its backward step. What is established for this search supposes that no DAG of the
     * class has an edge to spare, and the backward step is what brings that about.
     *
     * @param useBes true, the default, to run it.
     */
    public void setUseBes(boolean useBes) {
        this.useBes = useBes;
    }

    /**
     * Sets the number of starts of BOSS.
     *
     * @param numStarts at least 1.
     */
    public void setNumStarts(int numStarts) {
        this.numStarts = numStarts;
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
     * Sets whether the steps of the search are logged.
     *
     * @param verbose true to log.
     */
    public void setVerbose(boolean verbose) {
        this.verbose = verbose;
    }

    /**
     * Returns the order of the stages that gave the MAG kept in the last run.
     *
     * @return the order.
     */
    public List<Node> getBestOrder() {
        return this.engine.getStageOrder();
    }

    /**
     * Returns the MAG kept in the last run.
     *
     * @return the MAG; null before a run.
     */
    public Graph getFinalMag() {
        return this.engine.getFinalMag();
    }

    /**
     * Returns the score of the MAG kept in the last run.
     *
     * @return the score.
     */
    public double getFinalScore() {
        return this.engine.getFinalScore();
    }

    /**
     * Returns how many DAGs were projected to a MAG in the last run.
     *
     * @return the count.
     */
    public long getDagsProjected() {
        return this.numDags == 1 ? 1 : this.engine.getStagedDagsTried();
    }

    /**
     * Returns how many stages stopped at the cap on graphs in the last run. A run in which this is not zero is
     * outside the correctness argument.
     *
     * @return the count.
     */
    public int getStagesCapped() {
        return this.engine.getPassesCapped();
    }
}
