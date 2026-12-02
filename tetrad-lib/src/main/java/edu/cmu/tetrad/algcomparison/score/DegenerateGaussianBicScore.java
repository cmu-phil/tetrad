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

package edu.cmu.tetrad.algcomparison.score;

import edu.cmu.tetrad.annotation.Mixed;
import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.data.DataType;
import edu.cmu.tetrad.data.SimpleDataLoader;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.score.DegenerateGaussianScore;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.data.missing.MissingDataSpec;
import edu.cmu.tetrad.data.missing.MissingDataUtils;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;

/**
 * Wrapper for degenerate Gaussian BIC score
 *
 * @author bandrews
 * @version $Id: $Id
 */
@edu.cmu.tetrad.annotation.Score(
        name = "DG-BIC (Degenerate Gaussian BIC Score)",
        command = "dg-bic-score",
        dataType = DataType.Mixed
)
@Mixed
public class DegenerateGaussianBicScore implements ScoreWrapper {

    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * The data set.
     */
    private DataModel dataSet;

    /**
     * Initializes a new instance of the DegenerateGaussianBicScore class.
     */
    public DegenerateGaussianBicScore() {

    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Score getScore(DataModel dataSet, Parameters parameters) {
        // "em" is native here as well as "testwise": DegenerateGaussianScore estimates the EM covariance of the
        // embedded matrix, under the same jointly-Gaussian working model it already assumes for the indicator
        // columns. Without "em" in this set the gate rejects the policy before the score is ever constructed.
        dataSet = MissingDataUtils.gate(dataSet, parameters, java.util.Set.of("testwise", "em"),
                "DG-BIC (Degenerate Gaussian BIC Score)");
        this.dataSet = dataSet;
        boolean precomputeCovariances = parameters.getBoolean(Params.PRECOMPUTE_COVARIANCES);
        DegenerateGaussianScore degenerateGaussianScore = new DegenerateGaussianScore(SimpleDataLoader.getMixedDataSet(dataSet), precomputeCovariances,
                parameters.getDouble(Params.SINGULARITY_LAMBDA),
                MissingDataUtils.fromParameters(parameters));
        degenerateGaussianScore.setPenaltyDiscount(parameters.getDouble(Params.PENALTY_DISCOUNT));
        degenerateGaussianScore.setPenaltyPerEdge(parameters.getBoolean(Params.PENALTY_PER_EDGE));
        // Applied only when the user actually set it. This line previously ran unconditionally, and since the
        // parameter defaults to -1 it overwrote the effective sample size the constructor had just derived from
        // the missing-data spec -- so missingEssMode had no effect through this wrapper, whatever it was set to,
        // while working correctly when the score was constructed directly. Changed 2026-9-14.
        int ess = parameters.getInt(Params.EFFECTIVE_SAMPLE_SIZE);
        if (ess > 0) degenerateGaussianScore.setEffectiveSampleSize(ess);
        return degenerateGaussianScore;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Degenerate Gaussian BIC Score";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public DataType getDataType() {
        return DataType.Mixed;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<String> getParameters() {
        List<String> parameters = new ArrayList<>();
        parameters.add(Params.PENALTY_DISCOUNT);
        parameters.add(Params.PENALTY_PER_EDGE);
        parameters.add(Params.STRUCTURE_PRIOR);
        parameters.add(Params.PRECOMPUTE_COVARIANCES);
        parameters.add(Params.SINGULARITY_LAMBDA);
        parameters.add(Params.EFFECTIVE_SAMPLE_SIZE);
        parameters.add(Params.MISSING_DATA_POLICY);
        parameters.add(Params.MISSING_ESS_MODE);
        return parameters;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Node getVariable(String name) {
        return this.dataSet.getVariable(name);
    }
}

