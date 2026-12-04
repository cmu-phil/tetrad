package edu.cmu.tetrad.test;

import edu.cmu.tetrad.data.BoxDataSet;
import edu.cmu.tetrad.data.ContinuousVariable;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DoubleDataBox;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.unmix.CausalUnmixer;
import edu.cmu.tetrad.search.unmix.ParentSupersetBuilder;
import edu.cmu.tetrad.search.unmix.UnmixResult;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

/**
 * Background knowledge in the causal unmixer limits the variables each variable is regressed on, and does nothing
 * else.
 */
public final class TestUnmixKnowledge {

    /**
     * A chain X1 to X2 to X3 to X4, and Z apart from it. If mixed, the coefficient into X3 is smaller in the second
     * half of the rows, so that there is something to unmix.
     */
    private static DataSet chain(int n, long seed, boolean mixed) {
        Random random = new Random(seed);
        double[][] rows = new double[n][5];

        for (int i = 0; i < n; i++) {
            double b = mixed && i >= n / 2 ? 0.2 : 0.8;
            rows[i][0] = random.nextGaussian();
            rows[i][1] = 0.8 * rows[i][0] + random.nextGaussian();
            rows[i][2] = b * rows[i][1] + random.nextGaussian();
            rows[i][3] = 0.8 * rows[i][2] + random.nextGaussian();
            rows[i][4] = random.nextGaussian();
        }

        List<Node> variables = new ArrayList<>();
        for (String name : List.of("X1", "X2", "X3", "X4", "Z")) variables.add(new ContinuousVariable(name));
        return new BoxDataSet(new DoubleDataBox(rows), variables);
    }

    private static Set<String> regressors(DataSet data, Knowledge knowledge, int topM, String target) {
        ParentSupersetBuilder.Config config = new ParentSupersetBuilder.Config();
        config.topM = topM;
        config.knowledge = knowledge;
        Map<Node, List<Node>> sets = ParentSupersetBuilder.build(data, config);
        return sets.get(data.getVariable(target)).stream().map(Node::getName).collect(Collectors.toSet());
    }

    @Test
    public void testTiersLimitTheRegressors() {
        DataSet data = chain(400, 11L, false);

        Knowledge tiers = new Knowledge();
        tiers.addToTier(0, "X1");
        tiers.addToTier(1, "X2");
        tiers.addToTier(2, "X3");
        tiers.addToTier(3, "X4");

        // Without knowledge every other variable is a regressor; with tiers, none from a later tier. Z is in no
        // tier and stays everywhere.
        assertEquals(Set.of("X2", "X3", "X4", "Z"), regressors(data, null, 10, "X1"));
        assertEquals(Set.of("Z"), regressors(data, tiers, 10, "X1"));
        assertEquals(Set.of("X1", "Z"), regressors(data, tiers, 10, "X2"));
        assertEquals(Set.of("X1", "X2", "Z"), regressors(data, tiers, 10, "X3"));
        assertEquals(Set.of("X1", "X2", "X3", "Z"), regressors(data, tiers, 10, "X4"));
        assertEquals(Set.of("X1", "X2", "X3", "X4"), regressors(data, tiers, 10, "Z"));

        // The top M are taken from what the knowledge allows: X1's strongest relation is with X2, which the tiers
        // do not allow, so its one regressor is Z.
        assertEquals(Set.of("X2"), regressors(data, null, 1, "X1"));
        assertEquals(Set.of("Z"), regressors(data, tiers, 1, "X1"));
    }

    @Test
    public void testForbiddenAndRequiredEdges() {
        DataSet data = chain(400, 12L, false);

        Knowledge knowledge = new Knowledge();
        knowledge.setForbidden("X1", "X2");
        knowledge.setRequired("Z", "X4");

        // A forbidden edge removes that regressor for that target only.
        assertEquals(Set.of("X3", "X4", "Z"), regressors(data, knowledge, 10, "X2"));
        assertEquals(Set.of("X2", "X3", "X4", "Z"), regressors(data, knowledge, 10, "X1"));

        // A required parent is a regressor beyond the top M: X4's one strongest is X3, and Z is added.
        assertEquals(Set.of("X3"), regressors(data, null, 1, "X4"));
        assertEquals(Set.of("X3", "Z"), regressors(data, knowledge, 1, "X4"));
    }

    @Test
    public void testKnowledgeThatSaysNothingChangesNothing() {
        DataSet data = chain(300, 13L, true);

        // The unmixer starts its fits from rows drawn with the shared random number generator, so that is set
        // the same before each call.
        CausalUnmixer.Config without = CausalUnmixer.defaults();
        without.K = 2;
        RandomUtil.getInstance().setSeed(5L);
        UnmixResult a = CausalUnmixer.getUnmixedResult(data, without);

        CausalUnmixer.Config empty = CausalUnmixer.defaults();
        empty.K = 2;
        empty.knowledge = new Knowledge();
        RandomUtil.getInstance().setSeed(5L);
        UnmixResult b = CausalUnmixer.getUnmixedResult(data, empty);

        assertArrayEquals(a.labels, b.labels);

        // Knowledge about variables the data does not have is likewise without effect.
        CausalUnmixer.Config elsewhere = CausalUnmixer.defaults();
        elsewhere.K = 2;
        elsewhere.knowledge = new Knowledge();
        elsewhere.knowledge.addToTier(0, "A");
        elsewhere.knowledge.addToTier(1, "B");
        RandomUtil.getInstance().setSeed(5L);
        UnmixResult c = CausalUnmixer.getUnmixedResult(data, elsewhere);

        assertArrayEquals(a.labels, c.labels);
    }
}
