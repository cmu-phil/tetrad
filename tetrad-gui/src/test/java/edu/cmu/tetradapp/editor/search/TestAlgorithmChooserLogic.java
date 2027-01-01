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
import edu.cmu.tetrad.annotation.Experimental;
import edu.cmu.tetrad.annotation.TimeSeries;
import edu.cmu.tetrad.data.DataType;
import edu.cmu.tetradapp.editor.search.AlgorithmChooserLogic.Answers;
import edu.cmu.tetradapp.editor.search.AlgorithmChooserLogic.LatentChoice;
import edu.cmu.tetradapp.ui.model.AlgorithmModel;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/**
 * Pins the filtering rules behind the guided algorithm chooser (added 2026-8-24) against the live registry.
 */
public class TestAlgorithmChooserLogic {

    private static final Answers ANY = new Answers(LatentChoice.ANY, false, false, false, null);

    /** ANY with experimental algorithms shown; RLCD is experimental in 8.0.0, so assertions naming it use this. */
    private static final Answers ANY_EXP = new Answers(LatentChoice.ANY, false, false, true, null);

    private static List<AlgorithmModel> all() {
        return AlgorithmChooserLogic.allModels();
    }

    private static List<String> names(List<AlgorithmModel> list) {
        return list.stream().map(m -> m.getAlgorithm().annotation().name()).toList();
    }

    private static boolean has(List<AlgorithmModel> list, String name) {
        return list.stream().anyMatch(m -> name.equals(m.getAlgorithm().annotation().name()));
    }

    @Test
    public void registryIsNonTrivialAndSorted() {
        List<AlgorithmModel> models = all();
        assertTrue(models.size() > 30);
        for (int i = 1; i < models.size(); i++) {
            assertTrue(models.get(i - 1).compareTo(models.get(i)) <= 0);
        }
    }

    @Test
    public void experimentalHiddenByDefaultAndShownOnRequest() {
        List<AlgorithmModel> hidden = AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH, ANY);
        for (AlgorithmModel m : hidden) {
            assertFalse(m.getName(), m.getAlgorithm().clazz().isAnnotationPresent(Experimental.class));
        }
        List<AlgorithmModel> shown = AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH,
                new Answers(LatentChoice.ANY, false, false, true, null));
        assertTrue(shown.size() > hidden.size());
    }

    @Test
    public void latentAnswerSelectsTheFamily() {
        List<AlgorithmModel> no = AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH,
                ANY.withLatent(LatentChoice.NO));
        List<AlgorithmModel> yes = AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH,
                ANY.withLatent(LatentChoice.YES));
        assertFalse(no.isEmpty());
        assertFalse(yes.isEmpty());
        for (AlgorithmModel m : no) {
            assertEquals(m.getName(), AlgType.forbid_latent_common_causes, m.getAlgorithm().annotation().algoType());
        }
        // YES takes the possibility of latents seriously, so it holds both the PAG family and the algorithms that
        // find latent variables directly from the data (2026-10-11).
        for (AlgorithmModel m : yes) {
            AlgType t = m.getAlgorithm().annotation().algoType();
            assertTrue(m.getName(), t == AlgType.allow_latent_common_causes
                                    || t == AlgType.search_for_structure_over_latents);
        }
        assertTrue(has(no, "BOSS"));
        assertTrue(has(no, "FGES"));
        assertTrue(has(no, "PC"));
        assertTrue(has(yes, "FCI"));
        assertTrue(has(yes, "GFCI"));
        assertTrue(has(yes, "Factor Analysis"));
        assertFalse(has(yes, "BOSS"));
        assertFalse(has(no, "FCI"));
        assertFalse(has(no, "Factor Analysis"));

        // RLCD routes the same way once experimental algorithms are shown.
        List<AlgorithmModel> noExp = AlgorithmChooserLogic.filter(all(), DataType.Continuous,
                AlgorithmChooserLogic.BoxMode.SEARCH, ANY_EXP.withLatent(LatentChoice.NO));
        List<AlgorithmModel> yesExp = AlgorithmChooserLogic.filter(all(), DataType.Continuous,
                AlgorithmChooserLogic.BoxMode.SEARCH, ANY_EXP.withLatent(LatentChoice.YES));
        assertTrue(has(yesExp, "RLCD"));
        assertFalse(has(noExp, "RLCD"));
    }

    @Test
    public void anyShowsEveryFamilyIncludingMarkovBlanketAndPairwise() {
        List<AlgorithmModel> any = AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH, ANY);
        assertTrue(any.stream().anyMatch(m -> m.getAlgorithm().annotation().algoType() == AlgType.search_for_Markov_blankets));
        assertTrue(any.stream().anyMatch(m -> m.getAlgorithm().annotation().algoType() == AlgType.orient_pairwise));
        List<AlgorithmModel> no = AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH, ANY.withLatent(LatentChoice.NO));
        List<AlgorithmModel> yes = AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH, ANY.withLatent(LatentChoice.YES));
        assertTrue(any.size() >= no.size() + yes.size());
    }

    @Test
    public void timeSeriesFacetKeepsOnlyTimeSeriesAlgorithms() {
        List<AlgorithmModel> ts = AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH, ANY.withTimeSeries(true));
        for (AlgorithmModel m : ts) {
            assertTrue(m.getName(), m.getAlgorithm().clazz().isAnnotationPresent(TimeSeries.class));
        }
    }

    @Test
    public void knowledgeFacetNarrowsButKeepsKnowledgeTakers() {
        List<AlgorithmModel> any = AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH, ANY);
        List<AlgorithmModel> know = AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH, ANY.withKnowledge(true));
        assertTrue(know.size() <= any.size());
        assertTrue(has(know, "PC"));
        assertTrue(has(know, "FGES"));
    }

    @Test
    public void queryMatchesNameOrCommandCaseInsensitively() {
        List<AlgorithmModel> boss = AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH,
                new Answers(LatentChoice.ANY, false, false, false, "BoSs"));
        assertFalse(boss.isEmpty());
        for (AlgorithmModel m : boss) {
            String n = (m.getAlgorithm().annotation().name() + " " + m.getAlgorithm().annotation().command()).toLowerCase();
            assertTrue(n, n.contains("boss"));
        }
        assertEquals(boss.toString(), AlgorithmChooserLogic.filter(all(), DataType.Continuous, AlgorithmChooserLogic.BoxMode.SEARCH,
                new Answers(LatentChoice.ANY, false, false, false, "  boss ")).toString());
    }

    @Test
    public void withoutQueryDropsOnlyTheQuery() {
        Answers a = new Answers(LatentChoice.NO, true, true, true, "x");
        Answers b = a.withoutQuery();
        assertEquals(LatentChoice.NO, b.latent());
        assertTrue(b.timeSeries());
        assertTrue(b.knowledge());
        assertTrue(b.experimental());
        assertNull(b.query());
    }

    @Test
    public void dataTypeCompatibility() {
        assertTrue(AlgorithmChooserLogic.fitsData(new DataType[]{DataType.All}, DataType.Discrete));
        assertTrue(AlgorithmChooserLogic.fitsData(new DataType[]{DataType.Continuous}, DataType.Continuous));
        assertFalse(AlgorithmChooserLogic.fitsData(new DataType[]{DataType.Continuous}, DataType.Discrete));
        assertFalse(AlgorithmChooserLogic.fitsData(new DataType[]{DataType.Continuous}, null));
        assertTrue(AlgorithmChooserLogic.fitsData(new DataType[]{DataType.All}, null));
        assertTrue(AlgorithmChooserLogic.fitsData(new DataType[]{DataType.Discrete}, DataType.All));
        // No data connected: only "All" algorithms, and there are some.
        assertFalse(AlgorithmChooserLogic.filter(all(), null, AlgorithmChooserLogic.BoxMode.SEARCH, ANY).isEmpty());
    }

    @Test
    public void everyAlgTypeHasARole() {
        for (AlgType t : AlgType.values()) {
            String r = AlgorithmChooserLogic.role(t);
            assertNotNull(r);
            assertFalse(t.name(), r.isBlank());
        }
        assertEquals("", AlgorithmChooserLogic.role(null));
    }

    @Test
    public void latentChoiceParsesLeniently() {
        assertEquals(LatentChoice.NO, LatentChoice.parse("no"));
        assertEquals(LatentChoice.YES, LatentChoice.parse(" YES "));
        assertEquals(LatentChoice.ANY, LatentChoice.parse(null));
        assertEquals(LatentChoice.ANY, LatentChoice.parse("bogus"));
    }

    @Test
    public void firstSentenceAndPlaceholders() {
        assertEquals("BOSS is fast. ", AlgorithmChooserLogic.firstSentence("BOSS is fast. It scales well.") + " ");
        assertEquals("Uses e.g. BIC.", AlgorithmChooserLogic.firstSentence("Uses e.g. BIC. Then stops."));
        assertEquals("One line no period", AlgorithmChooserLogic.firstSentence("  One line   no period "));
        assertEquals("No description in the manual yet.",
                AlgorithmChooserLogic.firstSentence("Please add a description for bfci."));
        assertEquals("No description in the manual yet.", AlgorithmChooserLogic.firstSentence(""));
        assertTrue(AlgorithmChooserLogic.isPlaceholderDescription("Please add a description for x."));
        assertFalse(AlgorithmChooserLogic.isPlaceholderDescription("Real text."));
    }

    @Test
    public void needsLabels() {
        List<AlgorithmModel> models = all();
        AlgorithmModel boss = models.stream().filter(m -> "BOSS".equals(m.getName())).findFirst().orElseThrow();
        AlgorithmModel pc = models.stream().filter(m -> "PC".equals(m.getName())).findFirst().orElseThrow();
        AlgorithmModel gfci = models.stream().filter(m -> "GFCI".equals(m.getName())).findFirst().orElseThrow();
        assertEquals("score", AlgorithmChooserLogic.needs(boss));
        assertEquals("test", AlgorithmChooserLogic.needs(pc));
        assertEquals("test + score", AlgorithmChooserLogic.needs(gfci));
    }

    @Test
    public void latentAnswerDoesNotApplyInTheLatentStructureBox() {
        // The Latent Structure box does not ask the latent-confounder question, so whatever answer is carried over
        // from a Search box (NO by default) must leave its list as it is.
        for (LatentChoice choice : LatentChoice.values()) {
            Answers answers = new Answers(choice, false, false, false, null);

            for (AlgorithmChooserLogic.BoxMode mode : List.of(AlgorithmChooserLogic.BoxMode.LATENTS_FROM_DATA,
                    AlgorithmChooserLogic.BoxMode.LATENTS_FROM_CLUSTERS)) {
                // allModels() builds fresh AlgorithmModel objects on each call and AlgorithmModel has no equals,
                // so compare the lists by name rather than by object identity.
                assertEquals(names(AlgorithmChooserLogic.filter(all(), DataType.Continuous, mode, ANY)),
                        names(AlgorithmChooserLogic.filter(all(), DataType.Continuous, mode, answers)));
            }
        }

        assertTrue(has(AlgorithmChooserLogic.filter(all(), DataType.Continuous,
                AlgorithmChooserLogic.BoxMode.LATENTS_FROM_DATA,
                new Answers(LatentChoice.NO, false, false, false, null)), "Factor Analysis"));
        assertTrue(has(AlgorithmChooserLogic.filter(all(), DataType.Continuous,
                AlgorithmChooserLogic.BoxMode.LATENTS_FROM_DATA,
                new Answers(LatentChoice.NO, false, false, true, null)), "RLCD"));
    }

    @Test
    public void boxModesListTheRightFamilies() {
        List<AlgorithmModel> search = AlgorithmChooserLogic.filter(all(), DataType.Continuous,
                AlgorithmChooserLogic.BoxMode.SEARCH, ANY);
        List<AlgorithmModel> fromData = AlgorithmChooserLogic.filter(all(), DataType.Continuous,
                AlgorithmChooserLogic.BoxMode.LATENTS_FROM_DATA, ANY);
        List<AlgorithmModel> fromClusters = AlgorithmChooserLogic.filter(all(), DataType.Continuous,
                AlgorithmChooserLogic.BoxMode.LATENTS_FROM_CLUSTERS, ANY);

        // The Search box with data alone lists every algorithm that runs on data alone (2026-10-11), including the
        // ones that find latent variables directly from the data; only the cluster-requiring ones are excluded.
        assertTrue(has(search, "BOSS"));
        assertTrue(has(search, "Factor Analysis"));
        assertFalse(has(search, "Mimbuild (Bollen)"));
        assertTrue(has(AlgorithmChooserLogic.filter(all(), DataType.Continuous,
                AlgorithmChooserLogic.BoxMode.SEARCH, ANY_EXP), "RLCD"));

        // The legacy Latent Structure box with data alone lists the algorithms that find latents from data.
        assertTrue(has(fromData, "Factor Analysis"));
        assertTrue(has(AlgorithmChooserLogic.filter(all(), DataType.Continuous,
                AlgorithmChooserLogic.BoxMode.LATENTS_FROM_DATA, ANY_EXP), "RLCD"));
        assertFalse(has(fromData, "BOSS"));
        assertFalse(has(fromData, "Mimbuild (Bollen)"));

        // With clusters a box lists block-capable searches and the cluster-taking algorithms, not the data-only
        // ones.
        assertTrue(has(fromClusters, "BOSS"));
        assertTrue(has(fromClusters, "Mimbuild (Bollen)"));
        assertFalse(has(fromClusters, "RLCD"));
        assertFalse(has(fromClusters, "Factor Analysis"));
    }

    /**
     * An algorithm that has been renamed is still found by the name a saved session remembers it by. BOSS-MAG
     * Descent became BOSS-MD on 2026-12-08; the command did not change.
     */
    @Test
    public void formerNameLeadsToTheCurrentOne() {
        edu.cmu.tetrad.annotation.Algorithm annotation =
                edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent.class
                        .getAnnotation(edu.cmu.tetrad.annotation.Algorithm.class);
        // A deprecated algorithm keeps its annotation, so that saved sessions load, and is not offered.
        org.junit.Assume.assumeTrue("BOSS-MD is deprecated and is not offered in the interface.",
                annotation != null && !edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.BossMagDescent.class
                        .isAnnotationPresent(Deprecated.class));

        assertEquals("BOSS-MD", annotation.name());
        assertEquals("boss-mag-descent", annotation.command());
        assertEquals(annotation.name(), AlgorithmChooserLogic.currentName("BOSS-MAG Descent"));

        // The current name is that of a listed algorithm, and the former name is not.
        assertTrue(has(all(), annotation.name()));
        assertFalse(has(all(), "BOSS-MAG Descent"));

        // Any other name, and no name, come back as given.
        assertEquals("BOSS-MD", AlgorithmChooserLogic.currentName("BOSS-MD"));
        assertEquals("PC", AlgorithmChooserLogic.currentName("PC"));
        assertNull(AlgorithmChooserLogic.currentName(null));
    }
}
