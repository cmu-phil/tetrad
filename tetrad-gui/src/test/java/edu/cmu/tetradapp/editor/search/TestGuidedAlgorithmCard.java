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
/// ////////////////////////////////////////////////////////////////////////////

package edu.cmu.tetradapp.editor.search;

import edu.cmu.tetrad.annotation.AlgType;
import edu.cmu.tetrad.data.*;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetradapp.editor.search.AlgorithmChooserLogic.LatentChoice;
import edu.cmu.tetradapp.model.DataWrapper;
import edu.cmu.tetradapp.model.GeneralAlgorithmRunner;
import edu.cmu.tetradapp.ui.model.AlgorithmModel;
import org.junit.Test;

import java.util.*;

import static org.junit.Assert.*;

/**
 * Headless smoke tests for the guided algorithm chooser (added 2026-8-24): construction, filtering by answer,
 * default test/score derivation, persistence round trip, and compatibility with sessions saved by the classic card.
 */
public class TestGuidedAlgorithmCard {

    private static DataSet mixedData() {
        List<Node> vars = new ArrayList<>();
        for (int i = 0; i < 5; i++) vars.add(new ContinuousVariable("C" + i));
        for (int i = 0; i < 3; i++) vars.add(new DiscreteVariable("D" + i, 3));
        DataSet ds = new BoxDataSet(new MixedDataBox(vars, 100), vars);
        Random r = new Random(7);
        for (int row = 0; row < 100; row++) {
            for (int j = 0; j < 5; j++) ds.setDouble(row, j, r.nextGaussian());
            for (int j = 5; j < 8; j++) ds.setInt(row, j, r.nextInt(3));
        }
        return ds;
    }

    private static GeneralAlgorithmRunner runner() {
        try {
            return new GeneralAlgorithmRunner(new DataWrapper(mixedData()), new Parameters());
        } catch (java.text.ParseException e) {
            throw new RuntimeException(e);
        }
    }

    private static boolean has(List<AlgorithmModel> list, String name) {
        return list.stream().anyMatch(m -> name.equals(m.getName()));
    }

    @Test
    public void constructsHeadlessAndListsSomething() {
        GuidedAlgorithmCard card = new GuidedAlgorithmCard(runner(), null);
        assertFalse(card.getListedAlgorithms().isEmpty());
        assertNotNull(card.getSelectedAlgorithm());
    }

    @Test
    public void latentAnswerFiltersAndKeepsSelectionCoherent() {
        GuidedAlgorithmCard card = new GuidedAlgorithmCard(runner(), null);
        card.setLatentChoice(LatentChoice.NO);
        List<AlgorithmModel> no = card.getListedAlgorithms();
        assertTrue(has(no, "BOSS"));
        assertFalse(has(no, "FCI"));
        assertTrue(no.contains(card.getSelectedAlgorithm()));
        for (AlgorithmModel m : no) {
            assertEquals(AlgType.forbid_latent_common_causes, m.getAlgorithm().annotation().algoType());
        }

        card.setLatentChoice(LatentChoice.YES);
        List<AlgorithmModel> yes = card.getListedAlgorithms();
        assertTrue(has(yes, "FCI"));
        assertFalse(has(yes, "BOSS"));
        assertTrue(yes.contains(card.getSelectedAlgorithm()));
    }

    @Test
    public void defaultFamilyForMixedDataIsMixedAndTestScoreAreDerived() {
        GeneralAlgorithmRunner runner = runner();
        GuidedAlgorithmCard card = new GuidedAlgorithmCard(runner, null);
        card.setLatentChoice(LatentChoice.YES);
        AlgorithmModel sel = card.getSelectedAlgorithm();
        assertNotNull(sel);
        if (sel.isRequiredTest()) assertNotNull("test should be derived", card.getSelectedTest());
        if (sel.isRequiredScore()) assertNotNull("score should be derived", card.getSelectedScore());
        assertEquals("mixed", runner.getUserAlgoSelections().get("dataset_filter"));
    }

    @Test
    public void isAllValidInstallsTheAlgorithmOnTheRunner() {
        GeneralAlgorithmRunner runner = runner();
        GuidedAlgorithmCard card = new GuidedAlgorithmCard(runner, null);
        card.setLatentChoice(LatentChoice.NO);
        assertTrue(card.isAllValid());
        assertNotNull(runner.getAlgorithm());
    }

    @Test
    public void selectionsRoundTripThroughTheRunner() {
        GeneralAlgorithmRunner runner = runner();
        GuidedAlgorithmCard card = new GuidedAlgorithmCard(runner, null);
        card.setLatentChoice(LatentChoice.YES);
        AlgorithmModel sel = card.getSelectedAlgorithm();
        Map<String, Object> saved = runner.getUserAlgoSelections();
        assertEquals("YES", saved.get("guided.latent"));
        assertEquals(sel.toString(), saved.get("algo"));
        // Classic key kept coherent.
        assertEquals(AlgType.allow_latent_common_causes.name(), saved.get("algo_type"));

        // AlgorithmModel has no equals(), and each card builds its own model list, so compare by name.
        GuidedAlgorithmCard again = new GuidedAlgorithmCard(runner, null);
        assertEquals(sel.getName(), again.getSelectedAlgorithm().getName());
        assertEquals(String.valueOf(card.getSelectedTest()), String.valueOf(again.getSelectedTest()));
        assertEquals(String.valueOf(card.getSelectedScore()), String.valueOf(again.getSelectedScore()));
    }

    /**
     * The card's experimental switch governs tests and scores as well as algorithms, independently of the global
     * preference. Fails on the unpatched card, which drew tests and scores from the global-flag registry.
     * <p>
     * The family filter is set to "all" so the check does not depend on which experimental tests and scores happen to
     * carry a family annotation; and each half is asserted only if the registry actually contains an experimental
     * entry for mixed data that the card could list, since that set changes as work is promoted out of experimental.
     */
    @Test
    public void experimentalSwitchAlsoExposesExperimentalTestsAndScores() {
        boolean saved = edu.cmu.tetradapp.Tetrad.enableExperimental;
        try {
            edu.cmu.tetradapp.Tetrad.enableExperimental = false;
            GeneralAlgorithmRunner runner = runner();
            runner.getUserAlgoSelections().put("dataset_filter", "all");
            GuidedAlgorithmCard card = new GuidedAlgorithmCard(runner, null);
            card.setLatentChoice(LatentChoice.YES);
            AlgorithmModel both = card.getListedAlgorithms().stream()
                    .filter(m -> m.isRequiredTest() && m.isRequiredScore()).findFirst().orElseThrow();
            card.setSelectedAlgorithmForTest(both);

            boolean anyExpTest = edu.cmu.tetradapp.ui.model.IndependenceTestModels.getInstance(true)
                    .getModels(DataType.Mixed).stream()
                    .anyMatch(m -> m.getIndependenceTest().clazz().isAnnotationPresent(edu.cmu.tetrad.annotation.Experimental.class)
                                   && !edu.cmu.tetrad.algcomparison.independence.BlockIndependenceWrapper.class
                            .isAssignableFrom(m.getIndependenceTest().clazz()));
            boolean anyExpScore = edu.cmu.tetradapp.ui.model.ScoreModels.getInstance(true)
                    .getModels(DataType.Mixed).stream()
                    .anyMatch(m -> m.getScore().clazz().isAnnotationPresent(edu.cmu.tetrad.annotation.Experimental.class)
                                   && !edu.cmu.tetrad.algcomparison.score.BlockScoreWrapper.class
                            .isAssignableFrom(m.getScore().clazz()));
            org.junit.Assume.assumeTrue("registry has no experimental test or score for mixed data; nothing to check",
                    anyExpTest || anyExpScore);

            card.setExperimental(false);
            List<String> testsOff = card.listedTestNames();
            List<String> scoresOff = card.listedScoreNames();
            card.setExperimental(true);
            List<String> testsOn = card.listedTestNames();
            List<String> scoresOn = card.listedScoreNames();

            assertTrue(testsOn.containsAll(testsOff));
            assertTrue(scoresOn.containsAll(scoresOff));
            if (anyExpTest) assertTrue("experimental tests must appear when the switch is on", testsOn.size() > testsOff.size());
            if (anyExpScore) assertTrue("experimental scores must appear when the switch is on", scoresOn.size() > scoresOff.size());
            // Off again: the experimental ones leave.
            card.setExperimental(false);
            assertEquals(testsOff, card.listedTestNames());
            assertEquals(scoresOff, card.listedScoreNames());
        } finally {
            edu.cmu.tetradapp.Tetrad.enableExperimental = saved;
        }
    }

    /**
     * A fresh search box (no session state) opens on the cross-launch default answer to the latent question: the
     * Preferences value when set, NO when not. The developer's real preference is saved and restored around the test.
     */
    @Test
    public void freshBoxOpensOnTheLatentDefaultFromPreferences() {
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot();
        String savedPref = prefs.get("guidedLatentDefault", null);
        try {
            // Never set: the default is NO, so only causal-sufficiency algorithms are listed, and the normalized
            // per-session key written back on construction records that answer.
            prefs.remove("guidedLatentDefault");
            GeneralAlgorithmRunner fresh = runner();
            GuidedAlgorithmCard card = new GuidedAlgorithmCard(fresh, null);
            assertTrue(has(card.getListedAlgorithms(), "BOSS"));
            assertFalse(has(card.getListedAlgorithms(), "FCI"));
            assertEquals("NO", fresh.getUserAlgoSelections().get("guided.latent"));

            // Set to YES: a fresh box opens on the latent-tolerant family.
            prefs.put("guidedLatentDefault", LatentChoice.YES.name());
            GuidedAlgorithmCard again = new GuidedAlgorithmCard(runner(), null);
            assertTrue(has(again.getListedAlgorithms(), "FCI"));
            assertFalse(has(again.getListedAlgorithms(), "BOSS"));

            // But saved session state wins over the preference.
            GeneralAlgorithmRunner runner = runner();
            runner.getUserAlgoSelections().put("guided.latent", "NO");
            GuidedAlgorithmCard fromSession = new GuidedAlgorithmCard(runner, null);
            assertTrue(has(fromSession.getListedAlgorithms(), "BOSS"));
            assertFalse(has(fromSession.getListedAlgorithms(), "FCI"));
        } finally {
            if (savedPref == null) prefs.remove("guidedLatentDefault");
            else prefs.put("guidedLatentDefault", savedPref);
        }
    }

    @Test
    public void restoresASessionSavedByTheClassicCard() {
        GeneralAlgorithmRunner runner = runner();
        Map<String, Object> saved = runner.getUserAlgoSelections();
        saved.put("algo_type", AlgType.forbid_latent_common_causes.name());
        saved.put("algo", "PC");
        saved.put("dataset_filter", "all");
        saved.put("knowledge", Boolean.FALSE);

        GuidedAlgorithmCard card = new GuidedAlgorithmCard(runner, null);
        assertEquals("PC", card.getSelectedAlgorithm().getName());
        for (AlgorithmModel m : card.getListedAlgorithms()) {
            assertEquals(AlgType.forbid_latent_common_causes, m.getAlgorithm().annotation().algoType());
        }
        assertEquals("NO", runner.getUserAlgoSelections().get("guided.latent"));
        assertEquals("all", runner.getUserAlgoSelections().get("dataset_filter"));
    }

    /**
     * A Search box saved with an algorithm chosen under a name it no longer has reopens on that algorithm, not on
     * the first one listed. BOSS-MAG Descent became BOSS-MD on 2026-12-08. Both places a session remembers the
     * name are tried: the selections kept on the runner, and the parameter kept across boxes.
     */
    @Test
    public void reopensOnAnAlgorithmSavedUnderItsFormerName() {
        // A deprecated algorithm keeps its annotation, so that saved sessions load, and is not offered.
        org.junit.Assume.assumeTrue("BOSS-MD is deprecated and is not offered in the interface.",
                edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent.class
                        .isAnnotationPresent(edu.cmu.tetrad.annotation.Algorithm.class)
                        && !edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent.class
                        .isAnnotationPresent(Deprecated.class));

        GeneralAlgorithmRunner runner = runner();
        Map<String, Object> saved = runner.getUserAlgoSelections();
        saved.put("algo", "BOSS-MAG Descent");
        saved.put("guided.latent", "YES");
        saved.put("guided.experimental", Boolean.TRUE);
        saved.put("dataset_filter", "all");
        saved.put("knowledge", Boolean.FALSE);

        GuidedAlgorithmCard card = new GuidedAlgorithmCard(runner, null);
        assertEquals(edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent.class,
                card.getSelectedAlgorithm().getAlgorithm().clazz());
        assertEquals("BOSS-MD", card.getSelectedAlgorithm().getName());
        // The remembered name is brought up to date.
        assertEquals("BOSS-MD", runner.getUserAlgoSelections().get("algo"));

        GeneralAlgorithmRunner other = runner();
        other.getUserAlgoSelections().put("guided.latent", "YES");
        other.getUserAlgoSelections().put("guided.experimental", Boolean.TRUE);
        other.getUserAlgoSelections().put("dataset_filter", "all");
        other.getParameters().set("ui.search.algo", "BOSS-MAG Descent");

        GuidedAlgorithmCard fromParameter = new GuidedAlgorithmCard(other, null);
        assertEquals("BOSS-MD", fromParameter.getSelectedAlgorithm().getName());
    }
}
