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
import edu.cmu.tetrad.annotation.Bootstrapping;
import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.data.DataType;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.util.Parameters;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;


/**
 * BFCI-C, an experimental comparison arm of BFCI (sepset projection); its search class was removed in Tetrad 8.0.1.
 * <p>
 * <b>Backward compatibility only, and not runnable.</b> This class was never listed in the algorithm chooser of a
 * release. It is retained under its original name, with its fields and its serial version, so that a session that
 * refers to it by this class name still loads: without it the whole session fails to open, not merely this box.
 * <p>
 * The search class it wrapped no longer exists, so running it throws {@link UnsupportedOperationException} with an
 * explanation rather than returning a graph that was computed some other way. A restored session opens, shows
 * whatever graph it had stored, and reports the removal if the search is re-run. BFCI ({@link Bfci}) is the current
 * algorithm; its removal step is the formulation this arm tried out.
 *
 * @author josephramsey
 * @version $Id: $Id
 */
// Off the interface (no @Algorithm annotation), and since Tetrad 8.0.1 a stub: kept only so that saved sessions
// that refer to it still load.
@Bootstrapping
@edu.cmu.tetrad.annotation.Experimental
public class BfciC extends AbstractBootstrapAlgorithm implements Algorithm, TakesScoreWrapper,
        TakesIndependenceWrapper, AcceptsKnowledge, ReturnsBootstrapGraphs,
        TakesCovarianceMatrix, LatentStructureAlgorithm {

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
     * A boolean variable that determines whether to exclude selection bias in the BOSS-FCI algorithm.
     * When set to true, the algorithm applies adjustments to handle or mitigate selection bias in the data,
     * potentially improving causal inference in scenarios impacted by such biases.
     * The default value is false, meaning selection bias is not excluded.
     */
    private boolean excludeSelectionBias = false;

    /**
     * No-arg constructor. Used for reflection; do not delete.
     */
    public BfciC() {
        // Used for reflection; do not delete.
    }

    /**
     * Constructs a new BOSS-FCI algorithm using the given test and score.
     *
     * @param test  the independence test to use
     * @param score the score to use
     */
    public BfciC(IndependenceWrapper test, ScoreWrapper score) {
        this.test = test;
        this.score = score;
    }

    /**
     * Always throws, because the search class this wrapper ran was removed in Tetrad 8.0.1.
     *
     * @param dataModel  ignored
     * @param parameters ignored
     * @return never returns
     */
    @Override
    public Graph runSearch(DataModel dataModel, Parameters parameters) {
        throw new UnsupportedOperationException("BFCI-C was removed in Tetrad 8.0.1 and cannot be re-run. This "
                                                + "class exists only so that sessions saved by earlier versions "
                                                + "still open; the graph stored in the session is unaffected. "
                                                + "Use BFCI.");
    }

    /**
     * Retrieves the comparison graph generated by applying the DAG-to-PAG transformation to the given true directed
     * graph.
     *
     * @param graph The true directed graph, if there is one.
     * @return The comparison graph generated by applying the DAG-to-PAG transformation.
     */
    @Override
    public Graph getComparisonGraph(Graph graph) {
        return GraphTransforms.dagToPag(graph, excludeSelectionBias);
    }

    /**
     * Returns a description of the BOSS-FCI algorithm using the description of its independence test and score.
     *
     * @return The description of the algorithm.
     */
    @Override
    public String getDescription() {
        return "BFCI-C (removed in Tetrad 8.0.1; retained so that older sessions load, not runnable)";
    }

    /**
     * Retrieves the data type that the search requires, whether continuous, discrete, or mixed.
     *
     * @return the data type required by the search algorithm
     */
    @Override
    public DataType getDataType() {
        return DataType.Mixed;
    }

    /**
     * Retrieves the list of parameters used for the BOSS-FCI algorithm.
     *
     * @return the list of parameters used for the BOSS-FCI algorithm
     */
    @Override
    public List<String> getParameters() {
        return new ArrayList<>();
    }


    /**
     * Retrieves the knowledge associated with the algorithm.
     *
     * @return the knowledge associated with the algorithm
     */
    @Override
    public Knowledge getKnowledge() {
        return this.knowledge;
    }

    /**
     * Sets the knowledge associated with the algorithm.
     *
     * @param knowledge a knowledge object
     */
    @Override
    public void setKnowledge(Knowledge knowledge) {
        this.knowledge = new Knowledge(knowledge);
    }

    /**
     * Returns the IndependenceWrapper associated with this BOSS-FCI algorithm.
     *
     * @return the IndependenceWrapper object
     */
    @Override
    public IndependenceWrapper getIndependenceWrapper() {
        return this.test;
    }

    /**
     * Sets the IndependenceWrapper object for this algorithm.
     *
     * @param test the IndependenceWrapper object to set
     */
    @Override
    public void setIndependenceWrapper(IndependenceWrapper test) {
        this.test = test;
    }

    /**
     * Retrieves the ScoreWrapper associated with this algorithm.
     *
     * @return The ScoreWrapper object.
     */
    @Override
    public ScoreWrapper getScoreWrapper() {
        return this.score;
    }

    /**
     * Sets the score wrapper for this algorithm.
     *
     * @param score the score wrapper to set
     */
    @Override
    public void setScoreWrapper(ScoreWrapper score) {
        this.score = score;
    }

    /**
     * Sets whether selection bias should be excluded during the search process.
     *
     * @param excludeSelectionBias True to exclude selection bias, false otherwise.
     */
    public void setExcludeSelectionBias(boolean excludeSelectionBias) {
        this.excludeSelectionBias = excludeSelectionBias;
    }
}

