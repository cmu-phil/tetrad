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

package edu.cmu.tetrad.search;

import edu.cmu.tetrad.algcomparison.statistic.*;
import edu.cmu.tetrad.data.GeneralAndersonDarlingTest;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.search.harness.GraphoidClosureHarness;
import edu.cmu.tetrad.search.test.*;
import edu.cmu.tetrad.search.utils.GraphoidAxioms;
import edu.cmu.tetrad.search.utils.PerFactEss;
import edu.cmu.tetrad.util.*;
import org.apache.commons.math3.distribution.BinomialDistribution;
import org.apache.commons.math3.distribution.UniformRealDistribution;
import org.apache.commons.math3.util.Pair;
import org.jetbrains.annotations.NotNull;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

/**
 * Checks whether a graph is Markov given a data set. First, a list of m-separation predictions are made for each pair
 * of variables in the graph given the parents of one of the variables. One list (for Markov) is for where the
 * m-separation holds and another list (for dependency checks) where the m-separation does not hold. Then the
 * predictions are tested against the data set using the independence test. For the Markov test, since an independence
 * test yielding p-values should be Uniform under the null hypothesis, these p-values are tested for Uniformity using
 * the Kolmogorov-Smirnov test. Also, a fraction of dependent judgments isd  returned, which should equal the alpha
 * level of the independence test if the test is Uniform under the null hypothesis. For the Faithfulness test, the
 * p-values are tested for Uniformity using the Kolmogorov-Smirnov test; these should be dependent. Also, a fraction of
 * dependent judgments is returned.
 * <p>
 * Knowledge may be supplied to the Markov check. This knowledge is used to specify independence and conditioning
 * ranges. For facts of the form X _||_ Y | Z, X and Y should be in the last tier of the knowledge, and Z should be in
 * previous tiers. Additional forbidden or required edges are not allowed.
 *
 * @author josephramsey
 * @version $Id: $Id
 */
public class MarkovCheck implements EffectiveSampleSizeSettable {
    /**
     * The graph.
     */
    private Graph graph;
    /**
     * The number of implied facts whose independence test threw an exception during the last result generation
     * (each such fact is skipped, so it appears in no table). Written from the parallel per-fact tasks.
     */
    private final java.util.concurrent.atomic.AtomicInteger testFailureCount =
            new java.util.concurrent.atomic.AtomicInteger();
    /**
     * The message of the first such exception, as an example for user-facing reporting. Null if none.
     */
    private final java.util.concurrent.atomic.AtomicReference<String> testFailureExample =
            new java.util.concurrent.atomic.AtomicReference<>();
    /**
     * The results of the Markov check for the independent case.
     */
    private final List<IndependenceResult> resultsIndep = new ArrayList<>();
    /**
     * The results of the Markov check for the dependent case.
     */
    private final List<IndependenceResult> resultsDep = new ArrayList<>();
    /**
     * True, just in case the given graph is a CPDAG (completed partially directed acyclic graph).
     */
    private final boolean isPdag;
    /**
     * List of observers to be notified when changes are made to the model.
     */
    private final List<ModelObserver> observers = new ArrayList<>();
    private CachingIndependenceTest cachedQueries = null;
//    =
//            new CachingIndependenceTest(CachedIndependenceQueries.ErrorPolicy.TREAT_AS_INDEPENDENT);
    /**
     * The Anderson-Darling p-value for the independent case.
     */
    private double fisherCombinedPIndep = Double.NaN;
    /**
     * The Anderson-Darling p-value for the dependent case.
     */
    private double fisherCombinedPDep = Double.NaN;
    /**
     * The independence test.
     */
    private IndependenceTest independenceTest;
    /**
     * The type of conditioning sets to use in the Markov check.
     */
    private ConditioningSetType setType = ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY;
    /**
     * True if the checks should be parallelized. (Not always a good idea.)
     */
    private boolean parallelized = false;
    /**
     * True if each implied fact should be tested at its own block-based effective sample size
     * (see {@link PerFactEss}). When enabled, fact evaluation is forced sequential, since the
     * effective sample size is set on the shared test per fact.
     */
    private boolean perFactEss = false;
    /**
     * Row-to-block assignment for per-fact effective sample sizes; may be set directly or
     * derived lazily from {@link #essBlockColumns}.
     */
    private int[] essBlockIds = null;
    /**
     * Column names whose distinct joint values define the blocks for per-fact effective sample
     * sizes.
     */
    private java.util.List<String> essBlockColumns = null;
    /**
     * Cache of per-fact effective sample sizes (same fact always maps to the same value).
     */
    private final transient java.util.Map<IndependenceFact, Integer> essCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * The fraction of dependent judgments for the independent case.
     */
    private double fractionDependentIndep = Double.NaN;
    /**
     * The fraction of dependent judgments for the dependent case.
     */
    private double fractionDependentDep = Double.NaN;
    /**
     * The Kolmogorov-Smirnov p-value for the independent case.
     */
    private double ksPValueIndep = Double.NaN;
    /**
     * The Kolmogorov-Smirnov p-value for the dependent case.
     */
    private double ksPValueDep = Double.NaN;
    /**
     * The Anderson-Darling A^2 statistic for the independent case.
     */
    private double aSquaredIndep = Double.NaN;
    /**
     * The Anderson-Darling A^2 statistic for the dependent case.
     */
    private double aSquaredDep = Double.NaN;
    /**
     * The Anderson-Darling A^2* statistic for the independent case.
     */
    private double aSquaredStarIndep = Double.NaN;
    /**
     * The Anderson-Darling A^2* statistic for the dependent case.
     */
    private double aSquaredStarDep = Double.NaN;
    /**
     * The Anderson-Darling p-value for the independent case.
     */
    private double andersonDarlingPIndep = Double.NaN;
    /**
     * The Anderson-Darling p-value for the dependent case.
     */
    private double andersonDarlingPDep = Double.NaN;
    /**
     * The Binomial p-value for the independent case.
     */
    private double binomialPIndep = Double.NaN;
    /**
     * The Binomial p-value for the dependent case.
     */
    private double binomialPDep = Double.NaN;
    /**
     * The percentage of all samples to use when resampling for each conditional independence test.
     */
    private double fractionResample = 1.0;
    /**
     * True while the test holds a subsample of the rows that this check gave it; see applyRows.
     */
    private boolean testHoldsSubsample = false;
    /**
     * The number of tests for the independent case.
     */
    private int numTestsIndep = 0;
    /**
     * The number of tests for the dependent case.
     */
    private int numTestsDep = 0;
    /**
     * A knowledge object to specify independence and conditioning ranges. Empty by default.
     */
    private Knowledge knowledge = new Knowledge();
    /**
     * For X _||_ Y | Z, X and Y must come from this set if knowledge is used.
     */
    private List<Node> independenceNodes;
    /**
     * For X _||_ Y | Z, the nodes in Z must come from this set if knowledge is used.
     */
    private List<Node> conditioningNodes;
    /**
     * True if a smallest subset of conditioning nodes should be found.
     */
    private boolean findSmallestSubset = false;
    /**
     * The maximum length of paths to consider, for relevant methods.
     */
    private int maxLength = -1;
    /**
     * Whether verbose output should be printed.
     */
    private boolean verbose = false;

    /**
     * The most recent list of all independence facts used by the generate results method.
     */
    private Set<IndependenceFact> allIndependenceFacts = null;

    /**
     * Constructor. Takes a graph and an independence test over the variables of the graph.
     *
     * @param graph            The graph.
     * @param independenceTest The test over the variables of the graph.
     * @param setType          The type of conditioning sets to use in the Markov check.
     */
    public MarkovCheck(Graph graph, IndependenceTest independenceTest, ConditioningSetType setType) {
        this.graph = GraphUtils.replaceNodes(graph, independenceTest.getVariables());
        this.isPdag = graph.paths().isLegalPdag();

        setIndependenceTest(independenceTest);

        this.setType = setType;
        this.independenceNodes = new ArrayList<>(independenceTest.getVariables());
        this.conditioningNodes = new ArrayList<>(independenceTest.getVariables());
    }

    /**
     * Computes all implied independence facts for the given graph based on the specified conditioning set type.
     *
     * @param g       the graph for which implied independence facts will be computed
     * @param setType the type of conditioning set to be used for inferring independence facts
     * @return a set of all implied independence facts derived from the graph
     */
    public static Set<IndependenceFact> computeAllImpliedFacts(Graph g, ConditioningSetType setType) {
        Set<IndependenceFact> allImpliedFacts = new HashSet<>();
        for (List<IndependenceFact> facts : computeImpliedFactsByVertex(g, setType).values()) {
            allImpliedFacts.addAll(facts);
        }
        return allImpliedFacts;
    }

    /**
     * Computes the implied independence facts for EVERY vertex of {@code graph} at once,
     * keyed by vertex name. Equivalent, vertex for vertex, to calling
     * {@link #computeImpliedFactsForVertex(Graph, Node, ConditioningSetType)} for each
     * vertex -- the same facts, with the same X/Y name-order normalization -- but for
     * the two ordered-local-Markov conditioning types it computes the whole-graph model
     * ONCE and buckets its facts by endpoint, instead of recomputing the full model per
     * vertex inside {@code getModelForNode}. (Added 2026-9-9. The per-vertex path cost
     * V full-model computations per graph -- measured at 4.7x/13.5x/23.5x the single-model
     * cost at V = 10/20/30 -- and callers that evaluate every candidate graph of a
     * repair search paid it per candidate.) For the other conditioning types, whose
     * per-vertex facts are local and cheap, this simply loops the per-vertex method.
     *
     * <p>Every vertex of the graph gets an entry; vertices with no facts map to an
     * empty list. Each fact appears in the bucket of both of its endpoints, matching
     * the per-vertex method's filter.
     *
     * @param graph   the graph whose implied facts are to be computed
     * @param setType the conditioning set type
     * @return a map from vertex name to that vertex's implied facts; never null
     */
    public static Map<String, List<IndependenceFact>> computeImpliedFactsByVertex(
            Graph graph, ConditioningSetType setType) {
        Map<String, List<IndependenceFact>> out = new LinkedHashMap<>();
        if (graph == null) return out;

        for (Node n : graph.getNodes()) {
            if (n != null && n.getName() != null) out.put(n.getName(), new ArrayList<>());
        }

        if (setType == ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY
                || setType == ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY_SINK_ELIMINATION) {
            Graph mag = prepareMagForVertexFacts(graph, setType);
            if (mag == null) return out;
            Set<IndependenceFact> model =
                    (setType == ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY)
                            ? OrderedLocalMarkovProperty.getModel(mag)
                            : OrderedLocalMarkovPropertySinkElimination.getModel(mag);

            for (IndependenceFact f : model) {
                if (f == null || f.getX() == null || f.getY() == null) continue;
                // Same normalization as getModelForNode: X/Y in name order.
                Node X = f.getX(), Y = f.getY();
                IndependenceFact norm = (X.getName().compareTo(Y.getName()) <= 0)
                        ? new IndependenceFact(X, Y, f.getZ())
                        : new IndependenceFact(Y, X, f.getZ());
                List<IndependenceFact> bx = out.get(X.getName());
                if (bx != null) bx.add(norm);
                List<IndependenceFact> by = out.get(Y.getName());
                if (by != null) by.add(norm);
            }
            return out;
        }

        for (Node x : graph.getNodes()) {
            if (x == null || x.getName() == null) continue;
            out.put(x.getName(), computeImpliedFactsForVertex(graph, x, setType));
        }
        return out;
    }

    /**
     * Computes the implied independence facts for a given vertex within the specified graph
     * based on the provided conditioning set type.
     *
     * @param graph               The graph within which the independence facts are computed.
     *                            Must be a valid representation of a causal graph or related structure.
     * @param x                   The vertex (node) for which independence facts are to be computed.
     * @param conditioningSetType The type of conditioning set to be used when computing the
     *                            facts, which determines the strategy and context (e.g., Local Markov,
     *                            Parents and Neighbors, Markov Blanket, etc.).
     * @return A list of {@code IndependenceFact} objects representing the computed
     * independence facts for the given vertex and configuration. Each fact contains
     * information about the independence relationships implied by the specified conditioning.
     * @throws IllegalArgumentException If the provided {@code conditioningSetType} is not supported.
     * @throws RuntimeException         If a computation is interrupted during recursive blocking.
     */
    public static List<IndependenceFact> computeImpliedFactsForVertex(Graph graph, Node x, ConditioningSetType conditioningSetType) {
        return computeImpliedFactsForVertex(graph, x, conditioningSetType, null);
    }

    /**
     * Precomputes the graph-level transform (the MAG) used by the ordered-local-Markov
     * conditioning types, so that callers evaluating facts for many vertices of the
     * <em>same</em> graph can run the graph-type legality checks and the CPDAG-to-DAG-to-MAG
     * conversion once rather than once per vertex. The preparation logic mirrors the
     * per-vertex path exactly (legal DAG: {@code dagToMag}; legal CPDAG/PDAG:
     * {@code dagFromCpdag} then {@code dagToMag}, which is deterministic — Kahn peeling
     * with name tie-breaks — so the shared MAG is identical to the one each per-vertex
     * call would have built; otherwise {@code zhangMagFromPag}). Returns {@code null}
     * for conditioning types that do not consume a precomputed MAG, or for a null graph;
     * passing that {@code null} to
     * {@link #computeImpliedFactsForVertex(Graph, Node, ConditioningSetType, Graph)}
     * simply falls back to the per-vertex preparation, so the pattern
     * {@code prepare once, pass to every vertex} is always safe.
     *
     * @param graph   the graph whose MAG transform is to be prepared
     * @param setType the conditioning set type the facts will be computed under
     * @return the prepared MAG, or {@code null} if the type does not use one
     */
    public static Graph prepareMagForVertexFacts(Graph graph, ConditioningSetType setType) {
        if (graph == null) return null;
        if (setType != ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY
                && setType != ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY_SINK_ELIMINATION) {
            return null;
        }
        if (graph.paths().isLegalDag()) {
            return GraphTransforms.dagToMag(graph);
        } else if (graph.paths().isLegalCpdag() || graph.paths().isLegalPdag()) {
            Graph dag = GraphTransforms.dagFromCpdag(graph);
            return GraphTransforms.dagToMag(dag);
        } else {
            return GraphTransforms.zhangMagFromPag(graph);
        }
    }

    /**
     * Variant of {@link #computeImpliedFactsForVertex(Graph, Node, ConditioningSetType)}
     * accepting a MAG prepared once per graph by
     * {@link #prepareMagForVertexFacts(Graph, ConditioningSetType)}. For the
     * ordered-local-Markov conditioning types, a non-null {@code preparedMag} skips the
     * per-call legality checks and graph conversions, which otherwise dominate the cost
     * of evaluating many vertices of the same graph. A null {@code preparedMag} (or any
     * other conditioning type) behaves exactly as the three-argument method. (Added
     * 2026-8-13; the three-argument method's behavior is unchanged.)
     *
     * @param graph               the graph within which the independence facts are computed
     * @param x                   the vertex for which independence facts are to be computed
     * @param conditioningSetType the type of conditioning set to be used
     * @param preparedMag         a MAG prepared for this graph and type, or null
     * @return the implied independence facts for the vertex
     */
    public static List<IndependenceFact> computeImpliedFactsForVertex(Graph graph, Node x, ConditioningSetType conditioningSetType, Graph preparedMag) {
        // Contract guard (added 2026-9-9): a graph implies no independence facts about
        // a vertex it does not contain, so such a vertex gets an empty list rather than
        // a downstream failure. Before this guard, a data variable absent from the
        // graph (the checked graph was learned on, or edited to, a subset of the data
        // columns) NPE'd inside the ordered-local-Markov path -- getNode returned null
        // and getModelForNode dereferenced it -- and, more quietly, would have
        // FABRICATED facts under the uniform-Z types: a foreign x has empty adjacency,
        // so LOCAL_MARKOV would pair it against the graph's nodes with an empty
        // conditioning set, asserting marginal independencies the graph says nothing
        // about.
        if (graph == null || x == null || x.getName() == null
                || graph.getNode(x.getName()) == null) {
            return new ArrayList<>();
        }

        if (preparedMag != null) {
            if (conditioningSetType == ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY) {
                Node _x = preparedMag.getNode(x.getName());
                Set<IndependenceFact> raw = OrderedLocalMarkovProperty.getModelForNode(preparedMag, _x);
                return new ArrayList<>(raw);
            }
            if (conditioningSetType == ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY_SINK_ELIMINATION) {
                Node _x = preparedMag.getNode(x.getName());
                Set<IndependenceFact> raw = OrderedLocalMarkovPropertySinkElimination.getModelForNode(preparedMag, _x);
                return new ArrayList<>(raw);
            }
        }
        switch (conditioningSetType) {

            // ---------------- uniform-Z families ----------------

            case LOCAL_MARKOV: {
                Set<Node> z = new HashSet<>();
                for (Node w : graph.getAdjacentNodes(x)) {
                    if (graph.isParentOf(w, x)) z.add(w);
                }
                return factsForUniformZ(graph, x, z);
            }

            case PARENTS_AND_NEIGHBORS: {
                Set<Node> z = new HashSet<>();
                for (Node w : graph.getAdjacentNodes(x)) {
                    Edge e = graph.getEdge(w, x);
                    if (e != null && Edges.isUndirectedEdge(e)) z.add(w);
                    if (graph.isParentOf(w, x)) z.add(w);
                }
                return factsForUniformZ(graph, x, z);
            }

            case MARKOV_BLANKET: {
                Set<Node> z = GraphUtils.markovBlanket(x, graph);
                return factsForUniformZ(graph, x, z);
            }

            case ORDERED_LOCAL_MARKOV_PROPERTY_SINK_ELIMINATION: {
                Graph mag;

                if (graph.paths().isLegalDag()) {
                    mag = GraphTransforms.dagToMag(graph);
                } else if (graph.paths().isLegalCpdag() || graph.paths().isLegalPdag()) {
                    Graph dag = GraphTransforms.dagFromCpdag(graph);
                    mag = GraphTransforms.dagToMag(dag);
                } else {
//                else if (graph.paths().isLegalMag()) {
//                    mag = graph;
////                } else if (graph.paths().isLegalPag()) {
////                    mag = GraphTransforms.zhangMagFromPag(graph);
//                }
//                else {
//                    boolean hasCircle = false;
//
//                    for (Edge e : graph.getEdges()) {     j                   
//                        if (e.getEndpoint1() == Endpoint.CIRCLE || e.getEndpoint2() == Endpoint.CIRCLE) {
//                            hasCircle = true;
//                            break;
//                        }
//                    }
//
//                    if (hasCircle) {
                    mag = GraphTransforms.zhangMagFromPag(graph);
//                    } else {
//                        mag = graph;
//                    }
                }

                Node _x = mag.getNode(x.getName());

                Set<IndependenceFact> raw = OrderedLocalMarkovPropertySinkElimination.getModelForNode(mag, _x);
                return new ArrayList<>(raw);
            }

            case ORDERED_LOCAL_MARKOV_PROPERTY: {
                Graph mag;

                if (graph.paths().isLegalDag()) {
                    mag = GraphTransforms.dagToMag(graph);
                } else if (graph.paths().isLegalCpdag() || graph.paths().isLegalPdag()) {
                    Graph dag = GraphTransforms.dagFromCpdag(graph);
                    mag = GraphTransforms.dagToMag(dag);
//                } else if (graph.paths().isLegalMag()) {
//                    mag = graph;
////                }
////                    else if (graph.paths().isLegalPag()) {
////                    mag = GraphTransforms.zhangMagFromPag(graph);
                } else {
//                    boolean hasCircle = false;
//
//                    for (Edge e : graph.getEdges()) {
//                        if (e.getEndpoint1() == Endpoint.CIRCLE || e.getEndpoint2() == Endpoint.CIRCLE) {
//                            hasCircle = true;
//                            break;
//                        }
//                    }
//
//                    if (hasCircle) {
                    mag = GraphTransforms.zhangMagFromPag(graph);
//                    } else {
//                        mag = graph;
//                    }
                }

                Node _x = mag.getNode(x.getName());

                Set<IndependenceFact> raw = OrderedLocalMarkovProperty.getModelForNode(mag, _x);
                return new ArrayList<>(raw);
            }

            case PAIRWISE_MARKOV_PROPERTY: {
                Graph mag;

                if (graph.paths().isLegalDag()) {
                    mag = GraphTransforms.dagToMag(graph);
                } else if (graph.paths().isLegalCpdag() || graph.paths().isLegalPdag()) {
                    Graph dag = GraphTransforms.dagFromCpdag(graph);
                    mag = GraphTransforms.dagToMag(dag);
                } else if (graph.paths().isLegalMag()) {
                    mag = graph;
//                }
//                else if (graph.paths().isLegalPag()) {
//                    mag = GraphTransforms.zhangMagFromPag(graph);
                } else {
                    boolean hasCircle = false;

                    for (Edge e : graph.getEdges()) {
                        if (e.getEndpoint1() == Endpoint.CIRCLE || e.getEndpoint2() == Endpoint.CIRCLE) {
                            hasCircle = true;
                            break;
                        }
                    }

                    if (hasCircle) {
                        mag = GraphTransforms.zhangMagFromPag(graph);
                    } else {
                        mag = graph;
                    }
                }

                Node _x = mag.getNode(x.getName());

                Set<IndependenceFact> raw = PairwiseMarkovProperty.getModelForNode(mag, _x);
                return new ArrayList<>(raw);
            }

            case RECURSIVE_BLOCKING: {
                Set<IndependenceFact> facts = new HashSet<>();
                for (Node w : graph.getNodes()) {
                    if (x.equals(w)) continue;
                    if (graph.isAdjacentTo(w, x)) continue;

                    try {
                        int depth = -1;
                        int maxRadius = -1;
                        int nearWhichEndpoint = 1;
                        int recursiveDepth = 15;

                        boolean ignoreDirectEdge = false;

                        RecursiveBlocking.BlockingResult result;

                        result = RecursiveBlocking.blockPathsRecursively(graph, x, w,
                                Set.of(), Set.of(), recursiveDepth, depth, maxRadius, nearWhichEndpoint, ignoreDirectEdge,
                                System.currentTimeMillis() + 5000L);

                        Set<Node> blocking = result.blockingSet();

                        if (blocking != null) {
                            facts.add(new IndependenceFact(x, w, blocking));
                        }
                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
//                    catch (TimeoutException e) {
//                        throw new RuntimeException("Recursive blocking timed out", e);
//                    }
                }

                return new ArrayList<>(facts);
            }

            case RECURSIVE_BLOCKING_WITH_GRAPHOID_CLOSURE: {
                Set<IndependenceFact> facts = new HashSet<>();
                for (Node w : graph.getNodes()) {
                    if (x.equals(w)) continue;
                    if (graph.isAdjacentTo(w, x)) continue;

                    try {
                        int depth = -1;
                        int maxRadius = -1;
                        int nearWhichEndpoint = 1;
                        int recursiveDepth = 15;

                        boolean ignoreDirectEdge = false;

                        RecursiveBlocking.BlockingResult result;

                        result = RecursiveBlocking.blockPathsRecursively(graph, x, w,
                                Set.of(), Set.of(), recursiveDepth, depth, maxRadius, nearWhichEndpoint, ignoreDirectEdge,
                                System.currentTimeMillis() + 5000L);

                        Set<Node> blocking = result.blockingSet();

                        if (blocking != null) {
                            facts.add(new IndependenceFact(x, w, blocking));
                        }

                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
//                    catch (TimeoutException e) {
//                        throw new RuntimeException("Recursive blocking timed out", e);
//                    }

                    facts = GraphoidClosureHarness.computeClosure(facts, graph.getNodes(), GraphoidClosureHarness.ClosureType.GRAPHOID);
                }

                return new ArrayList<>(facts);
            }

            case RECURSIVE_BLOCKING_WITH_COMPOSITIONAL_GRAPHOID_CLOSURE: {
                Set<IndependenceFact> facts = new HashSet<>();
                for (Node w : graph.getNodes()) {
                    if (x.equals(w)) continue;
                    if (graph.isAdjacentTo(w, x)) continue;

                    try {
                        int depth = -1;
                        int maxRadius = -1;
                        int nearWhichEndpoint = 1;
                        int recursiveDepth = 15;

                        boolean ignoreDirectEdge = false;

                        RecursiveBlocking.BlockingResult result;

                        result = RecursiveBlocking.blockPathsRecursively(graph, x, w,
                                Set.of(), Set.of(), recursiveDepth, depth, maxRadius, nearWhichEndpoint, ignoreDirectEdge,
                                System.currentTimeMillis() + 5000L);

                        Set<Node> blocking = result.blockingSet();

                        if (blocking != null) {
                            facts.add(new IndependenceFact(x, w, blocking));
                        }
                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
//                    catch (TimeoutException e) {
//                        throw new RuntimeException("Recursive blocking timed out", e);
//                    }
                }

                facts = GraphoidClosureHarness.computeClosure(facts, graph.getNodes(), GraphoidClosureHarness.ClosureType.COMPOSITIONAL_GRAPHOID);

                return new ArrayList<>(facts);
            }

            case GLOBAL_MARKOV: {
                List<Node> allNodes = new ArrayList<>(graph.getNodes());
                allNodes.remove(x);

                Set<IndependenceFact> facts = new HashSet<>();
                MsepTest msepTest = new MsepTest(graph);

                for (Node y : allNodes) {
                    // Conditioning candidates: everything except x and y
                    List<Node> candidates = new ArrayList<>(allNodes);
                    candidates.remove(y);

                    SublistGenerator generator = new SublistGenerator(candidates.size(), candidates.size());
                    int[] choice;

                    while ((choice = generator.next()) != null) {
                        Set<Node> z = GraphUtils.asSet(choice, candidates);

                        if (msepTest.isMSeparated(x, y, z)) {
                            facts.add(new IndependenceFact(x, y, z));
                        }
                    }
                }

                return new ArrayList<>(facts);
            }

            default:
                throw new IllegalArgumentException(
                        "Unsupported conditioning set type for VertexCheck: " + conditioningSetType
                );
        }
    }

    /**
     * Generates a list of independence facts for a given node with respect to a given graph and a conditioning set.
     * The method identifies all nodes in the graph that are neither the target node, part of the conditioning set,
     * nor directly adjacent to the target node, and creates independence facts for these nodes.
     *
     * @param g The graph in which the nodes and edges are defined.
     * @param x The target node for which independence facts are being generated.
     * @param z The conditioning set of nodes that should be excluded from the independence facts.
     * @return A list of independence facts specifying which nodes are conditionally independent
     * of the target node given the conditioning set.
     */
    public static List<IndependenceFact> factsForUniformZ(Graph g, Node x, Set<Node> z) {
        List<IndependenceFact> out = new ArrayList<>();
        for (Node y : g.getNodes()) {
            if (y.equals(x)) continue;
            if (z.contains(y)) continue;
            if (g.isAdjacentTo(x, y)) continue;   // <-- NEW LINE
            out.add(new IndependenceFact(x, y, z));
        }
        return out;
    }

    /**
     * Returns the set of independence facts used in the Markov check, for dseparation and dconnection separately.
     *
     * @return The set of independence facts used in the Markov check, for dseparation and dconnection separately.
     */
    @NotNull
    public AllSubsetsIndependenceFacts getAllSubsetsIndependenceFacts() {
        List<Node> variables = new ArrayList<>(getVariables(graph.getNodes(), independenceNodes, conditioningNodes));

        for (Node node : variables) {
            if (node == null) throw new NullPointerException("Null node in graph.");
        }

        MsepTest msepTest = new MsepTest(graph);

        List<Node> nodes = new ArrayList<>(variables);
        Set<IndependenceFact> msep = new HashSet<>();
        Set<IndependenceFact> mconn = new HashSet<>();

        for (Node x : nodes) {
            List<Node> other = new ArrayList<>(variables);
            other.remove(x);

            for (Node y : other) {
                List<Node> _other = new ArrayList<>(other);
                _other.remove(y);

                SublistGenerator generator = new SublistGenerator(_other.size(), _other.size());
                int[] list;

                while ((list = generator.next()) != null) {
                    Set<Node> z = GraphUtils.asSet(list, _other);

                    if (!checkNodeIndependenceAndConditioning(x, y, z)) {
                        continue;
                    }

                    IndependenceFact fact = new IndependenceFact(x, y, z);

                    if (msepTest.isMSeparated(x, y, z)) {
                        msep.add(fact);
                    } else {
                        mconn.add(fact);
                    }
                }
            }
        }

        return new AllSubsetsIndependenceFacts(msep, mconn);
    }

    /**
     * Retrieves the list of local independence facts for a given node.
     *
     * @param x The node for which to retrieve the local independence facts.
     * @return The list of local independence facts for the given node.
     */
    public List<IndependenceFact> checkIndependenceForTargetNode(Node x) {
        List<IndependenceFact> facts = new ArrayList<>();

        if (allIndependenceFacts == null) {
            generateAllResults();
        }

        for (IndependenceFact fact : allIndependenceFacts) {
            if (this.setType == ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY) {
                if (x.equals((fact.getX()))) facts.add(fact);
            } else {
                if (x.equals((fact.getX())) || x.equals(fact.getY())) facts.add(fact);
            }
        }
        return facts;
    }

    /**
     * Calculates the local p-values for a given independence test and a list of independence facts.
     *
     * @param independenceTest The independence test used for calculating the p-values.
     * @param facts            The list of independence facts.
     * @return The list of local p-values.
     */
    public List<Double> getLocalPValues(IndependenceTest independenceTest, List<IndependenceFact> facts) {
        // call pvalue function on each item, only include the non-null ones
        List<Double> pVals = new ArrayList<>();
        for (IndependenceFact f : facts) {
            Double pV;
            // For now, check if the test is FisherZ test.
            if (independenceTest instanceof IndTestFisherZ) {
                pV = ((IndTestFisherZ) independenceTest).getPValue(f.getX(), f.getY(), f.getZ());
                pVals.add(pV);
            } else if (independenceTest instanceof IndTestChiSquare) {
                pV = ((IndTestChiSquare) independenceTest).getPValue(f.getX(), f.getY(), f.getZ());
                if (pV != null) pVals.add(pV);
            }
        }
        return pVals;
    }

    /**
     * Get Local P values with shuffle threshold provided.
     *
     * @param independenceTest The independence test used for calculating the p-values.
     * @param facts            The list of independence facts.
     * @param shuffleThreshold The threshold value for shuffling the data.
     * @return The list of local p-values.
     */
    public List<List<Double>> getLocalPValues(IndependenceTest independenceTest, List<IndependenceFact> facts, Double shuffleThreshold) {
        // Shuffle to generate more data from the same graph.
        int shuffleTimes = (int) TMath.ceil(1 / shuffleThreshold);
        // pVals is a list of lists of the p values for each shuffled results.
        List<List<Double>> pVals_list = new ArrayList<>();
        for (int i = 0; i < shuffleTimes; i++) {
            List<Integer> rows = getSubsampleRows(shuffleThreshold); // Default as 0.5
            ((RowsSettable) independenceTest).setRows(rows); // the test will only calc pvalues to those rows
            // call pvalue function on each item, only include the non-null ones
            List<Double> pVals = new ArrayList<>();
            for (IndependenceFact f : facts) {
                Double pV;
                // For now, check if the test is FisherZ test.
                if (independenceTest instanceof IndTestFisherZ) {
                    pV = ((IndTestFisherZ) independenceTest).getPValue(f.getX(), f.getY(), f.getZ());
                    pVals.add(pV);
                } else if (independenceTest instanceof IndTestChiSquare) {
                    pV = ((IndTestChiSquare) independenceTest).getPValue(f.getX(), f.getY(), f.getZ());
                    if (pV != null) pVals.add(pV);
                }
            }
            pVals_list.add(pVals);
        }
        return pVals_list;
    }

    /**
     * Tests a list of p-values against the Anderson-Darling Test.
     *
     * @param pValues the list of p-values to be tested
     * @return the p-value obtained from the Anderson-Darling Test
     */
    public Double checkAgainstAndersonDarlingTest(List<Double> pValues) {
        GeneralAndersonDarlingTest generalAndersonDarlingTest = new GeneralAndersonDarlingTest(pValues, new UniformRealDistribution(0, 1));
        // A-squared evaluated against getProbTail, not getP(). The null here is a fully specified Uniform(0, 1)
        // with no estimated parameters (case 0), but getP() returns Stephens' case-3 approximation, which both
        // inflates the statistic by (1 + 0.75/n + 2.25/n^2) and evaluates it with the piecewise formulas for
        // testing normality with an estimated mean and variance. On exactly uniform p-values that combination
        // rejects at roughly 52-63% against a nominal 5%, and unlike a small-sample correction the error does not
        // decay with n. See MarkovCheck.calcStats and TestAndersonDarlingCalibration.
        return 1. - generalAndersonDarlingTest.getProbTail(pValues.size(), generalAndersonDarlingTest.getASquared());
    }

    /**
     * Calculates the Anderson-Darling test and classifies nodes as accepted or rejected based on the given threshold.
     *
     * @param independenceTest The independence test to be used for calculating p-values.
     * @param graph            The graph containing the nodes for testing.
     * @param threshold        The threshold value for classifying nodes.
     * @param shuffleThreshold The threshold value for shuffling the data.
     * @return A list containing two lists: the first list contains the accepted nodes and the second list contains the
     * rejected nodes.
     */
    public List<List<Node>> getAndersonDarlingTestAcceptsRejectsNodesForAllNodes(IndependenceTest independenceTest, Graph graph, Double threshold, Double shuffleThreshold) {
        // When calling, default reject null as <=0.05
        List<List<Node>> accepts_rejects = new ArrayList<>();
        List<Node> accepts = new ArrayList<>();
        List<Node> rejects = new ArrayList<>();
        List<Node> allNodes = graph.getNodes();
        for (Node x : allNodes) {
            List<IndependenceFact> localIndependenceFacts = checkIndependenceForTargetNode(x);
            // All local nodes' p-values for node x
            List<List<Double>> shuffledlocalPValues = getLocalPValues(independenceTest, localIndependenceFacts, shuffleThreshold);
            // TODO VBC: what should we do for cases when ADTest is NaN and â ?
            List<Double> flatList = shuffledlocalPValues.stream()
                    .flatMap(List::stream)
                    .collect(Collectors.toList());
            Double ADTestPValue = checkAgainstAndersonDarlingTest(flatList);
            if (ADTestPValue <= threshold) {
                rejects.add(x);
            } else {
                accepts.add(x);
            }
        }
        accepts_rejects.add(accepts);
        accepts_rejects.add(rejects);
        return accepts_rejects;
    }

    /**
     * Get accepts and rejects nodes for all nodes from Anderson-Darling test and generate the plot data for confusion
     * statistics.
     * <p>
     * Confusion statistics were calculated using Adjacency (AdjacencyPrecision, AdjacencyRecall) and Arrowhead
     * (ArrowheadPrecision, ArrowheadRecall)
     *
     * @param independenceTest The independence test to be used for calculating p-values.
     * @param estimatedCpdag   The estimated CPDAG.
     * @param trueGraph        The true graph.
     * @param threshold        The threshold value for classifying nodes.
     * @param shuffleThreshold The threshold value for shuffling the data.
     * @param lowRecallBound   The bound value for recording low recall.
     * @return A list containing two lists: the first list contains the accepted nodes and the second list contains the
     */
    public List<List<Node>> getAndersonDarlingTestAcceptsRejectsNodesForAllNodesPlotData(IndependenceTest independenceTest, Graph estimatedCpdag, Graph trueGraph, Double threshold, Double shuffleThreshold, Double lowRecallBound) {
        // When calling, default reject null as <=0.05
        List<List<Node>> accepts_rejects_lowRecalls = new ArrayList<>();
        List<Node> accepts = new ArrayList<>();
        List<Node> rejects = new ArrayList<>();
        List<Node> allNodes = graph.getNodes();
        List<Node> lowAdjRecallNodes = new ArrayList<>();
        List<Node> lowAHRecallNodes = new ArrayList<>();

        // Confusion stats lists for data processing.
        Map<String, String> fileContentMap = new HashMap<>();

        List<List<Double>> accepts_AdjP_ADTestP = new ArrayList<>();
        List<List<Double>> accepts_AdjR_ADTestP = new ArrayList<>();
        List<List<Double>> accepts_AHP_ADTestP = new ArrayList<>();
        List<List<Double>> accepts_AHR_ADTestP = new ArrayList<>();
        fileContentMap.put("accepts_AdjP_ADTestP_data.csv", "");
        fileContentMap.put("accepts_AdjR_ADTestP_data.csv", "");
        fileContentMap.put("accepts_AHP_ADTestP_data.csv", "");
        fileContentMap.put("accepts_AHR_ADTestP_data.csv", "");

        List<List<Double>> rejects_AdjP_ADTestP = new ArrayList<>();
        List<List<Double>> rejects_AdjR_ADTestP = new ArrayList<>();
        List<List<Double>> rejects_AHP_ADTestP = new ArrayList<>();
        List<List<Double>> rejects_AHR_ADTestP = new ArrayList<>();
        fileContentMap.put("rejects_AdjP_ADTestP_data.csv", "");
        fileContentMap.put("rejects_AdjR_ADTestP_data.csv", "");
        fileContentMap.put("rejects_AHP_ADTestP_data.csv", "");
        fileContentMap.put("rejects_AHR_ADTestP_data.csv", "");

        fileContentMap.put("lowAdjRecallNodes.csv", "");
        fileContentMap.put("lowAHRecallNodes.csv", "");

        NumberFormat nf = new DecimalFormat("0.00");
        // Classify nodes into accepts and rejects base on ADTest result, and  update confusion stats lists accordingly.
        for (Node x : allNodes) {
            TetradLogger.getInstance().log("Target Node: " + x);
            List<IndependenceFact> localIndependenceFacts = checkIndependenceForTargetNode(x);
            List<Double> ap_ar_ahp_ahr = getPrecisionAndRecallOnMarkovBlanketGraphPlotData(x, estimatedCpdag, trueGraph);
            Double ap = ap_ar_ahp_ahr.getFirst();
            Double ar = ap_ar_ahp_ahr.get(1);
            Double ahp = ap_ar_ahp_ahr.get(2);
            Double ahr = ap_ar_ahp_ahr.get(3);
            if (ar < lowRecallBound) {
                lowAdjRecallNodes.add(x);
            }
            if (ahr < lowRecallBound) {
                lowAHRecallNodes.add(x);
            }
            if (!localIndependenceFacts.isEmpty()) {
                // All local nodes' p-values for node x.
                List<List<Double>> shuffledlocalPValues = getLocalPValues(independenceTest, localIndependenceFacts, shuffleThreshold); // shuffleThreshold default to be 0.5
                List<Double> flatList = shuffledlocalPValues.stream()
                        .flatMap(List::stream)
                        .collect(Collectors.toList());
                Double ADTestPValue = checkAgainstAndersonDarlingTest(flatList);
                if (ADTestPValue <= threshold) {
                    rejects.add(x);
                    if (!Double.isNaN(ap)) {
                        rejects_AdjP_ADTestP.add(Arrays.asList(ap, ADTestPValue));
                    }
                    if (!Double.isNaN(ar)) {
                        rejects_AdjR_ADTestP.add(Arrays.asList(ar, ADTestPValue));
                    }
                    if (!Double.isNaN(ahp)) {
                        rejects_AHP_ADTestP.add(Arrays.asList(ahp, ADTestPValue));
                    }
                    if (!Double.isNaN(ahr)) {
                        rejects_AHR_ADTestP.add(Arrays.asList(ahr, ADTestPValue));
                    }
                } else {
                    accepts.add(x);
                    if (!Double.isNaN(ap)) {
                        accepts_AdjP_ADTestP.add(Arrays.asList(ap, ADTestPValue));
                    }
                    if (!Double.isNaN(ar)) {
                        accepts_AdjR_ADTestP.add(Arrays.asList(ar, ADTestPValue));
                    }
                    if (!Double.isNaN(ahp)) {
                        accepts_AHP_ADTestP.add(Arrays.asList(ahp, ADTestPValue));
                    }
                    if (!Double.isNaN(ahr)) {
                        accepts_AHR_ADTestP.add(Arrays.asList(ahr, ADTestPValue));
                    }
                }
            }
        }
        accepts_rejects_lowRecalls.add(accepts);
        accepts_rejects_lowRecalls.add(rejects);
        accepts_rejects_lowRecalls.add(lowAdjRecallNodes);
        accepts_rejects_lowRecalls.add(lowAHRecallNodes);
        // Write into data files.
        for (Map.Entry<String, String> entry : fileContentMap.entrySet()) {
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(entry.getKey()))) {
                writer.write(entry.getValue());
                switch (entry.getKey()) {
                    case "accepts_AdjP_ADTestP_data.csv":
                        for (List<Double> AdjP_ADTestP_pair : accepts_AdjP_ADTestP) {
                            writer.write(nf.format(AdjP_ADTestP_pair.getFirst()) + "," + nf.format(AdjP_ADTestP_pair.get(1)) + "\n");
                        }
                        break;

                    case "accepts_AdjR_ADTestP_data.csv":
                        for (List<Double> AdjR_ADTestP_pair : accepts_AdjR_ADTestP) {
                            writer.write(nf.format(AdjR_ADTestP_pair.getFirst()) + "," + nf.format(AdjR_ADTestP_pair.get(1)) + "\n");
                        }
                        break;

                    case "accepts_AHP_ADTestP_data.csv":
                        for (List<Double> AHP_ADTestP_pair : accepts_AHP_ADTestP) {
                            writer.write(nf.format(AHP_ADTestP_pair.getFirst()) + "," + nf.format(AHP_ADTestP_pair.get(1)) + "\n");
                        }
                        break;

                    case "accepts_AHR_ADTestP_data.csv":
                        for (List<Double> AHR_ADTestP_pair : accepts_AHR_ADTestP) {
                            writer.write(nf.format(AHR_ADTestP_pair.getFirst()) + "," + nf.format(AHR_ADTestP_pair.get(1)) + "\n");
                        }
                        break;

                    case "rejects_AdjP_ADTestP_data.csv":
                        for (List<Double> AdjP_ADTestP_pair : rejects_AdjP_ADTestP) {
                            writer.write(nf.format(AdjP_ADTestP_pair.getFirst()) + "," + nf.format(AdjP_ADTestP_pair.get(1)) + "\n");
                        }
                        break;

                    case "rejects_AdjR_ADTestP_data.csv":
                        for (List<Double> AdjR_ADTestP_pair : rejects_AdjR_ADTestP) {
                            writer.write(nf.format(AdjR_ADTestP_pair.getFirst()) + "," + nf.format(AdjR_ADTestP_pair.get(1)) + "\n");
                        }
                        break;

                    case "rejects_AHP_ADTestP_data.csv":
                        for (List<Double> AHP_ADTestP_pair : rejects_AHP_ADTestP) {
                            writer.write(nf.format(AHP_ADTestP_pair.getFirst()) + "," + nf.format(AHP_ADTestP_pair.get(1)) + "\n");
                        }
                        break;

                    case "rejects_AHR_ADTestP_data.csv":
                        for (List<Double> AHR_ADTestP_pair : rejects_AHR_ADTestP) {
                            writer.write(nf.format(AHR_ADTestP_pair.getFirst()) + "," + nf.format(AHR_ADTestP_pair.get(1)) + "\n");
                        }
                        break;
                    case "lowAdjRecallNodes.csv":
                        for (Node n : lowAdjRecallNodes) {
                            writer.write(n.toString() + "\n");
                        }
                        break;
                    case "lowAHRecallNodes.csv":
                        for (Node n : lowAHRecallNodes) {
                            writer.write(n.toString() + "\n");
                        }
                        break;

                    default:
                        break;
                }
                TetradLogger.getInstance().log("Successfully written to " + entry.getKey());
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        return accepts_rejects_lowRecalls;
    }

    /**
     * Get accepts and rejects nodes for all nodes from Anderson-Darling test and generate the plot data for confusion
     * statistics.
     * <p>
     * Confusion statistics were calculated using Local Graph Precision and Recall (LocalGraphPrecision,
     * LocalGraphRecall).
     *
     * @param independenceTest The independence test to be used for calculating p-values.
     * @param estimatedCpdag   The estimated CPDAG.
     * @param trueGraph        The true graph.
     * @param threshold        The threshold value for classifying nodes.
     * @param shuffleThreshold The threshold value for shuffling the data. shuffleThreshold default can set to be 0.5
     * @param lowRecallBound   The bound value for recording low recall.
     * @return A list containing two lists: the first list contains the accepted nodes and the second list contains the
     */
    public List<List<Node>> getAndersonDarlingTestAcceptsRejectsNodesForAllNodesPlotData2(IndependenceTest independenceTest, Graph estimatedCpdag, Graph trueGraph, Double threshold, Double shuffleThreshold, Double lowRecallBound) {
        // When calling, default reject null as <=0.05
        List<List<Node>> accepts_rejects_lowRecall = new ArrayList<>();
        List<Node> accepts = new ArrayList<>();
        List<Node> rejects = new ArrayList<>();
        List<Node> allNodes = graph.getNodes();
        List<Node> lowLGRecallNodes = new ArrayList<>();

        // Confusion stats lists for data processing.
        Map<String, String> fileContentMap = new HashMap<>();

        // Using Local Graph Precision and Recall to calculate Confusion statistics.
        List<List<Double>> accepts_LGP_ADTestP = new ArrayList<>();
        List<List<Double>> accepts_LGR_ADTestP = new ArrayList<>();
        fileContentMap.put("accepts_LGP_ADTestP_data.csv", "");
        fileContentMap.put("accepts_LGR_ADTestP_data.csv", "");

        List<List<Double>> rejects_LGP_ADTestP = new ArrayList<>();
        List<List<Double>> rejects_LGR_ADTestP = new ArrayList<>();
        fileContentMap.put("rejects_LGP_ADTestP_data.csv", "");
        fileContentMap.put("rejects_LGR_ADTestP_data.csv", "");

        fileContentMap.put("lowLGRecallNodes.csv", "");

        NumberFormat nf = new DecimalFormat("0.00");
        // Classify nodes into accepts and rejects base on ADTest result, and  update confusion stats lists accordingly.
        for (Node x : allNodes) {
            TetradLogger.getInstance().log("Target Node: " + x);
            List<IndependenceFact> localIndependenceFacts = checkIndependenceForTargetNode(x);
            List<Double> lgp_lgr = getPrecisionAndRecallOnMarkovBlanketGraphPlotData2(x, estimatedCpdag, trueGraph);
            Double lgp = lgp_lgr.getFirst();
            Double lgr = lgp_lgr.get(1);
            if (lgr < lowRecallBound) {
                lowLGRecallNodes.add(x);
            }
            if (!localIndependenceFacts.isEmpty()) {
                // All local nodes' p-values for node x.
                List<List<Double>> shuffledlocalPValues = getLocalPValues(independenceTest, localIndependenceFacts, shuffleThreshold);
                List<Double> flatList = shuffledlocalPValues.stream()
                        .flatMap(List::stream)
                        .collect(Collectors.toList());
                TetradLogger.getInstance().log("# p values feed into ADTest: " + flatList.size());
                Double ADTestPValue = checkAgainstAndersonDarlingTest(flatList);
                if (ADTestPValue <= threshold) {
                    rejects.add(x);
                    if (!Double.isNaN(lgp)) {
                        rejects_LGP_ADTestP.add(Arrays.asList(lgp, ADTestPValue));
                    }
                    if (!Double.isNaN(lgr)) {
                        rejects_LGR_ADTestP.add(Arrays.asList(lgr, ADTestPValue));
                    }
                } else {
                    accepts.add(x);
                    if (!Double.isNaN(lgp)) {
                        accepts_LGP_ADTestP.add(Arrays.asList(lgp, ADTestPValue));
                    }
                    if (!Double.isNaN(lgr)) {
                        accepts_LGR_ADTestP.add(Arrays.asList(lgr, ADTestPValue));
                    }
                }
            }
            TetradLogger.getInstance().log("-----------------------------");
        }
        accepts_rejects_lowRecall.add(accepts);
        accepts_rejects_lowRecall.add(rejects);
        accepts_rejects_lowRecall.add(lowLGRecallNodes);
        // Write into data files.
        for (Map.Entry<String, String> entry : fileContentMap.entrySet()) {
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(entry.getKey()))) {
                writer.write(entry.getValue());
                switch (entry.getKey()) {
                    case "accepts_LGP_ADTestP_data.csv":
                        for (List<Double> LGP_ADTestP_pair : accepts_LGP_ADTestP) {
                            writer.write(nf.format(LGP_ADTestP_pair.getFirst()) + "," + nf.format(LGP_ADTestP_pair.get(1)) + "\n");
                        }
                        break;

                    case "accepts_LGR_ADTestP_data.csv":
                        for (List<Double> LGR_ADTestP_pair : accepts_LGR_ADTestP) {
                            writer.write(nf.format(LGR_ADTestP_pair.getFirst()) + "," + nf.format(LGR_ADTestP_pair.get(1)) + "\n");
                        }
                        break;

                    case "rejects_LGP_ADTestP_data.csv":
                        for (List<Double> LGP_ADTestP_pair : rejects_LGP_ADTestP) {
                            writer.write(nf.format(LGP_ADTestP_pair.getFirst()) + "," + nf.format(LGP_ADTestP_pair.get(1)) + "\n");
                        }
                        break;

                    case "rejects_LGR_ADTestP_data.csv":
                        for (List<Double> LGR_ADTestP_pair : rejects_LGR_ADTestP) {
                            writer.write(nf.format(LGR_ADTestP_pair.getFirst()) + "," + nf.format(LGR_ADTestP_pair.get(1)) + "\n");
                        }
                        break;
                    case "lowLGRecallNodes.csv":
                        for (Node n : lowLGRecallNodes) {
                            writer.write(n.toString() + "\n");
                        }
                        break;

                    default:
                        break;
                }
                TetradLogger.getInstance().log("Successfully written to " + entry.getKey());
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        return accepts_rejects_lowRecall;
    }

    /**
     * Calculates and prints precision and recall metrics for the whole graph, comparing an estimated graph to the true
     * graph. Metrics include adjacency precision and recall, arrowhead precision and recall, tail precision and recall,
     * and circle precision and recall.
     *
     * @param estimatedGraph the graph generated through estimation or inference methods
     * @param trueGraph      the ground truth graph to which the estimated graph is compared
     */
    public void getPrecisionAndRecallWholeGraph(Graph estimatedGraph, Graph trueGraph) {
        // Lookup graph is the same structure as trueGraph's structure but node objects replaced by estimated graph nodes.
        Graph lookupGraph = GraphUtils.replaceNodes(trueGraph, estimatedGraph.getNodes());

        double ap = new AdjacencyPrecision().getValue(lookupGraph, estimatedGraph, null, new Parameters());
        double ar = new AdjacencyRecall().getValue(lookupGraph, estimatedGraph, null, new Parameters());
        double ahp = new ArrowheadPrecision().getValue(lookupGraph, estimatedGraph, null, new Parameters());
        double ahr = new ArrowheadRecall().getValue(lookupGraph, estimatedGraph, null, new Parameters());
        double tp = new TailPrecision().getValue(lookupGraph, estimatedGraph, null, new Parameters());
        double tr = new TailRecall().getValue(lookupGraph, estimatedGraph, null, new Parameters());
        double cp = new CirclePrecision().getValue(lookupGraph, estimatedGraph, null, new Parameters());
        double cr = new CircleRecall().getValue(lookupGraph, estimatedGraph, null, new Parameters());

        NumberFormat nf = new DecimalFormat("0.00");
        TetradLogger.getInstance().log("Whole graph statistics: " + " \n" +
                " AdjPrecision = " + nf.format(ap) + " AdjRecall = " + nf.format(ar) + " \n" +
                " ArrowHeadPrecision = " + nf.format(ahp) + " ArrowHeadRecall = " + nf.format(ahr) + " \n" +
                " TailPrecision = " + nf.format(tp) + " TailRecall = " + nf.format(tr) + " \n" +
                " CirclePrecision = " + nf.format(cp) + " CircleRecall = " + nf.format(cr) + " \n");
    }

    /**
     * Calculates the F1 statistics for the entire graph by comparing an estimated graph to the true graph. The method
     * computes F1 scores for different graph components, including adjacency, arrows, circles, and tails.
     *
     * @param estimatedGraph the graph that represents the estimated structure
     * @param trueGraph      the graph that represents the true structure
     * @return a list of F1 statistics in the following order: adjacency F1 score, arrow F1 score, circle F1 score, and
     * tail F1 score
     */
    public List<Double> getF1StatsForWholeGraph(Graph estimatedGraph, Graph trueGraph) {
        Graph lookupGraph = GraphUtils.replaceNodes(trueGraph, estimatedGraph.getNodes());
        double f1Adj = new F1Adj().getValue(lookupGraph, estimatedGraph);
        double f1Arrow = new F1Arrow().getValue(lookupGraph, estimatedGraph);
        double f1Circle = new F1Circle().getValue(lookupGraph, estimatedGraph);
        double f1Tail = new F1Tail().getValue(lookupGraph, estimatedGraph);

        return Arrays.asList(f1Adj, f1Arrow, f1Circle, f1Tail);
    }

    /**
     * Computes the F1 statistics for the Markov blanket subgraph with the target node in the given estimated graph and
     * true graph. The F1 statistics include F1 scores for adjacency, arrow, circle, and tail relationships.
     *
     * @param x              the target node for which the Markov blanket subgraph will be evaluated.
     * @param estimatedGraph the graph that represents the estimated structure.
     * @param trueGraph      the graph that represents the true structure of the data.
     * @return a list of F1 statistics, where the elements are, in order: F1 score for adjacency, F1 score for arrow, F1
     * score for circle, and F1 score for tail relationships.
     */
    public List<Double> getF1StatsForTargetNodeMBSubgraph(Node x, Graph estimatedGraph, Graph trueGraph) {
        Graph lookupGraph = GraphUtils.replaceNodes(trueGraph, estimatedGraph.getNodes());
        Graph xMBLookupGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(lookupGraph, x);
        Graph xMBEstimatedGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(estimatedGraph, x);

        double f1Adj = new F1Adj().getValue(xMBLookupGraph, xMBEstimatedGraph);
        double f1Arrow = new F1Arrow().getValue(xMBLookupGraph, xMBEstimatedGraph);
        double f1Circle = new F1Circle().getValue(xMBLookupGraph, xMBEstimatedGraph);
        double f1Tail = new F1Tail().getValue(xMBLookupGraph, xMBEstimatedGraph);

        return Arrays.asList(f1Adj, f1Arrow, f1Circle, f1Tail);
    }

    /**
     * Computes the F1 statistics (F1-Adjacency, F1-Arrow, F1-Circle, F1-Tail) between the parents subgraph of a given
     * target node in the estimated graph and the corresponding parents subgraph in the true graph.
     *
     * @param x              the target node for which the parents subgraph is analyzed
     * @param estimatedGraph the graph containing the estimated structure
     * @param trueGraph      the graph containing the true structure
     * @return a list of F1 statistics where the elements are, in order: F1-Adjacency, F1-Arrow, F1-Circle, and F1-Tail
     */
    public List<Double> getF1StatsForTargetNodeParentsSubgraph(Node x, Graph estimatedGraph, Graph trueGraph) {
        Graph lookupGraph = GraphUtils.replaceNodes(trueGraph, estimatedGraph.getNodes());
        Graph xParentsLookupGraph = GraphUtils.getParentsSubgraphWithTargetNode(lookupGraph, x);
        Graph xParentsEstimatedGraph = GraphUtils.getParentsSubgraphWithTargetNode(estimatedGraph, x);

        double f1Adj = new F1Adj().getValue(xParentsLookupGraph, xParentsEstimatedGraph);
        double f1Arrow = new F1Arrow().getValue(xParentsLookupGraph, xParentsEstimatedGraph);
        double f1Circle = new F1Circle().getValue(xParentsLookupGraph, xParentsEstimatedGraph);
        double f1Tail = new F1Tail().getValue(xParentsLookupGraph, xParentsEstimatedGraph);

        return Arrays.asList(f1Adj, f1Arrow, f1Circle, f1Tail);
    }

    /**
     * Calculates F1 statistics for a target node's adjacency subgraph in terms of adjacency, arrow types, circle types,
     * and tail types. This is done by comparing the adjacency subgraph of the target node in the estimated graph
     * against the corresponding adjacency subgraph in the reference (true) graph.
     *
     * @param x              The target node for which the adjacency subgraph's F1 statistics are calculated.
     * @param estimatedGraph The estimated graph whose adjacency subgraph will be evaluated.
     * @param trueGraph      The reference (true) graph used for comparison.
     * @return A list of F1 scores, where the elements represent F1 statistics in the order: adjacency (f1Adj), arrow
     * type (f1Arrow), circle type (f1Circle), and tail type (f1Tail).
     */
    public List<Double> getF1StatsForTargetNodeAdjacencySubgraph(Node x, Graph estimatedGraph, Graph trueGraph) {
        Graph lookupGraph = GraphUtils.replaceNodes(trueGraph, estimatedGraph.getNodes());
        Graph xAdjacencyLookupGraph = GraphUtils.getAdjacencySubgraphWithTargetNode(lookupGraph, x);
        Graph xAdjacencyEstimatedGraph = GraphUtils.getAdjacencySubgraphWithTargetNode(estimatedGraph, x);

        double f1Adj = new F1Adj().getValue(xAdjacencyLookupGraph, xAdjacencyEstimatedGraph);
        double f1Arrow = new F1Arrow().getValue(xAdjacencyLookupGraph, xAdjacencyEstimatedGraph);
        double f1Circle = new F1Circle().getValue(xAdjacencyLookupGraph, xAdjacencyEstimatedGraph);
        double f1Tail = new F1Tail().getValue(xAdjacencyLookupGraph, xAdjacencyEstimatedGraph);

        return Arrays.asList(f1Adj, f1Arrow, f1Circle, f1Tail);
    }

//    /**
//     *
//     * Calculates the precision and recall on the general definition of local sub graph of a target node, plot data.
//     * @param x
//     * @param estimatedGraph
//     * @param trueGraph
//     * @param conditioningSetType
//     * @param subgraphFeature features of a subgraph, can be either parents, adjacencies, or MB.
//     * @return
//     */

    /**
     * Calculates the precision and recall on the Markov Blanket graph for a given node. Prints the statistics to the
     * console.
     *
     * @param x              The target node.
     * @param estimatedGraph The estimated graph.
     * @param trueGraph      The true graph.
     */
    public void getPrecisionAndRecallOnMarkovBlanketGraph(Node x, Graph estimatedGraph, Graph trueGraph) {
        // Lookup graph is the same structure as trueGraph's structure but node objects replaced by estimated graph nodes.
        Graph lookupGraph = GraphUtils.replaceNodes(trueGraph, estimatedGraph.getNodes());
        Graph xMBLookupGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(lookupGraph, x);
        TetradLogger.getInstance().log("xMBLookupGraph:" + xMBLookupGraph);
        Graph xMBEstimatedGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(estimatedGraph, x);
        TetradLogger.getInstance().log("xMBEstimatedGraph:" + xMBEstimatedGraph);

        // TODO VBC: validate
        double ap = new AdjacencyPrecision().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());
        double ar = new AdjacencyRecall().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());
        double ahp = new ArrowheadPrecision().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());
        double ahr = new ArrowheadRecall().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());

        NumberFormat nf = new DecimalFormat("0.00");
        TetradLogger.getInstance().log("Node " + x + "'s statistics: " + " \n" +
                " AdjPrecision = " + nf.format(ap) + " AdjRecall = " + nf.format(ar) + " \n" +
                " ArrowHeadPrecision = " + nf.format(ahp) + " ArrowHeadRecall = " + nf.format(ahr));
    }

    /**
     * Calculates the precision and recall on the markov blanket graph plot data.
     *
     * @param x              the target node
     * @param estimatedGraph the estimated graph
     * @param trueGraph      the true graph
     * @return a list of doubles representing the precision and recall values: [adjacency precision, adjacency recall,
     * arrowhead precision, arrowhead recall]
     */
    public List<Double> getPrecisionAndRecallOnMarkovBlanketGraphPlotData(Node x, Graph estimatedGraph, Graph trueGraph) {
        // Lookup graph is the same structure as trueGraph's structure but node objects replaced by estimated graph nodes.
        Graph lookupGraph = GraphUtils.replaceNodes(trueGraph, estimatedGraph.getNodes());
        Graph xMBLookupGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(lookupGraph, x);
        TetradLogger.getInstance().log("xMBLookupGraph:" + xMBLookupGraph);
        Graph xMBEstimatedGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(estimatedGraph, x);
        TetradLogger.getInstance().log("xMBEstimatedGraph:" + xMBEstimatedGraph);

        double ap = new AdjacencyPrecision().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());
        double ar = new AdjacencyRecall().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());
        double ahp = new ArrowheadPrecision().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());
        double ahr = new ArrowheadRecall().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());
        return Arrays.asList(ap, ar, ahp, ahr);
    }

    /**
     * Computes the precision and recall values for a specified subgraph structure between an estimated graph and a true
     * graph. The method supports various subgraph features such as Markov Blanket, parent relationships, and
     * adjacency.
     *
     * @param x                   The target node for which the precision and recall are calculated.
     * @param estimatedGraph      The estimated graph being evaluated.
     * @param trueGraph           The true graph used as ground truth for evaluation.
     * @param conditioningSetType The type of conditioning set used in the evaluation process.
     * @param subgraphFeature     The specific subgraph feature to evaluate precision and recall on, e.g., "MB" (Markov
     *                            Blanket), "parents", or "adjacency".
     * @return A list containing the following four values in order: 1. Adjacency Precision 2. Adjacency Recall 3.
     * Arrowhead Precision 4. Arrowhead Recall
     */
    public List<Double> getPrecisionAndRecallGraphPlotData(Node x, Graph estimatedGraph, Graph trueGraph, ConditioningSetType conditioningSetType, String subgraphFeature) {
        // Lookup graph is the same structure as trueGraph's structure but node objects replaced by estimated graph nodes.
        Graph lookupGraph = GraphUtils.replaceNodes(trueGraph, estimatedGraph.getNodes());
        Graph xConditioningSetTypeLookupGraph = null;
        Graph xConditioningSetTypeEstimatedGraph = null;

        // A more general definition of what "local subgraph" means
        if (subgraphFeature.equals("MB")) { // TODO VBC: create a enum for subgraph features
            xConditioningSetTypeLookupGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(lookupGraph, x);
            TetradLogger.getInstance().log("xMBLookupGraph:" + xConditioningSetTypeLookupGraph);
            xConditioningSetTypeEstimatedGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(estimatedGraph, x);
            TetradLogger.getInstance().log("xMBEstimatedGraph:" + xConditioningSetTypeEstimatedGraph);
        } else if (subgraphFeature.equals("parents")) {
            xConditioningSetTypeLookupGraph = GraphUtils.getParentsSubgraphWithTargetNode(lookupGraph, x);
            TetradLogger.getInstance().log("xParentsLookupGraph:" + xConditioningSetTypeLookupGraph);
            xConditioningSetTypeEstimatedGraph = GraphUtils.getParentsSubgraphWithTargetNode(estimatedGraph, x);
            TetradLogger.getInstance().log("xParentsEstimatedGraph:" + xConditioningSetTypeEstimatedGraph);
        } else if (subgraphFeature.equals("adjacency")) {
            xConditioningSetTypeLookupGraph = GraphUtils.getAdjacencySubgraphWithTargetNode(lookupGraph, x);
            TetradLogger.getInstance().log("xParentsLookupGraph:" + xConditioningSetTypeLookupGraph);
            xConditioningSetTypeEstimatedGraph = GraphUtils.getAdjacencySubgraphWithTargetNode(estimatedGraph, x);
            TetradLogger.getInstance().log("xParentsEstimatedGraph:" + xConditioningSetTypeEstimatedGraph);

        } else {
            throw new IllegalArgumentException("Unsupported subgraph feature: " + subgraphFeature);
        }
        double ap = new AdjacencyPrecision().getValue(xConditioningSetTypeLookupGraph, xConditioningSetTypeEstimatedGraph, null, new Parameters());
        double ar = new AdjacencyRecall().getValue(xConditioningSetTypeLookupGraph, xConditioningSetTypeEstimatedGraph, null, new Parameters());
        double ahp = new ArrowheadPrecision().getValue(xConditioningSetTypeLookupGraph, xConditioningSetTypeEstimatedGraph, null, new Parameters());
        double ahr = new ArrowheadRecall().getValue(xConditioningSetTypeLookupGraph, xConditioningSetTypeEstimatedGraph, null, new Parameters());
        return Arrays.asList(ap, ar, ahp, ahr);
    }

    /**
     * Calculates the precision and recall using LocalGraphConfusion (which calculates the combination of Adjacency and
     * ArrowHead) on the Markov Blanket graph for a given node. Prints the statistics to the console.
     *
     * @param x              The target node.
     * @param estimatedGraph The estimated graph.
     * @param trueGraph      The true graph.
     */
    public void getPrecisionAndRecallOnMarkovBlanketGraph2(Node x, Graph estimatedGraph, Graph trueGraph) {
        // Lookup graph is the same structure as trueGraph's structure but node objects replaced by estimated graph nodes.
        Graph lookupGraph = GraphUtils.replaceNodes(trueGraph, estimatedGraph.getNodes());
        Graph xMBLookupGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(lookupGraph, x);
        TetradLogger.getInstance().log("xMBLookupGraph:" + xMBLookupGraph);
        Graph xMBEstimatedGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(estimatedGraph, x);
        TetradLogger.getInstance().log("xMBEstimatedGraph:" + xMBEstimatedGraph);

        double lgp = new LocalGraphPrecision().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());
        double lgr = new LocalGraphRecall().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());

        NumberFormat nf = new DecimalFormat("0.00");
        TetradLogger.getInstance().log("Node " + x + "'s statistics: " + " \n" +
                " LocalGraphPrecision = " + nf.format(lgp) + " LocalGraphRecall = " + nf.format(lgr) + " \n");
    }

    /**
     * This method calculates the precision and recall of a target node's Markov Blanket in the given estimated graph.
     *
     * @param x              the target node for which the precision and recall are calculated
     * @param estimatedGraph the estimated graph
     * @param trueGraph      the true graph
     * @return a list of two doubles representing the precision and recall, respectively
     */
    public List<Double> getPrecisionAndRecallOnMarkovBlanketGraphPlotData2(Node x, Graph estimatedGraph, Graph trueGraph) {
        // Lookup graph is the same structure as trueGraph's structure but node objects replaced by estimated graph nodes.
        Graph lookupGraph = GraphUtils.replaceNodes(trueGraph, estimatedGraph.getNodes());
        Graph xMBLookupGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(lookupGraph, x);
        TetradLogger.getInstance().log("xMBLookupGraph:" + xMBLookupGraph);
        Graph xMBEstimatedGraph = GraphUtils.getMarkovBlanketSubgraphWithTargetNode(estimatedGraph, x);
        TetradLogger.getInstance().log("xMBEstimatedGraph:" + xMBEstimatedGraph);

        double lgp = new LocalGraphPrecision().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());
        double lgr = new LocalGraphRecall().getValue(xMBLookupGraph, xMBEstimatedGraph, null, new Parameters());
        return Arrays.asList(lgp, lgr);
    }

    /**
     * Returns the variables of the independence test.
     *
     * @param graphNodes        a {@link java.util.List} object
     * @param independenceNodes a {@link java.util.List} object
     * @param conditioningNodes a {@link java.util.List} object
     * @return The variables of the independence test.
     */
    public List<Node> getVariables(List<Node> graphNodes, List<Node> independenceNodes, List<Node> conditioningNodes) {
        List<Node> sublistedVariables = new ArrayList<>(independenceNodes);
        sublistedVariables.addAll(conditioningNodes);
        List<Node> vars = new ArrayList<>(graphNodes);
        vars.retainAll(sublistedVariables);
        return vars;
    }

    /**
     * Clears the results stored in the `resultsIndep` and `resultsDep` lists.
     *
     * @see List#clear()
     */
    public void clear() {
        resultsIndep.clear();
        resultsDep.clear();
    }

    /**
     * Generates all results, for both the Markov and dependency checks, for each node in the graph given the parents of
     * that node. These results are stored in the resultsIndep and resultsDep lists. This should be called before any of
     * the result methods. Note that only results for X _||_ Y | Z1,...,Zn are generated, where X and Y are in the
     * independenceNodes list and Z1,...,Zn are in the conditioningNodes list.
     *
     * @see #getResults(boolean)
     */
    public void generateAllResults() {
        generateResults(true, true);
        generateResults(false, false);
    }

    /**
     * Generates results based on the specified independence and clearing conditions. The method assesses separation
     * sets and independence facts using the current graph structure and the specified separation set type. Based on the
     * results, it calculates statistical values and updates relevant member variables.
     *
     * @param indep A boolean indicating whether to generate results for independence (true) or dependence (false).
     * @param clear A boolean indicating whether to clear existing results before generating new ones (true) or to
     *              retain them (false).
     * @see #getResults(boolean)
     */
    public void generateResults(boolean indep, boolean clear) {
        if (clear) {
            clear();
            testFailureCount.set(0);
            testFailureExample.set(null);
        }

        if (setType == ConditioningSetType.GLOBAL_MARKOV) {
            AllSubsetsIndependenceFacts result = getAllSubsetsIndependenceFacts();
            generateResultsAllSubsets(result.msep, result.mconn);
        } else {
//            List<Node> variables = getVariables(graph.getNodes(), independenceNodes, conditioningNodes);
//            List<Node> nodes = new ArrayList<>(variables);

            List<Node> order = null;
            Graph dag = null;

            if (graph.paths().isLegalDag()) {
                dag = graph;
                order = dag.paths().getValidOrder(dag.getNodes(), true);
            } else if (graph.paths().isLegalCpdag()) {
                dag = GraphTransforms.dagFromCpdag(graph);
                order = dag.paths().getValidOrder(dag.getNodes(), true);
            } else {
                try {
                    order = graph.paths().getValidOrder(graph.getNodes(), true);
                } catch (Exception e) {
                    // Leave null. Not an error here. Just means we can't use the ordered local Markov check.
                }
            }

            Set<IndependenceFact> allIndependenceFacts = new HashSet<>(computeAllImpliedFacts(graph, setType));
//            if (allIndependenceFacts == null) return;

            this.allIndependenceFacts = allIndependenceFacts;

            Set<IndependenceFact> msep = new HashSet<>();
            Set<IndependenceFact> mconn = new HashSet<>();

            try {
                generateMseps(new ArrayList<>(allIndependenceFacts), msep, mconn, new MsepTest(graph));

                if (indep) {
                    generateResults(msep, true);
                } else {
                    generateResults(mconn, false);
                }
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }

        calcStats(indep);
    }

//    private @Nullable Set<IndependenceFact> getAllIndependenceFacts(List<Node> order) {
//        Set<IndependenceFact> allIndependenceFacts = new HashSet<>();
//
//        if (setType == ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY_SINK_ELIMINATION) {
//            Graph mag;// = GraphTransforms.zhangMagFromPag(graph);
//
//            if (graph.paths().isLegalDag()) {
//                mag = graph;
//            } else if (graph.paths().isLegalCpdag()) {
//                mag = GraphTransforms.dagFromCpdag(graph);
//            } else if (graph.paths().isLegalMag()) {
//                mag = graph;
//            } else {
//                mag = GraphTransforms.zhangMagFromPag(graph);
//            }
//
//            if (mag.paths().existsDirectedCycle()) {
//                return null;
//            }
//
//            Set<IndependenceFact> raw = OrderedLocalMarkovPropertySinkElimination.getModel(mag);
//            allIndependenceFacts = raw;
//        } else if (setType == ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY) {
//            Graph mag;// = GraphTransforms.zhangMagFromPag(graph);
//
//            if (graph.paths().isLegalDag()) {
//                mag = graph;
//            } else if (graph.paths().isLegalCpdag()) {
//                mag = GraphTransforms.dagFromCpdag(graph);
//            } else if (graph.paths().isLegalMag()) {
//                mag = graph;
//            } else {
//                mag = GraphTransforms.zhangMagFromPag(graph);
//            }
//
//            if (mag.paths().existsDirectedCycle()) {
//                return null;
//            }
//
//            allIndependenceFacts = OrderedLocalMarkovProperty.getModel(mag);
//        } else if (setType == ConditioningSetType.PAIRWISE_MARKOV_PROPERTY) {
//            Graph mag;// = GraphTransforms.zhangMagFromPag(graph);
//
//            if (graph.paths().isLegalDag()) {
//                mag = graph;
//            } else if (graph.paths().isLegalCpdag()) {
//                mag = GraphTransforms.dagFromCpdag(graph);
//            } else if (graph.paths().isLegalMag()) {
//                mag = graph;
//            } else {
//                mag = GraphTransforms.zhangMagFromPag(graph);
//            }
//
//            if (mag.paths().existsDirectedCycle()) {
//                return null;
//            }
//            allIndependenceFacts = PairwiseMarkovProperty.getModel(mag);
//        } else if (setType == ConditioningSetType.RECURSIVE_BLOCKING) {
//            if (graph.paths().existsDirectedCycle()) {
//                return null;
//            }
//
//            Set<IndependenceFact> facts = new HashSet<>();
//            for (Node x : graph.getNodes()) {
//                for (Node w : graph.getNodes()) {
//                    if (x == w) continue;
//                    if (graph.isAdjacentTo(w, x)) continue;
//
//                    try {
//
//                        // Look for a blocking set near x... so search from the side of w.
//                        Set<Node> blocking = RecursiveBlocking.blockPathsRecursively(graph, w, x, Set.of(), Set.of(), -1);
//
//                        if (blocking != null) {
//                            facts.add(new IndependenceFact(x, w, blocking));
//                        }
//                    } catch (InterruptedException e) {
//                        throw new RuntimeException(e);
//                    }
//
//                    allIndependenceFacts = facts;
//                }
//            }
//        } else if (setType == ConditioningSetType.RECURSIVE_ADJUSTMENT) {
//            if (graph.paths().existsDirectedCycle()) {
//                return null;
//            }
//
//            for (Node x : graph.getNodes()) {
//                for (Node w : graph.getNodes()) {
//                    if (x == w) continue;
////                    if (graph.isAdjacentTo(w, x)) continue;
//
//                    RecursiveAdjustment recursiveAdjustment = new RecursiveAdjustment(graph)
//                            .setUseHenckelPruning(false).setRaMode(RecursiveAdjustment.RaMode.O_COMPATIBLE);
//                    List<Set<Node>> adjustment = recursiveAdjustment.adjustmentSetsRB(x, w, "CPDAG", 1,
//                            4, 2, -1, true, Set.of(), Set.of());
//
//
//                    allIndependenceFacts.add(new IndependenceFact(x, w, adjustment.getFirst()));
//                }
//            }
//        } else {
//            allIndependenceFacts = getUniformIndependenceFacts(graph.getNodes(), order);
//        }
//        return allIndependenceFacts;
//    }

//    private Set<IndependenceFact> getUniformIndependenceFacts(List<Node> nodes, List<Node> order) {
//        Set<IndependenceFact> allIndependenceFacts = new HashSet<>();
//
//        for (int i = 0; i < nodes.size(); i++) {
//            for (int j = 0; j < nodes.size(); j++) {
//                if (i == j) continue;
//                Node x = nodes.get(i);
//                Node y = nodes.get(j);
//
//                Set<Node> z;
//
//                switch (setType) {
//                    case LOCAL_MARKOV:
//                        z = new HashSet<>();
//
//                        for (Node w : graph.getAdjacentNodes(x)) {
//                            if (graph.isParentOf(w, x)) {
//                                z.add(w);
//                            }
//                        }
//
//                        break;
//                    case PARENTS_AND_NEIGHBORS:
//                        z = new HashSet<>();
//
//                        for (Node w : graph.getAdjacentNodes(x)) {
//                            if (Edges.isUndirectedEdge(graph.getEdge(w, x))) {
//                                z.add(w);
//                            }
//
//                            if (graph.isParentOf(w, x)) {
//                                z.add(w);
//                            }
//                        }
//
//                        break;
////                    case ORDERED_LOCAL_MARKOV:
////                        if (order == null) throw new IllegalArgumentException("No valid order found.");
////                        z = new HashSet<>(graph.getAdjacentNodes(x));
////
////                        // Keep only the parents in Prefix(x)--i.e., nodes adjacent to x that are in Prefix(X)
////                        for (Node w : new ArrayList<>(z)) {
////                            int i1 = order.indexOf(x);
////                            int i2 = order.indexOf(w);
////
////                            if (i2 >= i1) {
////                                z.remove(w);
////                            }
////                        }
////
////                        break;
//                    case MARKOV_BLANKET:
//                        z = GraphUtils.markovBlanket(x, graph);
//                        break;
//                    default:
//                        throw new IllegalArgumentException("Unknown separation set type: " + setType);
//                }
//
//                if (x == y || z.contains(x) || z.contains(y)) continue;
//
//                if (findSmallestSubset && graph.paths().isMSeparatedFrom(x, y, z, false)) {
////                        z = removeExtraneousVariables(z, x, y, !isPdag);
//                    z = SepsetFinder.getSmallestSubset(x, y, z, new HashSet<>(), graph, !isPdag);
//                }
//
//                if (!checkNodeIndependenceAndConditioning(x, y, z)) {
//                    continue;
//                }
//
//                IndependenceFact fact = new IndependenceFact(x, y, z);
//                allIndependenceFacts.add(fact);
//            }
//        }
//
//        return allIndependenceFacts;
//    }


//    private @NotNull Set<Node> removeExtraneousVariables(Set<Node> z, Node x, Node y, boolean isPdag) {
//        Set<Node> _z = new HashSet<>(z);
//
//        do {
//            for (Node w : new HashSet<>(_z)) {
//                _z.remove(w);
//                if (!graph.paths().isMSeparatedFrom(x, y, _z, !isPdag)) {
//                    _z.add(w);
//                }
//            }
//
//            z = new HashSet<>(_z);
//        } while (!_z.equals(z));
//        return z;
//    }

    /**
     * Returns type of conditioning sets to use in the Markov check.
     *
     * @return The type of conditioning sets to use in the Markov check.
     * @see ConditioningSetType
     */
    public ConditioningSetType getSetType() {
        return this.setType;
    }

    /**
     * Sets the type of conditioning sets to use in the Markov check.
     *
     * @param setType The type of conditioning sets to use in the Markov check.
     * @see ConditioningSetType
     */
    public void setSetType(ConditioningSetType setType) {
        this.setType = setType;
    }

    /**
     * True if the checks should be parallelized. (Not always a good idea.)
     *
     * @param parallelized True if the checks should be parallelized.
     */
    public void setParallelized(boolean parallelized) {
        this.parallelized = parallelized;
    }

    /**
     * After the generateResults method has been called, this method returns the results for the Markov or dependency
     * check, depending on the value of the indep parameter.
     *
     * @param indep True for the Markov results, false for the dependency results.
     * @return The results for the Markov or dependency check.
     */
    public List<IndependenceResult> getResults(boolean indep) {
        if (indep) {
            return new ArrayList<>(this.resultsIndep);
        } else {
            return new ArrayList<>(this.resultsDep);
        }
    }

    /**
     * Returns the list of p-values for the given list of results.
     *
     * @param results The results.
     * @return Their p-values.
     */
    public List<Double> getPValues(List<IndependenceResult> results) {
        List<Double> pValues = new ArrayList<>();

        for (IndependenceResult result : results) {
            pValues.add(result.getPValue());
        }

        return pValues;
    }

    /**
     * Returns the FDR (False Discovery Rate) p-value cutoff for the given condition, using the
     * Benjamini-Hochberg procedure (or Benjamini-Yekutieli if negative correlation is assumed).
     * P-values at or below this cutoff may be judged significant while controlling the FDR at
     * the given level.
     *
     * @param alpha                The FDR level to control (e.g., 0.05).
     * @param indep                True for the Markov (implied independence) results, false for the
     *                             dependency results.
     * @param negativelyCorrelated True if the Benjamini-Yekutieli correction for arbitrary dependence
     *                             should be used, false for the Benjamini-Hochberg procedure.
     * @return The FDR p-value cutoff for this condition.
     */
    public double getFdrCutoff(double alpha, boolean indep, boolean negativelyCorrelated) {
        return getFdrCutoff(alpha, getResults(indep), negativelyCorrelated);
    }

    /**
     * Returns the FDR (False Discovery Rate) p-value cutoff for the given list of results, using the
     * Benjamini-Hochberg procedure (or Benjamini-Yekutieli if negative correlation is assumed).
     *
     * @param alpha                The FDR level to control (e.g., 0.05).
     * @param results              The results whose p-values are to be used.
     * @param negativelyCorrelated True if the Benjamini-Yekutieli correction for arbitrary dependence
     *                             should be used, false for the Benjamini-Hochberg procedure.
     * @return The FDR p-value cutoff for the given results.
     */
    public double getFdrCutoff(double alpha, List<IndependenceResult> results, boolean negativelyCorrelated) {
        return StatUtils.fdrCutoff(alpha, getPValues(results), negativelyCorrelated);
    }

    /**
     * Returns the fraction of dependent judgments for the given list of results.
     *
     * @param indep True for the Markov results, false for the dependency results.
     * @return The fraction of dependent judgments for this condition.
     */
    public double getFractionDependent(boolean indep) {
        if (indep) {
            return fractionDependentIndep;
        } else {
            return fractionDependentDep;
        }
    }

    /**
     * Calculates the fraction of dependent results.
     *
     * @param results the list of IndependenceResult objects
     * @return the fraction of dependent results as a double value
     */
    public double getFractionDependent(List<IndependenceResult> results) {
        int dependent = 0;

        for (IndependenceResult result : results) {
            if (result.isDependent() && !Double.isNaN(result.getPValue())) dependent++;
        }

        return dependent / (double) results.size();
    }

    /**
     * Returns the Kolmorogov-Smirnov p-value for the given list of results.
     *
     * @param indep True for the Markov results, false for the dependency results.
     * @return The Kolmorogov-Smirnov p-value for this condition.
     */
    public double getKsPValue(boolean indep) {
        if (indep) {
            return ksPValueIndep;
        } else {
            return ksPValueDep;
        }
    }

    /**
     * Returns the Anderson-Darling A^2 statistic for the given list of results.
     *
     * @param indep True if for implied independencies, false if for implied dependencies.
     * @return The Anderson-Darling A^2 statistic for the given list of results.
     */
    public double getAndersonDarlingA2(boolean indep) {
        if (indep) {
            return aSquaredIndep;
        } else {
            return aSquaredDep;
        }
    }

    /**
     * Returns the Anderson-Darling A^2* statistic for the given list of results.
     *
     * @param indep True if for implied independencies, false if for implied dependencies.
     * @return The Anderson-Darling A^2* statistic for the given list of results.
     */
    public double getAndersonDarlingA2Star(boolean indep) {
        if (indep) {
            return aSquaredStarIndep;
        } else {
            return aSquaredStarDep;
        }
    }

    /**
     * Returns the Anderson-Darling p-value for the given list of results.
     *
     * @param indep True if for implied independencies, false if for implied dependencies.
     * @return The Anderson-Darling p-value for the given list of results.
     */
    public double getAndersonDarlingP(boolean indep) {
        if (indep) {
            return andersonDarlingPIndep;
        } else {
            return andersonDarlingPDep;
        }
    }

    /**
     * Calculates and returns Fisher's combined p-value based on the specified dependence assumption.
     *
     * @param indep A boolean flag indicating whether the calculation assumes independence (true for independent
     *              assumption, false for dependent assumption).
     * @return The Fisher's combined p-value calculated under the specified dependence assumption.
     */
    public double getFisherCombinedP(boolean indep) {
        if (indep) {
            return fisherCombinedPIndep;
        } else {
            return fisherCombinedPDep;
        }
    }

    /**
     * Returns the Binomial p-value for the given list of results.
     *
     * @param indep True if for implied independencies, false if for implied dependencies.
     * @return The Binomial p-value for the given list of results.
     */
    public double getBinomialPValue_(boolean indep) {
        if (indep) {
            return binomialPIndep;
        } else {
            return binomialPDep;
        }
    }

    /**
     * Returns the number of tests for the given list of results.
     *
     * @param indep True if for implied independencies, false if for implied dependencies.
     * @return The number of tests for the given list of results.
     */
    public int getNumTests(boolean indep) {
        if (indep) {
            return numTestsIndep;
        } else {
            return numTestsDep;
        }
    }

    /**
     * Returns the variable with the given name.
     *
     * @param name The name of the variables.
     * @return The variable with the given name.
     */
    public Node getVariable(String name) {
        return cachedQueries.getVariable(name);
    }

    /**
     * Returns the independence test being used.
     *
     * @return This test.
     */
    public IndependenceTest getIndependenceTest() {
        return cachedQueries.getBaseTest();
    }

    /**
     * Sets the independence test to be used for determining independence between variables.
     *
     * @param test the independence test to be set
     * @throws IllegalArgumentException if the test parameter is null
     */
    /**
     * Returns the number of independence facts the graph implied under the conditioning set type at the last
     * result generation, or -1 if results have not been generated (or were generated by the all-subsets
     * route, which does not record this set). Zero here means there was nothing to check at all -- for
     * example, an empty graph -- which interfaces should say rather than showing empty tables.
     *
     * @return The number of implied facts, or -1.
     */
    public int getImpliedFactCount() {
        return this.allIndependenceFacts == null ? -1 : this.allIndependenceFacts.size();
    }

    /**
     * Returns the number of implied facts whose independence test threw an exception during the last result
     * generation. Each such fact was skipped and appears in no result table, so a nonzero count explains
     * missing (possibly all) results. Reset when results are generated with clear == true.
     *
     * @return The number of skipped facts.
     */
    public int getTestFailureCount() {
        return testFailureCount.get();
    }

    /**
     * Returns the message of the first such test failure, as an example for user-facing reporting, or null if
     * no failure has occurred since the last reset.
     *
     * @return The message, or null.
     */
    public String getTestFailureExample() {
        return testFailureExample.get();
    }

    /**
     * Sets the independence test used for the checks.
     *
     * @param test the independence test; may not be null.
     */
    public void setIndependenceTest(IndependenceTest test) {
        if (test == null) {
            throw new IllegalArgumentException("Independence test cannot be null.");
        }

        this.independenceTest = test;
        this.cachedQueries = new CachingIndependenceTest(test);
        this.testHoldsSubsample = false;
//        cachedQueries.setTest(test);  // clears caches, rebuilds mapping

        // Re-align the graph and the independence/conditioning node lists to the new test's variable
        // objects, by name. Some tests (e.g., DG-LRT) look their variables up by object identity, and a
        // test set after construction can carry different Node objects with the same names than the test
        // this check was constructed with (for example, a test built on an EM-estimated covariance matrix,
        // or a real test replacing a placeholder installed when construction failed). Without this, every
        // implied fact's test fails on such a swap.
        this.graph = GraphUtils.replaceNodes(this.graph, test.getVariables());

        if (this.independenceNodes != null) {
            this.independenceNodes = replaceNodesByName(this.independenceNodes, test.getVariables());
        }

        if (this.conditioningNodes != null) {
            this.conditioningNodes = replaceNodesByName(this.conditioningNodes, test.getVariables());
        }
    }

    /**
     * Returns a copy of the given node list in which each node is replaced by the same-named node from
     * newVariables where one exists; nodes with no same-named replacement are kept as they are.
     */
    private static List<Node> replaceNodesByName(List<Node> nodes, List<Node> newVariables) {
        Map<String, Node> byName = new HashMap<>();
        for (Node v : newVariables) byName.put(v.getName(), v);

        List<Node> out = new ArrayList<>(nodes.size());
        for (Node n : nodes) out.add(byName.getOrDefault(n.getName(), n));
        return out;
    }

    /**
     * Sets the percentage of all samples to use when resampling for each conditional independence test.
     *
     * @param fractionResample The fraction of all samples to use when resampling for each conditional independence test
     *                         (0 to 1).
     */
    public void setFractionResample(double fractionResample) {
        this.fractionResample = fractionResample;
    }

    /**
     * Returns the knowledge object for the Markov checker. This knowledge object should contain the tier knowledge for
     * the Markov checker. The last tier contains the possible X and Y for X _||_ Y | Z1,...,Zn, and the previous tiers
     * contain the possible Z1,...,Zn for X _||_ Y | Z1,...,Zn. Additional forbidden or required edges are ignored.
     *
     * @return The knowledge object.
     */
    public Knowledge getKnowledge() {
        return knowledge;
    }

    /**
     * Sets the knowledge object for the Markov checker. The knowledge object should contain the tier knowledge for the
     * Markov checker. The last tier contains the possible X and Y for X _||_ Y | Z1,...,Zn, and the previous tiers
     * contain the possible Z1,...,Zn for X _||_ Y | Z1,...,Zn. Additional forbidden or required edges are ignored.
     *
     * @param knowledge The knowledge object.
     */
    public void setKnowledge(Knowledge knowledge) {
        if (!(knowledge.getListOfExplicitlyForbiddenEdges().isEmpty() && knowledge.getListOfRequiredEdges().isEmpty())) {
            throw new IllegalArgumentException("Knowledge object for the Markov checker cannot contain required of " +
                    "explicitly forbidden edges; only tier knowledge is used. The last tier contains the possible X " +
                    "and Y for X _||_ Y | Z1,..,Zn, and the previous tiers contain the possible Z1,..,Zn for X _||_ Y " +
                    "| Z1,..,Zn.");
        }

        int lastTier = 0;

        for (int t = 0; t < knowledge.getNumTiers(); t++) {
            if (!knowledge.getTier(t).isEmpty()) {
                lastTier = t;
            }
        }

        List<String> independenceNames = knowledge.getTier(lastTier);

        List<String> conditioningNames = new ArrayList<>();

        // Assuming all named nodes go into thd conditioning set.
        for (int i = 0; i <= lastTier; i++) {
            conditioningNames.addAll(knowledge.getTier(i));
        }

        List<Node> independenceNodes = new ArrayList<>();
        for (String name : independenceNames) {
            Node variable = getVariable(name);
            if (variable != null) {
                independenceNodes.add(variable);
            }
        }

        List<Node> conditioningNodes = new ArrayList<>();
        for (String name : conditioningNames) {
            Node variable = getVariable(name);
            if (variable != null) {
                conditioningNodes.add(variable);
            }
        }

        this.independenceNodes = independenceNodes;
        this.conditioningNodes = conditioningNodes;

        this.knowledge = knowledge.copy();
    }

    /**
     * Generates the results for the given set of independence facts as a single record.
     *
     * @return The Markov check record.
     * @throws InterruptedException if the thread is interrupted
     * @see MarkovCheckRecord
     */
    public MarkovCheckRecord getMarkovCheckRecord() throws InterruptedException {
        setFractionResample(fractionResample);
        double adInd = getAndersonDarlingP(true);
        double adDep = getAndersonDarlingP(false);
        double ksInd = getKsPValue(true);
        double ksDep = getKsPValue(false);
        double fishInd = getFisherCombinedP(true);
        double fishDep = getFisherCombinedP(false);
        double binIndep = getBinomialPValue_(true);
        double binDep = getBinomialPValue_(false);
        double fracDepInd = getFractionDependent(true);
        double fracDepDep = getFractionDependent(false);
        int numTestsInd = getNumTests(true);
        int numTestsDep = getNumTests(false);
        return new MarkovCheckRecord(adInd, adDep, ksInd, ksDep, fishInd, fishDep, binIndep, binDep, fracDepInd, fracDepDep, numTestsInd, numTestsDep);
    }

    /**
     * Returns the Markov check record as a string.
     *
     * @return The Markov check record as a string.
     * @throws InterruptedException if the thread is interrupted
     * @see MarkovCheckRecord
     */
    public String getMarkovCheckRecordString() throws InterruptedException {
        NumberFormat nf = new DecimalFormat("0.000");
        MarkovCheckRecord record = getMarkovCheckRecord();

        return "Anderson-Darling p-value (indep): " + nf.format(record.adInd()) + "\n" +
                "Anderson-Darling p-value (dep): " + nf.format(record.adDep()) + "\n" +
                "Kolmogorov-Smirnoff p-value (indep): " + nf.format(record.ksInd()) + "\n" +
                "Kolmogorov-Smirnoff p-value (dep): " + nf.format(record.kdDep()) + "\n" +
                "Fisher combined p-value (indep): " + nf.format(record.fishInd()) + "\n" +
                "Fisher combined p-value (dep): " + nf.format(record.fishDep()) + "\n" +
                "Binomial p-value (indep): " + nf.format(record.binInd()) + "\n" +
                "Binomial p-value (dep): " + nf.format(record.binDep()) + "\n" +
                "Fraction of dependent judgments (indep): " + nf.format(record.fracDepInd()) + "\n" +
                "Fraction of dependent judgments (dep): " + nf.format(record.fracDepDep()) + "\n" +
                "Number of tests (indep): " + record.numTestsInd() + "\n" +
                "Number of tests (dep): " + record.numTestsDep();
    }

    /**
     * Returns the nodes that are possible X and Y for X _||_ Y | Z1,...,Zn.
     *
     * @return The nodes that are possible X and Y for X _||_ Y | Z1,...,Zn.
     */
    public List<Node> getIndependenceNodes() {
        return independenceNodes;
    }

    /**
     * Returns the nodes that are possible Z1,...,Zn for X _||_ Y | Z1,...,Zn.
     *
     * @return The nodes that are possible Z1,...,Zn for X _||_ Y | Z1,...,Zn.
     */
    public List<Node> getConditioningNodes() {
        return conditioningNodes;
    }

    /**
     * Generates the m-separation sets for the given list of independence facts. The m-separation sets are stored in the
     * msep and mconn sets.
     *
     * @param allIndependenceFacts The list of independence facts.
     * @param msep                 The set of m-separation facts.
     * @param mconn                The set of m-connection facts.
     * @param msepTest             The m-separation test.
     * @throws InterruptedException if any
     */
    private void generateMseps(List<IndependenceFact> allIndependenceFacts, Set<IndependenceFact> msep, Set<IndependenceFact> mconn,
                               MsepTest msepTest) throws InterruptedException {
        class IndCheckTask implements Callable<Pair<Set<IndependenceFact>, Set<IndependenceFact>>> {
            private final int index;
            private final List<IndependenceFact> facts;
            private final MsepTest msepTest;

            IndCheckTask(int index, List<IndependenceFact> facts, MsepTest test) {
                this.index = index;
                this.facts = facts;
                this.msepTest = test;
            }

            @Override
            public Pair<Set<IndependenceFact>, Set<IndependenceFact>> call() {
                Set<IndependenceFact> msep = new HashSet<>();
                Set<IndependenceFact> mconn = new HashSet<>();

                IndependenceFact fact = facts.get(index);

                Node x = fact.getX();
                Node y = fact.getY();
                Set<Node> z = fact.getZ();

                if (this.msepTest.isMSeparated(x, y, z)) {
                    msep.add(fact);
                } else {
                    mconn.add(fact);
                }

                return new Pair<>(msep, mconn);
            }
        }

        List<Callable<Pair<Set<IndependenceFact>, Set<IndependenceFact>>>> tasks = new ArrayList<>();

        for (int i = 0; i < allIndependenceFacts.size() /*&& !Thread.currentThread().isInterrupted()*/; i++) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }

            IndCheckTask task = new IndCheckTask(i, allIndependenceFacts, msepTest);

            if (!parallelized) {
                Pair<Set<IndependenceFact>, Set<IndependenceFact>> _results = task.call();
                msep.addAll(_results.getFirst());
                mconn.addAll(_results.getSecond());
            } else {
                tasks.add(task);
            }
        }

        if (parallelized) {
            int parallelism = Runtime.getRuntime().availableProcessors();
            ForkJoinPool pool = new ForkJoinPool(parallelism);

            List<Future<Pair<Set<IndependenceFact>, Set<IndependenceFact>>>> theseResults;
            theseResults = pool.invokeAll(tasks);

            for (Future<Pair<Set<IndependenceFact>, Set<IndependenceFact>>> future : theseResults) {
                try {
                    Pair<Set<IndependenceFact>, Set<IndependenceFact>> setPair = future.get();
                    msep.addAll(setPair.getFirst());
                    mconn.addAll(setPair.getSecond());
                } catch (InterruptedException | ExecutionException e) {
                    TetradLogger.getInstance().log(e.getMessage());
                }
            }

            pool.shutdown();
        }
    }

    /**
     * Generates the results for the given set of independence facts.
     *
     * @param facts The set of independence facts.
     * @param msep  True if for implied independencies, false if for implied dependencies.
     * @throws InterruptedException if any
     */
    private void generateResults(Set<IndependenceFact> facts, boolean msep) throws InterruptedException {
        class IndCheckTask implements Callable<Pair<Set<IndependenceResult>, Set<IndependenceResult>>> {
            private final int index;
            private final List<IndependenceFact> facts;
            private final IndependenceTest independenceTest;

            IndCheckTask(int index, List<IndependenceFact> facts, IndependenceTest test) {
                this.index = index;
                this.facts = facts;
//                this.independenceTest = test;

                if (test instanceof CachingIndependenceTest) {
                    this.independenceTest = ((CachingIndependenceTest) test).getBaseTest();
                } else {
                    this.independenceTest = test;
                }
            }

            @Override
            public Pair<Set<IndependenceResult>, Set<IndependenceResult>> call() {
                Set<IndependenceResult> resultsIndep = new HashSet<>();
                Set<IndependenceResult> resultsDep = new HashSet<>();
                independenceTest.setVerbose(false);

                IndependenceFact fact = facts.get(index);

                Node x = fact.getX();
                Node y = fact.getY();
                Set<Node> z = fact.getZ();

                if (independenceTest instanceof RowsSettable rowsSettable) {
                    try {
                        applyRows(rowsSettable);
                    } catch (RuntimeException e) {
                        // Setting rows can rebuild the test (an EM covariance estimate, for one), and that can be
                        // stopped by the user. A stop is not an error: leave the flag set so the loop below ends.
                        if (!isInterruption(e)) throw e;
                        Thread.currentThread().interrupt();
                        return new Pair<>(resultsIndep, resultsDep);
                    }
                }

                if (perFactEss && independenceTest instanceof EffectiveSampleSizeSettable) {
                    ((EffectiveSampleSizeSettable) independenceTest)
                            .setEffectiveSampleSize(perFactEffectiveSampleSize(fact));
                }

                addResult(resultsIndep, resultsDep, fact, x, y, z);
                return new Pair<>(resultsIndep, resultsDep);
            }

            private void addResult(Set<IndependenceResult> resultsIndep, Set<IndependenceResult> resultsDep,
                                   IndependenceFact fact, Node x, Node y, Set<Node> z) {

                // Turn off verbose
                independenceTest.setVerbose(false);
                IndependenceResult result;

                try {
                    result = independenceTest.checkIndependence(x, y, z);

                    if (verbose) {
                        TetradLogger.getInstance().log(result.toString());
                    }
                } catch (Exception e) {
                    // A stop by the user is not a failed test. Some tests clear the thread's interrupt flag when
                    // they throw, so set it again; the loop over the facts ends on it.
                    if (isInterruption(e)) {
                        Thread.currentThread().interrupt();
                        return;
                    }

                    e.printStackTrace();
                    TetradLogger.getInstance().warn("Error in independence test; not adding result: " + e.getMessage());
                    // Record the failure so interfaces can report how many facts were skipped and why,
                    // rather than silently showing fewer (possibly zero) results.
                    testFailureCount.incrementAndGet();
                    testFailureExample.compareAndSet(null, e.getMessage() == null ? e.toString() : e.getMessage());
                    return;
                }

                boolean indep = result.isIndependent();
                double pValue = result.getPValue();

                // A test that reports probabilities can only produce a negative value if something has gone
                // wrong, so that sanity filter is kept for those. A score wrapped as a test (ScoreIndTest)
                // reports a score DIFFERENCE in this slot, which is negative precisely when the fact holds;
                // applying the same filter there silently discarded every independent result, so the check
                // reported zero tests on the m-separation side and kept only the dependent ones -- whose
                // positive "p-values" then made Fisher's combined statistic negative and threw out of
                // StatUtils.getChiSquareP. Keep such results; the statistics that require calibrated
                // p-values are reported as NaN in calcStats instead.
                if (independenceTest.isPValueAProbability() && pValue < 0.0) {
                    return;
                }

                if (msep) {
                    resultsIndep.add(new IndependenceResult(fact, indep, pValue, Double.NaN));
                } else {
                    resultsDep.add(new IndependenceResult(fact, indep, pValue, Double.NaN));
                }
            }
        }

        // Per-fact ESS mutates shared test state per fact, so evaluation must be sequential.
        boolean parallelized = this.parallelized && !this.perFactEss;

        List<Callable<Pair<Set<IndependenceResult>, Set<IndependenceResult>>>> tasks = new ArrayList<>();

        for (int i = 0; i < facts.size() /*&& !Thread.currentThread().isInterrupted()*/; i++) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }

            IndCheckTask task = new IndCheckTask(i, new ArrayList<>(facts), cachedQueries);

            if (!parallelized) {
                Pair<Set<IndependenceResult>, Set<IndependenceResult>> _results = task.call();
                resultsIndep.addAll(_results.getFirst());
                resultsDep.addAll(_results.getSecond());
            } else {
                tasks.add(task);
            }
        }

        if (parallelized) {
            int parallelism = Runtime.getRuntime().availableProcessors();
            ForkJoinPool pool = new ForkJoinPool(parallelism);
            List<Future<Pair<Set<IndependenceResult>, Set<IndependenceResult>>>> theseResults;
            theseResults = pool.invokeAll(tasks);

            for (Future<Pair<Set<IndependenceResult>, Set<IndependenceResult>>> future : theseResults) {
                try {
                    resultsIndep.addAll(future.get().getFirst());
                    resultsDep.addAll(future.get().getSecond());
                } catch (InterruptedException | ExecutionException e) {
                    TetradLogger.getInstance().log(e.getMessage());
                }
            }

            pool.shutdown();
        }
    }

    private int getBootstrapEffectiveSampleSize(List<Integer> rows) {
        int[] ni = new int[rows.size()];

        for (int i = 0; i < ni.length; i++) {

            // Count the number of times the ith row appears in the bootstrap sample.
            ni[i] = 0;

            int rowi = rows.get(i);

            for (Integer row : rows) {
                if (row.equals(rowi)) {
                    ni[i]++;
                }
            }
        }

        // Now the effective sample size is (SUM(ni^2)^2 / SUM(ni^2)).
        double sum = 0.0;
        double sumSquared = 0.0;

        for (int j : ni) {
            sum += j;
            sumSquared += j * j;
        }

        double effectiveSampleSize = (sum * sum) / sumSquared;
        return (int) TMath.round(effectiveSampleSize);
    }

    /**
     * Calculates the statistics for the given list of results.
     *
     * @param indep True if for implied independencies, false if for implied dependencies.
     */
    private void calcStats(boolean indep) {
        List<IndependenceResult> results = new ArrayList<>(getResultsLocal(indep));

        boolean calibrated = providesCalibratedPValues();

        // The fraction of implied independencies the test rejects is well defined for EVERY test: ask the test
        // for its own verdict rather than thresholding a reported p-value. For a test that reports probabilities
        // this is identical to counting p <= alpha (that is exactly how such tests decide), and for a score
        // wrapped as a test it is the fraction the score judges dependent -- the one Markov-check statistic that
        // remains meaningful without calibrated p-values.
        int dependent = 0;

        for (IndependenceResult result : results) {
            if (!result.isIndependent()) dependent++;
        }

        List<Double> pValues = getPValues(results);

        GeneralAndersonDarlingTest _generalAndersonDarlingTest = new GeneralAndersonDarlingTest(pValues, new UniformRealDistribution(0, 1));

        double _aSquared = _generalAndersonDarlingTest.getASquared();
        double _aSquaredStar = _generalAndersonDarlingTest.getASquaredStar();

        // The uniformity null here is fully specified (Uniform(0, 1)); no parameters are estimated from the
        // p-values. The A-squared-star statistic carries Stephens' case-3 correction, which inflates A-squared by
        // (1 + 0.75/n + 2.25/n^2) to account for a mean and variance estimated from the sample, whereas getProbTail
        // is the asymptotic tail for the uninflated A-squared. Passing the inflated statistic to the uninflated
        // null therefore made p-values systematically too small: on exactly uniform p-values the test rejected at
        // about 9% at n = 5 and 8.5% at n = 6 against a nominal 5%, decaying to nominal as n grows (the inflation
        // is 1.24 at n = 5 but 1.004 at n = 200). Since the Markov check is often run on a handful of implied
        // independencies, the small-n regime is the common case. A-squared is the right statistic for this null.
        // Note this does NOT apply to normality testing with an estimated mean and variance, as in the Descriptive
        // Statistics dialog, where the case-3 correction is correct.
        // All four of these test the p-values against a Uniform(0, 1) null, so they are defined only when the
        // base test reports calibrated p-values. With a score wrapped as a test the reported values are score
        // differences; computing these anyway produced meaningless numbers (and Fisher's method threw).
        double adP = calibrated ? 1. - _generalAndersonDarlingTest.getProbTail(pValues.size(), _aSquared) : Double.NaN;
        double ksP = calibrated ? UniformityTest.getKsPValue(pValues, 0, 1) : Double.NaN;
        double fishP = calibrated ? getFisherCombinedPValue(results) : Double.NaN;
        double binP = calibrated ? getBinomialPValue_(pValues) : Double.NaN;

        // The A-squared statistics themselves are likewise computed against the Uniform(0, 1) null.
        if (!calibrated) {
            _aSquared = Double.NaN;
            _aSquaredStar = Double.NaN;
        }

        double fracDep = results.isEmpty() ? Double.NaN : (dependent / (double) results.size());
        int numTests = results.size();

        if (indep) {
            aSquaredIndep = _aSquared;
            aSquaredStarIndep = _aSquaredStar;
            andersonDarlingPIndep = adP;
            ksPValueIndep = ksP;
            fisherCombinedPIndep = fishP;
            binomialPIndep = binP;
            fractionDependentIndep = fracDep;
            numTestsIndep = numTests;
        } else {
            aSquaredDep = _aSquared;
            aSquaredStarDep = _aSquaredStar;
            andersonDarlingPDep = adP;
            ksPValueDep = ksP;
            fisherCombinedPDep = fishP;
            binomialPDep = binP;
            fractionDependentDep = fracDep;
            numTestsDep = numTests;
        }
    }

    /**
     * Returns a list of row indices for a subsample of the data set.
     *
     * @param v The fraction of the data set to use.
     * @return A list of row indices for a subsample of the data set.
     */
    private List<Integer> getSubsampleRows(double v) {
        int sampleSize = cachedQueries.getSampleSize();
        int subsampleSize = (int) TMath.floor(sampleSize * v);
        List<Integer> rows = new ArrayList<>(sampleSize);
        for (int i = 0; i < sampleSize; i++) {
            rows.add(i);
        }

        // A random subset of the rows, of the size asked for. Sorting it is a faster way of producing what a
        // scan for membership did before: the scan compared every row with every chosen row, and this is called
        // once for every fact.
        Collections.shuffle(rows);
        List<Integer> selectedRows = new ArrayList<>(rows.subList(0, subsampleSize));
        Collections.sort(selectedRows);

        return selectedRows;
    }

    /**
     * Gives the test the rows the current fact is to be tested on. With a fraction below 1 that is a fresh random
     * subsample for each fact. With a fraction of 1 the test is left as it was built, since every row is wanted
     * and the test already uses every row.
     *
     * <p>Before 2026-11-30 the rows were set for every fact whatever the fraction. Setting rows makes a test
     * discard what it computed from the whole data set, which had two effects at a fraction of 1. A test whose
     * setup is expensive paid for it once per fact: BF-LRT under the EM missing-data policy ran the whole EM
     * estimate for each fact. And Fisher Z dropped the covariance matrix it was built with and worked from the
     * rows, so under the EM policy the check was in fact run with test-wise deletion.</p>
     *
     * <p>If an earlier run at a fraction below 1 left a subsample in the test, the rows are set back to all of
     * them, once.</p>
     *
     * @param test The test, which can have its rows set.
     */
    private synchronized void applyRows(RowsSettable test) {
        if (fractionResample < 1.0) {
            test.setRows(getSubsampleRows(fractionResample));
            testHoldsSubsample = true;
        } else if (testHoldsSubsample) {
            test.setRows(getSubsampleRows(1.0));
            testHoldsSubsample = false;
        }
    }

    /**
     * Whether a throwable reports that the thread was interrupted: it is an InterruptedException, or has one among
     * its causes, or the thread's interrupt flag is set.
     *
     * @param t The throwable.
     * @return True if this is a stop and not a failure.
     */
    private static boolean isInterruption(Throwable t) {
        if (Thread.currentThread().isInterrupted()) return true;

        Throwable cur = t;
        int guard = 0;
        while (cur != null && guard++ < 100) {
            if (cur instanceof InterruptedException) return true;
            if (cur.getCause() == cur) break;
            cur = cur.getCause();
        }

        return false;
    }

    private List<Integer> getBootstrapRows(double v) {
        int sampleSize = cachedQueries.getSampleSize();
        int subsampleSize = (int) TMath.floor(sampleSize * v);

        // Draw a sample of size subsampleSize with replacement from the set of all rows.
        List<Integer> rows = new ArrayList<>(sampleSize);
        for (int i = 0; i < sampleSize; i++) {
            rows.add(i);
        }

        List<Integer> bootstrapRows = new ArrayList<>(subsampleSize);
        for (int i = 0; i < subsampleSize; i++) {
            bootstrapRows.add(rows.get(ThreadLocalRandom.current().nextInt(sampleSize)));
        }

        return bootstrapRows;
    }

    /**
     * Generates the results for the given set of independence facts, for both the Markov and dependency checks.
     *
     * @param msep  The set of m-separation facts.
     * @param mconn The set of m-connection facts.
     */
    private void generateResultsAllSubsets(Set<IndependenceFact> msep, Set<IndependenceFact> mconn) {
        try {
            generateResults(msep, true);
            generateResults(mconn, false);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Returns a Binomial p-value for the hypothesis that the distribution of p-values is not Uniform under the null
     * hypothesis. Values less than alpha imply non-uniform distributions.
     *
     * @param pValues The p-values.
     * @return The Binomial p-value for non-uniformity.
     */
    private double getBinomialPValue_(List<Double> pValues) {
        int n = pValues.size();
        double q = cachedQueries.getBaseTest().getAlpha();

        // Some IndependenceTest implementations do not have a meaningful alpha and signal this out of band:
        // ScoreIndTest returns -1 (its "p-value" is a score bump, not a probability) and IndTestIndependenceFacts
        // returns NaN. Feeding either to BinomialDistribution threw OutOfRangeException (for -1) or silently
        // produced NaN (for NaN), so guard explicitly and report the statistic as undefined instead.
        if (!isUsableAlpha(q) || n == 0) {
            return Double.NaN;
        }

        int k = (int) pValues.stream().filter(p -> p <= q).count();

        BinomialDistribution bd = new BinomialDistribution(n, q);

        double leftTail = bd.cumulativeProbability(k);
        double rightTail = 1.0 - bd.cumulativeProbability(k - 1);

        return TMath.min(1.0, 2.0 * TMath.min(leftTail, rightTail));
    }

    /**
     * Returns true just in case the given alpha can be used as a probability threshold. An independence test that
     * does not test at a level--a score wrapped as a test, or a test backed by an oracle of independence facts--
     * reports an alpha outside [0, 1] (currently -1 or NaN), and the p-value-threshold statistics of the Markov
     * check are undefined for it.
     *
     * @param alpha The alpha to check.
     * @return True if the alpha is usable as a threshold.
     */
    private static boolean isUsableAlpha(double alpha) {
        return !Double.isNaN(alpha) && alpha >= 0.0 && alpha <= 1.0;
    }

    /**
     * Returns true just in case the base independence test of this Markov check reports p-values that can be
     * compared against a threshold and tested for uniformity. This is false for score-based tests (whose
     * "p-values" are score differences and may be any real number) and for oracle tests. When this is false, the
     * fraction-dependent and binomial statistics are reported as {@link Double#NaN} rather than being computed from
     * values that are not p-values.
     *
     * @return True if the base test reports usable p-values.
     */
    public boolean providesCalibratedPValues() {
        IndependenceTest baseTest = cachedQueries.getBaseTest();
        return baseTest.isPValueAProbability() && isUsableAlpha(baseTest.getAlpha());
    }

    /**
     * Returns true just in case every value in the list can be read as a probability. The uniformity statistics
     * (Anderson-Darling, KS, Fisher's method) are defined only for p-values in [0, 1]; feeding them score
     * differences produces meaningless numbers at best and exceptions at worst (Fisher's method sums log(p), so
     * values above 1 make the combined chi-square negative).
     *
     * @param pValues The values to check.
     * @return True if all values lie in [0, 1] and none is NaN.
     */
    private static boolean allProbabilities(List<Double> pValues) {
        for (double p : pValues) {
            if (Double.isNaN(p) || p < 0.0 || p > 1.0) {
                return false;
            }
        }

        return true;
    }

    /**
     * Returns the list of results for the given condition.
     *
     * @param indep True if for implied independencies, false if for implied dependencies.
     * @return The list of results for the given condition.
     */
    private List<IndependenceResult> getResultsLocal(boolean indep) {
        if (indep) {
            return new ArrayList<>(this.resultsIndep);
        } else {
            return new ArrayList<>(this.resultsDep);
        }
    }

    /**
     * Checks if both nodes x and y are independent and if the set of conditioning nodes contains all elements of z.
     *
     * @param x Node to check for independence along with y.
     * @param y Node to check for independence along with x.
     * @param z Set of nodes to check if all are contained within the conditioning nodes.
     * @return true if x and y are in the independence nodes and all elements of z are in the conditioning nodes; false
     * otherwise.
     */
    private boolean checkNodeIndependenceAndConditioning(Node x, Node y, Set<Node> z) {
        List<Node> independenceNodes = getIndependenceNodes();
        return (independenceNodes.contains(x) && independenceNodes.contains(y)
                && new HashSet<>(getConditioningNodes()).containsAll(z));
    }

    /**
     * Checks whether the given graph is a CPDAG (Completed Partially Directed Acyclic Graph).
     *
     * @return true if the graph is a CPDAG, false otherwise
     */
    public boolean isPdag() {
        return isPdag;
    }

    /**
     * Calculates the Kolmogorov-Smirnov (KS) p-value for a list of independence test results.
     *
     * @param visiblePairs a list of IndependenceResult objects representing the observed values and expected values for
     *                     a series of tests
     * @return the KS p-value calculated using the list of independence test results
     */
    public double getKsPValue(List<IndependenceResult> visiblePairs) {
        List<Double> pValues = getPValues(visiblePairs);
        if (pValues.isEmpty() || !allProbabilities(pValues)) return Double.NaN;
        return UniformityTest.getKsPValue(pValues, 0.0, 1.0);
    }

    /**
     * Calculates the binomial p-value based on the list of visible pairs.
     *
     * @param visiblePairs a list of IndependenceResult representing the visible pairs.
     * @return the binomial p-value.
     */
    public double getBinomialPValue(List<IndependenceResult> visiblePairs) {
        List<Double> pValues = getPValues(visiblePairs);
        if (pValues.isEmpty() || !allProbabilities(pValues)) return Double.NaN;
        return getBinomialPValue_(pValues);
    }

    /**
     * Calculates the Anderson-Darling A2 value for a list of independence results.
     *
     * @param visiblePairs the list of independence results
     * @return the Anderson-Darling A2 value
     */
    public double getAndersonDarlingA2(List<IndependenceResult> visiblePairs) {
        List<Double> pValues = getPValues(visiblePairs);
        if (pValues.isEmpty() || !allProbabilities(pValues)) return Double.NaN;
        GeneralAndersonDarlingTest generalAndersonDarlingTest = new GeneralAndersonDarlingTest(pValues, new UniformRealDistribution(0, 1));
        return generalAndersonDarlingTest.getASquared();
    }

    /**
     * Calculates the Anderson-Darling p-value for a given list of independence results.
     *
     * @param visiblePairs the list of independence results
     * @return the Anderson-Darling p-value
     */
    public double getAndersonDarlingPValue(List<IndependenceResult> visiblePairs) {
        List<Double> pValues = getPValues(visiblePairs);
        if (pValues.isEmpty() || !allProbabilities(pValues)) return Double.NaN;
        GeneralAndersonDarlingTest generalAndersonDarlingTest = new GeneralAndersonDarlingTest(pValues, new UniformRealDistribution(0, 1));

        // A-squared, not A-squared-star: the null is a fully specified Uniform(0, 1) with no estimated
        // parameters, and getProbTail is the tail for the uninflated statistic. See calcStats for details.
        double aSquared = generalAndersonDarlingTest.getASquared();
        return 1. - generalAndersonDarlingTest.getProbTail(pValues.size(), aSquared);
    }

    /**
     * Calculates the combined p-value using Fisher's method for a given list of independence test results. Fisher's
     * method is used to combine independent p-values from multiple tests to determine overall significance.
     *
     * @param visiblePairs a list of IndependenceResult objects, each containing a p-value from an independence test
     * @return the combined p-value. If the inputs are invalid or computation fails, returns Double.NaN.
     */
    public double getFisherCombinedPValue(List<IndependenceResult> visiblePairs) {
        List<Double> pValues = getPValues(visiblePairs);

        // Fisher's method is defined only for p-values. A score wrapped as a test reports score differences,
        // for which log(p) is positive whenever the value exceeds 1 (and undefined when it is negative), making
        // the combined statistic negative and throwing out of StatUtils.getChiSquareP. Report the statistic as
        // undefined rather than computing it from values that are not p-values.
        if (!allProbabilities(pValues)) {
            return Double.NaN;
        }

        double sum = 0.0;

        for (double pValue : pValues) {
            sum += TMath.log(pValue);
        }

        double c = -2.0 * sum;
        int m = pValues.size();

        if (m > 0 && (Double.isNaN(c) || c == Double.NEGATIVE_INFINITY)) {
            return Double.NaN;
        } else if (m > 0 && c == Double.POSITIVE_INFINITY) {
            return 0.0;
        } else if (m > 0 && !(Double.isNaN(c))) {
            return StatUtils.getChiSquareP(2 * m, c);
        } else {
            return Double.NaN;
        }
    }

    /**
     * Adds a ModelObserver to the list of observers.
     *
     * @param observer the ModelObserver to be added
     */
    public void addObserver(ModelObserver observer) {
        observers.add(observer);
    }

    /**
     * Removes the specified observer from the list of observers.
     *
     * @param observer the observer to be removed
     */
    public void removeObserver(ModelObserver observer) {
        observers.remove(observer);
    }

    /**
     * Notifies all registered ModelObservers by invoking their update() method.
     */
    public void notifyObservers() {
        for (ModelObserver observer : observers) {
            observer.update();
        }
    }

    /**
     * Sets the flag indicating whether a smallest subset of each conditioning set yielding independence should be
     * reported.
     *
     * @param findSmallestSubset {@code true} if a smallest subset of each conditoning set yielding independence should
     *                           be reported, {@code false} otherwise
     */
    public void setFindSmallestSubset(boolean findSmallestSubset) {
        this.findSmallestSubset = findSmallestSubset;
    }

    public int getEffectiveSampleSize() {
        return ((EffectiveSampleSizeSettable) independenceTest).getEffectiveSampleSize();
    }

    @Override
    public void setEffectiveSampleSize(int sampleSize) {
        if (!(independenceTest instanceof EffectiveSampleSizeSettable)) {
            throw new IllegalArgumentException("The independence test does not support setting the sample size.");
        }

        ((EffectiveSampleSizeSettable) independenceTest).setEffectiveSampleSize(sampleSize);
    }

    /**
     * Sets whether each implied fact is tested at its own block-based effective sample size (see
     * {@link PerFactEss}). Requires block structure to have been given via
     * {@link #setEssBlockColumns(java.util.List)} or {@link #setEssBlockIds(int[])} before
     * results are generated, an independence test that implements
     * {@link EffectiveSampleSizeSettable}, and tabular data. When enabled, fact evaluation is
     * forced sequential, and any globally set effective sample size is overridden per fact.
     *
     * @param perFactEss True to enable per-fact effective sample sizes.
     */
    public void setPerFactEss(boolean perFactEss) {
        if (perFactEss) {
            if (!(independenceTest instanceof EffectiveSampleSizeSettable)) {
                throw new IllegalArgumentException(
                        "Per-fact ESS requires an independence test that supports setting the "
                        + "effective sample size; " + independenceTest.getClass().getSimpleName()
                        + " does not.");
            }
            if (!(independenceTest.getData() instanceof edu.cmu.tetrad.data.DataSet)) {
                throw new IllegalArgumentException("Per-fact ESS requires tabular data.");
            }
        }
        this.perFactEss = perFactEss;
        this.essCache.clear();
    }

    /**
     * Sets the columns whose distinct joint values define the blocks for per-fact effective
     * sample sizes (e.g., design or grouping variables identified by the data audit).
     *
     * @param essBlockColumns The block-defining column names.
     */
    public void setEssBlockColumns(java.util.List<String> essBlockColumns) {
        this.essBlockColumns = essBlockColumns == null ? null : new ArrayList<>(essBlockColumns);
        this.essBlockIds = null;
        this.essCache.clear();
    }

    /**
     * Sets the row-to-block assignment for per-fact effective sample sizes directly.
     *
     * @param essBlockIds One block id per row of the data.
     */
    public void setEssBlockIds(int[] essBlockIds) {
        this.essBlockIds = essBlockIds == null ? null : essBlockIds.clone();
        this.essBlockColumns = null;
        this.essCache.clear();
    }

    /**
     * The per-fact effective sample size for the given fact (cached; same fact always maps to
     * the same value).
     */
    private synchronized int perFactEffectiveSampleSize(IndependenceFact fact) {
        edu.cmu.tetrad.data.DataSet data = (edu.cmu.tetrad.data.DataSet) this.independenceTest.getData();
        if (this.essBlockIds == null && this.essBlockColumns != null) {
            this.essBlockIds = PerFactEss.blockIds(data, this.essBlockColumns);
        }
        if (this.essBlockIds == null) {
            throw new IllegalStateException("Per-fact ESS is enabled, but no block structure has "
                    + "been given; call setEssBlockColumns or setEssBlockIds first.");
        }
        return this.essCache.computeIfAbsent(fact,
                f -> PerFactEss.effectiveSampleSize(data, this.essBlockIds, f));
    }

    /**
     * Sets the maximum path length for relevant paths.
     *
     * @param maxLength the maximum path length for relevant paths
     */
    public void setMaxLength(int maxLength) {
        this.maxLength = maxLength;
    }

    /**
     * Sets the verbosity level for logging or output. By enabling or disabling verbose mode, this method allows the
     * control of detailed information display.
     *
     * @param verbose a boolean value where {@code true} enables verbose mode and {@code false} disables it
     */
    public void setVerbose(boolean verbose) {
        this.verbose = verbose;
    }

    /**
     * A single record for the results of the Markov check.
     *
     * @param adInd       The Anderson-Darling p-value for the independent case.
     * @param adDep       The Anderson-Darling p-value for the dependent case.
     * @param ksInd       The Kolmogorov-Smirnoff p-value for the independent case.
     * @param kdDep       The Kolmogorov-Smirnoff p-value for the dependent case.
     * @param fishInd     The Fisher combined p-value for the independent case.
     * @param fishDep     The Fisher combined p-value for the dependent case.
     * @param binInd      The Binomial p-value for the independent case.
     * @param binDep      The Binomial p-value for the dependent case.
     * @param fracDepInd  The fraction of dependent judgments for the independent case.
     * @param fracDepDep  The fraction of dependent judgments for the dependent case.
     * @param numTestsInd The number of tests for the independent case.
     * @param numTestsDep The number of tests for the dependent case.
     */
    public record MarkovCheckRecord(double adInd, double adDep,
                                    double ksInd, double kdDep,
                                    double fishInd, double fishDep,
                                    double binInd, double binDep,
                                    double fracDepInd, double fracDepDep,
                                    int numTestsInd, int numTestsDep) {
    }

    /**
     * Stores the set of m-separation facts and the set of m-connection facts for a graph, for the global check.
     */
    public static final class AllSubsetsIndependenceFacts {

        /**
         * {@link Set} of m-separation facts.
         */
        private final Set<IndependenceFact> msep;

        /**
         * {@link Set} of m-connection facts.
         */
        private final Set<IndependenceFact> mconn;

        /**
         * Constructor.
         *
         * @param msep  The set of m-separation facts.
         * @param mconn The set of m-connection facts.
         */
        public AllSubsetsIndependenceFacts(Set<IndependenceFact> msep, Set<IndependenceFact> mconn) {
            this.msep = msep;
            this.mconn = mconn;
        }

        /**
         * Returns a string representation of the m-separation facts.
         *
         * @return A string representation of the m-separation facts.
         */
        public String toStringIndep() {
            StringBuilder builder = new StringBuilder("All subsets independence facts:\n");

            for (IndependenceFact fact : msep) {
                builder.append(fact).append("\n");
            }

            return builder.toString();
        }

        /**
         * Returns a string representation of the m-connection facts.
         *
         * @return A string representation of the m-connection facts.
         */
        public String toStringDep() {
            StringBuilder builder = new StringBuilder("All subsets independence facts:\n");

            for (IndependenceFact fact : mconn) {
                builder.append(fact).append("\n");
            }

            return builder.toString();
        }

        /**
         * Returns the set of m-separation facts.
         *
         * @return The set of m-separation facts.
         */
        public List<IndependenceFact> getMsep() {
            return new ArrayList<>(msep);
        }

        /**
         * Returns the set of m-connection facts.
         *
         * @return The set of m-connection facts.
         */
        public List<IndependenceFact> getMconn() {
            return new ArrayList<>(mconn);
        }
    }
}
