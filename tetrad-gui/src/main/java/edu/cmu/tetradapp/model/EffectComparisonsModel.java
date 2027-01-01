/// ////////////////////////////////////////////////////////////////////////////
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
/// ////////////////////////////////////////////////////////////////////////////

package edu.cmu.tetradapp.model;

import edu.cmu.tetrad.algcomparison.simulation.SemSimulation;
import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.Edges;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.search.EffectComparisons;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetradapp.session.SessionModel;

import java.io.Serial;
import java.util.List;

/**
 * The model for the Effect Comparisons tool of the Compare box. It holds the true SEM IM and the data of a linear
 * Gaussian SEM simulation, an estimated DAG or CPDAG, and the settings of the editor. The comparison itself is done by
 * {@link EffectComparisons} and is not stored.
 *
 * @author josephramsey
 * @see EffectComparisons
 */
public class EffectComparisonsModel implements SessionModel {
    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * The true SEM IM, from the first run of the simulation.
     */
    private final SemIm trueSemIm;

    /**
     * The estimated graph.
     */
    private final Graph estimatedGraph;

    /**
     * The first data set of the simulation; null if it is not a tabular data set.
     */
    private final DataSet dataSet;

    /**
     * The parameters of the session node.
     */
    private final Parameters parameters;

    /**
     * The names of the parent boxes, for the text that is copied to the clipboard.
     */
    private final String simulationName;
    private final String graphName;

    /**
     * The name of this model.
     */
    private String name = "";

    // The settings of the editor. Enum choices are stored by name.
    private String treatmentsText = "*";
    private String outcomesText = "*";
    private String reference;
    private String source = EffectComparisons.Source.TRUE_COVARIANCE.name();
    private double lambda = 20.0;
    private int maxRows = 500;
    private boolean includeAllZero = false;
    private boolean sortByDirect = false;

    /**
     * Constructs the model from a simulation and a graph.
     *
     * @param simulation  a linear Gaussian SEM simulation without latent variables.
     * @param graphSource the estimated graph, a DAG or a CPDAG.
     * @param parameters  the parameters of the session node.
     */
    public EffectComparisonsModel(Simulation simulation, GraphSource graphSource, Parameters parameters) {
        if (simulation == null) {
            throw new NullPointerException("Simulation must not be null.");
        }

        if (graphSource == null) {
            throw new NullPointerException("Graph source must not be null.");
        }

        if (parameters == null) {
            throw new NullPointerException("Parameters must not be null.");
        }

        if (simulation.getSimulation() == null) {
            throw new IllegalArgumentException("The simulation was not initialized.");
        }

        if (!(simulation.getSimulation() instanceof SemSimulation semSimulation)) {
            throw new IllegalArgumentException("Effect Comparisons needs a linear Gaussian SEM simulation.");
        }

        List<SemIm> ims = semSimulation.getIms();

        if (ims == null || ims.isEmpty()) {
            throw new IllegalArgumentException("The simulation has no SEM IM; please run the simulation first.");
        }

        if (graphSource.getGraph() == null) {
            throw new IllegalArgumentException("The graph box has no graph yet.");
        }

        this.trueSemIm = ims.getFirst();
        this.estimatedGraph = graphSource.getGraph();
        this.parameters = parameters;
        this.simulationName = simulation.getName();
        this.graphName = graphSource.getName();

        DataModel first = simulation.getDataModelList().isEmpty() ? null : simulation.getDataModelList().getFirst();
        this.dataSet = first instanceof DataSet data ? data : null;

        // Compare like with like to begin with: a DAG with the true DAG, anything else with the true CPDAG.
        boolean dag = true;

        for (Edge edge : this.estimatedGraph.getEdges()) {
            if (!Edges.isDirectedEdge(edge)) {
                dag = false;
                break;
            }
        }

        this.reference = (dag ? EffectComparisons.Reference.TRUE_DAG : EffectComparisons.Reference.TRUE_CPDAG).name();

        // Fail now, with the library's message, if the inputs cannot be compared.
        newComparison();
    }

    /**
     * Generates a simple exemplar of this class to test serialization.
     *
     * @return a simple exemplar of this class to test serialization.
     * @see edu.cmu.tetrad.util.TetradSerializableUtils
     */
    public static Knowledge serializableInstance() {
        return new Knowledge();
    }

    /**
     * Builds the comparison for the current settings.
     *
     * @return the comparison.
     * @throws IllegalArgumentException if the inputs or the settings cannot be used.
     */
    public EffectComparisons newComparison() {
        return new EffectComparisons(this.trueSemIm, this.estimatedGraph, this.dataSet, getReference(), getSource(),
                this.lambda);
    }

    /**
     * Returns true if the simulation supplied a data set, so that effects can be computed from data.
     *
     * @return true if there is a data set.
     */
    public boolean hasData() {
        return this.dataSet != null;
    }

    /**
     * Returns the parameters of the session node.
     *
     * @return the parameters.
     */
    public Parameters getParameters() {
        return this.parameters;
    }

    /**
     * Returns the name of the simulation box.
     *
     * @return the name.
     */
    public String getSimulationName() {
        return this.simulationName;
    }

    /**
     * Returns the name of the box the estimated graph came from.
     *
     * @return the name.
     */
    public String getGraphName() {
        return this.graphName;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return this.name;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Returns the text of the X field.
     *
     * @return the text.
     */
    public String getTreatmentsText() {
        return this.treatmentsText;
    }

    /**
     * Sets the text of the X field.
     *
     * @param treatmentsText the text.
     */
    public void setTreatmentsText(String treatmentsText) {
        this.treatmentsText = treatmentsText;
    }

    /**
     * Returns the text of the Y field.
     *
     * @return the text.
     */
    public String getOutcomesText() {
        return this.outcomesText;
    }

    /**
     * Sets the text of the Y field.
     *
     * @param outcomesText the text.
     */
    public void setOutcomesText(String outcomesText) {
        this.outcomesText = outcomesText;
    }

    /**
     * Returns what the truth is taken from.
     *
     * @return the reference.
     */
    public EffectComparisons.Reference getReference() {
        return EffectComparisons.Reference.valueOf(this.reference);
    }

    /**
     * Sets what the truth is taken from.
     *
     * @param reference the reference.
     */
    public void setReference(EffectComparisons.Reference reference) {
        this.reference = reference.name();
    }

    /**
     * Returns what the effects of the estimated graph are computed from.
     *
     * @return the source.
     */
    public EffectComparisons.Source getSource() {
        return EffectComparisons.Source.valueOf(this.source);
    }

    /**
     * Sets what the effects of the estimated graph are computed from.
     *
     * @param source the source.
     */
    public void setSource(EffectComparisons.Source source) {
        this.source = source.name();
    }

    /**
     * Returns lambda, the weight of a miss in the interval score.
     *
     * @return lambda.
     */
    public double getLambda() {
        return this.lambda;
    }

    /**
     * Sets lambda, the weight of a miss in the interval score.
     *
     * @param lambda lambda; must be nonnegative.
     */
    public void setLambda(double lambda) {
        if (!(lambda >= 0)) throw new IllegalArgumentException("Lambda must be nonnegative.");
        this.lambda = lambda;
    }

    /**
     * Returns the largest number of rows the table shows.
     *
     * @return the number of rows.
     */
    public int getMaxRows() {
        return this.maxRows;
    }

    /**
     * Sets the largest number of rows the table shows.
     *
     * @param maxRows the number of rows; at least 2.
     */
    public void setMaxRows(int maxRows) {
        if (maxRows < 2) throw new IllegalArgumentException("The maximum number of rows must be at least 2.");
        this.maxRows = maxRows;
    }

    /**
     * Returns whether pairs whose truth and estimate are both zero are included.
     *
     * @return true if they are included.
     */
    public boolean isIncludeAllZero() {
        return this.includeAllZero;
    }

    /**
     * Sets whether pairs whose truth and estimate are both zero are included.
     *
     * @param includeAllZero true to include them.
     */
    public void setIncludeAllZero(boolean includeAllZero) {
        this.includeAllZero = includeAllZero;
    }

    /**
     * Returns whether pairs are ranked by their direct-effect row (true) or their total-effect row (false).
     *
     * @return true to rank by the direct-effect row.
     */
    public boolean isSortByDirect() {
        return this.sortByDirect;
    }

    /**
     * Sets whether pairs are ranked by their direct-effect row or their total-effect row.
     *
     * @param sortByDirect true to rank by the direct-effect row.
     */
    public void setSortByDirect(boolean sortByDirect) {
        this.sortByDirect = sortByDirect;
    }
}
