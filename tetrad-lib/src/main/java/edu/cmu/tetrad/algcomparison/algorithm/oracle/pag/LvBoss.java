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
 * Wrapper for LV-BOSS: BOSS, then BOSS's DAG, and optionally further DAGs of its Markov equivalence class, made
 * into a MAG one variable at a time by edge deletion and the orientation rules; the best-scoring MAG is kept. No
 * independence test from data is used anywhere. See {@link edu.cmu.tetrad.search.LvBoss} for the search and for
 * what is and is not established about it.
 *
 * <p>A score is taken. DAGs are scored by it, and MAGs by the imset MAG score built from it; the exact Gaussian
 * MAG BIC is an option with the SEM BIC score. Background knowledge is supported. With no data and a true graph
 * the search runs from the graph's m-separation oracle.</p>
 *
 * @author Claude
 */
@edu.cmu.tetrad.annotation.Algorithm(
        name = "LV-BOSS",
        command = "lv-boss",
        algoType = AlgType.allow_latent_common_causes
)
@Bootstrapping
@Experimental
public class LvBoss extends AbstractLvPermutationAlgorithm {

    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * Constructs the wrapper with the SEM BIC score.
     */
    public LvBoss() {
    }

    /**
     * Constructs the wrapper with a score.
     *
     * @param score the score wrapper.x
     */
    public LvBoss(ScoreWrapper score) {
        super(score);
    }

    @Override
    protected String name() {
        return "LV-BOSS";
    }

    @Override
    public Graph runSearch(DataModel dataModel, Parameters parameters) throws InterruptedException {
        requireDataOrGraph(dataModel);
        edu.cmu.tetrad.search.LvBoss search;

        if (dataModel == null) {
            search = new edu.cmu.tetrad.search.LvBoss(trueGraph());
        } else if (usesExactScore(dataModel, parameters)) {
            search = new edu.cmu.tetrad.search.LvBoss(covarianceOf(dataModel),
                    parameters.getDouble(Params.PENALTY_DISCOUNT));
        } else {
            search = new edu.cmu.tetrad.search.LvBoss(getScoreWrapper().getScore(dataModel, parameters));
        }

        search.setGreedyStage(parameters.getBoolean(Params.LV_GREEDY_STAGE));
        search.setMaxGraphsPerStage(parameters.getInt(Params.LV_MAX_GRAPHS_PER_STAGE));
        search.setNumDags(parameters.getInt(Params.MAG_DESCENT_STAGED_DAGS));
        search.setUseBes(parameters.getBoolean(Params.USE_BES_DEFAULT_TRUE));
        search.setNumStarts(parameters.getInt(Params.NUM_STARTS));
        search.setVerbose(parameters.getBoolean(Params.VERBOSE));
        search.setKnowledge(knowledgeFor(dataModel, parameters));
        return search.search();
    }

    @Override
    public String getDescription() {
        return "LV-BOSS (BOSS, then its DAG made into a MAG by staged edge deletion, no tests) using "
               + getScoreWrapper().getDescription();
    }

    @Override
    public List<String> getParameters() {
        List<String> params = new ArrayList<>();
        params.add(Params.LV_GREEDY_STAGE);
        params.add(Params.LV_MAX_GRAPHS_PER_STAGE);
        params.add(Params.MAG_DESCENT_STAGED_DAGS);
        params.add(Params.MAG_DESCENT_EXACT_SCORE);
        params.add(Params.USE_BES_DEFAULT_TRUE);
        params.add(Params.NUM_STARTS);
        params.add(Params.TIERED_BACKGROUND_KNOWLEDGE);
        params.add(Params.VERBOSE);
        return params;
    }
}
