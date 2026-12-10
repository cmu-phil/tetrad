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

package edu.cmu.tetrad.test;

import edu.cmu.tetrad.algcomparison.statistic.*;
import edu.cmu.tetrad.algcomparison.statistic.utils.StatisticRenames;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Checks the naming of the statistics that speak to PAGs and MAGs.
 *
 * <p>The names follow one pattern, Subject-Property-Measure in plain words, and every statistic can be found in the
 * Stats List chooser by searching for "PAG" or "MAG", because the chooser's filter looks at the abbreviation and the
 * description. Statistics that compute the same number share an abbreviation, and the test confirms on random graphs
 * that they do compute the same number. Every abbreviation retired by the renaming still resolves to a current one.
 */
public class TestPagMagStatisticNames {

    /**
     * The statistics covered by the naming scheme.
     */
    private static List<Statistic> statistics() {
        return List.of(
            new AncestorF1(),
            new AncestorPrecision(),
            new AncestorRecall(),
            new AncestralPrecision(),
            new AncestralRecall(),
            new BidirectedEst(),
            new BidirectedFP(),
            new BidirectedLatentExistsLatentCommonCause(),
            new BidirectedLatentPrecision(),
            new BidirectedPrecision(),
            new BidirectedRecall(),
            new BidirectedTP(),
            new BidirectedTrue(),
            new CirclePrecision(),
            new CircleRecall(),
            new CommonAncestorFalseNegativeBidirected(),
            new CommonAncestorFalsePositiveBidirected(),
            new CommonAncestorTruePositiveBidirected(),
            new CommonMeasuredAncestorRecallBidirected(),
            new F1Circle(),
            new ImpliesLegalMag(),
            new LatentCommonAncestorFalseNegativeBidirected(),
            new LatentCommonAncestorFalsePositiveBidirected(),
            new LatentCommonAncestorRecallBidirected(),
            new LatentCommonAncestorTruePositiveBidirected(),
            new LegalCpdag(),
            new LegalPag(),
            new MagCgScore(),
            new MagDgScore(),
            new MagSemScore(),
            new Maximal(),
            new MaximalityCondition(),
            new NoAlmostCyclicPathsCondition(),
            new NoCyclicPathsCondition(),
            new NumBidirectedBothNonancestorAncestor(),
            new NumBidirectedEdgesEst(),
            new NumBidirectedEdgesTrue(),
            new NumColoredDD(),
            new NumColoredNL(),
            new NumColoredPD(),
            new NumColoredPL(),
            new NumCommonMeasuredAncestorBidirected(),
            new NumCompatibleDefiniteDirectedEdgeAncestors(),
            new NumCompatibleDirectedEdgeConfounded(),
            new NumCompatibleDirectedEdgeNonAncestors(),
            new NumCompatibleEdges(),
            new NumCompatiblePotentiallyDirectedEdgeAncestors(),
            new NumCompatiblePotentiallyDirectedEdgeNonAncestors(),
            new NumCompatibleVisibleNonancestors(),
            new NumCorrectBidirected(),
            new NumCorrectDDAncestors(),
            new NumCorrectPDAncestors(),
            new NumCorrectVisibleEdges(),
            new NumCoveringAdjacenciesInPag(),
            new NumDirectedEdgeAncestors(),
            new NumDirectedEdgeBnaMeasuredCounfounded(),
            new NumDirectedEdgeNoMeasureAncestors(),
            new NumDirectedEdgeNotAncNotRev(),
            new NumDirectedEdgeReversed(),
            new NumDirectedEdges(),
            new NumDirectedShouldBePartiallyDirected(),
            new NumGenuineAdjacenciesInPag(),
            new NumIncorrectDDAncestors(),
            new NumIncorrectPDAncestors(),
            new NumIncorrectVisibleAncestors(),
            new NumLatentCommonAncestorBidirected(),
            new NumNondirectedEdges(),
            new NumPartiallyOrientedEdges(),
            new NumUndirectedEdges(),
            new NumVisibleEdgeTrue(),
            new NumVisibleEdges(),
            new PagAdjacencyPrecision(),
            new PagAdjacencyRecall(),
            new PercentBidirectedEdges(),
            new TrueDagFalseNegativesArrows(),
            new TrueDagFalseNegativesTails(),
            new TrueDagFalsePositiveArrow(),
            new TrueDagFalsePositiveTails(),
            new TrueDagPrecisionArrow(),
            new TrueDagPrecisionTails(),
            new TrueDagRecallArrows(),
            new TrueDagRecallTails(),
            new TrueDagTruePositiveArrow(),
            new TrueDagTruePositiveDirectedPathNonancestor(),
            new TrueDagTruePositiveTails()
        );
    }

    /**
     * The groups of statistics that compute the same number and so carry the same abbreviation.
     */
    private static List<Set<String>> duplicateGroups() {
        return List.of(
                Set.of("BidirectedEst", "NumBidirectedEdgesEst"),
                Set.of("NumVisibleEdges", "NumColoredNL"),
                Set.of("LatentCommonAncestorTruePositiveBidirected", "LatentCommonAncestorRecallBidirected"),
                Set.of("NumCommonMeasuredAncestorBidirected", "CommonMeasuredAncestorRecallBidirected"),
                Set.of("NumCorrectDDAncestors", "NumCompatibleDefiniteDirectedEdgeAncestors"),
                Set.of("NumCorrectPDAncestors", "NumCompatiblePotentiallyDirectedEdgeAncestors")
        );
    }

    @Test
    public void namesFollowThePatternAndAreSearchable() {
        for (Statistic statistic : statistics()) {
            String name = statistic.getClass().getSimpleName();
            String abbreviation = statistic.getAbbreviation();
            String description = statistic.getDescription();

            assertTrue(name + ": abbreviation should be words joined by hyphens, was " + abbreviation,
                    abbreviation.matches("[A-Za-z0-9]+(-[A-Za-z0-9]+)+"));
            assertFalse(name + ": description is blank", description == null || description.isBlank());

            String searchable = abbreviation + " " + description;
            // The legal-CPDAG check is renamed alongside the legal-PAG check; it is found under "CPDAG".
            assertTrue(name + ": none of PAG, MAG, CPDAG appears in \"" + searchable + "\"",
                    searchable.contains("PAG") || searchable.contains("MAG") || searchable.contains("CPDAG"));
        }
    }

    @Test
    public void onlyDuplicatesShareAnAbbreviation() {
        Map<String, Set<String>> classesByAbbreviation = new HashMap<>();
        Map<String, Set<String>> descriptionsByAbbreviation = new HashMap<>();

        for (Statistic statistic : statistics()) {
            classesByAbbreviation.computeIfAbsent(statistic.getAbbreviation(), k -> new HashSet<>())
                    .add(statistic.getClass().getSimpleName());
            descriptionsByAbbreviation.computeIfAbsent(statistic.getAbbreviation(), k -> new HashSet<>())
                    .add(statistic.getDescription());
        }

        Set<Set<String>> allowed = new HashSet<>(duplicateGroups());

        for (Map.Entry<String, Set<String>> entry : classesByAbbreviation.entrySet()) {
            if (entry.getValue().size() > 1) {
                assertTrue("Unexpected shared abbreviation " + entry.getKey() + ": " + entry.getValue(),
                        allowed.contains(entry.getValue()));
                assertEquals("Duplicates should share a description: " + entry.getKey(), 1,
                        descriptionsByAbbreviation.get(entry.getKey()).size());
            }
        }
    }

    @Test
    public void retiredAbbreviationsResolveToCurrentOnes() {
        Set<String> current = new HashSet<>();

        for (Statistic statistic : statistics()) {
            current.add(statistic.getAbbreviation());
        }

        for (Map.Entry<String, String> renamed : StatisticRenames.RENAMED.entrySet()) {
            assertTrue(renamed.getKey() + " maps to " + renamed.getValue() + ", which is not a current abbreviation",
                    current.contains(renamed.getValue()));
            assertFalse("Retired abbreviation is still in use: " + renamed.getKey(),
                    current.contains(renamed.getKey()));
        }

        assertEquals("Bidir-LatentParent-N", StatisticRenames.current("<-> Correct"));
        assertEquals("Bidir-LatentTrek-N", StatisticRenames.current("#X<->Y,X<~~L~~>Y"));
        assertEquals("AP", StatisticRenames.current("AP"));
    }

    /**
     * Statistics sharing an abbreviation give the same value on estimated graphs that are wrong in many ways.
     */
    @Test
    public void duplicatesComputeTheSameNumber() {
        RandomUtil.getInstance().setSeed(20261210L);
        Random random = new Random(20261210L);
        Parameters parameters = new Parameters();

        Map<String, Statistic> byClass = new HashMap<>();

        for (Statistic statistic : statistics()) {
            byClass.put(statistic.getClass().getSimpleName(), statistic);
        }

        for (int i = 0; i < 40; i++) {
            Graph dag = RandomGraph.randomGraph(10, 3, 18, 100, 100, 100, false);
            Graph pag = GraphTransforms.dagToPag(dag, true);
            Graph est = perturb(pag, random);

            for (Set<String> group : duplicateGroups()) {
                Double first = null;

                for (String name : group) {
                    double value = byClass.get(name).getValue(dag, pag, new EdgeListGraph(est), null, parameters);

                    if (first == null) {
                        first = value;
                    } else {
                        assertEquals(group + " disagree on\n" + est, first, value, 0.0);
                    }
                }
            }
        }
    }

    /**
     * Returns a copy of the given PAG with about a third of its edges removed or given random endpoints, and a few
     * edges added.
     */
    private static Graph perturb(Graph pag, Random random) {
        Graph graph = new EdgeListGraph(pag);
        Endpoint[] endpoints = {Endpoint.ARROW, Endpoint.TAIL, Endpoint.CIRCLE};

        for (Edge edge : new ArrayList<>(graph.getEdges())) {
            if (random.nextDouble() < 0.35) {
                graph.removeEdge(edge);

                if (random.nextDouble() < 0.85) {
                    Endpoint e1 = endpoints[random.nextInt(3)];
                    Endpoint e2 = endpoints[random.nextInt(3)];

                    if (e1 == Endpoint.TAIL && e2 == Endpoint.TAIL) {
                        e2 = Endpoint.ARROW;
                    }

                    graph.addEdge(new Edge(edge.getNode1(), edge.getNode2(), e1, e2));
                }
            }
        }

        List<Node> nodes = graph.getNodes();

        for (int k = 0; k < 4; k++) {
            Node x = nodes.get(random.nextInt(nodes.size()));
            Node y = nodes.get(random.nextInt(nodes.size()));

            if (x != y && !graph.isAdjacentTo(x, y)) {
                graph.addEdge(new Edge(x, y, Endpoint.ARROW, Endpoint.ARROW));
            }
        }

        return graph;
    }
}
