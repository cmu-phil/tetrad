///////////////////////////////////////////////////////////////////////////////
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
///////////////////////////////////////////////////////////////////////////////

package edu.cmu.tetrad.algcomparison.algorithm.oracle.pag;

import edu.cmu.tetrad.algcomparison.score.ScoreWrapper;
import edu.cmu.tetrad.annotation.AlgType;
import edu.cmu.tetrad.annotation.Bootstrapping;
import edu.cmu.tetrad.annotation.Experimental;
import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;

/**
 * Wrapper for LV-SP: every order of the variables is scored by its DAG, and each order with a best-scoring DAG is
 * made into a MAG one variable at a time by edge deletion and the orientation rules; the best-scoring MAG is
 * kept. No independence test from data is used anywhere. Limited to nine variables. See
 * {@link edu.cmu.tetrad.search.LvSp} for the search and for what is and is not established about it.
 *
 * <p>A score is taken. DAGs are scored by it, and MAGs by the imset MAG score built from it; the exact Gaussian
 * MAG BIC is an option with the SEM BIC score. Background knowledge is supported. With no data and a true graph
 * the search runs from the graph's m-separation oracle.</p>
 *
 * @author Claude
 */
@edu.cmu.tetrad.annotation.Algorithm(
        name = "LV-SP",
        command = "lv-sp",
        algoType = AlgType.allow_latent_common_causes
)
@Bootstrapping
@Experimental
public class LvSp extends AbstractLvPermutationAlgorithm {

    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * Blank constructor, used for reflection; do not delete. The score is SEM BIC until one is set.
     */
    public LvSp() {
    }

    /**
     * Constructs the search with a score.
     *
     * @param score the score; null for SEM BIC.
     */
    public LvSp(ScoreWrapper score) {
        super(score);
    }

    @Override
    protected String name() {
        return "LV-SP";
    }

    /**
     * Runs the search.
     *
     * @param dataModel  a data set or a covariance matrix of a kind the score takes, or null to run from the true
     *                   graph as an oracle.
     * @param parameters the parameters of the search.
     * @return the PAG of the best MAG found.
     * @throws InterruptedException     if the search is interrupted.
     * @throws IllegalArgumentException if there are more than nine variables.
     */
    @Override
    public Graph runSearch(DataModel dataModel, Parameters parameters) throws InterruptedException {
        requireDataOrGraph(dataModel);
        edu.cmu.tetrad.search.LvSp search;

        if (dataModel == null) {
            search = new edu.cmu.tetrad.search.LvSp(trueGraph());
        } else if (usesExactScore(dataModel, parameters)) {
            search = new edu.cmu.tetrad.search.LvSp(covarianceOf(dataModel),
                    parameters.getDouble(Params.PENALTY_DISCOUNT));
        } else {
            search = new edu.cmu.tetrad.search.LvSp(getScoreWrapper().getScore(dataModel, parameters));
        }

        search.setGreedyStage(parameters.getBoolean(Params.LV_GREEDY_STAGE));
        search.setMaxGraphsPerStage(parameters.getInt(Params.LV_MAX_GRAPHS_PER_STAGE));
        search.setSkipRepeatedDags(parameters.getBoolean(Params.LV_SKIP_REPEATED_DAGS));
        search.setVerbose(parameters.getBoolean(Params.VERBOSE));
        search.setKnowledge(knowledgeFor(dataModel, parameters));

        return search.search();
    }

    /**
     * Returns a short, one-line description of this algorithm.
     *
     * @return the description.
     */
    @Override
    public String getDescription() {
        return "LV-SP (every order scored by its DAG, the best made into MAGs by staged edge deletion, no tests) "
               + "using " + getScoreWrapper().getDescription();
    }

    /**
     * Returns the parameters of the search.
     *
     * @return the parameter names.
     */
    @Override
    public List<String> getParameters() {
        List<String> params = new ArrayList<>();
        params.add(Params.LV_GREEDY_STAGE);
        params.add(Params.LV_MAX_GRAPHS_PER_STAGE);
        params.add(Params.LV_SKIP_REPEATED_DAGS);
        params.add(Params.MAG_DESCENT_EXACT_SCORE);
        params.add(Params.TIERED_BACKGROUND_KNOWLEDGE);
        params.add(Params.VERBOSE);
        return params;
    }
}
