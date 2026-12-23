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

package edu.cmu.tetrad.test;

import edu.cmu.tetrad.data.CovarianceMatrix;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphNode;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.sem.*;
import edu.cmu.tetrad.util.Matrix;
import edu.cmu.tetrad.util.RandomUtil;
import org.ejml.data.DMatrixRMaj;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * Regression tests for {@link SemOptimizerRicf}, the RICF choice in the SEM estimator. Before the fix it
 * negated every edge coefficient it read back from {@link RicfEjml} (it treated {@code getBeta()} as
 * {@code I - Beta}), so the estimated model's implied covariance, chi square and BIC were wrong for any
 * graph with a directed edge. These tests fail on the pre-fix code and pass after it.
 *
 * @author josephramsey
 */
public class TestSemOptimizerRicf {

    /**
     * On a DAG, RICF is ordinary least squares, so the RICF optimizer must give the regression optimizer's
     * coefficients, error variances, chi square and BIC.
     */
    @Test
    public void testAgreesWithRegressionOnDag() throws Exception {
        RandomUtil.getInstance().setSeed(4829L);

        Graph dag = RandomGraph.randomGraph(8, 0, 12, 100, 100, 100, false);
        DataSet data = new SemIm(new SemPm(dag)).simulateData(1000, false);
        CovarianceMatrix cov = new CovarianceMatrix(data);
        SemPm pm = new SemPm(dag);

        SemIm regression = new SemEstimator(cov, pm, new SemOptimizerRegression()).estimate();
        SemIm ricf = new SemEstimator(cov, pm, new SemOptimizerRicf()).estimate();

        for (Parameter param : pm.getParameters()) {
            assertEquals(param.toString(), regression.getParamValue(param), ricf.getParamValue(param), 1e-8);
        }

        assertEquals(regression.getChiSquare(), ricf.getChiSquare(), 1e-6);
        assertEquals(regression.getBicScore(), ricf.getBicScore(), 1e-6);
    }

    /**
     * On a graph with a bidirected edge, the estimated model's implied covariance must be the fitted
     * covariance RICF itself reports, which is what the MAG score in search is computed from.
     */
    @Test
    public void testImpliedCovarianceIsRicfSigmaHatWithBidirectedEdge() throws Exception {
        RandomUtil.getInstance().setSeed(771L);

        // Data from a DAG over X1..X4; the check holds for any positive definite sample covariance.
        List<Node> nodes = new ArrayList<>();
        for (int i = 1; i <= 4; i++) nodes.add(new GraphNode("X" + i));
        Graph dag = new EdgeListGraph(nodes);
        dag.addDirectedEdge(nodes.get(0), nodes.get(1));
        dag.addDirectedEdge(nodes.get(0), nodes.get(2));
        dag.addDirectedEdge(nodes.get(1), nodes.get(2));
        dag.addDirectedEdge(nodes.get(2), nodes.get(3));
        dag.addDirectedEdge(nodes.get(0), nodes.get(3));
        DataSet data = new SemIm(new SemPm(dag)).simulateData(1000, false);
        CovarianceMatrix cov = new CovarianceMatrix(data);

        // Fit X1 -> X2 -> X3 <-> X4, X1 -> X4: directed edges and one bidirected edge.
        List<Node> vars = cov.getVariables();
        Graph admg = new EdgeListGraph(vars);
        admg.addDirectedEdge(vars.get(0), vars.get(1));
        admg.addDirectedEdge(vars.get(1), vars.get(2));
        admg.addDirectedEdge(vars.get(0), vars.get(3));
        admg.addBidirectedEdge(vars.get(2), vars.get(3));

        SemIm im = new SemEstimator(cov, new SemPm(admg), new SemOptimizerRicf()).estimate();
        DMatrixRMaj sigmaHat = new RicfEjml().ricf(admg, cov, 1e-10, 2000).getSigmaHat();

        Matrix implied = im.getImplCovarMeas();
        List<Node> measured = im.getMeasuredNodes();

        for (int i = 0; i < measured.size(); i++) {
            for (int j = 0; j < measured.size(); j++) {
                int a = vars.indexOf(cov.getVariable(measured.get(i).getName()));
                int b = vars.indexOf(cov.getVariable(measured.get(j).getName()));
                assertEquals(sigmaHat.get(a, b), implied.get(i, j), 1e-8);
            }
        }
    }
}
