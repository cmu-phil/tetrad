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
import edu.cmu.tetrad.graph.Edges;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.util.Parameters;

import java.io.Serial;

/**
 * Counts the X&lt;-&gt;Y edges of the estimated graph for which the true DAG has a trek X &lt;~~ L ~~&gt; Y whose
 * source L is latent: a latent L with directed paths to X and to Y that share only L. The paths may pass through
 * measured nodes.
 *
 * <p>Every bidirected edge of the true MAG or PAG (no selection bias) has such a trek, so for a correct PAG this
 * count equals the number of bidirected edges. The condition is necessary, not sufficient: it does not check that
 * neither of X and Y is an ancestor of the other (for that, see {@link NumBidirectedBothNonancestorAncestor}).
 * Compare {@link NumCorrectBidirected}, which asks for a direct latent common parent and is not implied by a correct
 * bidirected edge.
 *
 * <p>Until December 2026 this statistic asked only that some latent be an ancestor of both X and Y. That also holds
 * when the latent reaches X and Y only through a common measured node, as in L -&gt; M -&gt; X, M -&gt; Y, where there
 * is no latent confounding. {@link LatentCommonAncestorTruePositiveBidirected} still counts by that weaker condition.
 *
 * @author josephramsey
 * @version $Id: $Id
 */
public class NumLatentCommonAncestorBidirected implements Statistic {
    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * Constructs a new instance of the statistic.
     */
    public NumLatentCommonAncestorBidirected() {
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getAbbreviation() {
        return "Bidir-LatentTrek-N";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Number of bidirected edges X<->Y in the estimated PAG with a trek X<~~L~~>Y in the true DAG whose "
               + "source L is latent (all of them for a correct PAG)";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public double getValue(Graph trueDag, Graph trueGraph, Graph estGraph, DataModel dataModel, Parameters parameters) {
        Graph dag = Statistic.trueDagOrGraph(trueDag, trueGraph);
        int tp = 0;
        int fp = 0;

        estGraph = GraphUtils.replaceNodes(estGraph, dag.getNodes());

        for (Edge edge : estGraph.getEdges()) {
            if (Edges.isBidirectedEdge(edge)) {
                if (GraphUtils.bidirectedExistsLatentCommonCause(edge, dag)) {
                    tp++;
                } else {
                    fp++;
                }
            }
        }

        return tp;
    }


    /**
     * {@inheritDoc}
     */
    @Override
    public double getNormValue(double value) {
        return value;
    }
}

