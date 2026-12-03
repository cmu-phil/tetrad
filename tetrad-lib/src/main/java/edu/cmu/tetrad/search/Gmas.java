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

package edu.cmu.tetrad.search;

import edu.cmu.tetrad.data.ICovarianceMatrix;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.search.score.SemBicScore;
import edu.cmu.tetrad.search.utils.MagToPag;
import edu.cmu.tetrad.sem.RicfEjml;
import edu.cmu.tetrad.util.TetradLogger;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * GMAS: a latent-variable search that uses NO independence tests at all. A BOSS CPDAG is projected to a PAG and
 * then to its Zhang MAG, and that MAG is improved by steepest-ascent greedy search under the Gaussian MAG BIC
 * (RICF likelihood), moving only among legal MAGs. The final MAG is projected back to a PAG.
 * <p>
 * MOTIVATION. The GFCI/BFCI template starts from a CPDAG and can only DELETE, using tests to propose deletions and
 * to supply the sepsets that drive collider orientation. That template inherits two limits: it cannot restore an
 * adjacency the initializer missed, and a DAG over measured variables cannot express pure confounding, so a
 * latent common cause with no causal edge must be rendered as a directed edge. This search drops the tests and
 * works directly in MAG space, where both limits are liftable: the move set includes ADDITION and includes
 * changing an edge's TYPE (directed to bidirected and back), which is exactly the move BOSS structurally cannot
 * make.
 * <p>
 * MOVES. From the current MAG, for every ordered pair the search considers: deleting an existing edge; reversing a
 * directed edge; converting a directed edge to bidirected and a bidirected edge to directed (either orientation);
 * and, when {@link #setAllowAdditions(boolean)} is on (the default), adding a directed edge (either orientation)
 * or a bidirected edge between a non-adjacent pair. Every candidate is required to be a legal MAG; the highest
 * scoring improving candidate is applied, and the sweep repeats until no move improves the score.
 * <p>
 * SCORE. bic = 2 * logLik - c * k * ln(n), with logLik from RICF and k = p error variances plus one parameter per
 * edge (each directed or bidirected edge carries exactly one). Note that this score is INVARIANT across a Markov
 * equivalence class of MAGs -- equivalent MAGs impose the same constraints with the same parameter count -- so the
 * search cannot distinguish members of a class, and its output should be read as a class, which is what the final
 * projection to a PAG reports.
 * <p>
 * WHAT THIS IS NOT. This is a local search with no consistency guarantee: the move set is not known to connect an
 * arbitrary starting MAG to the true MAG's class, so the search can and will stop at local optima. It is offered
 * as a prototype for measuring whether score-only moves find anything the test-driven template misses, not as a
 * correct latent-variable search. Related published approaches include Claassen and Bucur (2022) and the
 * score-based MAG searches of Triantafillou and Tsamardinos, and of Ali and Richardson.
 *
 * @author josephramsey
 *
 * @deprecated As of 8.0.1. Too slow beyond small models and not in use; kept for the deprecated algcomparison
 * wrapper. For a test-free search of the same kind see
 * {@link edu.cmu.tetrad.search.work_in_progress.BossMagDescent}.
 */
@Deprecated(since = "8.0.1", forRemoval = false)
public final class Gmas implements IGraphSearch {

    /**
     * The score used by BOSS for the seed CPDAG.
     */
    private final Score score;
    /**
     * The covariance matrix used by RICF; resolved lazily from the score if not set.
     */
    private ICovarianceMatrix covarianceMatrix = null;
    /**
     * Penalty discount c in bic = 2 * logLik - c * k * ln(n) for the MAG score. Independent of the penalty
     * discount inside the BOSS score.
     */
    private double magPenaltyDiscount = 1.0;
    /**
     * Whether addition moves are considered. Off reduces the search to deletions and re-typings.
     */
    private boolean allowAdditions = true;
    /**
     * Maximum number of greedy sweeps, as a guard against pathological cycling.
     */
    private int maxSweeps = 100;
    /**
     * How many moves deep the search looks when the single-move sweep stalls. 1 is plain steepest ascent; 2 adds
     * a paired-move escape from single-move local optima. Higher values are not implemented.
     */
    private int lookaheadDepth = 2;
    /**
     * Cap on the number of FIRST moves expanded per stall, so the quadratic escape cannot run away on a large
     * graph. A cap on first moves rather than on composed pairs keeps the truncation deterministic under parallel
     * scoring: the first moves are expanded in the fixed order the generator produces them.
     */
    private int maxLookaheadFirstMoves = 500;
    /**
     * Whether the two-move escape considers ONLY triangle pairs: pairs whose two touched edges share a node and
     * whose far endpoints are adjacent (or coincide) in the pre-move MAG. The triangle case is the GFCI
     * situation -- a score-induced extra edge shields a collider, so the deletion and its accompanying
     * re-orientation lie in a common triangle -- and measured on 15-node problems it captures nearly all of the
     * repairs the full share-a-node escape finds, 2-3.6x faster. The speedup comes mostly from the FINAL,
     * failing escape: declaring a local optimum requires exhausting the neighbourhood, and the triangle
     * neighbourhood is far smaller. (A triangles-first-with-fallback design was tried and buys nothing, since
     * the fallback must still exhaust the full neighbourhood on exactly that final stall.) Off by default: the
     * full escape is the exact one, and the small accuracy cost of restricting it -- an occasional missed
     * non-triangle repair -- should be paid knowingly.
     */
    private boolean triangleEscapeOnly = false;
    /**
     * BOSS knobs.
     */
    // Default TRUE (2026-10-20): the hybrid relies on the BOSS CPDAG being an I-map, which BES guarantees under
    // faithfulness; see Params.USE_BES_DEFAULT_TRUE.
    private boolean useBes = true;
    private int numStarts = 1;
    private boolean useDataOrder = true;
    private Knowledge knowledge = new Knowledge();
    private boolean excludeSelectionBias = false;
    private boolean verbose = false;

    /**
     * Per-run tallies, reported unconditionally at the end of the search.
     */
    private final AtomicInteger tallyCandidates = new AtomicInteger();
    private final AtomicInteger tallyIllegal = new AtomicInteger();
    private final AtomicInteger tallyUnscorable = new AtomicInteger();
    private int tallyMovesApplied = 0;
    private int tallyPairEscapes = 0;
    private final AtomicInteger tallyPairsExamined = new AtomicInteger();

    /**
     * Constructor.
     *
     * @param score The score for BOSS. For the MAG score to be available this should be a score carrying a
     *              covariance matrix (e.g. SemBicScore), or the covariance should be set explicitly.
     */
    public Gmas(Score score) {
        if (score == null) {
            throw new NullPointerException("Score was null.");
        }

        this.score = score;
    }

    /**
     * Runs the search.
     *
     * @return The estimated PAG.
     * @throws InterruptedException If the thread is interrupted.
     */
    @Override
    public Graph search() throws InterruptedException {
        long t0 = System.currentTimeMillis();

        this.tallyCandidates.set(0);
        this.tallyIllegal.set(0);
        this.tallyUnscorable.set(0);
        this.tallyMovesApplied = 0;
        this.tallyPairEscapes = 0;
        this.tallyPairsExamined.set(0);

        List<Node> nodes = new ArrayList<>(score.getVariables());

        // ---- Seed: BOSS CPDAG -> PAG -> Zhang MAG. This is exactly LV-Heuristic's output, one step further on.
        Boss boss = new Boss(score);
        boss.setUseBes(useBes);
        boss.setNumStarts(numStarts);
        boss.setUseDataOrder(useDataOrder);
        boss.setVerbose(verbose);
        boss.setNumThreads(Runtime.getRuntime().availableProcessors());

        PermutationSearch permutationSearch = new PermutationSearch(boss);
        permutationSearch.setKnowledge(knowledge);

        // NOTE the argument: search(false) returns the DAG, search() the CPDAG. dagToPag requires a DAG -- it
        // projects through MagToPag, which rejects anything that is not a legal MAG, and a CPDAG's undirected
        // component can fail that check ("Not legal mag"). Passing the CPDAG happens to work on sparse problems
        // and throws on denser ones. This is also the idiom FcitSl uses for its own BOSS seed, so the seed PAG
        // here is exactly LV-Heuristic's output, which keeps the two comparable.
        Graph dag = permutationSearch.search(false);
        Graph seedPag = GraphTransforms.dagToPag(dag, excludeSelectionBias);
        Graph mag = GraphTransforms.zhangMagFromPag(seedPag);

        long tSeed = System.currentTimeMillis();

        Double currentBic = magBic(mag);

        if (currentBic == null) {
            TetradLogger.getInstance().warn("GMAS: the seed MAG could not be scored (no covariance, a selection "
                                           + "edge, or a singular fit); returning the seed PAG unchanged.");
            return GraphUtils.replaceNodes(seedPag, nodes);
        }

        if (verbose) {
            TetradLogger.getInstance().log("GMAS: seed MAG has " + mag.getNumEdges() + " edge(s), BIC "
                                           + currentBic + ".");
        }

        // ---- Steepest-ascent greedy search in MAG space.
        for (int sweep = 0; sweep < maxSweeps; sweep++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }

            Scored winner = bestOf(candidates(mag, nodes), currentBic);

            Graph bestGraph = winner == null ? null : winner.graph();
            double bestBic = winner == null ? currentBic : winner.bic();
            String bestMove = winner == null ? null : describe(mag, winner.graph());

            if (bestGraph == null && lookaheadDepth >= 2) {
                // Single-move stall. Some corrections need TWO moves that are individually non-improving --
                // adding a confounded pair's edge and then re-orienting around it, for instance -- so the
                // single-move optimum is not the end of the story. Search pairs before giving up.
                Graph pair = bestImprovingPair(mag, nodes, currentBic);

                if (pair != null) {
                    Double pairBic = magBic(pair);

                    if (pairBic != null && pairBic > currentBic) {
                        if (verbose) {
                            TetradLogger.getInstance().log("GMAS sweep " + (sweep + 1)
                                                           + ": two-move escape; BIC " + currentBic + " -> "
                                                           + pairBic + " (+" + (pairBic - currentBic) + ").");
                        }

                        mag = pair;
                        currentBic = pairBic;
                        tallyMovesApplied += 2;
                        tallyPairEscapes++;
                        continue;
                    }
                }
            }

            if (bestGraph == null) {
                if (verbose) {
                    TetradLogger.getInstance().log("GMAS: no improving move at sweep " + (sweep + 1)
                                                   + "; local optimum reached.");
                }
                break;
            }

            if (verbose) {
                TetradLogger.getInstance().log("GMAS sweep " + (sweep + 1) + ": " + bestMove
                                               + "; BIC " + currentBic + " -> " + bestBic
                                               + " (+" + (bestBic - currentBic) + ").");
            }

            mag = bestGraph;
            currentBic = bestBic;
            tallyMovesApplied++;
        }

        Graph pag = new MagToPag(mag).convert(false, excludeSelectionBias);

        refineWithKnowledge(pag);

        long t1 = System.currentTimeMillis();

        TetradLogger.getInstance().log("GMAS summary: seed MAG " + seedPag.getNumEdges()
                                       + " edge(s); moves applied = " + tallyMovesApplied
                                       + "; final MAG " + mag.getNumEdges() + " edge(s), BIC " + currentBic
                                       + "; two-move escapes = " + tallyPairEscapes
                                       + "; candidates examined = " + tallyCandidates.get()
                                       + ", pairs examined = " + tallyPairsExamined.get()
                                       + " (illegal " + tallyIllegal.get() + ", unscorable " + tallyUnscorable.get() + ")"
                                       + "; BOSS " + (tSeed - t0) + " ms, MAG search " + (t1 - tSeed) + " ms.");

        return GraphUtils.replaceNodes(pag, nodes);
    }

    /**
     * One candidate move: the resulting graph and the pair of nodes whose edge the move touched. The pair is what
     * lets the two-move lookahead pair a move only with moves that share a node with it.
     *
     * @param graph The graph resulting from the move.
     * @param a     One endpoint of the touched pair.
     * @param b     The other endpoint of the touched pair.
     */
    private record Move(Graph graph, Node a, Node b) {
        boolean touches(Node x, Node y) {
            return a == x || a == y || b == x || b == y;
        }
    }

    /**
     * The candidate neighbours of the current MAG under the move set: for each adjacent pair, deletion, reversal,
     * and type change; for each non-adjacent pair, addition as directed (either orientation) or bidirected. Each
     * candidate is a fresh graph; legality is checked by the caller.
     */
    private List<Move> candidates(Graph mag, List<Node> nodes) {
        return candidates(mag, nodes, null, null);
    }

    /**
     * As {@link #candidates(Graph, List)}, but when {@code restrictA} is non-null only moves TOUCHING
     * {@code restrictA} or {@code restrictB} are generated.
     * <p>
     * The two-move escape only ever uses touching moves, and building the full neighbourhood and then filtering
     * was the dominant cost of that search: at 20 nodes the full set is about 570 candidates, of which roughly
     * 120 touch a given pair, so more than three quarters of the graph copies were built only to be discarded.
     * Generating the restricted set directly is exact -- the same moves, in the same order.
     */
    private List<Move> candidates(Graph mag, List<Node> nodes, @Nullable Node restrictA, @Nullable Node restrictB) {
        List<Move> out = new ArrayList<>();

        boolean noKnowledge = knowledge.isEmpty();

        for (Edge e : mag.getEdges()) {
            Node x = e.getNode1();
            Node y = e.getNode2();

            if (restrictA != null && x != restrictA && x != restrictB && y != restrictA && y != restrictB) {
                continue;
            }

            // KNOWLEDGE: a required edge in either direction pins the adjacency, so neither the deletion nor any
            // move that changes what the edge asserts (reversal, re-typing) is admissible for a required directed
            // edge; and no move may create a directed edge that is forbidden. The seed respects knowledge via
            // BOSS, and with these guards no move can introduce a violation, so knowledge-consistency is
            // invariant across the whole search.
            boolean requiredXy = !noKnowledge && knowledge.isRequired(x.getName(), y.getName());
            boolean requiredYx = !noKnowledge && knowledge.isRequired(y.getName(), x.getName());

            // Delete.
            if (!requiredXy && !requiredYx) {
                Graph g = new EdgeListGraph(mag);
                g.removeEdge(e);
                out.add(new Move(g, x, y));
            }

            if (Edges.isDirectedEdge(e)) {
                Node tail = Edges.getDirectedEdgeTail(e);
                Node head = Edges.getDirectedEdgeHead(e);
                boolean requiredThis = !noKnowledge && knowledge.isRequired(tail.getName(), head.getName());

                // Reverse.
                if (!requiredThis && (noKnowledge || !knowledge.isForbidden(head.getName(), tail.getName()))) {
                    Graph g = new EdgeListGraph(mag);
                    g.removeEdge(e);
                    g.addDirectedEdge(head, tail);
                    out.add(new Move(g, x, y));
                }

                // Directed -> bidirected: the move BOSS cannot make, and the only way a pure latent common
                // cause can be expressed at all. A required directed edge asserts ancestry, which the
                // bidirected edge denies, so re-typing a required edge is inadmissible.
                if (!requiredThis) {
                    Graph g = new EdgeListGraph(mag);
                    g.removeEdge(e);
                    g.addBidirectedEdge(tail, head);
                    out.add(new Move(g, x, y));
                }
            } else if (Edges.isBidirectedEdge(e)) {
                // Bidirected -> directed, either orientation, neither into a forbidden direction.
                if (noKnowledge || !knowledge.isForbidden(x.getName(), y.getName())) {
                    Graph g = new EdgeListGraph(mag);
                    g.removeEdge(e);
                    g.addDirectedEdge(x, y);
                    out.add(new Move(g, x, y));
                }

                if (noKnowledge || !knowledge.isForbidden(y.getName(), x.getName())) {
                    Graph g = new EdgeListGraph(mag);
                    g.removeEdge(e);
                    g.addDirectedEdge(y, x);
                    out.add(new Move(g, x, y));
                }
            }
        }

        if (allowAdditions) {
            for (int i = 0; i < nodes.size(); i++) {
                for (int j = i + 1; j < nodes.size(); j++) {
                    Node x = nodes.get(i);
                    Node y = nodes.get(j);

                    if (mag.isAdjacentTo(x, y)) {
                        continue;
                    }

                    if (restrictA != null && x != restrictA && x != restrictB && y != restrictA && y != restrictB) {
                        continue;
                    }

                    // KNOWLEDGE: no addition may create a forbidden directed edge, and a required pair may only
                    // be restored as the required directed edge, not as a bidirected one.
                    boolean reqXy = !noKnowledge && knowledge.isRequired(x.getName(), y.getName());
                    boolean reqYx = !noKnowledge && knowledge.isRequired(y.getName(), x.getName());

                    if (noKnowledge || !knowledge.isForbidden(x.getName(), y.getName())) {
                        Graph g = new EdgeListGraph(mag);
                        g.addDirectedEdge(x, y);
                        out.add(new Move(g, x, y));
                    }

                    if (noKnowledge || !knowledge.isForbidden(y.getName(), x.getName())) {
                        Graph g = new EdgeListGraph(mag);
                        g.addDirectedEdge(y, x);
                        out.add(new Move(g, x, y));
                    }

                    if (!reqXy && !reqYx) {
                        Graph g = new EdgeListGraph(mag);
                        g.addBidirectedEdge(x, y);
                        out.add(new Move(g, x, y));
                    }
                }
            }
        }

        return out;
    }

    /**
     * A scored candidate. The index is carried so that ties are broken the same way a sequential scan would break
     * them -- by the earliest candidate -- which keeps the parallel search deterministic.
     */
    private record Scored(Graph graph, double bic, int index) {
    }

    /**
     * Scores the given moves in PARALLEL and returns the best LEGAL one strictly above {@code floor}, or null if
     * none is. Candidates are independent -- each owns its graph, the covariance matrix is read-only, and a fresh
     * RICF instance is used per fit -- so the parallelism changes no result: ties are broken by the lowest index,
     * exactly what a sequential scan keeping the first strict improvement would pick.
     * <p>
     * LAZY LEGALITY. The full MAG legality certificate is dominated by the MAXIMALITY half (an inducing-path
     * search over non-adjacent pairs), and it was being paid for every candidate. But maximality has no effect on
     * the FIT: an ancestral graph that happens to be non-maximal is still a perfectly well-defined RICF model
     * with the same likelihood and parameter count, so its BIC is computed identically. Only whether the graph is
     * ADMISSIBLE as a MAG depends on it. So candidates are filtered here by the cheap ANCESTRALITY check alone
     * (no directed cycles, no almost-directed cycles -- which RICF fitting presupposes), scored, sorted best
     * first, and the expensive maximality check is run only down that sorted list until the first fully legal
     * candidate is found -- typically one or two checks per sweep instead of one per candidate. The winner is
     * identical to checking every candidate up front: any non-maximal graph that outscored it would have been
     * rejected by the full check there too.
     */
    private @Nullable Scored bestOf(List<Move> moves, double floor) {
        List<Scored> improving = java.util.stream.IntStream.range(0, moves.size())
                .parallel()
                .mapToObj(i -> {
                    Graph g = moves.get(i).graph();

                    tallyCandidates.incrementAndGet();

                    if (!isAncestral(g)) {
                        tallyIllegal.incrementAndGet();
                        return null;
                    }

                    Double bic = magBic(g);

                    if (bic == null) {
                        tallyUnscorable.incrementAndGet();
                        return null;
                    }

                    return bic > floor ? new Scored(g, bic, i) : null;
                })
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingDouble(Scored::bic).reversed()
                        .thenComparing(Scored::index))
                .toList();

        // Full legality, lazily: walk the improving candidates best-first and commit the first legal one.
        for (Scored s : improving) {
            if (s.graph().paths().isLegalMag()) {
                return s;
            }

            tallyIllegal.incrementAndGet();
        }

        return null;
    }

    /**
     * The ANCESTRALITY half of MAG legality: no directed cycles and no almost-directed cycles. Checked per edge
     * by directed reachability, which is far cheaper than the maximality half of the full certificate; see
     * {@link #bestOf(List, double)} for how the two halves are split.
     */
    private boolean isAncestral(Graph g) {
        for (Edge e : g.getEdges()) {
            if (Edges.isDirectedEdge(e)) {
                Node tail = Edges.getDirectedEdgeTail(e);
                Node head = Edges.getDirectedEdgeHead(e);

                // A directed cycle exists iff some edge's head reaches its tail by a directed path.
                if (g.paths().existsDirectedPath(head, tail, -1)) {
                    return false;
                }
            } else if (Edges.isBidirectedEdge(e)) {
                Node x = e.getNode1();
                Node y = e.getNode2();

                // An almost-directed cycle exists iff some bidirected pair is also ordered by a directed path.
                if (g.paths().existsDirectedPath(x, y, -1) || g.paths().existsDirectedPath(y, x, -1)) {
                    return false;
                }
            }
        }

        return true;
    }

    /**
     * The best graph reachable by TWO moves from {@code mag} that scores above {@code currentBic}, or null if no
     * such pair is found. Called only when the single-move sweep has stalled.
     * <p>
     * Two restrictions keep this affordable and are the reason it is a heuristic escape rather than an exhaustive
     * depth-2 search. First, the second move must SHARE A NODE with the first: the corrections this is meant to
     * reach are local repairs around one edge -- add the edge a confounded pair needs, then fix the orientation it
     * forces on a neighbour -- and unrelated pairs of moves would each have to improve the score on their own,
     * which the single-move sweep has already ruled out. Second, the number of composed pairs is capped by
     * {@link #setMaxLookaheadPairs(int)}.
     * <p>
     * NOTE that the INTERMEDIATE graph need not be a legal MAG. Requiring it would defeat the purpose: the useful
     * pairs are exactly those whose first move is not on its own a step to a better legal model. Only the composed
     * result is required to be legal and scorable.
     */
    private @Nullable Graph bestImprovingPair(Graph mag, List<Node> nodes, double currentBic)
            throws InterruptedException {
        List<Move> firsts = candidates(mag, nodes);
        int limit = Math.min(firsts.size(), maxLookaheadFirstMoves);

        if (verbose && limit < firsts.size()) {
            TetradLogger.getInstance().log("GMAS: two-move escape considering the first " + limit
                                           + " of " + firsts.size() + " first moves.");
        }

        Graph best = null;
        double bestBic = currentBic;

        for (int i = 0; i < limit; i++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }

            Move m1 = firsts.get(i);

            // Only moves touching m1's pair are wanted, so generate only those rather than building the whole
            // neighbourhood and discarding most of it.
            List<Move> seconds = candidates(m1.graph(), nodes, m1.a(), m1.b());

            if (triangleEscapeOnly) {
                seconds.removeIf(m2 -> !closesTriangle(mag, m1, m2));
            }
            tallyPairsExamined.addAndGet(seconds.size());

            Scored winner = bestOf(seconds, bestBic);

            if (winner != null) {
                bestBic = winner.bic();
                best = winner.graph();
            }
        }

        return best;
    }

    /**
     * A short description of how {@code after} differs from {@code before}, for logging.
     */
    private String describe(Graph before, Graph after) {
        for (Edge e : after.getEdges()) {
            Edge e0 = before.getEdge(e.getNode1(), e.getNode2());

            if (e0 == null) {
                return "added " + e;
            }

            if (!e0.equals(e)) {
                return "changed " + e0 + " to " + e;
            }
        }

        for (Edge e : before.getEdges()) {
            if (after.getEdge(e.getNode1(), e.getNode2()) == null) {
                return "deleted " + e;
            }
        }

        return "no change";
    }

    /**
     * The Gaussian BIC of a MAG, 2 * logLik - c * k * ln(n), with logLik from RICF and k = p error variances plus
     * one parameter per edge. Returns null rather than throwing when the model cannot be fit.
     */
    private @Nullable Double magBic(Graph mag) {
        ICovarianceMatrix cov = resolveCovariance();

        if (cov == null) {
            return null;
        }

        int numEdges = 0;

        for (Edge e : mag.getEdges()) {
            if (Edges.isDirectedEdge(e) || Edges.isBidirectedEdge(e)) {
                numEdges++;
            } else {
                return null;   // RICF fits directed + bidirected only.
            }
        }

        double logLik;

        try {
            logLik = new RicfEjml().ricf(mag, cov).getLogLik();
        } catch (Exception e) {
            return null;
        }

        if (Double.isNaN(logLik) || Double.isInfinite(logLik)) {
            return null;
        }

        int p = cov.getDimension();
        int k = p + numEdges;
        int n = cov.getSampleSize();

        return 2.0 * logLik - magPenaltyDiscount * k * Math.log(n);
    }

    /**
     * The covariance matrix for RICF, from the explicit setting or from the score.
     */
    private @Nullable ICovarianceMatrix resolveCovariance() {
        if (covarianceMatrix != null) {
            return covarianceMatrix;
        }

        if (score instanceof SemBicScore semBic) {
            try {
                covarianceMatrix = semBic.getCovariances();
            } catch (Exception e) {
                covarianceMatrix = null;
            }
        }

        return covarianceMatrix;
    }

    /**
     * Sets the covariance matrix used by the MAG score explicitly.
     *
     * @param covarianceMatrix The covariance matrix.
     */
    public void setCovarianceMatrix(ICovarianceMatrix covarianceMatrix) {
        this.covarianceMatrix = covarianceMatrix;
    }

    /**
     * Sets the penalty discount c for the MAG score. Default 1 (classical BIC). Independent of the penalty
     * discount inside the BOSS score.
     *
     * @param magPenaltyDiscount The penalty discount; must be positive.
     */
    public void setMagPenaltyDiscount(double magPenaltyDiscount) {
        if (magPenaltyDiscount <= 0) {
            throw new IllegalArgumentException("MAG penalty discount must be positive: " + magPenaltyDiscount);
        }

        this.magPenaltyDiscount = magPenaltyDiscount;
    }

    /**
     * Sets whether addition moves are considered. Default true. Additions are what allow the search to restore an
     * adjacency BOSS missed; turning them off reduces the search to deletions and re-typings, which is the
     * comparison that isolates their contribution.
     *
     * @param allowAdditions True to consider additions.
     */
    public void setAllowAdditions(boolean allowAdditions) {
        this.allowAdditions = allowAdditions;
    }

    /**
     * Sets how many moves deep the search looks when the single-move sweep stalls. 1 is plain steepest ascent; 2
     * (the default) adds a paired-move escape, which is what allows corrections whose two halves are individually
     * non-improving -- adding a confounded pair's edge and re-orienting around it, for instance.
     *
     * @param lookaheadDepth 1 or 2.
     */
    public void setLookaheadDepth(int lookaheadDepth) {
        if (lookaheadDepth < 1 || lookaheadDepth > 2) {
            throw new IllegalArgumentException("Lookahead depth must be 1 or 2: " + lookaheadDepth);
        }

        this.lookaheadDepth = lookaheadDepth;
    }

    /**
     * Whether the edges touched by the two moves close a triangle in the pre-move MAG: they share a node, and
     * their far endpoints are adjacent (or coincide, the two-moves-on-one-edge case).
     */
    private static boolean closesTriangle(Graph mag, Move m1, Move m2) {
        Node f1;
        Node f2;

        if (m2.a() == m1.a()) {
            f1 = m1.b(); f2 = m2.b();
        } else if (m2.a() == m1.b()) {
            f1 = m1.a(); f2 = m2.b();
        } else if (m2.b() == m1.a()) {
            f1 = m1.b(); f2 = m2.a();
        } else if (m2.b() == m1.b()) {
            f1 = m1.a(); f2 = m2.a();
        } else {
            return false;
        }

        return f1 == f2 || mag.isAdjacentTo(f1, f2);
    }

    /**
     * Stamps background knowledge onto the output PAG's marks, as StarFci's refineWithKnowledge does. The
     * committed MAG satisfies the knowledge, but MagToPag reports only marks invariant across the whole Markov
     * equivalence class, and other class members need not satisfy the knowledge -- so a required tail comes back
     * as a circle. Refining narrows the reported class to its knowledge-consistent members: a required a -> b is
     * stamped as tail at a, arrow at b; a forbidden a -> b with a circle at a is stamped with an arrow at a
     * (a is not an ancestor of b along that edge).
     */
    private void refineWithKnowledge(Graph pag) {
        if (knowledge.isEmpty()) {
            return;
        }

        for (Edge e : new ArrayList<>(pag.getEdges())) {
            Node a = e.getNode1();
            Node b = e.getNode2();

            for (int flip = 0; flip < 2; flip++) {
                Node u = flip == 0 ? a : b;
                Node v = flip == 0 ? b : a;

                if (knowledge.isRequired(u.getName(), v.getName())) {
                    pag.setEndpoint(u, v, Endpoint.ARROW);
                    pag.setEndpoint(v, u, Endpoint.TAIL);
                } else if (knowledge.isForbidden(u.getName(), v.getName())
                           && pag.getEndpoint(v, u) == Endpoint.CIRCLE) {
                    pag.setEndpoint(v, u, Endpoint.ARROW);
                }
            }
        }
    }

    /**
     * Sets whether the two-move escape considers only triangle pairs. Default false (the exact, full escape).
     * See the field javadoc for the tradeoff.
     *
     * @param triangleEscapeOnly True to restrict the escape to triangle pairs.
     */
    public void setTriangleEscapeOnly(boolean triangleEscapeOnly) {
        this.triangleEscapeOnly = triangleEscapeOnly;
    }

    /**
     * Sets the cap on the number of first moves expanded per stall by the two-move escape.
     *
     * @param maxLookaheadFirstMoves The cap.
     */
    public void setMaxLookaheadFirstMoves(int maxLookaheadFirstMoves) {
        this.maxLookaheadFirstMoves = maxLookaheadFirstMoves;
    }

    /**
     * Superseded by {@link #setMaxLookaheadFirstMoves(int)}, which caps first moves rather than composed pairs so
     * that truncation stays deterministic under parallel scoring. Retained so existing callers still compile; the
     * value is not used.
     *
     * @param maxLookaheadPairs Ignored.
     * @deprecated Use {@link #setMaxLookaheadFirstMoves(int)}.
     */
    @Deprecated
    public void setMaxLookaheadPairs(int maxLookaheadPairs) {
        // No longer used; see setMaxLookaheadFirstMoves.
    }

    /**
     * Sets the maximum number of greedy sweeps.
     *
     * @param maxSweeps The maximum.
     */
    public void setMaxSweeps(int maxSweeps) {
        this.maxSweeps = maxSweeps;
    }

    /**
     * Sets whether BES is used in BOSS.
     *
     * @param useBes True to use BES.
     */
    public void setUseBes(boolean useBes) {
        this.useBes = useBes;
    }

    /**
     * Sets the number of BOSS starts.
     *
     * @param numStarts The number of starts.
     */
    public void setNumStarts(int numStarts) {
        this.numStarts = numStarts;
    }

    /**
     * Sets whether BOSS uses the data order.
     *
     * @param useDataOrder True to use the data order.
     */
    public void setUseDataOrder(boolean useDataOrder) {
        this.useDataOrder = useDataOrder;
    }

    /**
     * Sets the background knowledge. Knowledge is respected in BOTH stages: BOSS receives it for the seed, and
     * the MAG-space move generator refuses any move that would delete or re-type a required directed edge or
     * create a forbidden one (explicitly forbidden or forbidden by tiers). Since the seed is knowledge-consistent
     * and no admissible move can introduce a violation, the output is knowledge-consistent by invariance. NOTE
     * the limits: knowledge here constrains EDGES; it does not forbid directed PATHS from later to earlier tiers
     * that pass through admissible edges (BOSS's seed makes these unlikely but the moves do not re-check them),
     * and circle marks in the output PAG are not refined against knowledge as StarFci's refineWithKnowledge
     * does.
     *
     * @param knowledge The knowledge.
     */
    public void setKnowledge(Knowledge knowledge) {
        this.knowledge = new Knowledge(knowledge);
    }

    /**
     * Sets whether selection bias is excluded in the projections.
     *
     * @param excludeSelectionBias True to exclude it.
     */
    public void setExcludeSelectionBias(boolean excludeSelectionBias) {
        this.excludeSelectionBias = excludeSelectionBias;
    }

    /**
     * Sets whether verbose output is printed.
     *
     * @param verbose True for verbose output.
     */
    public void setVerbose(boolean verbose) {
        this.verbose = verbose;
    }
}
