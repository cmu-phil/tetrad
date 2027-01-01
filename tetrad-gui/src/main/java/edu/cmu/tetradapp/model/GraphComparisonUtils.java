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

package edu.cmu.tetradapp.model;

import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.Edges;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphTransforms;
import edu.cmu.tetrad.search.utils.PagLegalityCheck;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.TetradLogger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/**
 * Shared logic for the graph-graph comparison session models (TabularComparison, Misclassifications,
 * EdgewiseComparisonModel) when they are given an arbitrary number of graph sources. One of the sources is the
 * reference (true) graph; the rest are targets, each compared against it. The reference is chosen by the
 * "referenceGraphName" parameter (set by the params editor), falling back to a Simulation box if one is attached,
 * and the targets are ordered by the "targetGraphNames" parameter, falling back to name order. Session parents
 * arrive from a HashSet, so every fallback here must be deterministic.
 *
 * @author josephramsey
 */
public final class GraphComparisonUtils {

    /**
     * The value of the "graphComparisonType" parameter for comparing to the true graph as given.
     */
    public static final String TRUTH = "Truth";

    /**
     * The value of the "graphComparisonType" parameter for comparing to the CPDAG of the true graph.
     */
    public static final String CPDAG = "CPDAG";

    /**
     * The value of the "graphComparisonType" parameter for comparing to the PAG of the true graph.
     */
    public static final String PAG = "PAG";

    /**
     * The longest the legal PAG check may run, in seconds, before the graph is counted as not a PAG. The same limit
     * as Paths.isLegalPag().
     */
    private static final int LEGAL_PAG_TIMEOUT_SECONDS = 20;

    /**
     * No constructor for utility class.
     */
    private GraphComparisonUtils() {
    }

    /**
     * Returns the given graph sources sorted by name, for a deterministic default order.
     *
     * @param models the graph sources.
     * @return a new list, sorted by name.
     */
    public static List<GraphSource> sortByName(GraphSource[] models) {
        List<GraphSource> sources = new ArrayList<>(Arrays.asList(models));
        sources.sort(Comparator.comparing(GraphSource::getName));
        return sources;
    }

    /**
     * Picks the reference (true) graph source from the given sources. Preference order: the source named by the
     * "referenceGraphName" parameter; else a source whose name starts with "Simulation"; else the first source.
     * The chosen name is written back to the "referenceGraphName" parameter so that editors reading the parameter
     * see the name actually used.
     *
     * @param sources the graph sources, nonempty.
     * @param params  the parameters.
     * @return the chosen reference source.
     */
    public static GraphSource resolveReference(List<GraphSource> sources, Parameters params) {
        String referenceName = params.getString("referenceGraphName", null);

        if (referenceName != null) {
            for (GraphSource source : sources) {
                if (referenceName.equals(source.getName())) {
                    return source;
                }
            }
        }

        for (GraphSource source : sources) {
            if (source.getName() != null && source.getName().startsWith("Simulation")) {
                TetradLogger.getInstance().log("Reference graph name '" + referenceName
                                               + "' did not match an input; using " + source.getName() + ".");
                params.set("referenceGraphName", source.getName());
                return source;
            }
        }

        GraphSource source = sources.getFirst();
        TetradLogger.getInstance().log("Reference graph name '" + referenceName
                                       + "' did not match an input; using " + source.getName() + ".");
        params.set("referenceGraphName", source.getName());
        return source;
    }

    /**
     * Returns the non-reference sources in display order: the order given by the "targetGraphNames" parameter where
     * available, with any sources not mentioned there following in name order. The first target's name is written
     * back to the "targetGraphName" parameter for compatibility with the single-target code paths.
     *
     * @param sources   the graph sources, sorted by name.
     * @param reference the reference source, one of the sources.
     * @param params    the parameters.
     * @return the targets, in display order; may be empty.
     */
    public static List<GraphSource> orderTargets(List<GraphSource> sources, GraphSource reference, Parameters params) {
        List<GraphSource> targets = new ArrayList<>();

        for (GraphSource source : sources) {
            if (source != reference) {
                targets.add(source);
            }
        }

        if (params.getNumValues("targetGraphNames") > 0) {
            Object[] values = params.getValues("targetGraphNames");
            List<String> order = new ArrayList<>();

            for (Object value : values) {
                if (value != null) {
                    order.add(value.toString());
                }
            }

            targets.sort(Comparator.comparingInt(source -> {
                int index = order.indexOf(source.getName());
                return index == -1 ? Integer.MAX_VALUE : index;
            }));
        }

        if (!targets.isEmpty()) {
            params.set("targetGraphName", targets.getFirst().getName());
        }

        return targets;
    }

    /**
     * First stage of choosing the "graphComparisonType" for a set of target graphs: a single pass over the edges of
     * each, with no legality check, so it is safe to call on the event dispatch thread however large the graphs.
     * <p>
     * Each target graph votes for the type of graph it should be compared to, and the choice is the vote if the
     * votes are unanimous and "Truth" if they are not. What the edges settle by themselves:
     * <ul>
     * <li>A graph with a circle endpoint (o-o or o-&gt;) votes "PAG". No DAG or CPDAG has one.</li>
     * <li>Otherwise, a graph with an undirected edge (---) votes "CPDAG". No DAG has one, nor has a PAG without
     * selection bias.</li>
     * <li>A graph with no edges does not vote; it is the same graph under all three descriptions.</li>
     * <li>A graph with an edge of some other kind than --&gt;, &lt;-&gt;, ---, o-o, or o-&gt; votes "Truth".</li>
     * </ul>
     * These votes do not require the graph to be a legal PAG or CPDAG. A search run on a finite sample often returns
     * a graph that is not quite one (FCI with a discriminating path gone wrong, PC with a collider conflict), and
     * that graph should still be compared to the PAG or CPDAG of the true graph, not to the true graph itself.
     * <p>
     * A graph whose edges are all --&gt; or &lt;-&gt; is not settled this way and is added to <code>unsettled</code>,
     * for {@link #comparisonTypeFromChecks(String, List)}.
     *
     * @param targets   the target graphs.
     * @param unsettled a list to which the target graphs not settled by their endpoint marks are added.
     * @return the unanimous vote of the graphs that voted ("PAG" or "CPDAG"), "Truth" if they disagreed, or null if
     * none voted.
     */
    public static String comparisonTypeFromMarks(List<Graph> targets, List<Graph> unsettled) {
        String type = null;

        for (Graph target : targets) {
            switch (marks(target)) {
                case CIRCLES -> type = combine(type, PAG);
                case UNDIRECTED -> type = combine(type, CPDAG);
                case OTHER -> type = combine(type, TRUTH);
                case DIRECTED_ONLY, BIDIRECTED -> unsettled.add(target);
                case NO_EDGES -> {
                }
            }
        }

        return type;
    }

    /**
     * Second stage of choosing the "graphComparisonType": settles the graphs that
     * {@link #comparisonTypeFromMarks(List, List)} left unsettled. This is the stage that can take a while for large
     * graphs, so it should be run off the event dispatch thread, in a process the user can stop; it throws
     * InterruptedException when its thread is interrupted.
     * <ul>
     * <li>A graph whose edges are all directed votes "CPDAG" if it is a DAG that equals its own CPDAG, and "Truth"
     * otherwise. For a graph with only directed edges this is exactly the condition for being a legal CPDAG: such a
     * CPDAG is the CPDAG of some DAG with the same adjacencies in which every directed edge of the CPDAG appears, and
     * that DAG can only be the graph itself. It is checked this way, and not by Paths.isLegalCpdag(), because the
     * latter rebuilds a DAG by d-separation and cannot be interrupted. Such a graph is not checked for being a PAG,
     * since it cannot be one. If it has a directed cycle it is not. If it has none, some node X with no parents has a
     * child, and for the child Y of X that is first in a causal order, X &lt;-&gt; Y in place of X --&gt; Y gives a
     * Markov equivalent MAG (Zhang and Spirtes 2005, Lemma 1), so a PAG would have a circle at X.</li>
     * <li>A graph with a bidirected edge and no circle or undirected edge votes "PAG" if it is a legal PAG, by
     * PagLegalityCheck.isLegalPagQuiet(), and "Truth" otherwise, including when that check times out. Such a legal
     * PAG is rare but possible; four nodes in a cycle of bidirected edges is one.</li>
     * </ul>
     * A check whose outcome could not change the choice is skipped.
     *
     * @param type      the choice so far, as returned by comparisonTypeFromMarks.
     * @param unsettled the graphs left unsettled by comparisonTypeFromMarks.
     * @return "PAG" or "CPDAG" if that is the unanimous vote, "Truth" if the votes disagree, or null if there were
     * no votes.
     * @throws InterruptedException if the thread is interrupted while checking.
     */
    public static String comparisonTypeFromChecks(String type, List<Graph> unsettled) throws InterruptedException {
        for (Graph target : unsettled) {
            if (TRUTH.equals(type)) {
                return TRUTH;
            }

            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }

            if (marks(target) == Marks.DIRECTED_ONLY) {

                // Can vote "CPDAG" or "Truth", so nothing to check if the vote so far is "PAG".
                boolean cpdag = !PAG.equals(type) && target.paths().isLegalDag()
                                && GraphTransforms.dagToCpdag(target).equals(target);
                type = combine(type, cpdag ? CPDAG : TRUTH);
            } else {

                // Can vote "PAG" or "Truth", so nothing to check if the vote so far is "CPDAG".
                type = combine(type, !CPDAG.equals(type) && isLegalPag(target) ? PAG : TRUTH);
            }
        }

        return type;
    }

    /**
     * The legal PAG check, with its timeout or failure counted as "not a legal PAG" and an interruption of this
     * thread turned back into an InterruptedException.
     */
    private static boolean isLegalPag(Graph graph) throws InterruptedException {
        try {
            return PagLegalityCheck.isLegalPagQuiet(graph, new HashSet<>(), LEGAL_PAG_TIMEOUT_SECONDS);
        } catch (RuntimeException e) {
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }

            return false;
        }
    }

    /**
     * Combines the vote so far with another graph's vote: unanimous votes stand, and a disagreement is "Truth".
     */
    private static String combine(String type, String vote) {
        return type == null || type.equals(vote) ? vote : TRUTH;
    }

    /**
     * Classifies a graph by the kinds of edges in it, in one pass over the edges.
     */
    private static Marks marks(Graph graph) {
        boolean undirected = false;
        boolean other = false;
        boolean bidirected = false;
        boolean any = false;

        for (Edge edge : graph.getEdges()) {
            any = true;

            if (edge.getEndpoint1() == Endpoint.CIRCLE || edge.getEndpoint2() == Endpoint.CIRCLE) {
                return Marks.CIRCLES;
            } else if (Edges.isUndirectedEdge(edge)) {
                undirected = true;
            } else if (Edges.isBidirectedEdge(edge)) {
                bidirected = true;
            } else if (!Edges.isDirectedEdge(edge)) {
                other = true;
            }
        }

        if (!any) return Marks.NO_EDGES;
        if (undirected) return Marks.UNDIRECTED;
        if (other) return Marks.OTHER;
        return bidirected ? Marks.BIDIRECTED : Marks.DIRECTED_ONLY;
    }

    /**
     * The kinds of edges in a graph, so far as they bear on the choice of comparison graph: no edges; some circle
     * endpoint; no circle endpoint but some undirected edge; neither of those but some edge that is not directed or
     * bidirected; directed and bidirected edges only, with at least one bidirected; directed edges only.
     */
    private enum Marks {
        NO_EDGES, CIRCLES, UNDIRECTED, OTHER, BIDIRECTED, DIRECTED_ONLY
    }
}
