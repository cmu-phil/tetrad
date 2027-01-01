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
 * Wrapper for LV-GRaSP: GRaSP, then covered tucks from GRaSP's order, with each order made into a MAG one
 * variable at a time by edge deletion and the orientation rules, and the best-scoring MAG kept. No independence
 * test from data is used anywhere. See {@link edu.cmu.tetrad.search.LvGrasp} for the search and for what is and
 * is not established about it.
 *
 * <p>A score is taken. GRaSP runs on it, and MAGs are scored by the imset MAG score built from it; the exact
 * Gaussian MAG BIC is an option with the SEM BIC score. Background knowledge is supported. With no data and a
 * true graph the search runs from the graph's m-separation oracle.</p>
 *
 * @author Claude
 */
@edu.cmu.tetrad.annotation.Algorithm(
        name = "LV-GRaSP",
        command = "lv-grasp",
        algoType = AlgType.allow_latent_common_causes
)
@Bootstrapping
@Experimental
public class LvGrasp extends AbstractLvPermutationAlgorithm {

    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * Blank constructor, used for reflection; do not delete. The score is SEM BIC until one is set.
     */
    public LvGrasp() {
    }

    /**
     * Constructs the search with a score.
     *
     * @param score the score; null for SEM BIC.
     */
    public LvGrasp(ScoreWrapper score) {
        super(score);
    }

    @Override
    protected String name() {
        return "LV-GRaSP";
    }

    /**
     * Runs the search.
     *
     * @param dataModel  a data set or a covariance matrix of a kind the score takes, or null to run from the true
     *                   graph as an oracle.
     * @param parameters the parameters of the search.
     * @return the PAG of the best MAG found.
     * @throws InterruptedException if the search is interrupted.
     */
    @Override
    public Graph runSearch(DataModel dataModel, Parameters parameters) throws InterruptedException {
        requireDataOrGraph(dataModel);
        edu.cmu.tetrad.search.LvGrasp search;

        if (dataModel == null) {
            search = new edu.cmu.tetrad.search.LvGrasp(trueGraph());
        } else if (usesExactScore(dataModel, parameters)) {
            search = new edu.cmu.tetrad.search.LvGrasp(covarianceOf(dataModel),
                    parameters.getDouble(Params.PENALTY_DISCOUNT));
        } else {
            search = new edu.cmu.tetrad.search.LvGrasp(getScoreWrapper().getScore(dataModel, parameters));
        }

        search.setGreedyStage(parameters.getBoolean(Params.LV_GREEDY_STAGE));
        search.setMaxGraphsPerStage(parameters.getInt(Params.LV_MAX_GRAPHS_PER_STAGE));
        search.setCoveredDepth(parameters.getInt(Params.LV_COVERED_DEPTH));
        search.setSkipRepeatedDags(parameters.getBoolean(Params.LV_SKIP_REPEATED_DAGS));
        search.setStartWithBoss(parameters.getBoolean(Params.LV_START_WITH_BOSS));
        search.setUseBes(parameters.getBoolean(Params.USE_BES_DEFAULT_TRUE));
        search.setGraspDepth(parameters.getInt(Params.GRASP_DEPTH));
        search.setGraspSingularDepth(parameters.getInt(Params.GRASP_SINGULAR_DEPTH));
        search.setGraspNonSingularDepth(parameters.getInt(Params.GRASP_NONSINGULAR_DEPTH));
        search.setGraspOrdered(parameters.getBoolean(Params.GRASP_ORDERED_ALG));
        search.setUseDataOrder(parameters.getBoolean(Params.USE_DATA_ORDER));
        search.setNumStarts(parameters.getInt(Params.NUM_STARTS));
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
        return "LV-GRaSP (GRaSP, then covered tucks with each order made into a MAG by staged edge deletion, no "
               + "tests) using " + getScoreWrapper().getDescription();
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
        params.add(Params.LV_COVERED_DEPTH);
        params.add(Params.LV_SKIP_REPEATED_DAGS);
        params.add(Params.MAG_DESCENT_EXACT_SCORE);
        params.add(Params.LV_START_WITH_BOSS);
        params.add(Params.USE_BES_DEFAULT_TRUE);
        params.add(Params.GRASP_DEPTH);
        params.add(Params.GRASP_SINGULAR_DEPTH);
        params.add(Params.GRASP_NONSINGULAR_DEPTH);
        params.add(Params.GRASP_ORDERED_ALG);
        params.add(Params.USE_DATA_ORDER);
        params.add(Params.NUM_STARTS);
        params.add(Params.TIERED_BACKGROUND_KNOWLEDGE);
        params.add(Params.VERBOSE);
        return params;
    }
}
