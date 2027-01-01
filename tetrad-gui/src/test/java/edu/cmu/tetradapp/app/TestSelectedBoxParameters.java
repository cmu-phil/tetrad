/// ////////////////////////////////////////////////////////////////////////////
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


package edu.cmu.tetradapp.app;

import edu.cmu.tetrad.algcomparison.algorithm.AlgorithmFactory;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.cpdag.Boss;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.cpdag.Fges;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.cpdag.Pc;
import edu.cmu.tetrad.algcomparison.graph.RandomForward;
import edu.cmu.tetrad.algcomparison.independence.FisherZ;
import edu.cmu.tetrad.algcomparison.score.SemBicScore;
import edu.cmu.tetrad.algcomparison.simulation.SemSimulation;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphNode;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.ParamDescriptions;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetrad.util.RandomUtil;
import edu.cmu.tetradapp.editor.AlgorithmParameterPanel;
import edu.cmu.tetradapp.model.DataWrapper;
import edu.cmu.tetradapp.model.GeneralAlgorithmRunner;
import edu.cmu.tetradapp.model.GraphWrapper;
import edu.cmu.tetradapp.model.SessionNodeWrapper;
import edu.cmu.tetradapp.model.SessionWrapper;
import edu.cmu.tetradapp.model.Simulation;
import edu.cmu.tetradapp.session.Session;
import edu.cmu.tetradapp.session.SessionNode;
import edu.cmu.tetradapp.util.DoubleTextField;
import edu.cmu.tetradapp.util.IntTextField;
import edu.cmu.tetradapp.util.ParameterComponents;
import org.junit.Before;
import org.junit.Test;

import java.awt.Component;
import java.awt.Container;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Tests the model behind Parameters for Selected: which of the selected boxes are covered, which parameters are
 * listed and for which boxes, how values that agree and that differ are shown, and what setting a value changes. The
 * session is built as the interface builds one, with real boxes. It runs without a display; the dialog itself is not
 * exercised.
 *
 * @author Claude
 */
public class TestSelectedBoxParameters {

    private SessionNode boss;
    private SessionNode fges;
    private SessionNode pc;
    private SessionNode emptySearch;
    private SessionNode simulation;
    private SessionNode graph;
    private SessionNode data;

    private static SessionNodeWrapper addBox(SessionWrapper session, String boxType, String name) {
        Class<?>[] modelClasses = TetradApplicationConfig.getInstance().getSessionNodeConfig(boxType).getModels();
        SessionNode node = new SessionNode(boxType, name, modelClasses);

        for (Class<?> modelClass : modelClasses) {
            node.putParam(modelClass, new Parameters(node.getParameters()));
        }

        SessionNodeWrapper wrapper = new SessionNodeWrapper(node);
        wrapper.setButtonType(boxType);
        assertTrue(session.addNode(wrapper));
        return wrapper;
    }

    private static void connect(SessionWrapper session, SessionNodeWrapper from, SessionNodeWrapper to) {
        assertTrue(session.addEdge(new Edge(from, to, Endpoint.TAIL, Endpoint.ARROW)));
    }

    private static DataSet simulate() throws Exception {
        RandomUtil.getInstance().setSeed(3847L);
        Graph dag = new EdgeListGraph();
        Node x1 = new GraphNode("X1");
        Node x2 = new GraphNode("X2");
        Node x3 = new GraphNode("X3");
        dag.addNode(x1);
        dag.addNode(x2);
        dag.addNode(x3);
        dag.addDirectedEdge(x1, x2);
        dag.addDirectedEdge(x2, x3);
        DataSet dataSet = new SemIm(new SemPm(dag)).simulateData(200, false);
        dataSet.setName("study.csv");
        return dataSet;
    }

    private static GeneralAlgorithmRunner runner(SessionNode node) {
        return (GeneralAlgorithmRunner) node.getModel();
    }

    private static void quietly(Runnable action) {
        PrintStream out = System.out;
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));

        try {
            action.run();
        } finally {
            System.setOut(out);
        }
    }

    /**
     * One data box feeding three searches (BOSS and FGES with the SEM BIC score, PC with Fisher Z) and a search box
     * with nothing chosen; a simulation; and a graph box. FGES has been run. BOSS has a penalty discount of 4; FGES
     * has been given none, so it stands at the registered default.
     */
    @Before
    public void buildSession() throws Exception {
        SessionWrapper session = new SessionWrapper(new Session("study.tet"));

        SessionNodeWrapper dataBox = addBox(session, "Data", "Data1");
        SessionNodeWrapper bossBox = addBox(session, "Search", "Boss search");
        SessionNodeWrapper fgesBox = addBox(session, "Search", "Fges search");
        SessionNodeWrapper pcBox = addBox(session, "Search", "Pc search");
        SessionNodeWrapper emptyBox = addBox(session, "Search", "Search4");
        SessionNodeWrapper simulationBox = addBox(session, "Simulation", "Simulation1");
        SessionNodeWrapper graphBox = addBox(session, "Graph", "Graph1");

        connect(session, dataBox, bossBox);
        connect(session, dataBox, fgesBox);
        connect(session, dataBox, pcBox);
        connect(session, dataBox, emptyBox);

        dataBox.getSessionNode().createModel(DataWrapper.class, false);
        ((DataWrapper) dataBox.getSessionNode().getModel()).setDataModel(simulate());

        bossBox.getSessionNode().createModel(GeneralAlgorithmRunner.class, false);
        fgesBox.getSessionNode().createModel(GeneralAlgorithmRunner.class, false);
        pcBox.getSessionNode().createModel(GeneralAlgorithmRunner.class, false);
        simulationBox.getSessionNode().createModel(Simulation.class, false);
        graphBox.getSessionNode().createModel(GraphWrapper.class, false);

        this.data = dataBox.getSessionNode();
        this.boss = bossBox.getSessionNode();
        this.fges = fgesBox.getSessionNode();
        this.pc = pcBox.getSessionNode();
        this.emptySearch = emptyBox.getSessionNode();
        this.simulation = simulationBox.getSessionNode();
        this.graph = graphBox.getSessionNode();

        runner(this.boss).setAlgorithm(AlgorithmFactory.create(Boss.class, null, new SemBicScore()));
        runner(this.boss).getParameters().set(Params.PENALTY_DISCOUNT, 4.0);

        runner(this.fges).setAlgorithm(AlgorithmFactory.create(Fges.class, null, new SemBicScore()));
        quietly(() -> runner(this.fges).execute());

        runner(this.pc).setAlgorithm(AlgorithmFactory.create(Pc.class, new FisherZ(), null));

        Simulation simulationModel = (Simulation) this.simulation.getModel();
        simulationModel.setSimulation(new SemSimulation(new RandomForward()), simulationModel.getParams());
    }

    private SelectedBoxParameters gatherAll() {
        return SelectedBoxParameters.of(List.of(this.data, this.boss, this.fges, this.pc, this.emptySearch,
                this.simulation, this.graph));
    }

    private static List<String> labels(List<SelectedBoxParameters.Box> boxes) {
        List<String> labels = new ArrayList<>();

        for (SelectedBoxParameters.Box box : boxes) {
            labels.add(box.getLabel());
        }

        return labels;
    }

    @Test
    public void searchAndSimulationBoxesAreCoveredAndTheRestPassedOverWithAReason() {
        SelectedBoxParameters gathered = gatherAll();

        assertEquals(List.of("Boss search (BOSS)", "Fges search (FGES)", "Pc search (PC)", "Simulation1 (simulation)"),
                labels(gathered.getBoxes()));

        Map<String, String> reasons = new LinkedHashMap<>();

        for (SelectedBoxParameters.Skipped skipped : gathered.getSkipped()) {
            reasons.put(skipped.name(), skipped.reason());
        }

        assertEquals(Set.of("Data1", "Search4", "Graph1"), reasons.keySet());
        assertEquals("Empty.", reasons.get("Search4"));
        assertTrue(reasons.get("Data1"), reasons.get("Data1").contains("Edit Parameters"));

        // Boxes passed over for the same reason are named together.
        assertEquals(2, gathered.skippedLines().size());
        assertTrue(gathered.skippedLines().get(0), gathered.skippedLines().get(0).startsWith("Passed over: Data1, Graph1. "));
        assertEquals("Passed over: Search4. Empty.", gathered.skippedLines().get(1));
    }

    @Test
    public void aSearchBoxWithNoAlgorithmIsPassedOver() throws Exception {
        this.emptySearch.createModel(GeneralAlgorithmRunner.class, false);
        SelectedBoxParameters gathered = SelectedBoxParameters.of(List.of(this.emptySearch));

        assertTrue(gathered.getBoxes().isEmpty());
        assertEquals("No algorithm chosen yet.", gathered.getSkipped().get(0).reason());
    }

    @Test
    public void aParameterIsListedOnlyForTheBoxesItAppliesIn() {
        SelectedBoxParameters gathered = gatherAll();

        // A parameter of the score: the two searches that take a score, not PC and not the simulation.
        assertEquals(List.of("Boss search (BOSS)", "Fges search (FGES)"),
                labels(gathered.getRow(Params.PENALTY_DISCOUNT).getBoxes()));

        // A parameter of the test: PC alone.
        assertEquals(List.of("Pc search (PC)"), labels(gathered.getRow(Params.ALPHA).getBoxes()));

        // A parameter of the simulation alone.
        assertEquals(List.of("Simulation1 (simulation)"), labels(gathered.getRow(Params.SAMPLE_SIZE).getBoxes()));

        // Every row applies somewhere, and every listed box says the parameter applies in it.
        for (SelectedBoxParameters.Row row : gathered.getRows()) {
            assertFalse(row.getName(), row.getBoxes().isEmpty());

            for (SelectedBoxParameters.Box box : row.getBoxes()) {
                assertTrue(box.appliesHere(row.getName()));
            }
        }
    }

    @Test
    public void rowsMatchWhatThePanelsOfTheBoxesShow() {
        SelectedBoxParameters gathered = SelectedBoxParameters.of(List.of(this.boss));
        GeneralAlgorithmRunner runner = runner(this.boss);

        Set<String> expected = new HashSet<>();
        expected.addAll(Params.getAlgorithmParameters(runner.getAlgorithm()));
        expected.addAll(Params.getScoreParameters(runner.getAlgorithm()));
        expected.addAll(Params.getTestParameters(runner.getAlgorithm()));
        expected.addAll(Params.getBootstrappingParameters(runner.getAlgorithm()));

        Set<String> listed = new HashSet<>(gathered.getUnregistered());

        for (SelectedBoxParameters.Row row : gathered.getRows()) {
            listed.add(row.getName());
        }

        assertEquals(expected, listed);
        assertTrue("Every parameter of BOSS should be registered: " + gathered.getUnregistered(),
                gathered.getUnregistered().isEmpty());
    }

    @Test
    public void parametersThatApplyInTheMostBoxesComeFirst() {
        List<SelectedBoxParameters.Row> rows = gatherAll().getRows();

        for (int i = 1; i < rows.size(); i++) {
            assertTrue(rows.get(i - 1).getBoxes().size() >= rows.get(i).getBoxes().size());
        }
    }

    @Test
    public void valuesThatAgreeAndValuesThatDifferAreToldApart() {
        SelectedBoxParameters.Row penalty = gatherAll().getRow(Params.PENALTY_DISCOUNT);
        Object registered = ParamDescriptions.getInstance().get(Params.PENALTY_DISCOUNT).getDefaultValue();

        // BOSS was given 4; FGES was given nothing and so stands at the registered default.
        assertFalse(penalty.isAgreed());
        assertEquals("4.0, " + registered, penalty.currentText());
        assertEquals("Boss search (BOSS): 4.0\nFges search (FGES): " + registered, penalty.valuesByBox());

        runner(this.fges).getParameters().set(Params.PENALTY_DISCOUNT, 4.0);
        penalty = gatherAll().getRow(Params.PENALTY_DISCOUNT);
        assertTrue(penalty.isAgreed());
        assertEquals("4.0", penalty.currentText());
    }

    @Test
    public void readingTheValuesWritesNothingIntoTheBoxes() {
        // PC has not been run, so nothing has yet read, and so written, its parameters.
        Set<String> before = new HashSet<>(runner(this.pc).getParameters().getParametersNames());
        assertFalse(before.contains(Params.ALPHA));

        SelectedBoxParameters gathered = gatherAll();

        for (SelectedBoxParameters.Row row : gathered.getRows()) {
            row.currentText();
            row.valuesByBox();
        }

        assertNotNull(gathered.getRow(Params.ALPHA));
        assertEquals(before, new HashSet<>(runner(this.pc).getParameters().getParametersNames()));
    }

    @Test
    public void aValueIsSetOnlyWhereItAppliesAndOnlyWhereItDiffers() {
        SelectedBoxParameters gathered = gatherAll();

        Map<String, Object> values = new LinkedHashMap<>();
        values.put(Params.PENALTY_DISCOUNT, SelectedBoxParameters.parse(Params.PENALTY_DISCOUNT, "4"));
        values.put(Params.ALPHA, SelectedBoxParameters.parse(Params.ALPHA, "0.05"));
        SelectedBoxParameters.Outcome outcome = gathered.apply(values);

        // BOSS already had a penalty discount of 4, so only FGES changed; alpha applies in PC alone.
        assertEquals(2, outcome.changes().size());
        assertEquals(List.of("Fges search (FGES)"), outcome.changes().get(0).boxes());
        assertEquals(List.of("Pc search (PC)"), outcome.changes().get(1).boxes());

        assertEquals(4.0, runner(this.boss).getParameters().getDouble(Params.PENALTY_DISCOUNT), 0.0);
        assertEquals(4.0, runner(this.fges).getParameters().getDouble(Params.PENALTY_DISCOUNT), 0.0);
        assertEquals(0.05, runner(this.pc).getParameters().getDouble(Params.ALPHA), 0.0);

        // Neither value went where its parameter does not apply.
        assertFalse(runner(this.pc).getParameters().getParametersNames().contains(Params.PENALTY_DISCOUNT));
        assertFalse(runner(this.boss).getParameters().getParametersNames().contains(Params.ALPHA));
        assertFalse(runner(this.fges).getParameters().getParametersNames().contains(Params.ALPHA));
        Simulation simulationModel = (Simulation) this.simulation.getModel();
        assertFalse(simulationModel.getParams().getParametersNames().contains(Params.ALPHA));

        // Of the boxes changed, only FGES had been run.
        assertEquals(List.of("Fges search (FGES)"), outcome.outOfDate());

        String message = outcome.message();
        assertTrue(message, message.contains("(penaltyDiscount) = 4.0"));
        assertTrue(message, message.contains("in Fges search (FGES)"));
        assertTrue(message, message.contains("Run each of them again"));

        // The boxes now agree.
        assertTrue(gatherAll().getRow(Params.PENALTY_DISCOUNT).isAgreed());
    }

    @Test
    public void theBoxesOwnCopyOfTheParametersIsKeptInStep() {
        // As built, the search holds the very object its box holds.
        assertSame(this.fges.getParam(GeneralAlgorithmRunner.class), runner(this.fges).getParameters());

        SelectedBoxParameters.of(List.of(this.boss, this.fges))
                .apply(Map.of(Params.PENALTY_DISCOUNT, 3.0));

        assertEquals(3.0, this.fges.getParam(GeneralAlgorithmRunner.class).getDouble(Params.PENALTY_DISCOUNT), 0.0);
        assertEquals(3.0, this.boss.getParam(GeneralAlgorithmRunner.class).getDouble(Params.PENALTY_DISCOUNT), 0.0);
    }

    @Test
    public void settingTheValuesTheBoxesAlreadyHaveChangesNothing() {
        runner(this.fges).getParameters().set(Params.PENALTY_DISCOUNT, 4.0);

        SelectedBoxParameters.Outcome outcome = gatherAll().apply(Map.of(Params.PENALTY_DISCOUNT, 4.0));

        assertTrue(outcome.changes().isEmpty());
        assertTrue(outcome.outOfDate().isEmpty());
        assertTrue(outcome.message().startsWith("Nothing was changed"));
    }

    @Test
    public void aSimulationThatHasNotBeenRunHoldsNoResults() {
        SelectedBoxParameters gathered = SelectedBoxParameters.of(List.of(this.simulation));
        assertFalse(gathered.getBoxes().get(0).hasResults());

        SelectedBoxParameters.Outcome outcome = gathered.apply(Map.of(Params.SAMPLE_SIZE, 250));
        assertEquals(1, outcome.changes().size());
        assertTrue(outcome.outOfDate().isEmpty());
        assertEquals(250, ((Simulation) this.simulation.getModel()).getParams().getInt(Params.SAMPLE_SIZE));
    }

    @Test
    public void aSimulationThatHasBeenRunIsReportedOutOfDate() throws Exception {
        Simulation simulationModel = (Simulation) this.simulation.getModel();
        simulationModel.getParams().set(Params.NUM_MEASURES, 5);
        simulationModel.getParams().set(Params.AVG_DEGREE, 2);
        simulationModel.getParams().set(Params.SAMPLE_SIZE, 100);
        simulationModel.createSimulation();

        SelectedBoxParameters gathered = SelectedBoxParameters.of(List.of(this.simulation));
        assertTrue(gathered.getBoxes().get(0).hasResults());
        assertEquals(List.of("Simulation1 (simulation)"), gathered.apply(Map.of(Params.SAMPLE_SIZE, 250)).outOfDate());
    }

    @Test
    public void typedTextIsCheckedAgainstTheKindAndRangeOfTheParameter() {
        assertEquals(2.0, SelectedBoxParameters.parse(Params.PENALTY_DISCOUNT, " 2 "));
        assertEquals(250, SelectedBoxParameters.parse(Params.SAMPLE_SIZE, "250"));
        assertEquals(Boolean.TRUE, SelectedBoxParameters.parse(Params.VERBOSE, "Yes"));
        assertEquals(Boolean.FALSE, SelectedBoxParameters.parse(Params.VERBOSE, "false"));

        for (String[] bad : new String[][]{{Params.PENALTY_DISCOUNT, "two"}, {Params.SAMPLE_SIZE, "2.5"},
                {Params.SAMPLE_SIZE, "0"}, {Params.ALPHA, "1.5"}, {Params.VERBOSE, "maybe"},
                {Params.POOLED_TEST_METHOD, "average"}}) {
            try {
                Object value = SelectedBoxParameters.parse(bad[0], bad[1]);
                fail(bad[0] + " should not take \"" + bad[1] + "\" but gave " + value);
            } catch (IllegalArgumentException expected) {
                // The message finishes a sentence that begins with the name of the parameter.
                assertTrue(expected.getMessage(), expected.getMessage().startsWith("needs "));
            }
        }

        assertEquals("fisher", SelectedBoxParameters.parse(Params.POOLED_TEST_METHOD, "Fisher"));

        try {
            SelectedBoxParameters.parse(Params.SAMPLE_SIZE, "0");
            fail();
        } catch (IllegalArgumentException expected) {
            assertEquals("needs a whole number of 1 or more", expected.getMessage());
        }

        // A parameter whose value is a long is held to its registered range too. For the seed, -1 means off.
        assertEquals(-1L, SelectedBoxParameters.parse(Params.SEED, "-1"));
        assertEquals(20261218L, SelectedBoxParameters.parse(Params.SEED, "20261218"));

        try {
            SelectedBoxParameters.parse(Params.SEED, "-2");
            fail();
        } catch (IllegalArgumentException expected) {
            assertEquals("needs a whole number of -1 or more", expected.getMessage());
        }
    }

    /**
     * A box whose editor is open has parameter fields showing. They are built here as the Parameters tabs of the
     * Search and Simulation editors build them, and must show the new value once it is set.
     */
    @Test
    public void parameterFieldsOfOpenEditorsShowTheNewValue() {
        AlgorithmParameterPanel searchPanel = new AlgorithmParameterPanel();
        searchPanel.addToPanel(runner(this.boss));
        assertTrue(doubleFieldValues(searchPanel).contains(4.0));
        assertFalse(doubleFieldValues(searchPanel).contains(3.5));

        Simulation simulationModel = (Simulation) this.simulation.getModel();
        IntTextField sampleSize = ParameterComponents.getIntTextField(Params.SAMPLE_SIZE,
                simulationModel.getParams(), 1000, 1, Integer.MAX_VALUE);

        Map<String, Object> values = new LinkedHashMap<>();
        values.put(Params.PENALTY_DISCOUNT, 3.5);
        values.put(Params.SAMPLE_SIZE, 250);
        gatherAll().apply(values);

        assertTrue(doubleFieldValues(searchPanel).contains(3.5));
        assertFalse(doubleFieldValues(searchPanel).contains(4.0));
        assertEquals(250, sampleSize.getValue());
    }

    private static List<Double> doubleFieldValues(Container container) {
        List<Double> found = new ArrayList<>();

        for (Component child : container.getComponents()) {
            if (child instanceof DoubleTextField field) {
                found.add(field.getValue());
            } else if (child instanceof Container inner) {
                found.addAll(doubleFieldValues(inner));
            }
        }

        return found;
    }

    @Test
    public void aParameterThatAppliesNowhereHasNoRowAndIsNotSet() {
        SelectedBoxParameters gathered = SelectedBoxParameters.of(List.of(this.boss));
        assertNull(gathered.getRow(Params.ALPHA));

        SelectedBoxParameters.Outcome outcome = gathered.apply(Map.of(Params.ALPHA, 0.05));
        assertTrue(outcome.changes().isEmpty());
        assertFalse(runner(this.boss).getParameters().getParametersNames().contains(Params.ALPHA));
    }
}
