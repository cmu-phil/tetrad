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

package edu.cmu.tetrad.algcomparison.statistic;

import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.util.Parameters;

import java.io.Serial;
import java.util.List;

/**
 * The class TrueDagFalseNegativesTails implements the Statistic interface to calculate the number of false negatives
 * for tails compared to the true Directed Acyclic Graph (DAG).
 */
public class TrueDagFalseNegativesTails implements Statistic {
    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * Constructs the statistic.
     */
    public TrueDagFalseNegativesTails() {
    }

    /**
     * Retrieves the abbreviation for the statistic.
     *
     * @return The abbreviation as a String.
     */
    @Override
    public String getAbbreviation() {
        return "Tail-FN-DAG";
    }

    /**
     * Retrieves a short one-line description of the statistic.
     *
     * @return The description of the statistic.
     */
    @Override
    public String getDescription() {
        return "Number of adjacent pairs of the estimated PAG where X is an ancestor of Y in the true DAG but there"
               + " is no tail at X";
    }

    /**
     * Calculates the number of false negatives for tail endpoints compared to the true Directed Acyclic Graph (DAG).
     *
     * A false negative is identified when a directed edge (with any non-tail endpoint)
     * exists in the estimated graph but the corresponding ancestorship is valid in the true graph.
     *
     * @param trueDag The true Directed Acyclic Graph (DAG).
     * @param trueGraph The true graph used to validate ancestor relationships.
     * @param estGraph The estimated graph to evaluate against the true DAG.
     * @param dataModel The data model providing additional information, though not used in this method.
     * @param parameters Parameters to influence behavior, though not used in this method.
     * @return The count of false negatives based on tail endpoints in the estimated graph.
     */
    @Override
    public double getValue(Graph trueDag, Graph trueGraph, Graph estGraph, DataModel dataModel, Parameters parameters) {
        Graph dag = Statistic.trueDagOrGraph(trueDag, trueGraph);
//        int tp = 0;
        int fn = 0;

        List<Node> nodes = dag.getNodes();

        for (Node x : nodes) {
            for (Node y : nodes) {
                if (x == y) continue;

                if (dag.paths().isAncestorOf(x, y)) {
                    Edge e = estGraph.getEdge(x, y);

                    if (e != null && e.getProximalEndpoint(x) != Endpoint.TAIL) {
                        fn++;
                    }
                }
            }
        }

        return fn;
    }

    /**
     * Retrieves the normalized value of the given statistic.
     *
     * @param value The value of the statistic.
     * @return The normalized value of the statistic.
     */
    @Override
    public double getNormValue(double value) {
        return value;
    }
}

