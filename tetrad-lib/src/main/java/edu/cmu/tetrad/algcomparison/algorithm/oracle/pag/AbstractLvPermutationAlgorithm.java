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
import edu.cmu.tetrad.algcomparison.score.ScoreWrapper;
import edu.cmu.tetrad.algcomparison.score.SemBicScore;
import edu.cmu.tetrad.algcomparison.utils.AcceptsKnowledge;
import edu.cmu.tetrad.algcomparison.utils.TakesScoreWrapper;
import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DataType;
import edu.cmu.tetrad.data.ICovarianceMatrix;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.data.SimpleDataLoader;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;

import java.io.Serial;

/**
 * What the wrappers for LV-GRaSP and LV-SP share: the score, the knowledge, the true graph for a run from an
 * oracle, and the choice between the imset MAG score and the exact Gaussian MAG BIC.
 *
 * <p>A score is taken, and no test. With no data and a true graph, set by {@link #setGraph(Graph)}, the search
 * runs from the graph's m-separation oracle. In the interface that is a Search box whose parent is a graph and
 * not data.</p>
 *
 * @author Claude
 */
public abstract class AbstractLvPermutationAlgorithm extends AbstractBootstrapAlgorithm implements Algorithm,
        ReturnsBootstrapGraphs, TakesCovarianceMatrix, LatentStructureAlgorithm, AcceptsKnowledge, TakesGraph,
        TakesScoreWrapper {

    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * The knowledge.
     */
    private Knowledge knowledge = new Knowledge();

    /**
     * The true graph, for a run from an oracle. Set by the search runner, before each run, when the search is
     * given a graph and no data. Not saved with a session; the runner supplies it again.
     */
    private transient Graph trueGraph;

    /**
     * The score.
     */
    private ScoreWrapper score;

    /**
     * Constructs the algorithm with the SEM BIC score.
     */
    protected AbstractLvPermutationAlgorithm() {
    }

    /**
     * Constructs the algorithm with a score.
     *
     * @param score the score; null for SEM BIC.
     */
    protected AbstractLvPermutationAlgorithm(ScoreWrapper score) {
        this.score = score;
    }

    /**
     * The name of the algorithm, for messages.
     *
     * @return the name.
     */
    protected abstract String name();

    /**
     * The true graph for a run from an oracle.
     *
     * @return the graph, or null.
     */
    protected Graph trueGraph() {
        return this.trueGraph;
    }

    /**
     * Checks that there is something to run from.
     *
     * @param dataModel the data, or null.
     */
    protected void requireDataOrGraph(DataModel dataModel) {
        if (dataModel == null && this.trueGraph == null) {
            throw new IllegalArgumentException(name() + " needs data, or else a true graph to use as an oracle.");
        }
    }

    /**
     * Whether MAGs are scored by the exact Gaussian MAG BIC in place of the imset MAG score. Only if asked for:
     * the parameter, off by default, is on, the score is SEM BIC, and the data are a covariance matrix or a
     * continuous data set with no missing values.
     *
     * @param dataModel  the data.
     * @param parameters the parameters.
     * @return true if the exact score is used.
     */
    protected boolean usesExactScore(DataModel dataModel, Parameters parameters) {
        if (!parameters.getBoolean(Params.MAG_DESCENT_EXACT_SCORE)) return false;
        if (getScoreWrapper().getClass() != SemBicScore.class) return false;
        if (dataModel instanceof ICovarianceMatrix) return true;
        return dataModel instanceof DataSet dataSet && dataSet.isContinuous() && !dataSet.existsMissingValue();
    }

    /**
     * The covariance matrix of the data, for the exact score.
     *
     * @param dataModel a covariance matrix or a continuous data set.
     * @return the covariance matrix.
     */
    protected ICovarianceMatrix covarianceOf(DataModel dataModel) {
        return dataModel instanceof ICovarianceMatrix cov ? cov : SimpleDataLoader.getCovarianceMatrix(dataModel, true);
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
     * Returns the data type the search needs, which is the score's.
     *
     * @return the data type of the score.
     */
    @Override
    public DataType getDataType() {
        return getScoreWrapper().getDataType();
    }

    /**
     * Returns the score. Never null: with no score set it is SEM BIC.
     *
     * @return the score.
     */
    @Override
    public ScoreWrapper getScoreWrapper() {
        if (this.score == null) this.score = new SemBicScore();
        return this.score;
    }

    /**
     * Sets the score.
     *
     * @param score the score; null for SEM BIC.
     */
    @Override
    public void setScoreWrapper(ScoreWrapper score) {
        this.score = score;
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
     * The knowledge a search is given: the knowledge as it is, or, if the parameters ask for it, the same tiers
     * read as the tiered background knowledge of Andrews, Spirtes and Cooper (2020), in which an edge across
     * tiers is directed from the earlier variable to the later.
     *
     * @param dataModel  the data, or null when the search runs from a graph.
     * @param parameters the parameters.
     * @return the knowledge for the search.
     * @throws IllegalArgumentException if the tiered reading is asked for and the knowledge is not of that sort.
     */
    protected Knowledge knowledgeFor(DataModel dataModel, Parameters parameters) {
        return parameters.getBoolean(Params.TIERED_BACKGROUND_KNOWLEDGE)
                ? getKnowledge().asTieredBackgroundKnowledgeFor(dataModel) : getKnowledge();
    }
}
