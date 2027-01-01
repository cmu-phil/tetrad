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
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.NodeType;
import edu.cmu.tetrad.search.utils.PagLegalityCheck;
import edu.cmu.tetrad.util.Parameters;

import java.io.Serial;
import java.util.HashSet;
import java.util.List;

/**
 * Implies Legal MAG
 *
 * @author josephramsey
 * @version $Id: $Id
 */
public class ImpliesLegalMag implements Statistic {
    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * <p>Constructor for LegalPag.</p>
     */
    public ImpliesLegalMag() {
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getAbbreviation() {
        return "MAG-Legal";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "1 if the estimated PAG implies a legal MAG, 0 if not";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public double getValue(Graph trueDag, Graph trueGraph, Graph estGraph, DataModel dataModel, Parameters parameters) {
        Graph dag = Statistic.trueDagOrGraph(trueDag, trueGraph);

        // The truth is consulted only for its selection variables. With no truth, as for empirical data, there
        // are none.
        List<Node> selection = dag == null ? List.of() : dag.getNodes().stream()
                .filter(node -> node.getNodeType() == NodeType.SELECTION).toList();

        // Check the MAG that the estimated PAG implies. The estimated graph itself used to be checked here, and
        // that fails for any PAG with a circle endpoint, since a MAG has none.
        Graph mag = GraphTransforms.zhangMagFromPag(estGraph);
        PagLegalityCheck.LegalMagRet legalPag = PagLegalityCheck.isLegalMag(mag, new HashSet<>(selection));

        if (legalPag.isLegalMag()) {
            return 1.0;
        } else {
            return 0.0;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public double getNormValue(double value) {
        return value;
    }

    /**
     * This method does not use the truth so is suitable for analyzing empirical data.
     *
     * @return True if this statistic uses the true graph, false otherwise.
     */
    public boolean usesTruth() {
        return false;
    }
}

