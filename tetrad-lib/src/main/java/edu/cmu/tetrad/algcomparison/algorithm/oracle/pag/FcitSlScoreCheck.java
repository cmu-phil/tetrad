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
import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.data.DataType;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.util.Parameters;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;


/**
 * FCIT-SL-Score-Check, an experimental FCIT-SL with a score check on each candidate; its search class was removed
 * in Tetrad 8.0.1.
 * <p>
 * <b>Backward compatibility only, and not runnable.</b> This class was never listed in the algorithm chooser of a
 * release. It is retained under its original name, with its fields and its serial version, so that a session that
 * refers to it by this class name still loads: without it the whole session fails to open, not merely this box.
 * <p>
 * The search class it wrapped no longer exists, so running it throws {@link UnsupportedOperationException} with an
 * explanation rather than returning a graph that was computed some other way. A restored session opens, shows
 * whatever graph it had stored, and reports the removal if the search is re-run. FCIT-SL ({@link FcitSl}) is the
 * current algorithm; it has no score check. FCIT-ZM ({@link FcitZm}) and FCIT ({@link Fcit}) offer one as
 * correctness option 2.
 *
 * @author josephramsey
 * @version $Id: $Id
 */
// Off the interface (no @Algorithm annotation), and since Tetrad 8.0.1 a stub: kept only so that saved sessions
// that refer to it still load.
//@edu.cmu.tetrad.annotation.Algorithm(
//        name = "FCIT-SL-Score-Check",
//        command = "fcit-sl-score-check",
//        algoType = AlgType.allow_latent_common_causes
//)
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
     * Always throws, because the search class this wrapper ran was removed in Tetrad 8.0.1.
     *
     * @param dataModel  ignored
     * @param parameters ignored
     * @return never returns
     */
    @Override
    public Graph runSearch(DataModel dataModel, Parameters parameters) {
        throw new UnsupportedOperationException("FCIT-SL-Score-Check was removed in Tetrad 8.0.1 and cannot be re-run. "
                                                + "This class exists only so that sessions saved by earlier versions "
                                                + "still open; the graph stored in the session is unaffected. "
                                                + "Use FCIT-SL, or FCIT-ZM or FCIT with correctness option 2 (the score step).");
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
        return "FCIT-SL-Score-Check (removed in Tetrad 8.0.1; retained so that older sessions load, not runnable)";
    }

    /**
     * Retrieves the data type required by the search algorithm.
     *
     * @return The data type required by the search algorithm.
     */
    @Override
    public DataType getDataType() {
        return DataType.Mixed;
    }

    /**
     * Retrieves the list of parameters used by the algorithm.
     *
     * @return The list of parameters used by the algorithm.
     */
    @Override
    public List<String> getParameters() {
        return new ArrayList<>();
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

