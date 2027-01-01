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

import edu.cmu.tetrad.algcomparison.algorithm.AbstractBootstrapAlgorithm;
import edu.cmu.tetrad.algcomparison.algorithm.Algorithm;
import edu.cmu.tetrad.algcomparison.algorithm.LatentStructureAlgorithm;
import edu.cmu.tetrad.algcomparison.algorithm.ReturnsBootstrapGraphs;
import edu.cmu.tetrad.algcomparison.algorithm.TakesCovarianceMatrix;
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
import edu.cmu.tetrad.search.ConditioningSetType;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.search.test.CachedIndependenceQueries;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.search.utils.MarkovCheckGate;
import edu.cmu.tetrad.search.utils.TsUtils;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;

/**
 * FCIT-MC: FCIT with a Markov-check gate. The search is {@link edu.cmu.tetrad.search.Fcit}; what differs from the
 * FCIT wrapper is the warrant for a removal. In place of FCIT's three-way correctness choice, the Markov checker's
 * statistics are computed for the starting graph (the PAG of the BOSS result), and an edge is removed only if the
 * graph after the removal still satisfies the rule of {@link MarkovCheckGate}: each of the Anderson-Darling,
 * Kolmogorov-Smirnov and upper-tail binomial p-values of the implied independencies is at least
 * {@link Params#MARKOV_CHECK_GATE_THRESHOLD}, or is no worse than before the removal. The I-map gate, the score
 * step and the saturating step are all off.
 *
 * <p>Which implied independencies are tested is set by {@link Params#MARKOV_CHECK_GATE_CONDITIONING_SET_TYPE}: the
 * ordered local Markov property (1, the default) or recursive blocking (2), as in the Markov checker.</p>
 *
 * <p>So if the starting graph passes the Markov check at the threshold, the returned graph does too, for the
 * independencies of the type chosen and the test used in the search; not necessarily for the other type. If the starting graph fails, the search cannot
 * repair it; it logs a warning and keeps the failing statistics from getting worse. A smaller penalty discount
 * usually gives a starting graph that passes. A veto keeps an edge that FCIT would have removed, so this trades
 * some adjacency precision for agreement with the Markov checker. See {@link MarkovCheckGate} for what the gate
 * does and does not establish.</p>
 *
 * @author josephramsey
 * @author Claude
 */
@edu.cmu.tetrad.annotation.Algorithm(
        name = "FCIT-MC",
        command = "fcit-mc",
        algoType = AlgType.allow_latent_common_causes
)
@Bootstrapping
@Experimental
public class FcitMarkovChecked extends AbstractBootstrapAlgorithm implements Algorithm, TakesScoreWrapper,
        TakesIndependenceWrapper, AcceptsKnowledge, ReturnsBootstrapGraphs, TakesCovarianceMatrix,
        LatentStructureAlgorithm {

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
     * The Markov-check gate's summary of the start graph of the last search run through this wrapper. Not
     * serialized; null until a search has run.
     */
    private transient MarkovCheckGate.Summary startSummary;

    /**
     * The Markov-check gate's summary of the graph the last search returned. Not serialized; null until a search
     * has run.
     */
    private transient MarkovCheckGate.Summary finalSummary;

    /**
     * Blank constructor, used for reflection; do not delete.
     */
    public FcitMarkovChecked() {
    }

    /**
     * Constructs the algorithm with a test and a score.
     *
     * @param test  The independence test to use.
     * @param score The score to use.
     */
    public FcitMarkovChecked(IndependenceWrapper test, ScoreWrapper score) {
        this.test = test;
        this.score = score;
    }

    /**
     * Runs the search.
     *
     * @param dataModel  The data model to search.
     * @param parameters The parameters of the search.
     * @return The resulting PAG.
     * @throws IllegalArgumentException if the time lag is greater than 0 and the data model is not a data set.
     * @throws InterruptedException     if the search is interrupted.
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

        // As in the FCIT wrapper: the sweep and the gate retest the same facts, and the cache makes that free.
        test = new CachedIndependenceQueries(test);

        edu.cmu.tetrad.search.Fcit fcit = new edu.cmu.tetrad.search.Fcit(test, score);

        // BOSS
        fcit.setUseDataOrder(parameters.getBoolean(Params.USE_DATA_ORDER));
        fcit.setNumStarts(parameters.getInt(Params.NUM_STARTS));
        fcit.setUseBes(parameters.getBoolean(Params.USE_BES_DEFAULT_TRUE));

        // FCIT, as in the FCIT wrapper.
        fcit.setCompleteRuleSetUsed(parameters.getBoolean(Params.COMPLETE_RULE_SET_USED));
        fcit.setDepth(parameters.getInt(Params.DEPTH));
        fcit.setMaxDiscriminatingPathLength(parameters.getInt(Params.MAX_DISCRIMINATING_PATH_LENGTH));
        fcit.setRbRadius(parameters.getInt(Params.RB_RADIUS));
        fcit.setRecursiveDepth(parameters.getInt(Params.RECURSIVE_DEPTH));
        fcit.setExcludeSelectionBias(parameters.getBoolean(Params.EXCLUDE_SELECTION_BIAS));
        fcit.setUseMarkFlipEscalation(true);
        fcit.setTimeout(parameters.getLong(Params.TEST_TIMEOUT));
        fcit.setReplicatingGraph(parameters.getBoolean(Params.TIME_LAG_REPLICATING_GRAPH));
        fcit.setGraspUseRaskuttiUhler(parameters.getBoolean(Params.GRASP_USE_RASKUTTI_UHLER));
        fcit.setSweepNfMaxSize(parameters.getInt(Params.FCIT_SWEEP_NF_MAX_SIZE));
        fcit.setMaxMarkFlips(parameters.getInt(Params.FCIT_MAX_MARK_FLIPS));
        fcit.setTrianglesOnly(parameters.getBoolean(Params.FCIT_TRIANGLES_ONLY));

        // The warrant: the Markov-check gate alone. The saturating step removes several edges at once and is not
        // run, as under FCIT's other gates.
        fcit.setRequireImapStates(false);
        fcit.setRequireNoScoreDrop(false);
        fcit.setUseSaturatingStep(false);
        fcit.setMarkovCheckGate(true);
        fcit.setMarkovCheckGateThreshold(parameters.getDouble(Params.MARKOV_CHECK_GATE_THRESHOLD));

        int factsType = parameters.getInt(Params.MARKOV_CHECK_GATE_CONDITIONING_SET_TYPE);
        if (factsType == 1) {
            fcit.setMarkovCheckGateConditioningSetType(ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY);
        } else if (factsType == 2) {
            fcit.setMarkovCheckGateConditioningSetType(ConditioningSetType.RECURSIVE_BLOCKING);
        } else {
            throw new IllegalArgumentException("Unknown Markov-check gate conditioning set type: " + factsType
                                               + " (1 = Ordered Local Markov Property, 2 = Recursive Blocking)");
        }

        int startsWith = parameters.getInt(Params.FCIT_STARTS_WITH);
        if (startsWith == 1) {
            fcit.setStartWith(edu.cmu.tetrad.search.Fcit.START_WITH.BOSS);
        } else if (startsWith == 2) {
            fcit.setStartWith(edu.cmu.tetrad.search.Fcit.START_WITH.GRASP);
        } else if (startsWith == 3) {
            fcit.setStartWith(edu.cmu.tetrad.search.Fcit.START_WITH.SP);
        } else if (startsWith == 4) {
            fcit.setStartWith(edu.cmu.tetrad.search.Fcit.START_WITH.COMPLETE_GRAPH);
        } else {
            throw new IllegalArgumentException("Unknown start with option: " + startsWith);
        }

        // General
        fcit.setVerbose(parameters.getBoolean(Params.VERBOSE));
        fcit.setLogFinalOrientations(parameters.getBoolean(Params.LOG_FINAL_ORIENTATIONS));
        fcit.setKnowledge(parameters.getBoolean(Params.TIERED_BACKGROUND_KNOWLEDGE)
                ? this.knowledge.asTieredBackgroundKnowledgeFor(dataModel) : this.knowledge);

        Graph graph = fcit.search();

        this.startSummary = fcit.getMarkovCheckStartSummary();
        this.finalSummary = fcit.getMarkovCheckFinalSummary();

        return graph;
    }

    /**
     * Returns the Markov-check gate's summary of the start graph of the last search run through this wrapper.
     *
     * @return the summary, or null if no search has run.
     */
    public MarkovCheckGate.Summary getStartSummary() {
        return startSummary;
    }

    /**
     * Returns the Markov-check gate's summary of the graph the last search run through this wrapper returned.
     *
     * @return the summary, or null if no search has run.
     */
    public MarkovCheckGate.Summary getFinalSummary() {
        return finalSummary;
    }

    /**
     * Returns the PAG of the true DAG, as the comparison graph.
     *
     * @param graph The true directed graph, if there is one.
     * @return The comparison graph.
     */
    @Override
    public Graph getComparisonGraph(Graph graph) {
        return GraphTransforms.dagToPag(graph, false);
    }

    /**
     * Returns a short, one-line description of this algorithm.
     *
     * @return The description of this algorithm.
     */
    @Override
    public String getDescription() {
        return "FCIT-MC (FCIT with a Markov-check gate) using " + this.test.getDescription() + " and "
               + this.score.getDescription();
    }

    /**
     * Returns the data type the search requires.
     *
     * @return The data type the search requires.
     */
    @Override
    public DataType getDataType() {
        return this.score.getDataType();
    }

    /**
     * Returns the parameters of the search: those of FCIT, with the three-way correctness choice and its
     * dependents replaced by the threshold of the Markov-check gate.
     *
     * @return The parameters of the search.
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
        params.add(Params.EXCLUDE_SELECTION_BIAS);
        params.add(Params.TEST_TIMEOUT);
        params.add(Params.FCIT_SWEEP_NF_MAX_SIZE);
        params.add(Params.FCIT_MAX_MARK_FLIPS);
        params.add(Params.FCIT_TRIANGLES_ONLY);

        // The Markov-check gate
        params.add(Params.MARKOV_CHECK_GATE_THRESHOLD);
        params.add(Params.MARKOV_CHECK_GATE_CONDITIONING_SET_TYPE);

        // General
        params.add(Params.TIME_LAG);
        params.add(Params.TIME_LAG_REPLICATING_GRAPH);

        params.add(Params.TIERED_BACKGROUND_KNOWLEDGE);
        params.add(Params.VERBOSE);
        params.add(Params.LOG_FINAL_ORIENTATIONS);

        return params;
    }

    /**
     * Returns the knowledge.
     *
     * @return The knowledge.
     */
    @Override
    public Knowledge getKnowledge() {
        return this.knowledge;
    }

    /**
     * Sets the knowledge.
     *
     * @param knowledge the knowledge.
     */
    @Override
    public void setKnowledge(Knowledge knowledge) {
        this.knowledge = new Knowledge(knowledge);
    }

    /**
     * Returns the score wrapper.
     *
     * @return The score wrapper.
     */
    @Override
    public ScoreWrapper getScoreWrapper() {
        return this.score;
    }

    /**
     * Sets the score wrapper.
     *
     * @param score the score wrapper.
     */
    @Override
    public void setScoreWrapper(ScoreWrapper score) {
        this.score = score;
    }

    /**
     * Returns the independence wrapper.
     *
     * @return The independence wrapper.
     */
    @Override
    public IndependenceWrapper getIndependenceWrapper() {
        return this.test;
    }

    /**
     * Sets the independence wrapper.
     *
     * @param independenceWrapper the independence wrapper.
     */
    @Override
    public void setIndependenceWrapper(IndependenceWrapper independenceWrapper) {
        this.test = independenceWrapper;
    }
}
