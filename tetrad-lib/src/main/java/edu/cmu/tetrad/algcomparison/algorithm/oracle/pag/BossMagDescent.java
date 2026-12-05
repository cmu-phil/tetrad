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

import edu.cmu.tetrad.algcomparison.algorithm.AbstractBootstrapAlgorithm;
import edu.cmu.tetrad.algcomparison.algorithm.Algorithm;
import edu.cmu.tetrad.algcomparison.algorithm.LatentStructureAlgorithm;
import edu.cmu.tetrad.algcomparison.algorithm.ReturnsBootstrapGraphs;
import edu.cmu.tetrad.algcomparison.algorithm.TakesCovarianceMatrix;
import edu.cmu.tetrad.algcomparison.independence.TakesGraph;
import edu.cmu.tetrad.algcomparison.utils.AcceptsKnowledge;
import edu.cmu.tetrad.annotation.AlgType;
import edu.cmu.tetrad.annotation.Bootstrapping;
import edu.cmu.tetrad.annotation.Experimental;
import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DataType;
import edu.cmu.tetrad.data.ICovarianceMatrix;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;

/**
 * Wrapper for BOSS-MAG Descent: BOSS, then a score-only backward step in MAG space, with no independence test
 * anywhere. See {@link edu.cmu.tetrad.search.BossMagDescent} for the search and for what is and is
 * not established about it.
 *
 * <p>No test and no score are taken. The BOSS step uses the linear Gaussian BIC and the backward step the Gaussian
 * MAG BIC, both built from the data with the one shared penalty discount, so that the two steps agree on what an edge
 * costs. The input is a continuous data set or a covariance matrix.</p>
 *
 * <p>Background knowledge is supported: it is given to the BOSS step, kept by every move of the backward step, and
 * used in the final conversion to a PAG.</p>
 *
 * <p>With no data and a true graph, set by {@link #setGraph(Graph)}, the search runs from the graph's m-separation
 * oracle. In the interface that is a Search box whose parent is a graph and not data.</p>
 *
 * @author Claude
 */
@edu.cmu.tetrad.annotation.Algorithm(
        name = "BOSS-MAG Descent",
        command = "boss-mag-descent",
        algoType = AlgType.allow_latent_common_causes,
        dataType = {DataType.Continuous, DataType.Covariance, DataType.Graph}
)
@Bootstrapping
@Experimental
public class BossMagDescent extends AbstractBootstrapAlgorithm implements Algorithm, ReturnsBootstrapGraphs,
        TakesCovarianceMatrix, LatentStructureAlgorithm, AcceptsKnowledge, TakesGraph {

    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * The knowledge. A session saved before this field existed reads it back as null, which is treated as no
     * knowledge.
     */
    private Knowledge knowledge = new Knowledge();

    /**
     * The true graph, for a run from an oracle. Set by the search runner, before each run, when the search is
     * given a graph and no data. Not saved with a session; the runner supplies it again.
     */
    private transient Graph trueGraph;

    /**
     * Blank constructor, used for reflection; do not delete.
     */
    public BossMagDescent() {
    }

    /**
     * Runs the search.
     *
     * @param dataModel  a continuous data set or a covariance matrix.
     * @param parameters the parameters of the search.
     * @return the PAG of the final MAG.
     * @throws InterruptedException if the search is interrupted.
     */
    @Override
    public Graph runSearch(DataModel dataModel, Parameters parameters) throws InterruptedException {
        edu.cmu.tetrad.search.BossMagDescent search;

        if (dataModel == null) {
            // No data: run from the m-separation oracle of the graph the runner supplied.
            if (this.trueGraph == null) {
                throw new IllegalArgumentException("BOSS-MAG Descent needs a continuous data set or a covariance "
                                                   + "matrix, or else a true graph to use as an oracle.");
            }
            search = new edu.cmu.tetrad.search.BossMagDescent(this.trueGraph);
        } else if (dataModel instanceof ICovarianceMatrix cov) {
            search = new edu.cmu.tetrad.search.BossMagDescent(cov);
        } else if (dataModel instanceof DataSet dataSet && dataSet.isContinuous()) {
            search = new edu.cmu.tetrad.search.BossMagDescent(dataSet);
        } else {
            throw new IllegalArgumentException("BOSS-MAG Descent expects a continuous data set or a covariance "
                                               + "matrix.");
        }

        search.setPenaltyDiscount(parameters.getDouble(Params.PENALTY_DISCOUNT));
        search.setUseBes(parameters.getBoolean(Params.USE_BES_DEFAULT_TRUE));
        search.setNumStarts(parameters.getInt(Params.NUM_STARTS));
        search.setMaxMarkChanges(parameters.getInt(Params.MAG_DESCENT_MAX_MARK_CHANGES));
        search.setMaxStatesPerPass(parameters.getInt(Params.MAG_DESCENT_MAX_STATES_PER_PASS));
        search.setMarkChangeMargin(parameters.getDouble(Params.MAG_DESCENT_MARK_CHANGE_MARGIN));
        search.setVerbose(parameters.getBoolean(Params.VERBOSE));
        search.setKnowledge(parameters.getBoolean(Params.TIERED_BACKGROUND_KNOWLEDGE)
                ? getKnowledge().asTieredBackgroundKnowledgeFor(dataModel) : getKnowledge());

        return search.search();
    }

    /**
     * Returns the comparison graph: the PAG of the true DAG.
     *
     * @param graph the true directed graph, if there is one.
     * @return the comparison graph.
     */
    @Override
    public Graph getComparisonGraph(Graph graph) {
        return GraphTransforms.dagToPag(graph, false);
    }

    /**
     * Returns a short, one-line description of this algorithm.
     *
     * @return the description.
     */
    @Override
    public String getDescription() {
        return "BOSS-MAG Descent (BOSS, then score-only edge deletion in MAG space; Gaussian MAG BIC, no tests)";
    }

    /**
     * Returns the data type the search needs.
     *
     * @return continuous.
     */
    @Override
    public DataType getDataType() {
        return DataType.Continuous;
    }

    /**
     * Sets the true graph for a run from an oracle. Used only when the search is run with no data.
     *
     * @param graph a DAG, which may have latent variables, or a MAG.
     */
    @Override
    public void setGraph(Graph graph) {
        this.trueGraph = graph;
    }

    /**
     * Returns the knowledge.
     *
     * @return the knowledge; never null.
     */
    @Override
    public Knowledge getKnowledge() {
        if (this.knowledge == null) this.knowledge = new Knowledge();
        return this.knowledge;
    }

    /**
     * Sets the knowledge.
     *
     * @param knowledge the knowledge.
     */
    @Override
    public void setKnowledge(Knowledge knowledge) {
        this.knowledge = knowledge == null ? new Knowledge() : new Knowledge(knowledge);
    }

    /**
     * Returns the parameters of the search.
     *
     * @return the parameter names.
     */
    @Override
    public List<String> getParameters() {
        List<String> params = new ArrayList<>();
        params.add(Params.PENALTY_DISCOUNT);
        params.add(Params.USE_BES_DEFAULT_TRUE);
        params.add(Params.NUM_STARTS);
        params.add(Params.MAG_DESCENT_MAX_MARK_CHANGES);
        params.add(Params.MAG_DESCENT_MAX_STATES_PER_PASS);
        params.add(Params.MAG_DESCENT_MARK_CHANGE_MARGIN);
        params.add(Params.TIERED_BACKGROUND_KNOWLEDGE);
        params.add(Params.VERBOSE);
        return params;
    }
}
