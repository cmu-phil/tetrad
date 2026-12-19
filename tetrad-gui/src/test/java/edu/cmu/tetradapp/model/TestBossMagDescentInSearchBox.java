package edu.cmu.tetradapp.model;

import edu.cmu.tetrad.algcomparison.algorithm.Algorithm;
import edu.cmu.tetrad.algcomparison.algorithm.AlgorithmFactory;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent;
import edu.cmu.tetrad.algcomparison.score.DegenerateGaussianBicScore;
import edu.cmu.tetrad.algcomparison.score.MSepScore;
import edu.cmu.tetrad.algcomparison.score.SemBicScore;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DataType;
import edu.cmu.tetrad.data.Discretizer;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.RandomUtil;
import edu.cmu.tetradapp.ui.model.AlgorithmModel;
import edu.cmu.tetradapp.ui.model.AlgorithmModels;
import edu.cmu.tetradapp.ui.model.ScoreModel;
import edu.cmu.tetradapp.ui.model.ScoreModels;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.OutputStream;
import java.io.PrintStream;

import static org.junit.Assert.*;

/**
 * BOSS-MD (BOSS-MAG Descent) in the Search box, now that it takes a score: it is offered for mixed data with a score that
 * takes mixed data, it runs there, it runs on continuous data and, as it did, from a graph with no data, and
 * a score of the wrong kind for the data is refused by name. Run without a display; the Swing interface itself
 * is not exercised.
 */
public class TestBossMagDescentInSearchBox {

    private static Graph dag;
    private static DataSet continuous;
    private static DataSet mixed;

    @BeforeClass
    public static void simulate() throws Exception {
        RandomUtil.getInstance().setSeed(20261207L);
        dag = RandomGraph.randomGraph(10, 2, 14, 100, 100, 100, false);
        continuous = new SemIm(new SemPm(dag)).simulateData(1000, false);
        continuous.setName("study");

        Discretizer discretizer = new Discretizer(continuous);
        discretizer.setVariablesCopied(true);
        discretizer.equalCounts(continuous.getVariable(1), 3);
        discretizer.equalCounts(continuous.getVariable(4), 2);
        mixed = discretizer.discretize();
        mixed.setName("study");
    }

    @Test
    public void offeredForMixedDataWithAScore() {
        // A deprecated algorithm keeps its annotation, so that saved sessions load, and is not offered.
        org.junit.Assume.assumeTrue("BOSS-MD is deprecated and is not offered in the interface.",
                BossMagDescent.class.isAnnotationPresent(edu.cmu.tetrad.annotation.Algorithm.class)
                        && !BossMagDescent.class.isAnnotationPresent(Deprecated.class));

        boolean listed = false;
        for (AlgorithmModel m : AlgorithmModels.getInstance(true).getModels(DataType.Mixed, false)) {
            if (m.getAlgorithm().clazz() == BossMagDescent.class) listed = true;
        }
        assertTrue("BOSS-MD should be listed for mixed data.", listed);

        boolean degenerateGaussian = false;
        for (ScoreModel s : ScoreModels.getInstance(true).getModels(DataType.Mixed)) {
            if (s.getScore().clazz() == DegenerateGaussianBicScore.class) degenerateGaussian = true;
        }
        assertTrue(degenerateGaussian);
    }

    @Test
    public void needsAScoreFromTheChooser() throws Exception {
        try {
            AlgorithmFactory.create(BossMagDescent.class, null, (edu.cmu.tetrad.algcomparison.score.ScoreWrapper) null);
            fail("The chooser should have to supply a score.");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Score"));
        }
    }

    @Test
    public void runsOnMixedData() throws Exception {
        Algorithm algorithm = AlgorithmFactory.create(BossMagDescent.class, null, new DegenerateGaussianBicScore());
        Graph pag = run(new GeneralAlgorithmRunner(new DataWrapper(mixed), new Parameters()), algorithm);

        assertTrue(pag.paths().isLegalPag());
        assertEquals(mixed.getNumColumns(), pag.getNumNodes());
    }

    @Test
    public void runsOnContinuousData() throws Exception {
        Graph expected = new BossMagDescent().search(continuous, new Parameters());

        // A search with no score set is what a session saved before this change holds.
        GeneralAlgorithmRunner runner = new GeneralAlgorithmRunner(new DataWrapper(continuous), new Parameters());
        Graph pag = run(runner, new BossMagDescent());
        assertEquals(expected, GraphUtils.replaceNodes(pag, expected.getNodes()));

        // A box downstream that asks the search for its test now gets one, made from the score.
        assertNotNull(runner.getIndependenceTest());
    }

    @Test
    public void runsFromAGraphWithNoData() throws Exception {
        Graph truePag = GraphTransforms.dagToPag(dag, true);

        Algorithm chosen = AlgorithmFactory.create(BossMagDescent.class, null, new MSepScore());
        Graph pag = run(new GeneralAlgorithmRunner(new GraphWrapper(dag), new Parameters()), chosen);
        assertEquals(truePag, GraphUtils.replaceNodes(pag, truePag.getNodes()));

        // As saved before the change: no score set.
        Graph old = run(new GeneralAlgorithmRunner(new GraphWrapper(dag), new Parameters()), new BossMagDescent());
        assertEquals(truePag, GraphUtils.replaceNodes(old, truePag.getNodes()));
    }

    @Test
    public void semBicOnMixedDataIsRefusedByName() throws Exception {
        Algorithm algorithm = AlgorithmFactory.create(BossMagDescent.class, null, new SemBicScore());

        try {
            run(new GeneralAlgorithmRunner(new DataWrapper(mixed), new Parameters()), algorithm);
            fail("SEM BIC should be refused for mixed data.");
        } catch (IllegalArgumentException expected) {
            // The message names the search by its listed name, or by its class while it is not listed.
            assertTrue(expected.getMessage(), expected.getMessage().contains("BOSS-MD")
                                              || expected.getMessage().contains("BossMagDescent"));
            assertTrue(expected.getMessage(), expected.getMessage().contains("score"));
        }
    }

    private static Graph run(GeneralAlgorithmRunner runner, Algorithm algorithm) {
        PrintStream out = System.out;
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));

        try {
            runner.setAlgorithm(algorithm);
            runner.execute();
            return runner.getGraph();
        } finally {
            System.setOut(out);
        }
    }
}
