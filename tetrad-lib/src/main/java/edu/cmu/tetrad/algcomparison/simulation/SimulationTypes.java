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

package edu.cmu.tetrad.algcomparison.simulation;

/**
 * Jun 4, 2019 3:10:49 PM
 *
 * @author Kevin V. Bui (kvb2@pitt.edu)
 * @version $Id: $Id
 */
public final class SimulationTypes {

    /**
     * Constant <code>BAYS_NET="Bayes Net (Multinomial)"</code>
     */
    public static final String BAYS_NET = "Bayes Net (Multinomial)";
    /**
     * Constant <code>STRUCTURAL_EQUATION_MODEL="Linear Structural Equation Model"</code>
     *
     * @deprecated This name covered both the Gaussian and the non-Gaussian linear SEM simulations, which was
     * confusing. It is kept so that scripts and saved selections using the old name still resolve (to the
     * Linear Gaussian SEM); use {@link #LINEAR_GAUSSIAN_SEM} or {@link #LINEAR_NON_GAUSSIAN_SEM} instead.
     */
    @Deprecated
    public static final String STRUCTURAL_EQUATION_MODEL = "Linear Structural Equation Model";
    /**
     * Constant <code>LINEAR_GAUSSIAN_SEM="Linear Gaussian SEM"</code>
     */
    public static final String LINEAR_GAUSSIAN_SEM = "Linear Gaussian SEM";
    /**
     * Constant <code>LINEAR_NON_GAUSSIAN_SEM="Linear Non-Gaussian SEM"</code>
     */
    public static final String LINEAR_NON_GAUSSIAN_SEM = "Linear Non-Gaussian SEM";
//    /**
//     * Constant <code>LINEAR_FISHER_MODEL="Linear Fisher Model"</code>
//     */
//    public static final String LINEAR_FISHER_MODEL = "Linear Fisher Model";
    /**
     * Constant <code>NON_LINEAR_STRUCTURAL_EQUATION_MODEL="GP Nonlinear Structural Equation Model"</code>
     */
    public static final String GAUSSIAN_PROCESS_STRUCTURAL_EQUATION_MODEL = "Gaussian Process Structural Equation Model";
    /**
     * Constant <code>ADDITIVE_NOISE_MODEL="Additive Noise SEM"</code>
     */
    public static final String GENERAL_ADDITIVE_MODEL = "General Additive Model (GAM)";
//    /**
//     * Constant <code>POST_NONLINEAR_MODEL="Post-nonlinear SEM"</code>
//     */
//    public static final String POST_NONLINEAR_MODEL = "Post-nonlinear SEM";
    /**
     * Constant <code>CAUSAL_PERCEPTRON_NETWORK="Causal Peceptron Network (CPN)"</code>
     */
    public static final String GENERAL_NOISE_SEM = "General Noise SEM (Deep Net)";
    /**
     * Constant <code>CAUSAL_PERCEPTRON_NETWORK="Causal Peceptron Network (CPN)"</code>
     */
    public static final String ADDITIVE_NOISE_SEM = "Additive Noise SEM (Deep Net)";
    /**
     * Constant <code>ALGEBRAIC_NONLINEAR_SEM="Algebraic Nonlinear SEM"</code>
     */
    public static final String ALGEBRAIC_NONLINEAR_SEM = "Algebraic Nonlinear SEM";
    /**
     * Constant <code>LG_MNAR_SIMULATION="LG MNAR Simulation"</code>
     */
    public static final String LG_MNAR_SIMULATION = "LG MNAR Simulation";
    /**
     * Constant <code>LEE_AND_HASTIE="Mixed Lee &amp; Hastie"</code>
     */
    public static final String LEE_AND_HASTIE = "Mixed Lee & Hastie";
    /**
     * Constant <code>CONDITIONAL_GAUSSIAN="Mixed Conditional Gaussian"</code>
     */
    public static final String CONDITIONAL_GAUSSIAN = "Mixed Conditional Gaussian";
    /**
     * Constant <code>TIME_SERIES="Time Series"</code>
     */
    public static final String TIME_SERIES = "Time Series";
    /**
     * Constant <code>STANDARDIZED_STRUCTURAL_EQUATION_MODEL="Standardized Structural Equation Model"</code>
     */
    public static final String STANDARDIZED_STRUCTURAL_EQUATION_MODEL = "Standardized Structural Equation Model";
    /**
     * Constant <code>GENERAL_STRUCTURAL_EQUATION_MODEL="General Structural Equation Model"</code>
     */
    public static final String GENERAL_STRUCTURAL_EQUATION_MODEL = "General Structural Equation Model";
    /**
     * Constant <code>LOADED_FROM_FILES="Loaded From Files"</code>
     */
    public static final String LOADED_FROM_FILES = "Loaded From Files";
    /**
     * Constant <code>BOOLEAN_GLASS_SIMULATION="Boolean Glass Simulation"</code>
     */
    public static final String BOOLEAN_GLASS_SIMULATION = "Boolean Glass Simulation";
    /**
     * Constant <code>TRAINED_DAG_SIMULATION="Trained DAG Simulation"</code>
     */
    public static final String TRAINED_DAG_SIMULATION = "Trained DAG Simulation";
    /**
     * Constant <code>DAO_SIMULATION="DAO Simulation"</code>
     */
    public static final String DAO_SIMULATION = "DAO Simulation";
    /**
     * Constant <code>DESIGNED_EXPERIMENT="Designed Experiment"</code>
     */
    public static final String DESIGNED_EXPERIMENT = "Designed Experiment";
    /**
     * Constant <code>OBSERVATIONAL_STUDY="Observational Study"</code>
     */
    public static final String OBSERVATIONAL_STUDY = "Observational Study";

    private SimulationTypes() {
    }

}

