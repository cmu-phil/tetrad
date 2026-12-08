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
package edu.cmu.tetrad.test;

import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.DataTransforms;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphNode;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.graph.RandomGraph;
import edu.cmu.tetrad.search.Bfci;
import edu.cmu.tetrad.search.BossMagDescent;
import edu.cmu.tetrad.search.Fci;
import edu.cmu.tetrad.search.Fcit;
import edu.cmu.tetrad.search.FcitSlKeepKnowledgeOrientations;
import edu.cmu.tetrad.search.FcitZmKeepKnowledgeOrientations;
import edu.cmu.tetrad.search.Gfci;
import edu.cmu.tetrad.search.GraspFci;
import edu.cmu.tetrad.search.Rfci;
import edu.cmu.tetrad.search.SpFci;
import edu.cmu.tetrad.search.score.SemBicScore;
import edu.cmu.tetrad.search.test.IndTestFisherZ;
import edu.cmu.tetrad.sem.SemIm;
import edu.cmu.tetrad.sem.SemPm;
import edu.cmu.tetrad.util.RandomUtil;
import org.junit.Test;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * An edge the background knowledge requires is in the result of every latent-variable search that takes knowledge,
 * also when the data say the two variables are independent given some set.
 * <p>
 * Before, the searches that start from a score search and then remove edges by test (GFCI, GRaSP-FCI, SP-FCI and
 * BFCI, which share the *-FCI removal step, and FCIT-ZM and FCIT-SL) put the required edge in the starting graph and
 * then removed it like any other edge. On the chain X1 --> X2 --> X3 with X1 --> X3 required, the edge was missing
 * from all six.
 *
 * @author Claude
 */
public class TestRequiredEdgesKeptInPagSearches {

    private interface Search {
        Graph run(DataSet data, Knowledge knowledge) throws Exception;
    }

    private static Map<String, Search> searches() {
        Map<String, Search> searches = new LinkedHashMap<>();

        searches.put("FCI", (data, knowledge) -> {
            Fci search = new Fci(new IndTestFisherZ(data, 0.05));
            search.setKnowledge(knowledge);
            return search.search();
        });
        searches.put("RFCI", (data, knowledge) -> {
            Rfci search = new Rfci(new IndTestFisherZ(data, 0.05));
            search.setKnowledge(knowledge);
            return search.search();
        });
        searches.put("GFCI", (data, knowledge) -> {
            Gfci search = new Gfci(new IndTestFisherZ(data, 0.05), new SemBicScore(data, true));
            search.setKnowledge(knowledge);
            return search.search();
        });
        searches.put("GRaSP-FCI", (data, knowledge) -> {
            GraspFci search = new GraspFci(new IndTestFisherZ(data, 0.05), new SemBicScore(data, true));
            search.setKnowledge(knowledge);
            return search.search();
        });
        searches.put("SP-FCI", (data, knowledge) -> {
            SpFci search = new SpFci(new IndTestFisherZ(data, 0.05), new SemBicScore(data, true));
            search.setKnowledge(knowledge);
            return search.search();
        });
        searches.put("BFCI", (data, knowledge) -> {
            Bfci search = new Bfci(new IndTestFisherZ(data, 0.05), new SemBicScore(data, true));
            search.setKnowledge(knowledge);
            return search.search();
        });
        // The algorithm wrappers run *-FCI with the I-map gate (option 1) by default, and offer the score step
        // (option 2); the search class's own default is neither (option 3), which is the BFCI entry above.
        searches.put("BFCI, I-map gate", (data, knowledge) -> {
            SemBicScore score = new SemBicScore(data, true);
            Bfci search = new Bfci(new IndTestFisherZ(data, 0.05), score);
            search.setKnowledge(knowledge);
            search.setCorrectnessOption(1, score, 0.01, true);
            return search.search();
        });
        searches.put("BFCI, score step", (data, knowledge) -> {
            SemBicScore score = new SemBicScore(data, true);
            Bfci search = new Bfci(new IndTestFisherZ(data, 0.05), score);
            search.setKnowledge(knowledge);
            search.setCorrectnessOption(2, score, 0.01, true);
            return search.search();
        });
        searches.put("FCIT", (data, knowledge) -> {
            Fcit search = new Fcit(new IndTestFisherZ(data, 0.05), new SemBicScore(data, true));
            search.setKnowledge(knowledge);
            return search.search();
        });
        searches.put("FCIT-ZM", (data, knowledge) -> {
            FcitZmKeepKnowledgeOrientations search = new FcitZmKeepKnowledgeOrientations(
                    new IndTestFisherZ(data, 0.05), new SemBicScore(data, true));
            search.setKnowledge(knowledge);
            return search.search();
        });
        searches.put("FCIT-SL", (data, knowledge) -> {
            FcitSlKeepKnowledgeOrientations search = new FcitSlKeepKnowledgeOrientations(
                    new IndTestFisherZ(data, 0.05), new SemBicScore(data, true));
            search.setKnowledge(knowledge);
            return search.search();
        });
        // BOSS-MAG Descent deletes edges from a BOSS start by score. As the wrapper runs it by default, on the
        // imset MAG score; and on the exact Gaussian MAG score with changes of one mark allowed as moves.
        searches.put("BOSS-MAG Descent", (data, knowledge) -> {
            BossMagDescent search = new BossMagDescent(new SemBicScore(data, true));
            search.setKnowledge(knowledge);
            return search.search();
        });
        searches.put("BOSS-MAG Descent, exact score, mark changes", (data, knowledge) -> {
            BossMagDescent search = new BossMagDescent(data);
            search.setMarkChangeMargin(0.0);
            search.setKnowledge(knowledge);
            return search.search();
        });

        return searches;
    }

    /**
     * Runs a search with its console output discarded.
     */
    private static Graph quietly(Search search, DataSet data, Knowledge knowledge) throws Exception {
        PrintStream out = System.out;
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));

        try {
            return search.run(data, knowledge);
        } finally {
            System.setOut(out);
        }
    }

    /**
     * The reported case. X1 and X3 are independent given X2, and X1 --> X3 is required: the result has X1 --> X3.
     */
    @Test
    public void testRequiredEdgeAgainstTheDataIsKept() throws Exception {
        List<String> failures = new ArrayList<>();

        for (Map.Entry<String, Search> entry : searches().entrySet()) {
            RandomUtil.getInstance().setSeed(42);

            Node x1 = new GraphNode("X1"), x2 = new GraphNode("X2"), x3 = new GraphNode("X3");
            Graph truth = new EdgeListGraph(List.of(x1, x2, x3));
            truth.addDirectedEdge(x1, x2);
            truth.addDirectedEdge(x2, x3);
            DataSet data = new SemIm(new SemPm(truth)).simulateData(1000, false);

            // Guard: the case is only a test if the data do reject the required edge.
            assertTrue("X1 and X3 should test independent given X2 in this sample",
                    new IndTestFisherZ(data, 0.05).checkIndependence(data.getVariable("X1"),
                            data.getVariable("X3"), Collections.singleton(data.getVariable("X2"))).isIndependent());

            Knowledge knowledge = new Knowledge();
            knowledge.setRequired("X1", "X3");

            Graph graph = quietly(entry.getValue(), data, knowledge);
            Node a = graph.getNode("X1"), b = graph.getNode("X3");
            assertNotNull(a);
            assertNotNull(b);
            Edge edge = graph.getEdge(a, b);

            if (edge == null) {
                failures.add(entry.getKey() + ": X1 --> X3 is missing");
            } else if (!(edge.getProximalEndpoint(a) == Endpoint.TAIL && edge.getProximalEndpoint(b) == Endpoint.ARROW)) {
                failures.add(entry.getKey() + ": X1 --> X3 came back as " + edge);
            }
        }

        assertEquals("Required edge not honored: " + failures, 0, failures.size());
    }

    /**
     * Random models with latent variables and two required edges between measured variables picked at random, so
     * that most of them go against the data: every required pair is adjacent in every result.
     * <p>
     * Only the adjacency is asserted. The *-FCI searches, FCIT-ZM and FCIT-SL return the graph without its knowledge
     * marks when the marks would make it an illegal PAG, by design, so a required edge can come back as a circle
     * edge there.
     */
    @Test
    public void testRequiredEdgesAdjacentOnRandomModels() throws Exception {
        List<String> failures = new ArrayList<>();
        int checked = 0;

        for (int rep = 0; rep < 12; rep++) {
            RandomUtil.getInstance().setSeed(1000L + rep);
            Graph truth = RandomGraph.randomGraph(8, 2, 10, 100, 100, 100, false);
            DataSet data = DataTransforms.restrictToMeasured(new SemIm(new SemPm(truth)).simulateData(500, false));

            List<String> names = new ArrayList<>(data.getVariableNames());
            Random random = new Random(77L + rep);
            Collections.shuffle(names, random);

            // Required edges run forward in a random order of the variables, so they cannot form a cycle.
            Knowledge knowledge = new Knowledge();
            List<String[]> required = new ArrayList<>();

            while (required.size() < 2) {
                int i = random.nextInt(names.size()), j = random.nextInt(names.size());
                if (i >= j || knowledge.isRequired(names.get(i), names.get(j))) continue;
                knowledge.setRequired(names.get(i), names.get(j));
                required.add(new String[]{names.get(i), names.get(j)});
            }

            for (Map.Entry<String, Search> entry : searches().entrySet()) {
                Graph graph = quietly(entry.getValue(), data, knowledge);

                for (String[] pair : required) {
                    checked++;

                    if (!graph.isAdjacentTo(graph.getNode(pair[0]), graph.getNode(pair[1]))) {
                        failures.add(entry.getKey() + ", model " + rep + ": " + pair[0] + " --> " + pair[1]);
                    }
                }
            }
        }

        assertEquals("Required edges missing (" + failures.size() + " of " + checked + "): " + failures,
                0, failures.size());
    }
}
