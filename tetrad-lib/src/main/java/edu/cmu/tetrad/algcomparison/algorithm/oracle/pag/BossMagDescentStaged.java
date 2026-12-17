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

import edu.cmu.tetrad.algcomparison.score.ScoreWrapper;
import edu.cmu.tetrad.annotation.AlgType;
import edu.cmu.tetrad.annotation.Bootstrapping;
import edu.cmu.tetrad.annotation.Experimental;

import edu.cmu.tetrad.util.Params;

import java.io.Serial;
import java.util.List;

/**
 * Wrapper for BOSS-MD-Staged: BOSS-MD with its backward step run in stages. BOSS runs as in BOSS-MD. The
 * variables are then taken in a causal order of the BOSS DAG; each enters with arrows from its parents in that
 * DAG, and the backward step is run on the variables entered so far, with deletions tried only at the new
 * variable or between two of its parents. See {@link edu.cmu.tetrad.search.BossMagDescent} for the search and
 * for what is and is not established about it.
 *
 * <p>Everything else is BOSS-MD's and is inherited from {@link BossMagDescent}: the score and the choice of MAG
 * score, the parameters, background knowledge, and running from a true graph as an oracle when there is no
 * data.</p>
 *
 * @author Claude
 * @deprecated As of 8.0.1, in favor of {@link LvGrasp} and {@link LvSp}, which run the stage by the orientation
 * rules with far fewer settings. The class is kept, with its annotation, so that saved sessions that used it
 * still load; being deprecated, it is no longer offered in the interface.
 */
@edu.cmu.tetrad.annotation.Algorithm(
        name = "BOSS-MD-Staged",
        command = "boss-md-staged",
        algoType = AlgType.allow_latent_common_causes
)
@Bootstrapping
@Experimental
@Deprecated(since = "8.0.1", forRemoval = false)
public class    BossMagDescentStaged extends BossMagDescent {

    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * Blank constructor, used for reflection; do not delete. The score is SEM BIC until one is set.
     */
    public BossMagDescentStaged() {
    }

    /**
     * Constructs the search with a score.
     *
     * @param score the score; null for SEM BIC.
     */
    public BossMagDescentStaged(ScoreWrapper score) {
        super(score);
    }

    /**
     * The backward step is run in stages.
     *
     * @return true.
     */
    @Override
    protected boolean isStaged() {
        return true;
    }

    /**
     * BOSS-MD's parameters, the number of DAGs of BOSS's class to stage from, and the two switches for running
     * each stage by the orientation rules.
     *
     * @return the parameter names.
     */
    @Override
    public List<String> getParameters() {
        List<String> params = super.getParameters();
        int at = params.indexOf(Params.MAG_DESCENT_MAX_MARK_CHANGES);
        params.add(at, Params.MAG_DESCENT_STAGED_DAGS);
        params.add(at + 1, Params.MAG_DESCENT_STAGED_BY_RULES);
        params.add(at + 2, Params.MAG_DESCENT_STAGED_ALL_COMPLETIONS);
        params.add(at + 3, Params.MAG_DESCENT_STAGED_EXHAUSTIVE);
        params.add(params.indexOf(Params.MAG_DESCENT_MAX_MARK_CHANGES), Params.MAG_DESCENT_LOCAL_MARK_CHANGES);
        return params;
    }

    /**
     * Returns a short, one-line description of this algorithm.
     *
     * @return the description.
     */
    @Override
    public String getDescription() {
        return "BOSS-MD-Staged (BOSS, then score-only edge deletion in MAG space one variable at a time, no "
               + "tests) using " + getScoreWrapper().getDescription();
    }
}
