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
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.algcomparison.utils.AcceptsKnowledge;
import edu.cmu.tetrad.algcomparison.utils.TakesIndependenceWrapper;
import edu.cmu.tetrad.algcomparison.utils.TakesScoreWrapper;
import edu.cmu.tetrad.annotation.AlgType;
import edu.cmu.tetrad.annotation.Bootstrapping;
import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DataType;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.search.test.CachedIndependenceQueries;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.search.utils.TsUtils;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;

/**
 * The Fges-FCI class represents the Greedy Fast Causal Inference algorithm, adjusted as in *-FCI.
 */
@edu.cmu.tetrad.annotation.Algorithm(
        name = "GFCI",
        command = "gfci",
        algoType = AlgType.allow_latent_common_causes
)
@Bootstrapping
public class Gfci extends AbstractBootstrapAlgorithm implements Algorithm, AcceptsKnowledge, TakesScoreWrapper,
        TakesIndependenceWrapper, ReturnsBootstrapGraphs, TakesCovarianceMatrix, LatentStructureAlgorithm {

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
     * The FGES-FCI class represents the Greedy Fast Causal Inference algorithm.
     */
    public Gfci() {
    }

    /**
     * Constructs a new instance of FGES-FCI with the given IndependenceWrapper and ScoreWrapper.
     *
     * @param test  The IndependenceWrapper object to associate with this FGES-FCI instance.
     * @param score The ScoreWrapper object to associate with this FGES-FCI instance.
     */
    public Gfci(IndependenceWrapper test, ScoreWrapper score) {
        this.test = test;
        this.score = score;
    }

    /**
     * Runs the search algorithm to infer the causal graph given a dataset and specified parameters.
     *
     * @param dataModel  The dataset containing the observational data.
     * @param parameters The parameters to configure the search algorithm.
     * @return The inferred causal graph.
     */
    public Graph runSearch(DataModel dataModel, Parameters parameters) throws InterruptedException {
        if (parameters.getInt(Params.TIME_LAG) > 0) {
            if (!(dataModel instanceof DataSet dataSet)) {
                throw new IllegalArgumentException("Expecting a data set for time lagging.");
            }

            DataSet timeSeries = TsUtils.createLagData(dataSet, parameters.getInt(Params.TIME_LAG), knowledge);
            if (dataSet.getName() != null) {
                timeSeries.setName(dataSet.getName());
            }
            dataModel = timeSeries;
            knowledge = timeSeries.getKnowledge();
        }

        IndependenceTest test1 = this.test.getTest(dataModel, parameters);
        test1 = new CachedIndependenceQueries(test1);
        Score score = this.score.getScore(dataModel, parameters);
        edu.cmu.tetrad.search.Gfci search = new edu.cmu.tetrad.search.Gfci(test1, score);
        search.setDepth(parameters.getInt(Params.DEPTH));
        search.setMaxDegree(parameters.getInt(Params.MAX_DEGREE));
        search.setKnowledge(parameters.getBoolean(Params.TIERED_BACKGROUND_KNOWLEDGE)
                ? this.knowledge.asTieredBackgroundKnowledgeFor(dataModel) : this.knowledge);
        search.setVerbose(parameters.getBoolean(Params.VERBOSE));
        search.setLogFinalOrientations(parameters.getBoolean(Params.LOG_FINAL_ORIENTATIONS));
        search.setMaxDiscriminatingPathLength(parameters.getInt(Params.MAX_DISCRIMINATING_PATH_LENGTH));
        search.setMaxPossibleDsepPathLength(parameters.getInt(Params.MAX_POSSIBLE_SEP_PATH_LENGTH));
        search.setCompleteRuleSetUsed(parameters.getBoolean(Params.COMPLETE_RULE_SET_USED));
        search.setExcludeSelectionBias(parameters.getBoolean(Params.EXCLUDE_SELECTION_BIAS));
        search.setUsePossibleDsep(parameters.getBoolean(Params.DO_POSSIBLE_DSEP));
        search.setCorrectnessOption(parameters.getInt(Params.FCIT_CORRECTNESS), score,
                parameters.getDouble(Params.IMAP_ALPHA), parameters.getBoolean(Params.USE_SATURATING_STEP));
        search.setNumThreads(parameters.getInt(Params.NUM_THREADS));
        search.setOut(System.out);

        return search.search();
    }

    /**
     * Retrieves the comparison graph by transforming the true directed graph (if there is one) into a partially
     * directed acyclic graph (PAG).
     *
     * @param graph The true directed graph, if there is one.
     * @return The comparison graph in the form of a partially directed acyclic graph (PAG).
     */
    @Override
    public Graph getComparisonGraph(Graph graph) {
        return GraphTransforms.dagToPag(graph, false);
    }

    /**
     * Returns a description of the FGES-FCI algorithm using the description of the independence test and score
     * associated with it.
     *
     * @return The description of the algorithm.
     */
    @Override
    public String getDescription() {
        return "GFCI using " + this.test.getDescription() + " and " + this.score.getDescription();
    }

    /**
     * Retrieves the data type required for the search algorithm.
     *
     * @return The data type required for the search algorithm.
     */
    @Override
    public DataType getDataType() {
        return this.test.getDataType();
    }

    /**
     * Returns a list of parameters used to configure the search algorithm.
     *
     * @return The list of parameters used to configure the search algorithm.
     */
    @Override
    public List<String> getParameters() {
        List<String> parameters = new ArrayList<>();

        parameters.add(Params.DEPTH);
        parameters.add(Params.MAX_DEGREE);
        parameters.add(Params.MAX_DISCRIMINATING_PATH_LENGTH);
        parameters.add(Params.MAX_POSSIBLE_SEP_PATH_LENGTH);
        parameters.add(Params.COMPLETE_RULE_SET_USED);
        parameters.add(Params.EXCLUDE_SELECTION_BIAS);
        parameters.add(Params.DO_POSSIBLE_DSEP);
        parameters.add(Params.FCIT_CORRECTNESS);
        parameters.add(Params.USE_SATURATING_STEP);
        parameters.add(Params.IMAP_ALPHA);
        parameters.add(Params.TIME_LAG);
        parameters.add(Params.NUM_THREADS);

        parameters.add(Params.TIERED_BACKGROUND_KNOWLEDGE);
        parameters.add(Params.VERBOSE);
        parameters.add(Params.LOG_FINAL_ORIENTATIONS);
        return parameters;
    }

    /**
     * Retrieves the Knowledge object associated with this instance.
     *
     * @return The Knowledge object associated with this instance.
     */
    @Override
    public Knowledge getKnowledge() {
        return this.knowledge;
    }

    /**
     * Sets the Knowledge object associated with this instance.
     *
     * @param knowledge The Knowledge object to be set.
     */
    @Override
    public void setKnowledge(Knowledge knowledge) {
        this.knowledge = new Knowledge(knowledge);
    }

    /**
     * Retrieves the ScoreWrapper associated with this instance.
     *
     * @return The ScoreWrapper associated with this instance.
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

    /**
     * Returns the independence wrapper associated with this instance.
     *
     * @return The independence wrapper.
     */
    @Override
    public IndependenceWrapper getIndependenceWrapper() {
        return this.test;
    }

    /**
     * Sets the independence wrapper for the algorithm.
     *
     * @param test the independence wrapper to set
     */
    @Override
    public void setIndependenceWrapper(IndependenceWrapper test) {
        this.test = test;
    }
}

