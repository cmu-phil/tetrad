package edu.cmu.tetrad.test;

import edu.cmu.tetrad.algcomparison.graph.RandomForward;
import edu.cmu.tetrad.algcomparison.simulation.AlgebraicNonlinearSemSimulation;
import edu.cmu.tetrad.algcomparison.simulation.Simulation;
import edu.cmu.tetrad.data.CorrelationMatrix;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.sem.GeneralizedSemIm;
import edu.cmu.tetrad.util.Matrix;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Checks the guards of the Algebraic Nonlinear SEM simulation: unit variances, the correlation bound implied by
 * the noise-fraction floor, removal of latent columns, and readable errors for bad function lists.
 *
 * @author Claude (Anthropic)
 */
public class TestAlgebraicNonlinearSemSimulation {

    private static Parameters params(long seed) {
        Parameters p = new Parameters();
        p.set(Params.SEED, seed);
        p.set(Params.NUM_MEASURES, 12);
        p.set(Params.NUM_LATENTS, 0);
        p.set(Params.AVG_DEGREE, 4);
        p.set(Params.SAMPLE_SIZE, 5000);
        p.set(Params.NUM_RUNS, 1);
        return p;
    }

    @Test
    public void varianceAndCorrelationGuards() throws Exception {
        for (long seed = 1; seed <= 5; seed++) {
            Parameters p = params(seed);
            p.set(Params.ALGEBRAIC_INTERACTION_PROB, 0.3);
            Simulation sim = new AlgebraicNonlinearSemSimulation(new RandomForward());
            sim.createData(p, true);
            DataSet d = (DataSet) sim.getDataModel(0);
            double[][] x = d.getDoubleData().transpose().toArray();
            int m = x.length, n = x[0].length;
            double[][] z = new double[m][n];

            for (int j = 0; j < m; j++) {
                double mu = 0, ss = 0;
                for (double v : x[j]) mu += v;
                mu /= n;
                for (double v : x[j]) ss += (v - mu) * (v - mu);
                double var = ss / (n - 1);
                assertEquals("mean of column " + j, 0.0, mu, 0.1);
                assertEquals("variance of column " + j, 1.0, var, 0.25);
                for (int i = 0; i < n; i++) z[j][i] = (x[j][i] - mu) / Math.sqrt(var);
            }

            // Noise fraction low = 0.3 by default, so |r| <= sqrt(0.7) ~ 0.837 in the population.
            for (int a = 0; a < m; a++) {
                for (int b = a + 1; b < m; b++) {
                    double r = 0;
                    for (int i = 0; i < n; i++) r += z[a][i] * z[b][i];
                    r /= (n - 1);
                    assertTrue("|r| = " + r, Math.abs(r) < 0.837 + 0.05);
                }
            }
        }
    }

    @Test
    public void latentsAreDropped() throws Exception {
        Parameters p = params(7);
        p.set(Params.NUM_LATENTS, 2);
        p.set(Params.SAMPLE_SIZE, 200);
        Simulation sim = new AlgebraicNonlinearSemSimulation(new RandomForward());
        sim.createData(p, true);
        assertEquals(14, sim.getTrueGraph(0).getNumNodes());
        assertEquals(12, ((DataSet) sim.getDataModel(0)).getNumColumns());
    }

    @Test
    public void badFunctionsGiveReadableErrors() throws Exception {
        Parameters p = params(3);
        p.set(Params.SAMPLE_SIZE, 100);
        Simulation sim = new AlgebraicNonlinearSemSimulation(new RandomForward());

        p.set(Params.ALGEBRAIC_FUNCTIONS, "y^2");
        try {
            sim.createData(p, true);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("single variable x"));
        }

        p.set(Params.ALGEBRAIC_FUNCTIONS, "log(x)");
        try {
            sim.createData(p, true);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("not finite"));
        }

        // Commas outside parentheses separate entries, too.
        p.set(Params.ALGEBRAIC_FUNCTIONS, "x^2, tanh(x), pow(x, 3)");
        p.set(Params.ALGEBRAIC_ERRORS, "Beta(2, 5), U(0, 1)");
        sim.createData(p, true);
        assertEquals(100, ((DataSet) sim.getDataModel(0)).getNumRows());
    }

    @Test
    public void generalizedSemImReproducesTheModel() throws Exception {
        Parameters p = params(11);
        p.set(Params.NUM_MEASURES, 8);
        p.set(Params.AVG_DEGREE, 3);
        p.set(Params.SAMPLE_SIZE, 20000);
        p.set(Params.ALGEBRAIC_INTERACTION_PROB, 0.5);
        AlgebraicNonlinearSemSimulation sim = new AlgebraicNonlinearSemSimulation(new RandomForward());
        sim.createData(p, true);

        assertEquals(1, sim.getIms().size());
        GeneralizedSemIm im = sim.getIms().get(0);

        DataSet d1 = (DataSet) sim.getDataModel(0);
        DataSet d2 = im.simulateData(20000, false);
        d2 = d2.subsetColumns(d1.getVariableNames().stream().map(d2::getVariable).toList());

        Matrix c1 = new CorrelationMatrix(d1).getMatrix();
        Matrix c2 = new CorrelationMatrix(d2).getMatrix();

        for (int i = 0; i < c1.getNumRows(); i++) {
            for (int j = 0; j < c1.getNumColumns(); j++) {
                assertEquals("correlation " + i + ", " + j, c1.get(i, j), c2.get(i, j), 0.1);
            }
        }
    }
}
