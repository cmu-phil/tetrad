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

package edu.cmu.tetradapp.model.datamanip;

import edu.cmu.tetrad.data.DataModel;
import edu.cmu.tetrad.data.DataModelList;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.data.UnmixSpec;
import edu.cmu.tetrad.search.unmix.CausalUnmixer;
import edu.cmu.tetrad.search.unmix.GaussianMixtureEM;
import edu.cmu.tetrad.search.unmix.ParentSupersetBuilder;
import edu.cmu.tetrad.search.unmix.UnmixResult;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetradapp.model.DataWrapper;
import edu.cmu.tetradapp.model.KnowledgeBoxModel;
import edu.cmu.tetradapp.util.WatchedProcess;

import java.io.Serial;
import java.util.List;

/**
 * Causally unmixes data from mixed distributions, producing multiple datasets.
 */
public class CausalUnmix extends DataWrapper {
    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * Constructs the wrapper and starts unmixing the single continuous, complete data set in the given wrapper, using
     * the unmix spec stored in the parameters (a default spec is stored if there is none). When unmixing finishes,
     * the component data sets become this wrapper's data model.
     *
     * @param data   the wrapper containing exactly one tabular data set.
     * @param params the parameters holding the unmix spec.
     * @throws NullPointerException     if the data is null.
     * @throws IllegalArgumentException if there is not exactly one data set, or it is not tabular, not all continuous,
     *                                  or has missing values.
     */
    public CausalUnmix(DataWrapper data, Parameters params) {
        this(data, null, params);
    }

    /**
     * Constructs the wrapper and starts unmixing, as {@link #CausalUnmix(DataWrapper, Parameters)} does, with
     * background knowledge. The unmixer regresses each variable on a set of the others; with knowledge, a variable
     * the knowledge forbids as a parent of the target (one in a later tier, say) is left out of the target's set,
     * and a variable it requires as a parent is put in. The knowledge plays no other part: no graph is searched.
     *
     * @param data         the wrapper containing exactly one tabular data set.
     * @param knowledgeBox the knowledge box, or null for no knowledge.
     * @param params       the parameters holding the unmix spec.
     * @throws NullPointerException     if the data is null.
     * @throws IllegalArgumentException if there is not exactly one data set, or it is not tabular, not all continuous,
     *                                  or has missing values.
     */
    public CausalUnmix(DataWrapper data, KnowledgeBoxModel knowledgeBox, Parameters params) {
        if (data == null) throw new NullPointerException("The given data must not be null");

        // A copy, so that the unmixing, which runs in the background, is not disturbed by later edits to the box.
        final Knowledge knowledge = knowledgeBox == null || knowledgeBox.getKnowledge() == null
                ? null : knowledgeBox.getKnowledge().copy();

        DataModelList dataSets = data.getDataModelList();
        if (dataSets.size() != 1) {
            throw new IllegalArgumentException("For causal unmixing, you need exactly one data set.");
        }

        DataModel first = dataSets.getModelList().getFirst();
        if (!(first instanceof DataSet ds)) {
            throw new IllegalArgumentException("Only tabular data sets can be split.");
        }

        // The unmixer regresses each variable on a parent superset and runs a Gaussian mixture EM on the residuals.
        // Discrete columns and missing values would not raise errors downstream; they would silently produce
        // meaningless residuals (category indices treated as magnitudes; NaNs propagating through the regressions
        // into every residual). Better to say so up front.
        if (!ds.isContinuous()) {
            throw new IllegalArgumentException(
                    "Causal unmixing requires an all-continuous data set; this data set has discrete columns. "
                    + "Consider removing the discrete columns first.");
        }

        if (ds.existsMissingValue()) {
            throw new IllegalArgumentException(
                    "Causal unmixing requires complete data; this data set has missing values. "
                    + "Consider imputing missing values or restricting to complete rows first.");
        }

        // Parameters.get returns a placeholder default (not null) for names without a registered description, so
        // check the type rather than for null.
        Object stored = params.get("unmixSpec");
        UnmixSpec spec;
        if (stored instanceof UnmixSpec storedSpec) {
            spec = storedSpec;
        } else {
            spec = new UnmixSpec();
            params.set("unmixSpec", spec);
        }

        final UnmixSpec theSpec = spec;

        new WatchedProcess() {
            @Override
            public void watch() {
                // Map UI spec -> low-level config
                CausalUnmixer.Config cfg = UnmixSpecMapper.mapSpecToConfig(theSpec);
                cfg.knowledge = knowledge;

                // Graph-less unmixing
                UnmixResult result = CausalUnmixer.getUnmixedResult(ds, cfg);

                List<DataSet> parts = result.clusterData;
                for (int i = 0; i < parts.size(); i++) {
                    parts.get(i).setName("Component " + (i + 1));
                }
                DataModelList out = new DataModelList();
                out.addAll(parts);
                setDataModel(out);

                // This runs on a background thread after the constructor has returned, so any editor already open
                // on this wrapper is showing the stale (empty) model. Tell it to refresh.
                announceDataModelChange();
            }
        };
    }

    /**
     * Simple mapper (extract what you need from the spec; no graph fields).
     */
    static final class UnmixSpecMapper {
        static CausalUnmixer.Config mapSpecToConfig(UnmixSpec s) {
            CausalUnmixer.Config c = new CausalUnmixer.Config();

            if (s.isAutoSelectK()) {
                c.K = null;
                c.Kmin = s.getKmin();
                c.Kmax = s.getKmax();
            } else {
                c.K = s.getK();
            }

            c.useParentSuperset = s.isUseParentSuperset();
            c.supersetTopM = s.getSupersetTopM();
            c.supersetScore = switch (s.getSupersetScore()) {
                case KENDALL -> ParentSupersetBuilder.ScoreType.KENDALL;
                case SPEARMAN -> ParentSupersetBuilder.ScoreType.SPEARMAN;
            };
            c.robustScaleResiduals = s.isRobustScaleResiduals();

            // Honor the covariance policy radio buttons; null means use the automatic n/K heuristic.
            c.covTypeOverride = switch (s.getCovarianceMode()) {
                case AUTO -> null;
                case FULL -> GaussianMixtureEM.CovarianceType.FULL;
                case DIAGONAL -> GaussianMixtureEM.CovarianceType.DIAGONAL;
            };

            c.logIntermediate = s.isLogIntermediate() || s.isSaveDiagnostics();

            c.kmeansRestarts = s.getKmeansRestarts();
            c.emMaxIters = s.getEmMaxIters();
            c.covRidgeRel = s.getRidge();
            c.covShrinkage = s.getShrinkage();
            c.annealSteps = s.getAnnealSteps();
            c.annealStartT = s.getAnnealStartT();
            c.fullSigmaSafetyMargin = s.getFullSigmaSafetyMargin();

            c.ridgeLambda = s.getRidge();

            return c;
        }
    }
}
