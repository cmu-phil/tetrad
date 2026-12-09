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

package edu.cmu.tetrad.algcomparison.algorithm.oracle.pag;

import edu.cmu.tetrad.algcomparison.algorithm.*;
import edu.cmu.tetrad.algcomparison.independence.IndependenceWrapper;
import edu.cmu.tetrad.algcomparison.score.ScoreWrapper;
import edu.cmu.tetrad.algcomparison.utils.AcceptsKnowledge;
import edu.cmu.tetrad.algcomparison.utils.TakesIndependenceWrapper;
import edu.cmu.tetrad.algcomparison.utils.TakesScoreWrapper;
import edu.cmu.tetrad.annotation.AlgType;
import edu.cmu.tetrad.annotation.Bootstrapping;
import edu.cmu.tetrad.annotation.Experimental;
import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DataType;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.search.test.CachedIndependenceQueries;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.search.test.MsepTest;
import edu.cmu.tetrad.search.utils.TsUtils;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.TetradLogger;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;


/**
 * FCIT-SL-Score-Check: the FCIT-SL algorithm with a MAG BIC SCORE CHECK applied to every candidate the search
 * adjudicates. A candidate that clears FCIT-SL's structural gates is committed only if the MAG it yields does not
 * decrease the RICF Gaussian BIC relative to the currently committed model.
 * <p>
 * NOTE that this wrapper runs {@link edu.cmu.tetrad.search.FcitSlScoreCheck}, which forks the search class
 * {@code FcitSl} (removed in Tetrad 8.0.1), whereas the FCIT-SL wrapper runs FcitSlKeepKnowledgeOrientations. Those two
 * differ only in the knowledge-certification stage and are identical when the knowledge is empty, so a comparison
 * of the two wrappers isolates the score check as long as no background knowledge is set.
 *
 * @author josephramsey
 * @see edu.cmu.tetrad.search.FcitSlScoreCheck
 */
//@edu.cmu.tetrad.annotation.Algorithm(
//        name = "FCIT-SL-Score-Check",
//        command = "fcit-sl-score-check",
//        algoType = AlgType.allow_latent_common_causes
//)
//@Bootstrapping
//@Experimental
public class FcitSlScoreCheck extends AbstractBootstrapAlgorithm implements Algorithm, TakesScoreWrapper, TakesIndependenceWrapper,
        AcceptsKnowledge, ReturnsBootstrapGraphs, TakesCovarianceMatrix, LatentStructureAlgorithm {

    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * The independence test to use.
     */
    private IndependenceWrapper test;

    /**
     * The score to use.
     */
    private ScoreWrapper score;

    /**
     * The knowledge.
     */
    private Knowledge knowledge = new Knowledge();

    /**
     * This class represents a FCIT algorithm.
     *
     * <p>
     * The FCIT algorithm is a bootstrap algorithm that runs a search algorithm to find a graph structure based on a
     * given data set and parameters. It is a subclass of the Abstract BootstrapAlgorithm class and implements the
     * Algorithm interface.
     * </p>
     *
     * @see AbstractBootstrapAlgorithm
     * @see Algorithm
     */
    public FcitSlScoreCheck() {
        // Used for reflection; do not delete.
    }

    /**
     * FCIT is a class that represents a FCIT algorithm.
     *
     * <p>
     * The FCIT algorithm is a bootstrap algorithm that runs a search algorithm to find a graph structure based on a
     * given data set and parameters. It is a subclass of the AbstractBootstrapAlgorithm class and implements the
     * Algorithm interface.
     * </p>
     *
     * @param test  The independence test to use.
     * @param score The score to use.
     * @see AbstractBootstrapAlgorithm
     * @see Algorithm
     */
    public FcitSlScoreCheck(IndependenceWrapper test, ScoreWrapper score) {
        this.test = test;
        this.score = score;
    }

    /**
     * Runs the search algorithm to find a graph structure based on a given data model and parameters.
     *
     * @param dataModel  The data model to use for the search algorithm.
     * @param parameters The parameters to configure the search algorithm.
     * @return The resulting graph structure.
     * @throws IllegalArgumentException if the time lag is greater than 0 and the data model is not an instance of
     *                                  DataSet.
     */
    @Override
    public Graph runSearch(DataModel dataModel, Parameters parameters) throws InterruptedException {
        if (parameters.getInt(Params.TIME_LAG) > 0) {
            if (!(dataModel instanceof DataSet dataSet)) {
                throw new IllegalArgumentException("Expecting a dataset for time lagging.");
            }

            DataSet timeSeries = TsUtils.createLagData(dataSet, parameters.getInt(Params.TIME_LAG), knowledge);
            if (dataSet.getName() != null) {
                timeSeries.setName(dataSet.getName());
            }
            dataModel = timeSeries;
            knowledge = timeSeries.getKnowledge();
        }

        IndependenceTest test = this.test.getTest(dataModel, parameters);
        Score score = this.score.getScore(dataModel, parameters);

        // Oracle input with a BOSS start is supported since 2026-10-10 (Boss accepts a GraphScore and scores a
        // permutation by the edge count of its grow-shrink DAG; see Boss and TestBossOracle). The one caveat is
        // BOSS's own: with an m-separation oracle, the BES step is what guarantees that the CPDAG of the true DAG
        // is returned, so warn if it has been turned off rather than refuse the run.
        if (test instanceof MsepTest && parameters.getInt(Params.FCIT_STARTS_WITH) == 1
            && !parameters.getBoolean(Params.USE_BES_DEFAULT_TRUE)) {
            TetradLogger.getInstance().log("FCIT with a d-separation oracle and a BOSS start: the BES step is off, "
                                           + "so BOSS is not guaranteed to return the CPDAG of the true DAG; turn "
                                           + "useBes on for an exact oracle run.");
        }

        test = new CachedIndependenceQueries(test);
        edu.cmu.tetrad.search.FcitSlScoreCheck search = new edu.cmu.tetrad.search.FcitSlScoreCheck(test, score);

        // BOSS
        search.setUseDataOrder(parameters.getBoolean(Params.USE_DATA_ORDER));
        search.setNumStarts(parameters.getInt(Params.NUM_STARTS));
        search.setUseBes(parameters.getBoolean(Params.USE_BES_DEFAULT_TRUE));

        // FCIT
        search.setCompleteRuleSetUsed(parameters.getBoolean(Params.COMPLETE_RULE_SET_USED));
        search.setDepth(parameters.getInt(Params.DEPTH));
        search.setMaxDiscriminatingPathLength(parameters.getInt(Params.MAX_DISCRIMINATING_PATH_LENGTH));
        search.setRbRadius(parameters.getInt(Params.RB_RADIUS));
        search.setRecursiveDepth(parameters.getInt(Params.RECURSIVE_DEPTH));
        search.setTimeout(parameters.getLong(Params.TEST_TIMEOUT));
        search.setLvHeuristicOnly(parameters.getBoolean(Params.LV_HEURISTIC_ONLY));
        search.setExcludeSelectionBias(parameters.getBoolean(Params.EXCLUDE_SELECTION_BIAS));

        search.setCommitGate(edu.cmu.tetrad.search.FcitSlScoreCheck.CommitGate.DELETED_PAIR_BATTERY);
        search.setBatteryZMax(5);
        search.setVerbose(parameters.getBoolean(Params.VERBOSE));

        search.setReplicatingGraph(parameters.getBoolean(Params.TIME_LAG_REPLICATING_GRAPH));

        search.setAllowClassEscape(parameters.getBoolean(Params.FCITSL_ALLOW_CLASS_ESCAPE));

        search.setUseClosureCoverSearch(false);

        search.setClosureFallbackToStaged(false);

        // MAG SCORE CHECK. The gate's penalty discount is its own parameter (default 1, the classical BIC
        // comparison), independent of the initializer score's penaltyDiscount.
        search.setUseScoreCheck(true);
        search.setScoreCheckPenaltyDiscount(parameters.getDouble(Params.SCORE_CHECK_PENALTY_DISCOUNT));


        search.setGraspUseRaskuttiUhler(parameters.getBoolean(Params.GRASP_USE_RASKUTTI_UHLER));

        if (parameters.getInt(Params.FCIT_STARTS_WITH) == 1) {
            search.setStartWith(edu.cmu.tetrad.search.FcitSlScoreCheck.START_WITH.BOSS);
        } else if (parameters.getInt(Params.FCIT_STARTS_WITH) == 2) {
            search.setStartWith(edu.cmu.tetrad.search.FcitSlScoreCheck.START_WITH.GRASP);
        } else if (parameters.getInt(Params.FCIT_STARTS_WITH) == 3) {
            search.setStartWith(edu.cmu.tetrad.search.FcitSlScoreCheck.START_WITH.SP);
        } else if (parameters.getInt(Params.FCIT_STARTS_WITH) == 4) {
            search.setStartWith(edu.cmu.tetrad.search.FcitSlScoreCheck.START_WITH.COMPLETE_GRAPH);
        } else {
            throw new IllegalArgumentException("Unknown start with option: " + parameters.getInt(Params.FCIT_STARTS_WITH));
        }

        // General
        search.setVerbose(parameters.getBoolean(Params.VERBOSE));
        search.setKnowledge(this.knowledge);

        return search.search();
    }

    /**
     * Retrieves a comparison graph by transforming a true directed graph into a partially directed graph (PAG).
     *
     * @param graph The true directed graph, if there is one.
     * @return The comparison graph.
     */
    @Override
    public Graph getComparisonGraph(Graph graph) {
        return GraphTransforms.dagToPag(graph, false);
    }

    /**
     * Returns a short, one-line description of this algorithm. The description is generated by concatenating the
     * descriptions of the test and score objects associated with this algorithm.
     *
     * @return The description of this algorithm.
     */
    @Override
    public String getDescription() {
        return "FCIT-SL-Score-Check (FCIT-SL with a MAG BIC score check on every candidate) using "+ this.test.getDescription() + " and " + this.score.getDescription();
    }

    /**
     * Retrieves the data type required by the search algorithm.
     *
     * @return The data type required by the search algorithm.
     */
    @Override
    public DataType getDataType() {
        return this.score.getDataType();
    }

    /**
     * Retrieves the list of parameters used by the algorithm.
     *
     * @return The list of parameters used by the algorithm.
     */
    @Override
    public List<String> getParameters() {
        List<String> params = new ArrayList<>();

        // BOSS
        params.add(Params.USE_BES_DEFAULT_TRUE);
        params.add(Params.USE_DATA_ORDER);
        params.add(Params.NUM_STARTS);

        // GRaSP (used only when starting with GRaSP)
        params.add(Params.GRASP_USE_RASKUTTI_UHLER);

        // FCIT
        params.add(Params.FCIT_STARTS_WITH);
        params.add(Params.COMPLETE_RULE_SET_USED);
        params.add(Params.DEPTH);
        params.add(Params.MAX_DISCRIMINATING_PATH_LENGTH);
        params.add(Params.RB_RADIUS);
        params.add(Params.RECURSIVE_DEPTH);
        params.add(Params.TEST_TIMEOUT);
        params.add(Params.LV_HEURISTIC_ONLY);
        params.add(Params.FCITSL_ALLOW_CLASS_ESCAPE);
        params.add(Params.EXCLUDE_SELECTION_BIAS);
        params.add(Params.SCORE_CHECK_PENALTY_DISCOUNT);

        // General
        params.add(Params.TIME_LAG);
        params.add(Params.TIME_LAG_REPLICATING_GRAPH);

        params.add(Params.VERBOSE);

        return params;
    }

    /**
     * Retrieves the knowledge object associated with this method.
     *
     * @return The knowledge object.
     */
    @Override
    public Knowledge getKnowledge() {
        return this.knowledge;
    }

    /**
     * Sets the knowledge object associated with this method.
     *
     * @param knowledge the knowledge object to be set
     */
    @Override
    public void setKnowledge(Knowledge knowledge) {
        this.knowledge = new Knowledge(knowledge);
    }

    /**
     * Retrieves the ScoreWrapper object associated with this method.
     *
     * @return The ScoreWrapper object associated with this method.
     */
    @Override
    public ScoreWrapper getScoreWrapper() {
        return this.score;
    }

    /**
     * Sets the score wrapper for the algorithm.
     *
     * @param score the score wrapper.
     */
    @Override
    public void setScoreWrapper(ScoreWrapper score) {
        this.score = score;
    }

    @Override
    public IndependenceWrapper getIndependenceWrapper() {
        return test;
    }

    @Override
    public void setIndependenceWrapper(IndependenceWrapper independenceWrapper) {
        this.test = independenceWrapper;
    }
}

