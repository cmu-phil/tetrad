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
import edu.cmu.tetrad.search.score.MagImsetBicScorer;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.TetradLogger;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;

/**
 * Deprecating this for performqnce issues. jdramsey 2026-12-10
 *
 * Wrapper for BOSS-MD, short for BOSS-MAG Descent, which was its name in the interface in the first beta versions
 * of 8.0.1: BOSS, then a score-only backward step in MAG space, with no independence test
 * anywhere. See {@link edu.cmu.tetrad.search.BossMagDescent} for the search and for what is and is
 * not established about it.
 *
 * <p>A score is taken, and no test. BOSS runs on the chosen score, and the backward step uses the imset MAG score
 * built from the same score, {@link MagImsetBicScorer}, whatever the score is, SEM BIC included. All of the
 * score's own settings apply. This is what takes the search beyond the linear model: a Degenerate Gaussian score
 * for mixed data, a basis function score for nonlinear relations, a discrete score. See that class for what is
 * and is not established about the imset score.</p>
 *
 * <p>The exact Gaussian MAG BIC, its likelihood from RICF, is kept as an option for comparison: the parameter
 * {@code magDescentExactScore}, off by default. It applies only with the SEM BIC score and complete continuous
 * data or a covariance matrix. The BOSS step then uses the plain linear Gaussian BIC, and both steps use the
 * score's penalty discount; the other settings of the SEM BIC score are not used. This is what the search did
 * before it took a score.</p>
 *
 * <p>A session saved before this search took a score has none; it is read as SEM BIC. Run again it uses the
 * imset score unless the parameter is turned on.</p>
 *
 * <p>Background knowledge is supported: it is given to the BOSS step, kept by every move of the backward step, and
 * used in the final conversion to a PAG.</p>
 *
 * <p>With no data and a true graph, set by {@link #setGraph(Graph)}, the search runs from the graph's m-separation
 * oracle. In the interface that is a Search box whose parent is a graph and not data.</p>
 *
 * @author Claude
 * @deprecated As of 8.0.1, in favor of {@link LvGrasp} and {@link LvSp}, which keep the part of this search for
 * which there is a correctness argument and drop the rest. The class is kept, with its annotation, so that saved
 * sessions that used it still load; being deprecated, it is no longer offered in the interface.
 */
// Not listed in the interface since 2026-12-10 (no @Algorithm annotation). The class is kept, and works when
// built directly, and sessions saved with it still load. To list it again, restore the three commented lines of
// annotation below and the manual entry.

@edu.cmu.tetrad.annotation.Algorithm(
        name = "BOSS-MD",
        command = "boss-mag-descent",
        algoType = AlgType.allow_latent_common_causes
)
@Bootstrapping
@Experimental
@Deprecated(since = "8.0.1", forRemoval = false)
public class BossMagDescent extends AbstractBootstrapAlgorithm implements Algorithm, ReturnsBootstrapGraphs,
        TakesCovarianceMatrix, LatentStructureAlgorithm, AcceptsKnowledge, TakesGraph, TakesScoreWrapper {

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
     * The score. A session saved before this field existed reads it back as null, which is treated as the SEM BIC
     * score; see {@link #getScoreWrapper()}.
     */
    private ScoreWrapper score;

    /**
     * Blank constructor, used for reflection; do not delete. The score is SEM BIC until one is set.
     */
    public BossMagDescent() {
    }

    /**
     * Constructs the search with a score.
     *
     * @param score the score; null for SEM BIC.
     */
    public BossMagDescent(ScoreWrapper score) {
        this.score = score;
    }

    /**
     * Runs the search.
     *
     * @param dataModel  a data set or a covariance matrix of a kind the score takes, or null to run from the true
     *                   graph as an oracle.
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
                throw new IllegalArgumentException("BOSS-MD needs data, or else a true graph to use as "
                                                   + "an oracle.");
            }
            search = new edu.cmu.tetrad.search.BossMagDescent(this.trueGraph);
        } else if (usesExactScore(dataModel, parameters)) {
            // The exact Gaussian MAG BIC, with BOSS on the plain linear Gaussian BIC at the same penalty discount.
            search = dataModel instanceof ICovarianceMatrix cov
                    ? new edu.cmu.tetrad.search.BossMagDescent(cov)
                    : new edu.cmu.tetrad.search.BossMagDescent((DataSet) dataModel);
            search.setPenaltyDiscount(parameters.getDouble(Params.PENALTY_DISCOUNT));
        } else {
            // BOSS on the chosen score, and the imset MAG score built from it.
            search = new edu.cmu.tetrad.search.BossMagDescent(getScoreWrapper().getScore(dataModel, parameters));
        }

        search.setStaged(isStaged());
        if (isStaged()) search.setStagedDags(parameters.getInt(Params.MAG_DESCENT_STAGED_DAGS));
        if (isStaged()) {
            search.setStagedByRules(parameters.getBoolean(Params.MAG_DESCENT_STAGED_BY_RULES));
            search.setStagedAllCompletions(parameters.getBoolean(Params.MAG_DESCENT_STAGED_ALL_COMPLETIONS));
            search.setStagedExhaustive(parameters.getBoolean(Params.MAG_DESCENT_STAGED_EXHAUSTIVE));
            search.setLocalMarkChanges(parameters.getBoolean(Params.MAG_DESCENT_LOCAL_MARK_CHANGES));
        }
        search.setUseBes(parameters.getBoolean(Params.USE_BES_DEFAULT_TRUE));
        search.setNumStarts(parameters.getInt(Params.NUM_STARTS));
        search.setMaxMarkChanges(parameters.getInt(Params.MAG_DESCENT_MAX_MARK_CHANGES));
        search.setMaxStatesPerPass(parameters.getInt(Params.MAG_DESCENT_MAX_STATES_PER_PASS));
        search.setMarkChangeMargin(parameters.getDouble(Params.MAG_DESCENT_MARK_CHANGE_MARGIN));
        search.setVerbose(parameters.getBoolean(Params.VERBOSE));
        search.setKnowledge(parameters.getBoolean(Params.TIERED_BACKGROUND_KNOWLEDGE)
                ? getKnowledge().asTieredBackgroundKnowledgeFor(dataModel) : getKnowledge());

        Graph pag = search.search();

        MagImsetBicScorer imset = search.getImsetScorer();

        if (imset != null && parameters.getBoolean(Params.VERBOSE)) {
            TetradLogger.getInstance().log("BOSS-MD: imset MAG score over " + getScoreWrapper().getDescription()
                                           + ". Graphs scored: " + imset.getGraphsScored()
                                           + "; with a head of more than two variables, where the imset score is "
                                           + "not known to be exact: " + imset.getGraphsWithLargeHeads()
                                           + " (largest head " + imset.getLargestHeadSeen() + "); passed over as "
                                           + "too large to score: " + search.getCandidatesRefused() + ".");
        }

        return pag;
    }

    /**
     * Whether the backward step is run in stages, one variable of the BOSS order at a time. Not here; the wrapper
     * for the staged search, {@link BossMagDescentStaged}, says yes.
     *
     * @return false.
     */
    protected boolean isStaged() {
        return false;
    }

    /**
     * Whether the backward step uses the exact Gaussian MAG BIC in place of the imset MAG score. Only if asked
     * for: the parameter, off by default, is on, the score is SEM BIC, and the data are a covariance matrix or a
     * continuous data set with no missing values. In every other case, SEM BIC with the parameter off included,
     * the imset score is used. Several data sets pooled into one search arrive with a pooled score, which is not
     * SEM BIC, and so use the imset score.
     */
    private boolean usesExactScore(DataModel dataModel, Parameters parameters) {
        if (!parameters.getBoolean(Params.MAG_DESCENT_EXACT_SCORE)) return false;
        if (getScoreWrapper().getClass() != SemBicScore.class) return false;
        if (dataModel instanceof ICovarianceMatrix) return true;
        return dataModel instanceof DataSet dataSet && dataSet.isContinuous() && !dataSet.existsMissingValue();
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
        return "BOSS-MD (BOSS-MAG Descent: BOSS, then score-only edge deletion in MAG space, no tests) using "
               + getScoreWrapper().getDescription();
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
     * Returns the score. Never null: a search with no score set, as in a session saved before this search took a
     * score, has SEM BIC.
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
     * Returns the parameters of the search.
     *
     * @return the parameter names.
     */
    @Override
    public List<String> getParameters() {
        List<String> params = new ArrayList<>();
        params.add(Params.MAG_DESCENT_EXACT_SCORE);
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
