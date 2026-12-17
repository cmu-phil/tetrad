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

import edu.cmu.tetrad.data.ICovarianceMatrix;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.score.GraphScore;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.search.score.SemBicScore;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.search.test.MsepTest;
import edu.cmu.tetrad.search.utils.MagToPag;
import edu.cmu.tetrad.search.utils.TeyssierScorer;

import java.util.*;

/**
 * What LV-GRaSP and LV-SP share: the score of the DAG of an order, and the projection of an order to a MAG.
 *
 * <p>The DAG of an order is the one grow-shrink gives: each variable's parents are chosen among the variables
 * before it. The projection takes that DAG and enters the variables one at a time in the order. Each enters with
 * arrows from its parents in the DAG, and edges at the new variable are then deleted, the marks being rebuilt by
 * the orientation rules after each deletion. That is the stage of {@link BossMagDescent} run by the rules, used
 * here as it stands; see that class for the stage and for what is established about it.</p>
 *
 * @author Claude
 */
final class LvProjector {

    private final Score dagScore;
    private final IndependenceTest dagTest;
    private final BossMagDescent engine;
    private final List<Node> variables;
    private final Map<Node, Integer> index = new HashMap<>();
    private final boolean oracle;
    private Knowledge knowledge = new Knowledge();
    private TeyssierScorer scorer;
    private long projections;

    /**
     * For a score: the DAG of an order by the score, and MAGs scored by the imset MAG score built from it.
     */
    LvProjector(Score score) {
        this.dagScore = Objects.requireNonNull(score, "Score not specified.");
        this.dagTest = null;
        this.engine = new BossMagDescent(score);
        this.oracle = false;
        this.variables = new ArrayList<>(score.getVariables());
        init();
    }

    /**
     * For a covariance matrix: the DAG of an order by the linear Gaussian BIC, and MAGs scored by the exact
     * Gaussian MAG BIC, both at the given penalty discount.
     */
    LvProjector(ICovarianceMatrix cov, double penaltyDiscount) {
        SemBicScore semBicScore = new SemBicScore(Objects.requireNonNull(cov, "Covariance matrix not specified."));
        semBicScore.setPenaltyDiscount(penaltyDiscount);
        this.dagScore = semBicScore;
        this.dagTest = null;
        this.engine = new BossMagDescent(cov);
        this.engine.setPenaltyDiscount(penaltyDiscount);
        this.oracle = false;
        this.variables = new ArrayList<>(cov.getVariables());
        init();
    }

    /**
     * For an oracle: every decision by m-separation in the true graph.
     */
    LvProjector(Graph trueGraph) {
        this.engine = new BossMagDescent(Objects.requireNonNull(trueGraph, "True graph not specified."));
        this.dagScore = new GraphScore(trueGraph);
        this.dagTest = new MsepTest(trueGraph);
        this.oracle = true;
        this.variables = new ArrayList<>(this.dagScore.getVariables());
        init();
    }

    private void init() {
        for (int i = 0; i < this.variables.size(); i++) this.index.put(this.variables.get(i), i);
        this.engine.setStaged(true);
        this.engine.setStagedDags(1);
        this.engine.setStagedByRules(true);
        this.engine.setStagedAllCompletions(false);
        this.engine.setQuiet(true);
        this.engine.setVerbose(false);
    }

    void configure(boolean greedyStage, int maxGraphsPerStage, boolean stageCache, Knowledge knowledge) {
        this.knowledge = knowledge == null ? new Knowledge() : knowledge;
        this.engine.setStagedExhaustive(!greedyStage);
        this.engine.setMaxStatesPerPass(maxGraphsPerStage);
        this.engine.setKnowledge(this.knowledge);
        this.engine.setStageCache(stageCache);
        this.scorer = new TeyssierScorer(this.dagTest, this.dagScore);
        this.scorer.setKnowledge(this.knowledge);
        this.scorer.setUseScore(!this.oracle);
        this.projections = 0;
    }

    List<Node> variables() {
        return this.variables;
    }

    boolean isOracle() {
        return this.oracle;
    }

    Score dagScore() {
        return this.dagScore;
    }

    IndependenceTest dagTest() {
        return this.dagTest;
    }

    TeyssierScorer scorer() {
        return this.scorer;
    }

    BossMagDescent engine() {
        return this.engine;
    }

    long projections() {
        return this.projections;
    }

    /**
     * A key for the DAG the scorer now holds: each variable's parents.
     */
    String dagKey() {
        StringBuilder key = new StringBuilder();
        int n = this.variables.size();

        for (Node v : this.variables) {
            boolean[] parent = new boolean[n];
            for (Node u : this.scorer.getParents(v)) parent[this.index.get(u)] = true;
            for (int u = 0; u < n; u++) if (parent[u]) key.append(u).append(',');
            key.append(';');
        }

        return key.toString();
    }

    /**
     * A key for an order.
     */
    String orderKey(List<Node> order) {
        StringBuilder key = new StringBuilder();
        for (Node v : order) key.append(this.index.get(v)).append(',');
        return key.toString();
    }

    /**
     * Whether an order goes against the knowledge: a required edge points backward in it, or a variable of a
     * later tier comes before one of an earlier tier. Always false when there is no knowledge.
     */
    boolean violatesKnowledge(List<Node> order) {
        if (this.knowledge.isEmpty()) return false;

        for (int i = 0; i < order.size(); i++) {
            String later = order.get(i).getName();
            int tierLater = this.knowledge.isInWhichTier(order.get(i));

            for (int j = 0; j < i; j++) {
                if (this.knowledge.isRequired(later, order.get(j).getName())) return true;
                if (tierLater >= 0 && this.knowledge.isInWhichTier(order.get(j)) > tierLater) return true;
            }
        }

        return false;
    }

    /**
     * Projects the order the scorer now holds to a MAG.
     *
     * @return the MAG and its score.
     */
    Projection project() throws InterruptedException {
        List<Node> order = this.scorer.getPi();
        Graph dag = this.scorer.getGraph(false);
        Graph mag = this.engine.descendStaged(dag, order);
        this.projections++;
        return new Projection(order, mag, this.engine.getFinalScore(), this.engine.getPassesCapped());
    }

    /**
     * The PAG of a MAG, with the knowledge.
     */
    Graph toPag(Graph mag) throws InterruptedException {
        MagToPag magToPag = new MagToPag(mag);
        magToPag.setKnowledge(this.knowledge);
        return magToPag.convert(false, true);
    }

    /**
     * An order, the MAG it projects to, that MAG's score, and how many stages stopped at the cap.
     */
    record Projection(List<Node> order, Graph mag, double score, int stagesCapped) {
    }
}
