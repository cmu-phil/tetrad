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

import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.search.score.GraphScore;
import edu.cmu.tetrad.search.score.Score;
import edu.cmu.tetrad.search.test.CachedIndependenceQueries;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.search.test.MsepTest;
import edu.cmu.tetrad.search.utils.*;
import edu.cmu.tetrad.util.MillisecondTimes;
import edu.cmu.tetrad.util.SublistGenerator;
import edu.cmu.tetrad.util.TetradLogger;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.function.Consumer;

import static edu.cmu.tetrad.search.utils.SearchCancellation.*;

/**
 * The FCI Targeted Testing (FCIT) algorithm: learns a PAG from observational data
 * with latent variables. BOSS/GRaSP supplies the initial CPDAG; its DAG member is
 * projected to the initial Markov PAG G_0 (dagToPag); a testing phase then removes
 * spurious edges one at a time, retaining a removal only when the from-scratch
 * reorientation passes the PAG legality check, and closes with a saturating pass.
 *
 * <p><b>Conformance to the RB paper's theory.</b> This implementation realizes the
 * FCIT (PAG -&gt; PAG) procedure of the Algorithmic Consequences section:</p>
 *
 * <ol>
 * <li><b>Deletion step (Def. rb-step).</b> Each candidate removal is proposed by a
 *     single shared sweep ({@link #sweepForSepset}): recursive blocking supplies a
 *     base blocking set; a not-followed (NF) outer layer enumerates subsets of the
 *     ambiguous (circle-bearing) members of that set; an inner layer enumerates
 *     removals over the whole base (common neighbors first) and additions over
 *     common neighbors omitted from the base. Every candidate is adjudicated by the
 *     independence test; the graph view only proposes, never decides.</li>
 *
 * <li><b>Conflict-driven mark-flip escalation (Rem. mark-flip).</b> When the sweep
 *     against the live, marked PAG finds nothing, the walk reports the arrowheads
 *     its blocked-collider verdicts relied on, and the sweep is re-run on views
 *     that each distrust exactly one of those marks (arrowhead -&gt; circle). This
 *     repairs the displacement mechanism -- a propagated unsound arrowhead whose
 *     false definite collider hides the true blocker -- with hypotheses nominated
 *     by the failure itself, bounded by the load-bearing marks encountered rather
 *     than by any pool's powerset.</li>
 *
 * <li><b>Recorded, not live (P1/P2).</b> Committed separators live in
 *     {@link #sepsets}; separators recorded by R4 during a candidate reorientation
 *     are written to a per-candidate scratch copy of that map, adopted wholesale on
 *     commit and discarded wholesale on revert, so no entry recorded against a
 *     rejected state survives. Unrecorded R4 endpoint pairs are additionally
 *     computed against the frozen initial PAG G_0 (setSepsetGraph), never the live
 *     mid-reorientation graph.</li>
 *
 * <li><b>Saturating pass (Cor. saturation / Thm. algorithm, phase 2).</b> When no
 *     single-edge removal commits, every still-adjacent pair whose separator has
 *     been test-confirmed (the {@link #foundSepsets} record, which survives
 *     reverts) is deleted simultaneously and the graph reoriented once from
 *     scratch. Under the oracle and out-of-B coverage the result is the legal
 *     Markov PAG G*; the pass is therefore accepted when legal, and a loud
 *     diagnostic is emitted when it is not (finite-sample test error, coverage
 *     failure, or a bug -- exactly what an oracle harness should catch).</li>
 *
 * <li><b>Detection and discharge.</b> The final scan over discriminating-path legs
 *     confirms spuriousness by the same sweep plus the test (never by a graphical
 *     proposal alone); a newly confirmed leg is recorded and fed back to the
 *     removal/saturation machinery. Indeterminate outcomes (deadline expiries,
 *     cap truncations) are propagated into the final report rather than the graph
 *     being certified phantom-free (Rem. three-valued / Rem. one-copy).</li>
 *
 * <li><b>Determinism.</b> All candidate lists are name-sorted, edges are scanned in
 *     a canonical order, and only the winning (lowest-index) speculative search of
 *     each parallel lookahead phase records its separator, so the recorded
 *     separator for a pair is a deterministic function of the committed history --
 *     the one-canonical-separator convention.</li>
 *
 * <li><b>Cancellation.</b> The search is interruptible, and interruption is reported
 *     as an {@link InterruptedException} rather than as any kind of search result. The
 *     caller's interrupt flag is the single source of truth: the sequential phases
 *     check their own thread at each loop head, and the parallel lookahead's tasks
 *     poll the flag of the thread that called {@link #search()}, since a pool worker
 *     cannot observe another thread's interrupt through {@code Thread.currentThread()}.
 *     No phase converts an interrupt into a legality verdict or memoizes one.</li>
 * </ol>
 *
 * @author josephramsey
 */
public final class Fcit implements IGraphSearch {

    /**
     * Canonical node order for candidate enumeration (Def. rb-step's
     * "lexicographic over name-sorted nodes").
     */
    private static final Comparator<Node> NODE_ORDER = Comparator.comparing(Node::getName);
    /**
     * Canonical edge order for the sweep scan and the saturating pass.
     */
    private static final Comparator<Edge> EDGE_ORDER =
            Comparator.comparing(Fcit::minName).thenComparing(Fcit::maxName);
    /**
     * Whether the constructor wraps the supplied test in
     * {@link CachedIndependenceQueries}. Static because it must be decided
     * before construction. Set false for tests with internal randomness where
     * repeated-query consistency is not wanted.
     */
    public static boolean useTestCache = true;
    /**
     * The independence test.
     */
    private final IndependenceTest test;
    /**
     * The score.
     */
    private final Score score;
    /**
     * The list of selection nodes in the graph.
     */
    private final List<Node> selection;
    /**
     * Counts conditional independence checks, broken down by call site, so we can
     * measure how many tests the recursive-blocking optimization saves.
     */
    private final IndependenceCheckCounter checkCounter = new IndependenceCheckCounter();
    /**
     * Separators discovered for a pair during any sweep, kept across rounds and
     * across reverts. Distinct from {@link #sepsets}, which records only committed
     * (legal-PAG) separations. Because X _||_ Y | S is a property of the data, not
     * the current PAG, a set that separated a pair once still separates it;
     * reusing it keeps a pair's recorded sepset stable across rounds instead of
     * being re-derived (and possibly differing) each time the edge is reconsidered
     * after a reverted removal. This is also the confirmed-spurious record the
     * saturating pass deletes from.
     *
     * <p>Concurrency: written only from sequential code (the winner of a parallel
     * lookahead phase, and the sequential detection scan); read concurrently
     * during the parallel phase, during which there are no writes.</p>
     */
    private final Map<Set<Node>, Set<Node>> foundSepsets = new HashMap<>();
    /**
     * Pairs whose two-view sweep exhausted without a separator, and the graph
     * version at which that happened. Consulted before re-sweeping.
     * Concurrent because {@code findIndependenceCheckRecursive} runs inside the
     * parallel lookahead.
     */
    private final Map<Set<Node>, Long> sweepFailedAt = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * The positive counterpart of {@link #sweepFailedAt}: pairs whose search found a separator, with the separator
     * and the graph version at which it was found. The search is a function of the graph, so while the version is
     * unchanged a repeat search returns this same separator, and reading it back changes no result. It matters
     * after a reverted removal, when the rest of the edge list is searched again on an unchanged graph: without
     * this, every speculative search that found a separator but lost to an earlier edge is repeated in full,
     * mark-flip views included. An entry is a fact about one graph version only, never a cross-round record;
     * {@link #foundSepsets} remains winner-only. Concurrent because the parallel lookahead writes it, one task
     * per pair. Cleared at the start of each search. With a wall-clock timeout a repeat search is not reproducible
     * in any case; the stored separator is still test-confirmed.
     */
    private final Map<Set<Node>, FoundAt> sweepFoundAt = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * Per pair, the universes U = (blocking set) union (common neighbors) whose every subset (up to the depth cap)
     * has been tested and found dependent for that pair. Unlike {@link #sweepFailedAt} this is a fact about the
     * data, not the graph: it survives commits and holds on every mark-flip view. With the add and remove caps
     * unlimited, the candidates the sweep generates for one blocking set are exactly the subsets of its universe,
     * so a blocking set whose universe is contained in a recorded one can only propose sets already known
     * dependent, and skipping it leaves the first confirmed separator in canonical order unchanged. Only maximal
     * universes are kept. Cleared at the start of each search, since the depth cap may change between runs.
     * Written from the parallel lookahead, one task per pair; the list type covers the sequential callers too.
     */
    private final Map<Set<Node>, List<Set<Node>>> exhaustedUniverses = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * Memo of candidate states already found ILLEGAL, keyed by
     * (skeleton signature, sepset signature). The from-scratch reorientation and
     * the legality check are together a deterministic function of that pair
     * (knowledge, seed colliders, and the test being fixed for the run), so a
     * state that failed once fails again. Only failures are memoized: a legal
     * candidate is committed at once and its state never recurs, and skipping
     * its reorientation would discard the oriented graph we need.
     *
     * <p>Diagnostic value beyond speed: if reorientation were not in fact
     * deterministic -- residual hash-order dependence in FciOrient, say -- this
     * memo freezes whichever verdict arrived first, so a run that differs with
     * the memo on and off is evidence of exactly that bug. The
     * {@code auditLegalityMemo} flag turns the memo into such an audit.</p>
     */
    private final Map<String, Boolean> illegalStates = new HashMap<>();
    /**
     * Monotone counter bumped on every graph-changing commit. Sweep results are
     * a function of the graph, so a definite not-found remains valid until this
     * changes.
     */
    private volatile long graphVersion = 0L;
    /**
     * Committed separation sets: one entry per pair whose edge was removed by a
     * committed (legal) deletion, plus R4-time separators recorded along the
     * committed sequence. Reassigned wholesale on commit (scratch adoption); see
     * {@link #tryToModifyGraph} and {@link #saturatingPass}.
     */
    private SepsetMap sepsets = new SepsetMap();
    /**
     * When true, the legality memo is consulted but not trusted: every hit is
     * recomputed and a mismatch is logged. Use to verify that reorientation is
     * deterministic; leave false in production.
     */
    private boolean auditLegalityMemo = false;
    /**
     * The background knowledge.
     */
    private Knowledge knowledge = new Knowledge();
    /**
     * The algorithm to use to get the initial CPDAG.
     */
    private START_WITH startWith = START_WITH.BOSS;
    /**
     * The number of starts for GRaSP/BOSS.
     */
    private int numStarts = 1;
    /**
     * Flag indicating whether to use data order.
     */
    private boolean useDataOrder = true;
    /**
     * Whether GRaSP, when used as the starting algorithm, should use the Raskutti-Uhler test-based method
     * instead of the score-based method.
     */
    private boolean graspUseRaskuttiUhler = false;
    /**
     * Whether BES should be used inside BOSS.
     */
    // Default TRUE (2026-10-20): the hybrid relies on the BOSS CPDAG being an I-map, which BES guarantees under
    // faithfulness; see Params.USE_BES_DEFAULT_TRUE.
    private boolean useBes = true;
    /**
     * True iff verbose output should be printed.
     */
    private boolean superVerbose = false;
    /**
     * Whether the FCI orientation engine logs its rule-by-rule output (R1-R4 firings,
     * discriminating-path stamps). OR'd with superVerbose for the engine only, so it can be
     * enabled from the interface without the full superVerbose narration, and superVerbose
     * alone behaves exactly as before.
     */
    private boolean logFinalOrientations = false;
    /**
     * The final-orientation machinery (R0-R10 with the test-based R0/R4 strategy).
     */
    private FciOrient fciOrient = null;
    /**
     * The R0/R4 strategy in use, held so its sepset map can be repointed at the
     * per-candidate scratch map and back (the P1 discipline).
     */
    private R0R4StrategyTestBased r0r4Strategy = null;
    /**
     * Unshielded colliders of the seed CPDAG's PAG (the sound seed colliders of
     * the reachability theory), recalled into every from-scratch reorientation.
     */
    private Set<Triple> initialColliders;
    /**
     * Whether the Zhang complete rule set should be used.
     */
    private boolean completeRuleSetUsed = true;
    /**
     * The depth of search (maximum conditioning-set size), -1 unlimited.
     */
    private int depth = -1;
    /**
     * True just in case good and restored changes are printed.
     */
    private boolean verbose = false;
    /**
     * The evolving PAG.
     */
    private @NotNull Graph pag = new EdgeListGraph();
    /**
     * Whether the graph replication (time-lag) wrapper is active.
     */
    private boolean replicatingGraph = false;
    /**
     * Whether selection bias handling is excluded.
     */
    private boolean excludeSelectionBias = false;
    /**
     * Maximum recursion depth for recursive blocking. TODO: make a parameter.
     */
    private int recursiveDepth = -1;
    /**
     * BFS-shell radius for recursive blocking's conditioning pool (-1 unlimited).
     */
    private int rbRadius = -1;
    /**
     * Maximum discriminating-path length (-1 unlimited).
     */
    private int maxDiscriminatingPathLength = -1;
    /**
     * Per-edge (and per-pair, in detection) search budget in ms, -1 unlimited.
     * NOTE: wall-clock, hence nondeterministic across runs under varying load.
     * For reproducible experiments prefer {@link #maxTestsPerPair}.
     */
    private long timeout = -1L;
    /**
     * Cap on the size of not-followed subsets in the sweep's outer layer, -1
     * unlimited. The outer layer is a powerset over the ambiguous nodes, so this
     * is the strongest single lever: 2^|A| RB calls become O(|A|^k). Withholding
     * many nodes at once is rarely what finds a separator, so small values (2-3)
     * retain most of the reach at a fraction of the cost -- but the family is no
     * longer the one Def. rb-step specifies, and coverage arguments over
     * labelings of B no longer apply.
     */
    private int sweepNfMaxSize = -1;
    /**
     * Cap on the size of addition subsets in the sweep's inner layer, -1
     * unlimited.
     */
    private int sweepAddMaxSize = -1;
    /**
     * Cap on the size of removal subsets in the sweep's inner layer, -1
     * unlimited. Removals are enumerated common-neighbors-first, so a cap keeps
     * the coverage-bearing candidates and discards the rest.
     */
    private int sweepRemoveMaxSize = -1;
    /**
     * Deterministic per-pair budget: maximum number of independence tests
     * executed across ALL views for one pair, -1 unlimited. Unlike
     * {@link #timeout} this is reproducible, so it is the budget to use in
     * enumeration harnesses. Exhausting it yields an indeterminate sweep, not a
     * not-found verdict.
     */
    private long maxTestsPerPair = -1L;
    /**
     * Whether the saturating pass (phase 2 of Thm. algorithm) runs. OFF stops
     * after the single-edge fixpoint and detection: confirmed-spurious pairs
     * whose single removals the legality gate rejected are reported by the
     * final scan but never jointly removed, so the oracle correctness argument
     * (Cor. saturation) no longer applies. Same semantics and default as
     * {@code Params.USE_SATURATING_STEP} in the gated *-FCI variants.
     */
    private boolean useSaturatingStep = true;
    /**
     * Whether, after a gated single-edge removal reverts, the search continues
     * through the pair's remaining data-valid separators in canonical order
     * until one commits or the family exhausts (see
     * {@link #retrySepsetsUntilCommit}). With it
     * off, only the first-found canonical separator per pair is attempted and
     * discharge is left to the saturating pass (if used).
     */
    private boolean retrySepsetsOnRevert = false;
    /**
     * Whether the final discriminating-path scan runs. OFF skips detection and
     * the discharge it feeds, so confirmed-spurious legs that neither
     * single-edge removal nor saturation caught are neither reported nor
     * removed.
     */
    private boolean detectionEnabled = true;
    /**
     * Diagnostic observer of committed states, or null. Called once after every commit (single-edge removal or
     * saturating pass) with a copy of the committed PAG. Observation only: it cannot veto or alter a commit. Used
     * by the oracle harnesses to audit intermediate states against the truth.
     */
    private Consumer<Graph> commitListener = null;
    /**
     * Before invoking recursive blocking for a pair, test subsets of the pair's
     * common neighborhood by increasing size up to this cap; -1 disables the
     * pass (the default, which preserves the full algorithm's trajectory
     * exactly). Most separators are small and lie in the common neighborhood,
     * so a cap of 2 or 3 answers the majority of pairs in a handful of tests
     * and leaves recursive blocking for the residue. NOT output-identical: the
     * separators recorded are smaller, so orientations and hence trajectories
     * change.
     */
    private int quickSubsetDepth = -1;
    /**
     * Whether the conflict-driven mark-flip escalation runs when the live-view
     * sweep fails for a pair (default true; the certified configuration). The
     * failed live sweep reports the arrowheads its blocked-collider verdicts
     * relied on; the escalation retries the shared sweep on views of the
     * current PAG that each distrust exactly one of those marks (arrowhead ->
     * circle). Repairs the displacement mechanism: a propagated unsound
     * arrowhead creating a false definite collider that hides the true blocker
     * from the proposing walk. Views propose only; every candidate is
     * test-confirmed. False gives the trajectory-trusting core alone -- the
     * ablation baseline, refuted at six observed variables.
     */
    private boolean useMarkFlipEscalation = true;
    /**
     * The two optional per-commit gates, the I-map gate and the score step, shared with the *-FCI family and
     * FCIT-ZM through {@link CorrectnessGates}; see that class for what each gate guarantees. Both are off by
     * default, and with both off this class behaves exactly as it did before they were added. Configured through
     * {@link #setRequireImapStates(boolean)}, {@link #setImapAlpha(double)} and {@link #setRequireNoScoreDrop(boolean)}.
     * The seeding style here is FCIT's: the sepset map starts empty, and the start DAG's separators are entered as
     * known separators only when the test confirms them ({@link #seedKnownSeparators(Graph)}).
     */
    private final CorrectnessGates gates;
    /**
     * Cap on flip hypotheses (single marks) tried per pair by the mark-flip
     * escalation; -1 unlimited. Hypotheses are name-sorted for determinism, so
     * the cap keeps a deterministic prefix.
     */
    private int maxMarkFlips = 16;
    /**
     * If true, an adjacency is searched for a separator only if it lies in a triangle of the initial graph G_0,
     * that is, only if its two nodes have a common neighbour in G_0. See {@link #setTrianglesOnly(boolean)} for the
     * warrant and its limits. False by default.
     */
    private boolean trianglesOnly = false;
    /**
     * The pairs adjacent in G_0 with no common neighbour in G_0, when {@link #trianglesOnly} is set; empty
     * otherwise. Fixed at the start of the search and only read after that, including by the parallel lookahead.
     * The triangles are those of G_0 and not of the current graph on purpose: a spurious adjacency can lose its
     * triangle when another spurious adjacency is removed first, and must stay eligible.
     */
    private Set<Set<Node>> noInitialTriangle = Set.of();

    /**
     * FCIT constructor.
     *
     * @param test  The IndependenceTest object to be used for testing independence between variables.
     * @param score The Score object to be used for scoring DAGs.
     * @throws NullPointerException if the test or score is null.
     */
    public Fcit(IndependenceTest test, Score score) {
        if (test == null) {
            throw new NullPointerException();
        }

        if (score == null) {
            throw new NullPointerException();
        }

        // Wrap in the query cache unless the caller already did. The sweep
        // retests the same (x, y, S) across views, rounds, and the completion
        // layer; the cache is output-identical for a deterministic test.
        // NOTE: for a test with internal randomness (e.g. RCIT) this is NOT a
        // no-op -- it makes repeated queries consistent, which changes results.
        this.test = (useTestCache && !(test instanceof CachedIndependenceQueries))
                ? new CachedIndependenceQueries(test)
                : test;
        this.score = score;
        this.gates = new CorrectnessGates(this.test);

        this.selection = this.test.getVariables().stream()
                .filter(node -> node.getNodeType() == NodeType.SELECTION).toList();

        test.setVerbose(superVerbose);

        if (test instanceof MsepTest) {
            this.startWith = START_WITH.GRASP;
        }
    }

    private static String minName(Edge e) {
        String a = e.getNode1().getName(), b = e.getNode2().getName();
        return a.compareTo(b) <= 0 ? a : b;
    }

    private static String maxName(Edge e) {
        String a = e.getNode1().getName(), b = e.getNode2().getName();
        return a.compareTo(b) <= 0 ? b : a;
    }

    /**
     * Identifies known unshielded colliders from the PAG of the seed CPDAG/DAG.
     * These are the sound seed colliders of the reachability theory (the GFCI
     * justification), recalled into every from-scratch reorientation.
     */
    private static Set<Triple> noteInitialColliders(List<Node> best, Graph graph) {
        Set<Triple> initialColliders = new HashSet<>();

        for (Node b : best) {
            var adj = graph.getAdjacentNodes(b);

            for (int i = 0; i < adj.size(); i++) {
                for (int j = i + 1; j < adj.size(); j++) {
                    Node x = adj.get(i);
                    Node y = adj.get(j);

                    if (graph.isDefCollider(x, b, y) && !graph.isAdjacentTo(x, y)) {
                        initialColliders.add(new Triple(x, b, y));
                    }
                }
            }
        }

        return initialColliders;
    }

    /**
     * The from-scratch reorientation of Def. rb-step: every endpoint reset to a
     * circle, the seed colliders copied in, R0 applied from the recorded
     * separators for every pair now non-adjacent, and R1-R10 applied to closure
     * (R4 reading recorded separators via the strategy's sepset map).
     */
    private static void redoGfciOrientation(Graph pag, FciOrient fciOrient, Knowledge knowledge,
                                            Set<Triple> initialColliders, SepsetMap sepsets, boolean excludeSelectionBias,
                                            boolean superVerbose) {
        GraphUtils.reorientWithCircles(pag, superVerbose);
        // Re-apply background-knowledge endpoint marks before recalling colliders, mirroring
        // ruleR0's ordering. Previously the circle-wipe here discarded the knowledge marks
        // placed by dagToPag in round 1, and only the colliders were restored, so tier
        // arrowheads were silently lost on every re-orientation round.
        fciOrient.fciOrientbk(knowledge, pag, pag.getNodes(), excludeSelectionBias);
        GraphUtils.recallInitialColliders(pag, initialColliders, knowledge);
        adjustForExtraSepsets(sepsets, pag);
        fciOrient.finalOrientation(pag, excludeSelectionBias);
    }

    /**
     * R0 from the recorded separators: for every recorded pair now non-adjacent,
     * each common neighbor absent from the recorded set is oriented as a collider.
     * The recorded set is the one whose independence test licensed the deletion,
     * so the verdict is by membership -- never re-derived from the current graph.
     */
    private static void adjustForExtraSepsets(SepsetMap sepsets, Graph pag) {
        for (Set<Node> edge : sepsets.keySet()) {
            List<Node> arr = new ArrayList<>(edge);
            if (arr.size() != 2) continue;

            Node x = arr.get(0);
            Node y = arr.get(1);

            if (pag.isAdjacentTo(x, y)) {
                continue;
            }

            Set<Node> sep = sepsets.get(x, y);
            if (sep == null) {
                continue;
            }

            List<Node> common = pag.getAdjacentNodes(x);
            common.retainAll(pag.getAdjacentNodes(y));

            for (Node node : common) {
                if (!sep.contains(node)) {
                    if (!pag.isDefCollider(x, node, y)) {
                        pag.setEndpoint(x, node, Endpoint.ARROW);
                        pag.setEndpoint(y, node, Endpoint.ARROW);
                    }
                }
            }
        }
    }

    /**
     * Canonical signature of a graph's skeleton: name-sorted adjacencies. Two
     * graphs with the same signature reorient identically from circles.
     */
    private static String skeletonSignature(Graph g) {
        List<String> pairs = new ArrayList<>();
        for (Edge e : g.getEdges()) {
            String a = e.getNode1().getName(), b = e.getNode2().getName();
            pairs.add(a.compareTo(b) <= 0 ? a + "-" + b : b + "-" + a);
        }
        Collections.sort(pairs);
        return String.join(",", pairs);
    }

    /**
     * Canonical signature of a sepset map: name-sorted pairs, each with its
     * name-sorted separator.
     */
    private static String sepsetSignature(SepsetMap m) {
        List<String> entries = new ArrayList<>();
        for (Set<Node> key : m.keySet()) {
            List<Node> pr = new ArrayList<>(key);
            if (pr.size() != 2) continue;
            Set<Node> s = m.get(pr.get(0), pr.get(1));
            if (s == null) continue;
            String a = pr.get(0).getName(), b = pr.get(1).getName();
            String pair = a.compareTo(b) <= 0 ? a + "-" + b : b + "-" + a;
            List<String> members = new ArrayList<>();
            for (Node n : s) members.add(n.getName());
            Collections.sort(members);
            entries.add(pair + ":" + String.join("+", members));
        }
        Collections.sort(entries);
        return String.join(";", entries);
    }

    /**
     * Deep-enough copy of a SepsetMap for the scratch/commit discipline: pair
     * keys and value sets are copied; nodes are shared.
     */
    private static SepsetMap copySepsetMap(SepsetMap src) {
        SepsetMap out = new SepsetMap();
        for (Set<Node> key : src.keySet()) {
            List<Node> pr = new ArrayList<>(key);
            if (pr.size() != 2) continue;
            Set<Node> s = src.get(pr.get(0), pr.get(1));
            if (s != null) {
                out.set(pr.get(0), pr.get(1), new HashSet<>(s));
            }
        }
        return out;
    }

    /**
     * True iff {@code v} carries at least one circle endpoint on some incident
     * edge of {@code view} -- the ambiguity criterion of Def. rb-step's harvest.
     */
    private static boolean hasCircleEndpoint(Graph view, Node v) {
        for (Node w : view.getAdjacentNodes(v)) {
            if (view.getEndpoint(v, w) == Endpoint.CIRCLE
                    || view.getEndpoint(w, v) == Endpoint.CIRCLE) {
                return true;
            }
        }
        return false;
    }

    @Override
    public IndependenceTest getTest() {
        return test;
    }

    // -------------------------------------------------------------------------
    // Phase 1: legality-gated single-edge removals with parallel lookahead.
    // -------------------------------------------------------------------------

    /**
     * Run the search and return a PAG.
     *
     * @return The PAG.
     * @throws InterruptedException if any
     */
    public Graph search() throws InterruptedException {
        List<Node> nodes;

        if (score != null) {
            nodes = new ArrayList<>(score.getVariables());
        } else {
            nodes = new ArrayList<>(test.getVariables());
        }

        TetradLogger.getInstance().log("===Starting FCIT===");

        R0R4StrategyTestBased strategy = new R0R4StrategyTestBased(test, timeout);
        strategy.setSepsetMap(sepsets);
        strategy.setVerbose(superVerbose || logFinalOrientations);
        strategy.setBlockingType(R0R4StrategyTestBased.BlockingType.RECURSIVE);
        strategy.setDepth(depth);
        strategy.setDdpMaxP(false);
        this.r0r4Strategy = strategy;

        fciOrient = new FciOrient(strategy);
        fciOrient.setVerbose(superVerbose || logFinalOrientations);
        fciOrient.setParallel(false); // We're doing parallel lookahead.
        fciOrient.setCompleteRuleSetUsed(completeRuleSetUsed);
        fciOrient.setRecursiveDepth(recursiveDepth);
        fciOrient.setMaxDiscriminatingPathLength(maxDiscriminatingPathLength);
        fciOrient.setKnowledge(knowledge);

        Graph dag;
        List<Node> best;
        long start1 = System.currentTimeMillis();

        if (startWith != START_WITH.COMPLETE_GRAPH) {
            if (startWith == START_WITH.BOSS) {

                if (superVerbose) {
                    TetradLogger.getInstance().log("Running BOSS...");
                }

                if (this.score == null) {
                    throw new IllegalArgumentException("For BOSS a non-null score is expected.");
                }

                long start = MillisecondTimes.wallTimeMillis();

                PermutationSearch alg = getBossSearch();
                alg.setKnowledge(knowledge);
                alg.setReplicatingGraph(this.replicatingGraph);

                dag = alg.search(false);
                best = dag.paths().getValidOrder(dag.getNodes(), true);

                long stop = MillisecondTimes.wallTimeMillis();

                if (superVerbose) {
                    TetradLogger.getInstance().log("BOSS took " + (stop - start) + " ms.");
                    TetradLogger.getInstance().log("Initializing PAG to BOSS CPDAG.");
                    TetradLogger.getInstance().log("Initializing scorer with BOSS best order.");
                }
            } else if (startWith == START_WITH.GRASP) {
                // We need the GRaSP option here so that we can run FCIT from Oracle.

                if (superVerbose) {
                    TetradLogger.getInstance().log("Running GRaSP...");
                }

                long start = MillisecondTimes.wallTimeMillis();

                Grasp grasp = getGraspSearch();
                grasp.setReplicatingGraph(this.replicatingGraph);
                best = grasp.bestOrder(nodes);
                dag = grasp.getGraph(false);

                long stop = MillisecondTimes.wallTimeMillis();

                if (superVerbose) {
                    TetradLogger.getInstance().log("GRaSP took " + (stop - start) + " ms.");
                    TetradLogger.getInstance().log("Initializing PAG to GRaSP CPDAG.");
                    TetradLogger.getInstance().log("Initializing scorer with GRaSP best order.");
                }
            } else if (startWith == START_WITH.SP) {

                if (superVerbose) {
                    TetradLogger.getInstance().log("Running SP...");
                }

                long start = MillisecondTimes.wallTimeMillis();

                if (this.score == null) {
                    throw new IllegalArgumentException("For SP a non-null score is expected.");
                }

                Sp subAlg = new Sp(this.score);
                PermutationSearch alg = new PermutationSearch(subAlg);
                alg.setKnowledge(this.knowledge);
                alg.setReplicatingGraph(this.replicatingGraph);

                dag = alg.search(false);
                best = dag.paths().getValidOrder(dag.getNodes(), true);

                long stop = MillisecondTimes.wallTimeMillis();

                if (superVerbose) {
                    TetradLogger.getInstance().log("SP took " + (stop - start) + " ms.");
                    TetradLogger.getInstance().log("Initializing PAG to SP CPDAG.");
                    TetradLogger.getInstance().log("Initializing scorer with SP best order.");
                }
            } else {
                throw new IllegalArgumentException("That startWith option has not been configured: " + startWith);
            }
        } else {
            dag = GraphUtils.completeGraph(new EdgeListGraph(nodes));
            GraphUtils.reorientWithCircles(dag, superVerbose);
            best = dag.getNodes();
        }

        if (superVerbose) {
            TetradLogger.getInstance().log("Best order: " + best);
        }

        long stop1 = System.currentTimeMillis();

        long start2 = System.currentTimeMillis();

        TeyssierScorer scorer = null;

        if (score != null) {
            scorer = new TeyssierScorer(test, score);
            scorer.score(best);
            scorer.setKnowledge(knowledge);
            scorer.setUseScore(!(score instanceof GraphScore));
            scorer.setUseRaskuttiUhler(score instanceof GraphScore);
            scorer.bookmark();
        }

        if (scorer != null) {
            scorer.score(best);
        }

        if (superVerbose) {
            TetradLogger.getInstance().log("Copying unshielded colliders from CPDAG.");
        }

        // We make all latent variables at this point measured for the duration of
        // the procedure so that the latent structure search will work.
        List<Node> latents = new ArrayList<>();
        for (Node node : dag.getNodes()) {
            if (node.getNodeType() == NodeType.LATENT) {
                latents.add(node);
                node.setNodeType(NodeType.MEASURED);
            }
        }

        // The main procedure. G_0 = PAG of the seed DAG's MAG-equivalence class.
        this.pag = GraphTransforms.dagToPag(dag, knowledge, excludeSelectionBias, recursiveDepth);

        if (replicatingGraph) {
            this.pag = new ReplicatingGraph(pag, new LagReplicationPolicy());
        }

        this.initialColliders = noteInitialColliders(pag.getNodes(), pag);

        this.noInitialTriangle = trianglesOnly ? pairsInNoTriangle(this.pag) : Set.of();

        if (trianglesOnly && verbose) {
            TetradLogger.getInstance().log("Triangles only: " + noInitialTriangle.size() + " of "
                                           + this.pag.getNumEdges() + " initial adjacencies lie in no triangle of the"
                                           + " initial graph and will not be tested for removal.");
        }

        // P1 ("recorded, not live"): unrecorded R4 endpoint separators are
        // computed against the frozen initial Markov PAG G_0, never the live
        // mid-reorientation graph. Such pairs are exactly the ones non-adjacent
        // from the CPDAG on; deleted pairs always carry a recorded sepset.
        strategy.setSepsetGraph(new EdgeListGraph(this.pag));

        exhaustedUniverses.clear();
        sweepFoundAt.clear();
        gates.reset();
        gates.setVerbose(verbose);

        if (gates.requireImapStates()) {
            seedKnownSeparators(dag);
        }

        if (gates.useScoreStep()) {
            if (replicatingGraph) {
                throw new IllegalArgumentException("The score step does not support the time-lag "
                                                   + "replicating-graph wrapper.");
            }
            gates.setGateScore(score);
        }

        gates.beginRun(this.pag, this.sepsets);

        // ---------------------------------------------------------------------
        // Thm. algorithm: phase 1 (legality-gated single-edge deletions) to
        // fixpoint; then phase 2 (one saturating step over all confirmed
        // spurious edges); then detection-with-confirmation over discriminating
        // path legs, feeding any newly confirmed leg back into phase 1.
        // Terminates: each productive iteration removes an edge or records a new
        // confirmed pair, both bounded.
        // ---------------------------------------------------------------------
        int round = 0;
        boolean progressed;
        NongenuineScan lastScan = null;

        do {
            checkInterrupted();

            progressed = false;

            do {
                checkInterrupted();
                TetradLogger.getInstance().log("\nRound: " + (++round));
            } while (removeEdgesRecursively(excludeSelectionBias, initialColliders));

            if (useSaturatingStep && saturatingPass(excludeSelectionBias, initialColliders)) {
                progressed = true;
                lastScan = null;
                continue;
            }

            if (!detectionEnabled) {
                lastScan = new NongenuineScan(null, false, false);
                break;
            }

            lastScan = scanNongenuineLegs();
            progressed = lastScan.newEvidence();
        } while (progressed);

        if (lastScan == null) {
            lastScan = detectionEnabled
                    ? scanNongenuineLegs()
                    : new NongenuineScan(null, false, false);
        }

        if (superVerbose) {
            TetradLogger.getInstance().log("Finished all rounds and the saturating pass.");
        }

        long stop2 = System.currentTimeMillis();

        // Revert nodes made latent to latent.
        for (Node node : latents) {
            node.setNodeType(NodeType.LATENT);
        }

        if (lastScan.edge() != null) {
            TetradLogger.getInstance().warn("\nNon-genuine DDPs detected: a discriminating-path leg is "
                    + "test-confirmed spurious but could not be discharged (single-edge removal and the "
                    + "saturating pass both refused). First such edge: " + lastScan.edge());
        } else if (lastScan.indeterminate()) {
            TetradLogger.getInstance().warn(
                    "\nDetection inconclusive: a blocking search timed out or was truncated before a verdict. "
                            + "No non-genuine DDP was confirmed, but the graph cannot be certified phantom-free.");
        } else {
            TetradLogger.getInstance().log("\nNo non-genuine DDPs detected in the final graph.");
        }

        gates.logSummary("FCIT", true);

        TetradLogger.getInstance().log("\nFCIT finished.");
        TetradLogger.getInstance().log("BOSS/GRaSP time: " + (stop1 - start1) + " ms.");
        TetradLogger.getInstance().log("Collider orientation and edge removal time: " + (stop2 - start2) + " ms.");
        TetradLogger.getInstance().log("Total time: " + (stop2 - start1) + " ms.");
        TetradLogger.getInstance().log(checkCounter.report());

        CachedIndependenceQueries cache = findCache();
        if (cache != null) {
            TetradLogger.getInstance().log(cache.cacheReport());
        }

        return GraphUtils.replaceNodes(this.pag, nodes);
    }

    /**
     * One sweep over the edges of the current PAG, attempting removals. Each
     * phase scans the tail of a canonical edge list in parallel; the
     * lowest-index removable edge (deterministic under findFirst on an ordered
     * stream) is committed against the live PAG, gated on the legality check.
     *
     * @return true if at least one edge was removed, false otherwise
     */
    private boolean removeEdgesRecursively(boolean excludeSelectionBias, Set<Triple> unshieldedTriples)
            throws InterruptedException {
        if (superVerbose) {
            TetradLogger.getInstance().log("Removing extra edges (recursive-blocking sweep).");
        }

        boolean changedThisSweep = false;

        // Canonical snapshot of the edges for this sweep. `from` is the scan
        // position; we never go back before it, so each edge is searched at most
        // once per sweep.
        List<Edge> edgeList = new ArrayList<>(this.pag.getEdges());
        edgeList.sort(EDGE_ORDER);
        int from = 0;

        // The thread the stop button interrupts; the lookahead tasks poll its flag. See SearchCancellation.
        final Thread owner = Thread.currentThread();

        while (from < edgeList.size()) {
            checkInterrupted();

            final int start = from;

            // Parallel search over the tail [start, end). findFirst on an ordered
            // parallel stream returns the LOWEST-index removable edge
            // deterministically, independent of which thread finishes first.
            java.util.Optional<RemovalHit> hit;

            try {
                hit = java.util.stream.IntStream.range(start, edgeList.size())
                            .parallel()
                            .mapToObj(i -> {
                                // Cooperative cancellation for the pool; see SearchCancellation. A worker cannot
                                // see the stop through its own thread, so poll the submitting thread's flag.
                                checkOwner(owner);

                                Edge e = edgeList.get(i);
                                Node x = e.getNode1();
                                Node y = e.getNode2();

                                // Eligibility filters (read-only).
                                if (!this.pag.isAdjacentTo(x, y)) return null;
                                if (knowledge != null
                                        && (knowledge.isRequired(x.getName(), y.getName())
                                        || knowledge.isRequired(y.getName(), x.getName()))) return null;

                                try {
                                    IndependenceCheck check = findIndependenceCheckRecursive(e);
                                    if (check == null) return null;
                                    return new RemovalHit(i, e, check.cond());
                                } catch (InterruptedException ie) {
                                    // Not Thread.currentThread().interrupt(): that would poison a shared pool
                                    // worker. See SearchCancellation.
                                    throw new InterruptedInLookahead(ie);
                                }
                            })
                            .filter(Objects::nonNull)
                            .findFirst();
            } catch (InterruptedInLookahead ex) {
                throw asInterrupted(ex);
            }

            if (hit.isEmpty()) {
                break;  // no removable edge in the tail -- sweep complete
            }

            RemovalHit h = hit.get();
            Node x = h.edge().getNode1();
            Node y = h.edge().getNode2();

            // Winner-only recording (determinism): only the committed-to hit's
            // separator enters the cross-round record. Losing speculative
            // searches are discarded, so the recorded separator for a pair never
            // depends on thread scheduling. The record survives a revert: the
            // independence is a data fact, and the saturating pass deletes from
            // exactly this record.
            foundSepsets.putIfAbsent(Set.of(x, y), h.cond());

            boolean didChange = tryToModifyGraph(x, y, h.cond(), "recursive",
                    excludeSelectionBias, unshieldedTriples);

            // Sepset retry (realizing the one-fewer-edge existential): the
            // first-found separator induced a gate-rejected reorientation;
            // search the rest of the pair's separator family for one whose
            // removal commits.
            if (!didChange && retrySepsetsOnRevert) {
                didChange = retrySepsetsUntilCommit(x, y, h.cond(),
                        excludeSelectionBias, unshieldedTriples);
            }

            if (didChange) {
                changedThisSweep = true;
            }
            // Either way, resume scanning AFTER this edge. On a commit the PAG
            // changed and the tail is re-searched against the new graph; on a
            // revert the PAG is unchanged and the tail search is consistent.
            from = h.index() + 1;
        }

        return changedThisSweep;
    }


    // -------------------------------------------------------------------------
    // The shared sweep (Def. rb-step): one implementation, used by the removal
    // phase and by the detection scan.
    // -------------------------------------------------------------------------

    /**
     * The full separator search for one edge: committed and cross-round fast
     * paths, then the shared sweep against the live view, then the
     * conflict-driven mark-flip escalation (Rem. mark-flip).
     */
    private IndependenceCheck findIndependenceCheckRecursive(Edge edge) throws InterruptedException {
        final Node x = edge.getNode1();
        final Node y = edge.getNode2();

        // Triangles only: an adjacency in no triangle of G_0 is taken as genuine and never searched.
        if (noInitialTriangle.contains(Set.of(x, y))) {
            return null;
        }

        // A committed sepset for a still-adjacent pair should be impossible
        // (pairs never re-adjoin, and scratch discipline discards reverted
        // recordings), but read it back if present rather than re-deriving.
        Set<Node> known = sepsets.get(x, y);
        if (known != null) {
            return new IndependenceCheck(edge, known);
        }

        // Reuse a separator already found for this pair in an earlier sweep.
        // The independence is a data fact, invariant across rounds; re-searching
        // the (evolved) PAG would only risk returning a *different* valid set.
        // tryToModifyGraph still judges PAG legality; if it reverts, the edge is
        Set<Node> cached = foundSepsets.get(Set.of(x, y));
        if (cached != null) {
            return new IndependenceCheck(edge, cached);
        }

        // The sweep is a function of the graph. If it already exhausted for this
        // pair at the current graph version, re-running it is guaranteed waste.
        Long failedAt = sweepFailedAt.get(Set.of(x, y));
        if (failedAt != null && failedAt == graphVersion) {
            return null;
        }

        // Likewise if it already found a separator at this graph version: the repeat search would return the
        // same set. This is what a losing speculative search leaves behind for the next phase after a revert.
        FoundAt foundAt = sweepFoundAt.get(Set.of(x, y));
        if (foundAt != null && foundAt.version() == graphVersion) {
            checkCounter.increment("separator search (reused, graph unchanged)");
            return new IndependenceCheck(edge, foundAt.sepset());
        }

        // Per-edge deadline: at most `timeout` ms spent separating THIS edge,
        // shared across every RB call and every view below.
        final long deadline = (timeout < 0L)
                ? Long.MAX_VALUE
                : System.currentTimeMillis() + timeout;

        // Candidate sets already tested for this edge, shared across all views:
        // the nested enumerations can arrive at the same S by different routes.
        Set<Set<Node>> tried = new HashSet<>();

        SweepOutcome out = searchForSepset(x, y, deadline, tried, true);
        if (out.sepset() != null) {
            sweepFoundAt.put(Set.of(x, y), new FoundAt(graphVersion, out.sepset()));
            return new IndependenceCheck(edge, out.sepset());
        }

        // Cache only a DEFINITE exhaustion. A budget-truncated failure could
        // succeed on a later attempt with a fresh budget, so it is not cached.
        if (!out.indeterminate()) {
            sweepFailedAt.put(Set.of(x, y), graphVersion);
        }

        return null;
    }

    /**
     * The separator search proper for one pair: the quick-subset shortcut (when
     * enabled), the live-view sweep, and the conflict-driven mark-flip
     * escalation, in that order, all skipping candidates already in
     * {@code tried}. Candidates are tested in canonical order and every tested
     * set enters {@code tried} before its test, so the search is RESUMABLE:
     * seeding {@code tried} with separators already rejected yields the next
     * data-valid separator in the canonical enumeration -- which is what the
     * sepset-retry loop relies on.
     */
    private SweepOutcome searchForSepset(Node x, Node y, long deadline, Set<Set<Node>> tried,
                                         boolean recordExhaustion)
            throws InterruptedException {

        // Shortcut pass: small subsets of the common neighborhood, by increasing
        // size. Candidates feed `tried`, so the sweep below never retests them.
        if (quickSubsetDepth >= 0) {
            Set<Node> quick = quickCommonSubsetSepset(x, y, deadline, tried);
            if (quick != null) {
                return new SweepOutcome(quick, false);
            }
        }

        // Live-view sweep. Under mark-flip escalation, collect the load-bearing
        // blocked-collider marks the walk relied on: on failure, these are the
        // escalation's flip hypotheses. The NF loop makes many RB calls; the
        // collector accumulates their union.
        Set<RecursiveBlocking.Mark> conflicts = null;
        SweepOutcome live;
        if (useMarkFlipEscalation) {
            RecursiveBlocking.beginConflictCollection();
            try {
                live = sweepForSepset(this.pag, x, y, deadline, tried, recordExhaustion);
            } finally {
                conflicts = RecursiveBlocking.endConflictCollection();
            }
        } else {
            live = sweepForSepset(this.pag, x, y, deadline, tried, recordExhaustion);
        }
        if (live.sepset() != null) {
            return live;
        }

        // Conflict-driven mark-flip escalation: structure-guided -- the failed
        // walk nominates the marks (Rem. mark-flip).
        SweepOutcome flip = new SweepOutcome(null, false);
        if (useMarkFlipEscalation && conflicts != null && !conflicts.isEmpty()) {
            flip = markFlipEscalation(x, y, conflicts, deadline, tried, recordExhaustion);
            if (flip.sepset() != null) {
                return flip;
            }
        }

        return new SweepOutcome(null, live.indeterminate() || flip.indeterminate());
    }

    /**
     * Realization loop for the one-fewer-edge step: called after a pair's
     * canonical separator was found but the gated removal reverted. Resumes the
     * canonical separator enumeration past everything rejected so far and
     * attempts a gated commit for each next data-valid separator in turn, until
     * one commits or the family exhausts. On a commit the committed separator
     * replaces the pair's cross-round record, so the pair's canonical separator
     * becomes "first in canonical order that both separates AND commits" --
     * still a deterministic function of the committed history.
     *
     * <p>Rationale: the weak form of the generalized Meek conjecture (unproved;
     * see {@link CorrectnessGates}) says that from an I-map state SOME single
     * removal admits an I-map orientation of the reduced skeleton. The
     * reorientation here is a function of the recorded separators, so the one
     * orientation induced by the first-found separator can fail the gate while
     * the orientation induced by a different data-valid separator passes it.
     * This loop searches the pair's separator family instead of giving up
     * after the first. It realizes the existential over THIS pair's separators
     * only; separators committed for other pairs stay fixed, so it narrows, not
     * closes, the gap between existence and realization. The conjecture does
     * not say that THIS pair's removal has an I-map orientation at the current
     * state: a pair with a data-valid separator can have none until another
     * edge is removed first, so exhausting the family is not by itself a
     * defect.</p>
     *
     * <p>A definite exhaustion here is deliberately NOT cached in
     * {@link #sweepFailedAt}: separators for the pair exist -- none of them
     * commits at this state -- and a later state can accept one.</p>
     */
    private boolean retrySepsetsUntilCommit(Node x, Node y, Set<Node> firstRejected,
                                            boolean excludeSelectionBias, Set<Triple> initialColliders)
            throws InterruptedException {
        final long deadline = (timeout < 0L)
                ? Long.MAX_VALUE
                : System.currentTimeMillis() + timeout;

        Set<Set<Node>> tried = new HashSet<>();
        tried.add(firstRejected);

        while (true) {
            // false: `tried` is seeded with separators that are independent but gate-rejected, so a
            // universe swept here is not known to be all-dependent and must not be recorded as such.
            SweepOutcome next = searchForSepset(x, y, deadline, tried, false);

            if (next.sepset() == null) {
                return false;  // exhausted (or budget-truncated); the edge stays for now
            }

            if (tryToModifyGraph(x, y, next.sepset(), "recursive, retried sepset",
                    excludeSelectionBias, initialColliders)) {
                foundSepsets.put(Set.of(x, y), next.sepset());
                return true;
            }

            // The rejected separator entered `tried` inside the search, so the
            // next iteration resumes strictly past it; `tried` grows every
            // iteration and the candidate family is finite, so the loop
            // terminates.
        }
    }

    /**
     * One sweep against one view of the graph. The view supplies proposals only;
     * every returned set is test-confirmed. Candidate order is canonical
     * (name-sorted lists, subsets in SublistGenerator order), so the first
     * confirmed separator is a deterministic function of (view, x, y).
     *
     * <p>Layers: NF enumeration over the ambiguous (circle-bearing) members of
     * the seed blocking set; per NF, removals over the whole blocking set
     * (common neighbors first) and additions over common neighbors the blocking
     * set omitted. For every subset S of the swept common neighbors this family
     * contains a candidate that conditions on S and withholds the rest both from
     * traversal and from the tested set -- the coverage-bearing core of the
     * progress lemma.</p>
     */
    private SweepOutcome sweepForSepset(Graph view, Node x, Node y, long deadline, Set<Set<Node>> tried,
                                        boolean recordExhaustion)
            throws InterruptedException {

        boolean sawIndeterminate = false;

        // Nodes the tiers place later than both x and y: withheld from traversal and from every tested set. Empty
        // without tiers, in which case nothing below differs from the search without this filter.
        final Set<Node> later = laterThanBoth(view, x, y);

        // Seed blocking set with no forbidden nodes (other than the later-tier ones).
        RecursiveBlocking.BlockingResult b0 = RecursiveBlocking.blockPathsRecursively(
                view, x, y, Set.of(), later, recursiveDepth, this.depth, rbRadius, 1, true,
                deadline);
        if (b0.indeterminate()) {
            sawIndeterminate = true;
        }

        List<Node> common = new ArrayList<>(view.getAdjacentNodes(x));
        common.retainAll(view.getAdjacentNodes(y));
        common.removeAll(later);
        common.sort(NODE_ORDER);

        // NF candidates: ambiguous nodes -- those with at least one circle
        // endpoint -- in the seed blocking set, UNIONED with the ambiguous
        // common neighbors of the pair. The union matters: when the seed run is
        // UNBLOCKABLE on the live view (interim marks force conditioning that
        // activates a collider route to y), the seed set is null and a
        // seed-only harvest would empty the NF layer on exactly the view whose
        // marks expose the collider activations the fixed-point loop needs.
        // Ambiguous common neighbors are the skeleton-relative pool B' of
        // Def. rb-step; forbidding a subset of them prunes the poisoned routes
        // and lets the live-view fixed point pull in off-common-neighbor
        // blockers (e.g., the unique separator {V1,V5} for a spurious V2-V3
        // with V1 outside the common neighborhood -- the PKE12 witness).
        Set<Node> nfCandSet = new LinkedHashSet<>();
        if (b0.blockingSet() != null) {
            for (Node v : b0.blockingSet()) {
                if (hasCircleEndpoint(view, v)) {
                    nfCandSet.add(v);
                }
            }
        }
        for (Node c : common) {
            if (hasCircleEndpoint(view, c)) {
                nfCandSet.add(c);
            }
        }
        List<Node> nfCand = new ArrayList<>(nfCandSet);
        nfCand.sort(NODE_ORDER);

        int nfMax = (sweepNfMaxSize < 0)
                ? nfCand.size()
                : Math.min(sweepNfMaxSize, nfCand.size());
        SublistGenerator nfGen = new SublistGenerator(nfCand.size(), nfMax);
        int[] nfChoice;
        while ((nfChoice = nfGen.next()) != null) {
            if (System.currentTimeMillis() > deadline) return new SweepOutcome(null, true);

            Set<Node> notFollowed = GraphUtils.asSet(nfChoice, nfCand);

            RecursiveBlocking.BlockingResult result;
            if (notFollowed.isEmpty()) {
                result = b0;
            } else {
                if (!later.isEmpty()) {
                    notFollowed = new HashSet<>(notFollowed);
                    notFollowed.addAll(later);
                }

                result = RecursiveBlocking.blockPathsRecursively(
                        view, x, y, Set.of(), notFollowed, recursiveDepth, this.depth, rbRadius, 1, true,
                        deadline);
            }

            if (result.indeterminate()) {
                sawIndeterminate = true;
                continue;
            }

            Set<Node> B = result.blockingSet();
            if (B == null) {
                continue; // Unblockable under this NF; try another NF.
            }

            Set<Node> base = new LinkedHashSet<>(B);

            // The walk never visits a later-tier node, so it should never put one in B; this makes the guarantee
            // that none is tested independent of the walk.
            base.removeAll(later);

            // Exhausted-universe skip (see exhaustedUniverses). Exact only when the family for a blocking set is
            // the full power set of its universe (add and remove caps unlimited), when no test budget is counting
            // `tried`, and when the test answers a repeated query identically (the query cache).
            final boolean universeMemo = sweepAddMaxSize < 0 && sweepRemoveMaxSize < 0 && maxTestsPerPair < 0
                    && this.test instanceof CachedIndependenceQueries;
            Set<Node> universe = null;
            if (universeMemo) {
                universe = new HashSet<>(base);
                universe.addAll(common);
                if (universeExhausted(x, y, universe)) {
                    checkCounter.increment("sepset sweep (universe skipped, known exhausted)");
                    continue;
                }
            }

            // Removal candidates: the whole base, common neighbors first, each
            // block name-sorted. Removing a common neighbor from the tested set
            // (together with withholding it from traversal via NF) is what lets
            // the distribution, rather than the still-ambiguous graph, fix the
            // collider status of each swept node.
            List<Node> removalCandidates = new ArrayList<>();
            for (Node n : base) if (common.contains(n)) removalCandidates.add(n);
            removalCandidates.sort(NODE_ORDER);
            List<Node> restOfBase = new ArrayList<>();
            for (Node n : base) if (!common.contains(n)) restOfBase.add(n);
            restOfBase.sort(NODE_ORDER);
            removalCandidates.addAll(restOfBase);

            // Additive candidates: common neighbors the blocking search omitted.
            // RB omits a node either because it conditioned around it or because
            // a definite mark made the path look blocked; when that mark is an
            // artifact of the edge under test, the omitted node must be
            // enumerable back in. (On a flip view the distrusted mark is not
            // definite, so the node it hid re-enters this pool.)
            List<Node> addCandidates = new ArrayList<>();
            for (Node c : common) if (!base.contains(c)) addCandidates.add(c);
            // `common` is name-sorted, so addCandidates is too.

            int addMax = (sweepAddMaxSize < 0)
                    ? addCandidates.size()
                    : Math.min(sweepAddMaxSize, addCandidates.size());
            SublistGenerator aGen = new SublistGenerator(addCandidates.size(), addMax);
            int[] aChoice;
            while ((aChoice = aGen.next()) != null) {
                if (System.currentTimeMillis() > deadline) return new SweepOutcome(null, true);

                Set<Node> A = GraphUtils.asSet(aChoice, addCandidates);

                int remMax = (sweepRemoveMaxSize < 0)
                        ? removalCandidates.size()
                        : Math.min(sweepRemoveMaxSize, removalCandidates.size());
                SublistGenerator cGen = new SublistGenerator(removalCandidates.size(), remMax);
                int[] cChoice;
                while ((cChoice = cGen.next()) != null) {
                    if (System.currentTimeMillis() > deadline) return new SweepOutcome(null, true);

                    Set<Node> S = new HashSet<>(base);
                    S.removeAll(GraphUtils.asSet(cChoice, removalCandidates));
                    S.addAll(A);

                    if (this.depth != -1 && S.size() > this.depth) continue;

                    if (!tried.add(S)) continue; // already tested this candidate

                    if (maxTestsPerPair >= 0 && tried.size() > maxTestsPerPair) {
                        // Budget exhausted: not-found within budget, which is
                        // INDETERMINATE, not "no separator exists".
                        return new SweepOutcome(null, true);
                    }

                    checkCounter.increment("sepset sweep (test executed)");

                    if (this.test.checkIndependence(x, y, S).isIndependent()) {
                        return new SweepOutcome(S, sawIndeterminate);
                    }
                }
            }

            // Reached only when both loops ran to completion: every exit for a found separator, the deadline or
            // the budget returns above. So every subset of the universe within the depth cap is now known
            // dependent, provided `tried` held nothing but dependent sets on entry (recordExhaustion).
            if (universeMemo && recordExhaustion) {
                recordExhaustedUniverse(x, y, universe);
            }
        }

        return new SweepOutcome(null, sawIndeterminate);
    }

    /**
     * The nodes of the view that the tiers of the background knowledge place in a later tier than both x and y; see
     * {@link StarFci#laterThanBoth(Knowledge, Node, Node, Node)}, whose rule this is. Empty when there is no
     * knowledge. A variable in no tier is never included.
     *
     * <p>The separator search withholds these nodes both from the tested sets and from the recursive-blocking
     * traversal. Argued, not machine-checked, assuming the tiers are true and no selection bias: such a node z is
     * an ancestor of neither x nor y, so no descendant of z is one either. If x and y are not adjacent in the true
     * MAG, a set S of ancestors of x or y separates them. On any path between x and y through z, either z is a
     * collider, or the path leaves z by a directed edge and, since z causes neither end, meets a collider that is
     * a descendant of z. Neither z nor any descendant of it is in S, so that path is blocked without help. The
     * walk therefore loses nothing by not following z. Every returned set is still confirmed by the test.</p>
     */
    private Set<Node> laterThanBoth(Graph view, Node x, Node y) {
        if (knowledge == null || knowledge.isEmpty()) return Set.of();

        Set<Node> later = new HashSet<>();

        for (Node z : view.getNodes()) {
            if (z != x && z != y && StarFci.laterThanBoth(knowledge, z, x, y)) later.add(z);
        }

        return later;
    }

    /** True iff a recorded exhausted universe for the pair contains the given one. */
    private boolean universeExhausted(Node x, Node y, Set<Node> universe) {
        List<Set<Node>> recorded = exhaustedUniverses.get(Set.of(x, y));
        if (recorded == null) return false;
        for (Set<Node> e : recorded) {
            if (e.containsAll(universe)) return true;
        }
        return false;
    }

    /** Records an exhausted universe for the pair, keeping only maximal ones. */
    private void recordExhaustedUniverse(Node x, Node y, Set<Node> universe) {
        List<Set<Node>> recorded = exhaustedUniverses.computeIfAbsent(Set.of(x, y),
                k -> new java.util.concurrent.CopyOnWriteArrayList<>());
        recorded.removeIf(universe::containsAll);
        recorded.add(universe);
    }

    /**
     * Small-subset shortcut: tests subsets of the common neighborhood of
     * {@code (x, y)} by increasing size, up to {@link #quickSubsetDepth}.
     * Returns the first confirmed separator, or null. Every candidate is
     * test-confirmed exactly as in the sweep, so soundness is untouched; what
     * changes is which valid separator is found first.
     */
    private Set<Node> quickCommonSubsetSepset(Node x, Node y, long deadline, Set<Set<Node>> tried)
            throws InterruptedException {
        List<Node> common = new ArrayList<>(this.pag.getAdjacentNodes(x));
        common.retainAll(this.pag.getAdjacentNodes(y));
        common.removeAll(laterThanBoth(this.pag, x, y));
        common.sort(NODE_ORDER);

        int max = Math.min(quickSubsetDepth, common.size());
        if (this.depth >= 0) max = Math.min(max, this.depth);

        SublistGenerator gen = new SublistGenerator(common.size(), max);
        int[] choice;
        while ((choice = gen.next()) != null) {
            if (System.currentTimeMillis() > deadline) return null;

            Set<Node> S = GraphUtils.asSet(choice, common);
            if (!tried.add(S)) continue;

            if (maxTestsPerPair >= 0 && tried.size() > maxTestsPerPair) return null;

            checkCounter.increment("quick common-subset pass (test executed)");

            if (this.test.checkIndependence(x, y, S).isIndependent()) {
                return S;
            }
        }

        return null;
    }

    /**
     * Conflict-driven mark-flip escalation (experimental; Rem. mark-flip). For
     * each load-bearing arrowhead the failed live sweep reported, build a view
     * of the current PAG that distrusts exactly that mark (arrowhead ->
     * circle) and re-run the shared sweep against it. A single flipped
     * endpoint demotes the corresponding definite collider to an ambiguous
     * triple in both traversal directions, so the walk may pass through it or
     * condition on it -- the displacement repair -- while every other definite
     * mark keeps guiding the proposal. The flipped view is the bare skeleton at
     * one mark and the live view everywhere else. Single flips
     * only; the hypothesis count is bounded by the load-bearing marks
     * encountered, not by 2^|PDS|.
     *
     * <p>Candidates share {@code tried} with the other views, so no set is
     * ever retested; every returned set is test-confirmed, so soundness is
     * untouched.</p>
     */
    private SweepOutcome markFlipEscalation(Node x, Node y, Set<RecursiveBlocking.Mark> conflicts,
                                            long deadline, Set<Set<Node>> tried, boolean recordExhaustion)
            throws InterruptedException {
        List<RecursiveBlocking.Mark> marks = new ArrayList<>(conflicts);
        marks.sort(Comparator
                .comparing((RecursiveBlocking.Mark m) -> m.at().getName())
                .thenComparing(m -> m.from().getName()));

        int cap = (maxMarkFlips < 0) ? marks.size() : Math.min(maxMarkFlips, marks.size());
        boolean sawIndeterminate = false;

        for (int i = 0; i < cap; i++) {
            if (System.currentTimeMillis() > deadline) return new SweepOutcome(null, true);

            RecursiveBlocking.Mark m = marks.get(i);

            // Flipped view: the current PAG with one arrowhead circled.
            Graph flipped = new EdgeListGraph(this.pag);
            flipped.setEndpoint(m.from(), m.at(), Endpoint.CIRCLE);

            checkCounter.increment("mark-flip escalation (view swept)");

            SweepOutcome out = sweepForSepset(flipped, x, y, deadline, tried, recordExhaustion);
            if (out.sepset() != null) {
                TetradLogger.getInstance().log("MARK-FLIP: separator for " + x + " *-* " + y
                        + " found under distrust of the arrowhead at " + m.at()
                        + " on " + m.from() + " *-> " + m.at() + ": " + out.sepset());
                return out;
            }
            if (out.indeterminate()) sawIndeterminate = true;
        }

        return new SweepOutcome(null, sawIndeterminate);
    }

    // -------------------------------------------------------------------------
    // Commit/revert with the scratch sepset discipline.
    // -------------------------------------------------------------------------

    /**
     * Attempts one deletion: removes the edge, reorients from scratch against a
     * scratch copy of the committed sepset map (so R4-time recordings made
     * during the candidate reorientation are adopted on commit and discarded on
     * revert -- the P1 discipline), and gates the commit on the PAG legality
     * check. A reorientation failure (e.g., an R4 separator search that cannot
     * complete) is treated as a failed candidate and reverted, not a crash.
     */
    private boolean tryToModifyGraph(Node x, Node y, Set<Node> b, String type, boolean excludeSelectionBias,
                                     Set<Triple> initialColliders) throws InterruptedException {
        checkInterrupted();

        Edge _edge = pag.getEdge(x, y);
        if (_edge == null) {
            return false;
        }

        Graph _pag = new EdgeListGraph(pag);

        SepsetMap scratch = copySepsetMap(this.sepsets);
        scratch.set(x, y, b);
        if (r0r4Strategy != null) {
            r0r4Strategy.setSepsetMap(scratch);
        }

        this.pag.removeEdge(_edge);

        // Memo consult: the state is fixed once the edge is removed and the
        // scratch sepsets are set, and both are inputs to a deterministic
        // reorientation, so a state known illegal can be reverted without
        // reorienting or checking.
        final String stateKey = skeletonSignature(this.pag) + "|" + sepsetSignature(scratch);
        final boolean memoHit = Boolean.TRUE.equals(illegalStates.get(stateKey));

        if (memoHit && !auditLegalityMemo) {
            if (verbose) {
                TetradLogger.getInstance().log("\tTried removing " + _edge
                        + " (memoized illegal state; no reorientation), sepset = " + b);
            }
            restorePag(_pag);
            if (r0r4Strategy != null) {
                r0r4Strategy.setSepsetMap(this.sepsets);
            }
            return false;
        }

        boolean orientationFailed = false;
        String failureReason = null;

        try {
            redoGfciOrientation(this.pag, fciOrient, knowledge, initialColliders, scratch,
                    excludeSelectionBias, superVerbose);
        } catch (IllegalStateException ex) {
            orientationFailed = true;
            failureReason = ex.getMessage();
        }

        PagLegalityCheck.LegalPagRet legalPagQuiet = null;
        if (!orientationFailed) {
            // Modulo-knowledge certificate: knowledge-refined marks (e.g., tier arrowheads sharpening class
            // circles) must not fail the round-trip equality; all structural protections are retained.
            try {
                legalPagQuiet = PagLegalityCheck.isLegalPagModuloKnowledge(this.pag, new HashSet<>(selection),
                        knowledge, fciOrient, excludeSelectionBias);
            } catch (InterruptedException ie) {
                // An interrupt is not a legality verdict. Treating it as one did two things: the sweep carried on
                // as though the removal had been refused, and the interrupted state was written into
                // illegalStates, where a later round reads it back as a genuine illegality and refuses a removal
                // that was never actually tested. Restore the graph and let the stop propagate.
                restorePag(_pag);
                if (r0r4Strategy != null) {
                    r0r4Strategy.setSepsetMap(this.sepsets);
                }
                throw ie;
            }
        }

        if (orientationFailed || !legalPagQuiet.isLegalPag()) {
            illegalStates.put(stateKey, Boolean.TRUE);

            if (verbose) {
                TetradLogger.getInstance().log("\tTried removing " + _edge
                        + ", but it didn't lead to a PAG, sepset = " + b);
                TetradLogger.getInstance().log("\tReason = "
                        + (orientationFailed ? ("reorientation failed: " + failureReason)
                        : legalPagQuiet.getReason()));
            }

            restorePag(_pag);
            if (r0r4Strategy != null) {
                r0r4Strategy.setSepsetMap(this.sepsets);
            }
            return false;
        }

        if (memoHit) {
            // Audit mode only: the memo said illegal, the recomputation says
            // legal. Reorientation is not a function of (skeleton, sepsets).
            TetradLogger.getInstance().log("LEGALITY MEMO MISMATCH at " + _edge
                    + ": memoized ILLEGAL, recomputed LEGAL. Reorientation is "
                    + "nondeterministic given (skeleton, sepsets); investigate before "
                    + "trusting the memo.");
        }

        if (gates.anyGateOn()) {
            boolean accepted;
            try {
                accepted = gates.accepts(this.pag, CorrectnessGates.tryZhangMag(this.pag), scratch,
                        "removal of " + _edge + " | " + b);
            } catch (InterruptedException ie) {
                // Not a gate verdict: restore and let the stop propagate (see SearchCancellation).
                restorePag(_pag);
                if (r0r4Strategy != null) {
                    r0r4Strategy.setSepsetMap(this.sepsets);
                }
                throw ie;
            }

            if (!accepted) {
                // Gate veto: revert exactly as for an illegal state, but do not memoize (the verdict depends on
                // the committed baseline or score, which change).
                if (verbose) {
                    TetradLogger.getInstance().log("\tTried removing " + _edge + ", legal PAG, but a correctness "
                            + "gate vetoed it; sepset = " + b);
                }
                restorePag(_pag);
                if (r0r4Strategy != null) {
                    r0r4Strategy.setSepsetMap(this.sepsets);
                }
                return false;
            }
        }

        // Commit: adopt the scratch map wholesale. The strategy already points
        // at it.
        this.sepsets = scratch;
        graphVersion++;
        gates.committed(this.pag, this.sepsets);
        if (commitListener != null) commitListener.accept(new EdgeListGraph(this.pag));

        if (verbose) {
            TetradLogger.getInstance().log("Removing " + _edge + " (" + type + "), sepset = " + b);
        }

        return true;
    }

    /**
     * Seeds known separators from the initial DAG for the I-map gate: for each nonadjacent pair, the parent set
     * that d-separates it in D, kept iff the test confirms it at imapAlpha.
     */
    private void seedKnownSeparators(Graph dag) throws InterruptedException {
        List<Node> ns = dag.getNodes();
        for (int i = 0; i < ns.size(); i++) {
            checkInterrupted();
            for (int j = i + 1; j < ns.size(); j++) {
                Node a = ns.get(i), b = ns.get(j);
                if (dag.isAdjacentTo(a, b)) continue;
                Set<Node> paA = new HashSet<>(dag.getParents(a));
                Set<Node> sep = dag.paths().isMSeparatedFrom(a, b, paA, false) ? paA : new HashSet<>(dag.getParents(b));
                Node x = this.pag.getNode(a.getName()), z = this.pag.getNode(b.getName());
                if (x == null || z == null) continue;
                Set<Node> mapped = new HashSet<>();
                for (Node n : sep) {
                    Node own = this.pag.getNode(n.getName());
                    if (own != null) mapped.add(own);
                }
                if (gates.judgedIndependent(x, z, mapped)) {
                    gates.addKnownSeparator(x, z, mapped);
                }
            }
        }
    }

    /**
     * Restores the PAG from a backup copy, re-wrapping in the replication policy
     * if it was in force (a plain copy would silently drop the wrapper).
     */
    private void restorePag(Graph backup) {
        this.pag = replicatingGraph
                ? new ReplicatingGraph(backup, new LagReplicationPolicy())
                : backup;
    }

    // -------------------------------------------------------------------------
    // Phase 2: the saturating step (Cor. saturation / Thm. algorithm).
    // -------------------------------------------------------------------------

    /**
     * Deletes every still-adjacent pair whose separator has been test-confirmed
     * (the {@link #foundSepsets} record) simultaneously, records the separators,
     * and reorients once from scratch. Under the oracle, with the confirmed set
     * comprising all spurious edges (progress / out-of-B coverage), the result
     * is the legal Markov PAG G* -- unconditionally, with no per-step
     * certificate. The result is kept when legal; an illegal result is reverted
     * with a loud diagnostic, since under the oracle illegality here contradicts
     * the corollary and indicates test error, a coverage failure, or a bug.
     *
     * @return true iff the saturating step committed (removed at least one edge)
     */
    private boolean saturatingPass(boolean excludeSelectionBias, Set<Triple> initialColliders)
            throws InterruptedException {
        checkInterrupted();

        List<Edge> confirmed = new ArrayList<>();

        for (Edge e : this.pag.getEdges()) {
            Node x = e.getNode1();
            Node y = e.getNode2();

            if (knowledge != null && (knowledge.isRequired(x.getName(), y.getName())
                    || knowledge.isRequired(y.getName(), x.getName()))) continue;

            if (foundSepsets.containsKey(Set.of(x, y))) {
                confirmed.add(e);
            }
        }

        if (confirmed.isEmpty()) {
            return false;
        }

        confirmed.sort(EDGE_ORDER);

        TetradLogger.getInstance().log("\nSaturating step: deleting " + confirmed.size()
                + " confirmed-spurious edge(s) together and reorienting once from the recorded separators.");

        Graph backup = new EdgeListGraph(this.pag);

        SepsetMap scratch = copySepsetMap(this.sepsets);
        if (r0r4Strategy != null) {
            r0r4Strategy.setSepsetMap(scratch);
        }

        for (Edge e : confirmed) {
            Node x = e.getNode1();
            Node y = e.getNode2();
            Edge live = this.pag.getEdge(x, y);
            if (live != null) {
                this.pag.removeEdge(live);
            }
            scratch.set(x, y, foundSepsets.get(Set.of(x, y)));
        }

        final String satKey = skeletonSignature(this.pag) + "|" + sepsetSignature(scratch);
        if (Boolean.TRUE.equals(illegalStates.get(satKey)) && !auditLegalityMemo) {
            restorePag(backup);
            if (r0r4Strategy != null) {
                r0r4Strategy.setSepsetMap(this.sepsets);
            }
            return false;
        }

        boolean orientationFailed = false;
        String failureReason = null;

        try {
            redoGfciOrientation(this.pag, fciOrient, knowledge, initialColliders, scratch,
                    excludeSelectionBias, superVerbose);
        } catch (IllegalStateException ex) {
            orientationFailed = true;
            failureReason = ex.getMessage();
        }

        PagLegalityCheck.LegalPagRet legal = null;
        if (!orientationFailed) {
            // Modulo-knowledge certificate; see tryToModifyGraph.
            try {
                legal = PagLegalityCheck.isLegalPagModuloKnowledge(this.pag, new HashSet<>(selection),
                        knowledge, fciOrient, excludeSelectionBias);
            } catch (InterruptedException ie) {
                // As in tryToModifyGraph: not a legality verdict. Converting it into one also reached the
                // SATURATION REVERTED warning below, which told the user to investigate a bug -- with a null
                // reason, since failureReason was never set on this path -- when all that had happened was a stop.
                restorePag(backup);
                if (r0r4Strategy != null) {
                    r0r4Strategy.setSepsetMap(this.sepsets);
                }
                throw ie;
            }
        }

        if (orientationFailed || !legal.isLegalPag()) {
            illegalStates.put(satKey, Boolean.TRUE);
            restorePag(backup);
            if (r0r4Strategy != null) {
                r0r4Strategy.setSepsetMap(this.sepsets);
            }

            TetradLogger.getInstance().warn("SATURATION REVERTED: the saturating reorientation "
                    + (orientationFailed ? ("failed (" + failureReason + ")") : "was not a legal PAG ("
                    + legal.getReason() + ")")
                    + ". Every deleted pair was test-confirmed independent, so under the oracle this "
                    + "contradicts the saturation corollary; it indicates finite-sample test error, an "
                    + "out-of-B coverage failure, or a bug, and should be investigated.");
            return false;
        }

        if (gates.anyGateOn()) {
            boolean accepted;
            try {
                accepted = gates.accepts(this.pag, CorrectnessGates.tryZhangMag(this.pag), scratch,
                        "saturating batch of " + confirmed.size() + " edge(s)");
            } catch (InterruptedException ie) {
                restorePag(backup);
                if (r0r4Strategy != null) {
                    r0r4Strategy.setSepsetMap(this.sepsets);
                }
                throw ie;
            }

            if (!accepted) {
                restorePag(backup);
                if (r0r4Strategy != null) {
                    r0r4Strategy.setSepsetMap(this.sepsets);
                }
                TetradLogger.getInstance().warn("SATURATION REVERTED by a correctness gate: the joint removal is a "
                        + "legal PAG but either asserts an independence the test judges false at imapAlpha, or "
                        + "does not improve the MAG score.");
                return false;
            }
        }

        this.sepsets = scratch;
        graphVersion++;
        gates.committed(this.pag, this.sepsets);
        if (commitListener != null) commitListener.accept(new EdgeListGraph(this.pag));

        TetradLogger.getInstance().log("Saturating step committed: " + confirmed.size()
                + " edge(s) removed.");
        return true;
    }

    // -------------------------------------------------------------------------
    // Detection with confirmation, and discharge.
    // -------------------------------------------------------------------------

    /**
     * Scans every leg and chord of every discriminating path in the current PAG
     * and classifies it via the same sweep the removal phase uses -- a leg is
     * confirmed spurious only by a test-confirmed separator, never by a
     * graphical proposal alone. Newly confirmed pairs are recorded into
     * {@link #foundSepsets}, which is what lets the outer loop discharge them
     * (by single-edge removal or by the saturating pass). Indeterminate blocking
     * searches are propagated so a null result reads "no phantom confirmed
     * within budget" rather than "no phantom exists".
     */
    private NongenuineScan scanNongenuineLegs() throws InterruptedException {
        Set<DiscriminatingPath> ddps = FciOrient.listDiscriminatingPaths(pag, -1, true);

        // Within one pass, the same pair can appear as a leg/chord of several
        // discriminating paths; memoize the verdict per unordered pair. (The PAG
        // is not mutated during this scan, so the verdict is stable.)
        Map<Set<Node>, LegVerdict> verdictCache = new HashMap<>();

        final long deadlineMs = (timeout < 0L)
                ? Long.MAX_VALUE
                : System.currentTimeMillis() + timeout;

        boolean sawIndeterminate = false;
        boolean newEvidence = false;
        Edge firstConfirmed = null;

        for (DiscriminatingPath dd : ddps) {
            // Many legs are answered from verdictCache or foundSepsets without entering the sweep, so this loop
            // can run a long way without reaching any code that checks for itself.
            checkInterrupted();

            List<Node> colliderPath = dd.getColliderPath();

            List<Node> spine = new ArrayList<>(colliderPath);
            spine.addFirst(dd.getX());
            spine.addLast(dd.getY());

            // Path edges: consecutive spine vertices.
            for (int i = 0; i < spine.size() - 1; i++) {
                Node m = spine.get(i);
                Node n = spine.get(i + 1);

                boolean known = foundSepsets.containsKey(Set.of(m, n));
                LegVerdict v = legVerdict(m, n, deadlineMs, verdictCache);

                if (v == LegVerdict.SPURIOUS) {
                    if (!known) newEvidence = true;
                    if (firstConfirmed == null) firstConfirmed = pag.getEdge(m, n);
                } else if (v == LegVerdict.INDETERMINATE) {
                    sawIndeterminate = true;
                }
            }

            // Chords v_i *-> c: each interior collider to the far endpoint y.
            Node y = dd.getY();
            for (Node v0 : colliderPath) {
                boolean known = foundSepsets.containsKey(Set.of(v0, y));
                LegVerdict v = legVerdict(v0, y, deadlineMs, verdictCache);

                if (v == LegVerdict.SPURIOUS) {
                    if (!known) newEvidence = true;
                    if (firstConfirmed == null) firstConfirmed = pag.getEdge(v0, y);
                } else if (v == LegVerdict.INDETERMINATE) {
                    sawIndeterminate = true;
                }
            }
        }

        return new NongenuineScan(firstConfirmed, newEvidence, sawIndeterminate);
    }

    /**
     * Classifies one adjacent pair on a discriminating path. SPURIOUS requires a
     * test-confirmed separator: either one already on record, or one found now
     * by the shared sweep against the live view. A confirmed separator is
     * recorded so the pair can be discharged.
     */
    private LegVerdict legVerdict(Node m, Node n, long deadlineMs, Map<Set<Node>, LegVerdict> cache)
            throws InterruptedException {
        Edge edge = pag.getEdge(m, n);
        if (edge == null) {
            return LegVerdict.NOT_SPURIOUS;
        }

        Set<Node> key = Set.of(m, n);

        // Triangles only: as in the removal phase, an adjacency in no triangle of G_0 is taken as genuine.
        if (noInitialTriangle.contains(key)) {
            return LegVerdict.NOT_SPURIOUS;
        }

        // Cheapest signal first: a separator already confirmed for this pair is
        // a data fact; the adjacency is spurious.
        if (foundSepsets.containsKey(key)) {
            return LegVerdict.SPURIOUS;
        }

        LegVerdict cached = cache.get(key);
        if (cached != null) {
            return cached;
        }

        Set<Set<Node>> tried = new HashSet<>();

        SweepOutcome live = sweepForSepset(this.pag, m, n, deadlineMs, tried, true);

        Set<Node> found = live.sepset();

        LegVerdict v;
        if (found != null) {
            foundSepsets.put(key, found);  // test-confirmed; enables discharge
            v = LegVerdict.SPURIOUS;
        } else if (live.indeterminate()) {
            v = LegVerdict.INDETERMINATE;
        } else {
            v = LegVerdict.NOT_SPURIOUS;
        }

        cache.put(key, v);
        return v;
    }

    // -------------------------------------------------------------------------
    // Seed searches.
    // -------------------------------------------------------------------------

    /**
     * Configures and returns a new PermutationSearch using the BOSS algorithm.
     */
    private @NotNull PermutationSearch getBossSearch() {
        Boss subAlg = new Boss(score);
        subAlg.setUseBes(useBes);
        subAlg.setNumStarts(numStarts);
        subAlg.setNumThreads(Runtime.getRuntime().availableProcessors());
        subAlg.setVerbose(false);
        PermutationSearch alg = new PermutationSearch(subAlg);
        alg.setKnowledge(knowledge);
        return alg;
    }

    /**
     * Parameterizes and returns a new GRaSP search.
     */
    private @NotNull Grasp getGraspSearch() {
        Grasp grasp = new Grasp(test, score);

        grasp.setDepth(3);
        grasp.setUncoveredDepth(1);
        grasp.setNonSingularDepth(1);
        grasp.setOrdered(true);
        grasp.setUseScore(!graspUseRaskuttiUhler);
        grasp.setUseRaskuttiUhler(graspUseRaskuttiUhler);
        grasp.setUseDataOrder(useDataOrder);
        grasp.setAllowInternalRandomness(false);
        grasp.setVerbose(superVerbose);
        grasp.setNumStarts(numStarts);
        grasp.setKnowledge(this.knowledge);

        return grasp;
    }

    // -------------------------------------------------------------------------
    // Settings.
    // -------------------------------------------------------------------------

    /**
     * Sets the algorithm to use to get the initial CPDAG.
     *
     * @param startWith the algorithm to use to get the initial CPDAG.
     */
    public void setStartWith(START_WITH startWith) {
        this.startWith = startWith;
    }

    /**
     * Sets the knowledge used in search.
     *
     * @param knowledge This knowledge.
     */
    public void setKnowledge(Knowledge knowledge) {
        this.knowledge = new Knowledge(knowledge);
    }

    /**
     * Sets the verbosity level of the search algorithm.
     *
     * @param superVerbose true to enable superVerbose mode, false to disable it
     */
    public void setSuperVerbose(boolean superVerbose) {
        this.superVerbose = superVerbose;
    }

    /**
     * Sets whether the FCI orientation engine logs its rule-by-rule output (R1-R4 firings,
     * discriminating-path stamps). Independent of verbose; OR'd with superVerbose for the
     * engine, so superVerbose alone behaves as before.
     *
     * @param logFinalOrientations True, if so.
     */
    public void setLogFinalOrientations(boolean logFinalOrientations) {
        this.logFinalOrientations = logFinalOrientations;
    }

    /**
     * True just in case good and restored changes are printed.
     *
     * @param verbose True if changes to the graph should be printed.
     */
    public void setVerbose(boolean verbose) {
        this.verbose = verbose;
    }

    /**
     * Sets the number of starts for BOSS.
     *
     * @param numStarts The number of starts.
     */
    public void setNumStarts(int numStarts) {
        this.numStarts = numStarts;
    }

    /**
     * Sets whether to use the BES (Backward Elimination Search) algorithm during the search.
     *
     * @param useBes true to use the BES algorithm, false otherwise
     */
    public void setUseBes(boolean useBes) {
        this.useBes = useBes;
    }

    /**
     * Sets the flag indicating whether to use data order.
     *
     * @param useDataOrder {@code true} if the data order should be used, {@code false} otherwise.
     */
    public void setUseDataOrder(boolean useDataOrder) {
        this.useDataOrder = useDataOrder;
    }

    /**
     * Sets whether GRaSP, when used as the starting algorithm, should use the Raskutti-Uhler test-based method
     * instead of the score-based method. Ignored unless the start-with option is GRaSP.
     *
     * @param graspUseRaskuttiUhler True to use the Raskutti-Uhler method.
     */
    public void setGraspUseRaskuttiUhler(boolean graspUseRaskuttiUhler) {
        this.graspUseRaskuttiUhler = graspUseRaskuttiUhler;
    }

    /**
     * Sets whether the Zhang complete rule set should be used; false if only R1-R4 (the rule set of the original FCI)
     * should be used. True by default.
     *
     * @param completeRuleSetUsed True for the complete Zhang rule set.
     */
    public void setCompleteRuleSetUsed(boolean completeRuleSetUsed) {
        this.completeRuleSetUsed = completeRuleSetUsed;
    }

    /**
     * Sets the depth of search, which is the maximum number of variables conditioned on in any test.
     *
     * @param depth This maximum.
     */
    public void setDepth(int depth) {
        if (depth < -1) {
            throw new IllegalArgumentException("Depth must be -1 (unlimited) or >= 0: " + depth);
        }

        this.depth = depth;
    }

    /**
     * Sets the flag indicating whether the graph should be replicated during the search process.
     *
     * @param replicatingGraph true to enable graph replication, false otherwise.
     */
    public void setReplicatingGraph(boolean replicatingGraph) {
        this.replicatingGraph = replicatingGraph;
    }

    /**
     * Sets whether selection bias should be excluded during the search process.
     *
     * @param excludeSelectionBias True to exclude selection bias, false otherwise.
     */
    public void setExcludeSelectionBias(boolean excludeSelectionBias) {
        this.excludeSelectionBias = excludeSelectionBias;
    }

    /**
     * Sets the radius for the RB (Recursive Blocking) conditioning pool.
     *
     * @param rbRadius the radius to be set (-1 for unlimited)
     */
    public void setRbRadius(int rbRadius) {
        this.rbRadius = rbRadius;
    }

    /**
     * Retrieves the current depth of recursion.
     *
     * @return the depth of recursion as an integer
     */
    public int getRecursiveDepth() {
        return recursiveDepth;
    }

    /**
     * Sets the depth level for recursive operations.
     *
     * @param recursiveDepth the maximum depth to which the recursion is allowed
     */
    public void setRecursiveDepth(int recursiveDepth) {
        this.recursiveDepth = recursiveDepth;
    }

    /**
     * Sets the maximum length of the discriminating path.
     *
     * @param maxDiscriminatingPathLength the maximum number of steps or nodes allowed in the discriminating path.
     */
    public void setMaxDiscriminatingPathLength(int maxDiscriminatingPathLength) {
        this.maxDiscriminatingPathLength = maxDiscriminatingPathLength;
    }

    /**
     * Sets the timeout for per-edge separator searches, or -1 for unlimited.
     * Wall-clock, hence nondeterministic; prefer {@link #setMaxTestsPerPair} in
     * experiments that must be reproducible.
     *
     * @param timeout the maximum time in milliseconds per edge.
     */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    /**
     * Caps the size of not-followed subsets in the sweep's outer layer.
     *
     * @param sweepNfMaxSize the cap, or -1 for unlimited (the full family).
     */
    public void setSweepNfMaxSize(int sweepNfMaxSize) {
        this.sweepNfMaxSize = sweepNfMaxSize;
    }

    /**
     * Caps the size of addition subsets in the sweep's inner layer.
     *
     * @param sweepAddMaxSize the cap, or -1 for unlimited.
     */
    public void setSweepAddMaxSize(int sweepAddMaxSize) {
        this.sweepAddMaxSize = sweepAddMaxSize;
    }

    /**
     * Caps the size of removal subsets in the sweep's inner layer.
     *
     * @param sweepRemoveMaxSize the cap, or -1 for unlimited.
     */
    public void setSweepRemoveMaxSize(int sweepRemoveMaxSize) {
        this.sweepRemoveMaxSize = sweepRemoveMaxSize;
    }

    /**
     * Sets a deterministic per-pair budget on independence tests, across all
     * views. Exhaustion yields an indeterminate sweep.
     *
     * @param maxTestsPerPair the cap, or -1 for unlimited.
     */
    public void setMaxTestsPerPair(long maxTestsPerPair) {
        this.maxTestsPerPair = maxTestsPerPair;
    }

    /**
     * Turns the legality memo into an audit: hits are recomputed and mismatches
     * logged, verifying that reorientation is deterministic given
     * (skeleton, sepsets). Slower than either memo-on or memo-off; diagnostic
     * use only.
     *
     * @param auditLegalityMemo false by default.
     */
    public void setAuditLegalityMemo(boolean auditLegalityMemo) {
        this.auditLegalityMemo = auditLegalityMemo;
    }

    /**
     * Sets whether the final discriminating-path detection scan runs.
     *
     * @param detectionEnabled true by default.
     */
    public void setDetectionEnabled(boolean detectionEnabled) {
        this.detectionEnabled = detectionEnabled;
    }

    /**
     * Sets a diagnostic observer that receives a copy of the PAG after every commit (each single-edge removal and
     * each saturating pass that commits). Observation only: the observer cannot veto or change a commit, and the
     * default is none. The oracle harnesses use it to audit intermediate states, e.g. whether each committed state
     * is an I-map of the truth.
     *
     * @param commitListener the observer, or null for none.
     */
    public void setCommitListener(Consumer<Graph> commitListener) {
        this.commitListener = commitListener;
    }

    /**
     * Sets whether the saturating pass (joint removal of all test-confirmed
     * spurious pairs when no single-edge removal commits) runs. With it off,
     * such pairs are reported by the final scan as undischarged rather than
     * removed, and the oracle-correctness guarantee is forfeited.
     *
     * @param useSaturatingStep true by default.
     */
    public void setUseSaturatingStep(boolean useSaturatingStep) {
        this.useSaturatingStep = useSaturatingStep;
    }

    /**
     * Sets whether, after a gated removal reverts, the remaining data-valid
     * separators for the pair are tried in canonical order until one commits.
     * Changes trajectories; re-certify (PKE12) before trusting a configuration
     * with this on.
     *
     * @param retrySepsetsOnRevert true by default.
     */
    public void setRetrySepsetsOnRevert(boolean retrySepsetsOnRevert) {
        this.retrySepsetsOnRevert = retrySepsetsOnRevert;
    }

    /**
     * Sets the cap for the small-subset shortcut pass; -1 disables it.
     * Non-default values change trajectories and require re-validation.
     *
     * @param quickSubsetDepth the cap, or -1 for off (default).
     */
    public void setQuickSubsetDepth(int quickSubsetDepth) {
        this.quickSubsetDepth = quickSubsetDepth;
    }

    /**
     * Turns the I-map gate on or off (default off); see {@link CorrectnessGates#setRequireImapStates(boolean)}.
     *
     * @param requireImapStates true to require every committed state to introduce no uncertified independence.
     */
    public void setRequireImapStates(boolean requireImapStates) {
        gates.setRequireImapStates(requireImapStates);
    }

    /**
     * Turns the score step on or off (default off). Kept under its historical name; the rule is the one shared
     * with the *-FCI family through {@link CorrectnessGates}: a legal candidate's Zhang MAG must score STRICTLY
     * above the committed state's by more than {@code SCORE_EPSILON}, not merely not drop. Requires a SemBicScore
     * built on a covariance matrix with zero structure prior; refused with the time-lag replicating-graph wrapper.
     *
     * @param requireNoScoreDrop true to turn the score step on.
     */
    public void setRequireNoScoreDrop(boolean requireNoScoreDrop) {
        gates.setUseScoreStep(requireNoScoreDrop);
    }

    /**
     * Sets the significance level of the I-map gate's tests (default 0.001); see
     * {@link CorrectnessGates#setImapAlpha(double)}.
     *
     * @param imapAlpha a level in [0, 1].
     */
    public void setImapAlpha(double imapAlpha) {
        gates.setImapAlpha(imapAlpha);
    }

    /**
     * Sets how the I-map gate picks the separator it tests; see
     * {@link CorrectnessGates#setRecursiveBlockingSeparators(boolean)}. True (the default) is the behavior before
     * this option existed; false always uses the pair's pruned ancestor set, which is bounded and deterministic.
     *
     * @param recursiveBlockingSeparators false to use the pruned ancestor set only. Default true.
     */
    public void setImapRecursiveBlockingSeparators(boolean recursiveBlockingSeparators) {
        gates.setRecursiveBlockingSeparators(recursiveBlockingSeparators);
    }

    /**
     * Turns the Markov-check gate on or off (default off). With it on, the Markov checker's statistics are
     * computed for the start graph, and a removal is committed only if the resulting graph's statistics satisfy
     * the rule of {@link MarkovCheckGate}: each stays at or above the threshold, or is no worse than before the
     * removal. Independent of the I-map gate and the score step, and applied to the saturating batch as well.
     *
     * @param markovCheckGate true to turn the Markov-check gate on.
     * @see #setMarkovCheckGateThreshold(double)
     */
    public void setMarkovCheckGate(boolean markovCheckGate) {
        gates.setUseMarkovCheckGate(markovCheckGate);
    }

    /**
     * Sets the threshold of the Markov-check gate (default 0.05); see {@link MarkovCheckGate#setThreshold(double)}.
     *
     * @param threshold a threshold in (0, 1).
     */
    public void setMarkovCheckGateThreshold(double threshold) {
        gates.markovCheckGate().setThreshold(threshold);
    }

    /**
     * Sets which implied independencies the Markov-check gate tests, by the Markov checker's conditioning set
     * type (default the ordered local Markov property); see
     * {@link MarkovCheckGate#setConditioningSetType(ConditioningSetType)}. The gate's guarantee is for the type
     * it is given: a result that passes for one type can fail the Markov checker run with another.
     *
     * @param setType the conditioning set type.
     */
    public void setMarkovCheckGateConditioningSetType(ConditioningSetType setType) {
        gates.markovCheckGate().setConditioningSetType(setType);
    }

    /**
     * Returns the Markov-check gate's summary of the start graph of the last search.
     *
     * @return the summary, or null if the gate was off or no search has run.
     */
    public MarkovCheckGate.Summary getMarkovCheckStartSummary() {
        return gates.markovCheckGate().startSummary();
    }

    /**
     * Returns the Markov-check gate's summary of the graph the last search returned.
     *
     * @return the summary, or null if the gate was off or no search has run.
     */
    public MarkovCheckGate.Summary getMarkovCheckFinalSummary() {
        return gates.markovCheckGate().committedSummary();
    }

    /**
     * Sets whether the conflict-driven mark-flip escalation runs when the
     * live-view sweep fails for a pair. False gives the trajectory-trusting
     * core alone (the ablation baseline).
     *
     * @param useMarkFlipEscalation true by default.
     */
    public void setUseMarkFlipEscalation(boolean useMarkFlipEscalation) {
        this.useMarkFlipEscalation = useMarkFlipEscalation;
    }

    /**
     * Caps the number of single-mark flip hypotheses tried per pair by the
     * mark-flip escalation.
     *
     * @param maxMarkFlips the cap, or -1 for unlimited; 16 by default.
     */
    public void setMaxMarkFlips(int maxMarkFlips) {
        this.maxMarkFlips = maxMarkFlips;
    }

    /**
     * Sets whether an adjacency is searched for a separator only if it lies in a triangle of the initial graph
     * G_0 (the PAG of the start DAG), that is, only if its two nodes have a common neighbour there.
     *
     * <p>Warrant. PROVED (project note fcit-triangle-restriction, November 2026; not yet independently checked):
     * if the distribution is faithful to a MAG without selection bias and the start DAG is a minimal I-map of it,
     * then every adjacency of the start DAG that is not in the MAG lies in a triangle of the start DAG. So an
     * adjacency in no triangle of G_0 is genuine, and under an oracle skipping it changes nothing but the time
     * spent. CHECKED: no exception in 24,341 extra adjacencies over 6,000 random models and orderings under the
     * m-separation oracle.
     *
     * <p>Limits. The triangles must be those of G_0, not of the current graph. On data the premise is only
     * approximate: the start DAG need not be a minimal I-map, and the restriction then also stops the tests from
     * removing a genuine-looking adjacency that a test would call independent, so results can differ from the
     * unrestricted search. The proof does not cover background knowledge, which can keep the start DAG from being
     * a minimal I-map, or selection bias. With the complete-graph start every adjacency is in a triangle and the
     * setting has no effect.
     *
     * @param trianglesOnly true to restrict the separator search to triangles of the initial graph; false by
     *                      default.
     */
    public void setTrianglesOnly(boolean trianglesOnly) {
        this.trianglesOnly = trianglesOnly;
    }

    /**
     * The adjacent pairs of the given graph whose two nodes have no common neighbour in it.
     */
    private static Set<Set<Node>> pairsInNoTriangle(Graph graph) {
        Set<Set<Node>> pairs = new HashSet<>();

        for (Edge edge : graph.getEdges()) {
            Node x = edge.getNode1();
            Node y = edge.getNode2();
            Set<Node> common = new HashSet<>(graph.getAdjacentNodes(x));
            common.retainAll(graph.getAdjacentNodes(y));

            if (common.isEmpty()) {
                pairs.add(Set.of(x, y));
            }
        }

        return Set.copyOf(pairs);
    }

    /**
     * Returns the CachedIndependenceQueries wrapping this run's test, if any, for cache-statistics reporting. Returns
     * null if the test is not cached.
     */
    private CachedIndependenceQueries findCache() {
        if (test instanceof CachedIndependenceQueries c) {
            return c;
        }
        return null;
    }

    // -------------------------------------------------------------------------
    // Types.
    // -------------------------------------------------------------------------

    private enum LegVerdict {SPURIOUS, NOT_SPURIOUS, INDETERMINATE}

    /**
     * Enumeration representing different start options.
     */
    public enum START_WITH {
        /**
         * Start with BOSS.
         */
        BOSS,
        /**
         * Start with GRaSP.
         */
        GRASP,
        /**
         * Start with SP.
         */
        SP,
        /**
         * Starts with an initial CPDAG over the variables of the independence test that is given in the constructor.
         */
        INITIAL_GRAPH,
        /**
         * Starts with a complete o-o graph.
         */
        COMPLETE_GRAPH
    }

    private record RemovalHit(int index, Edge edge, Set<Node> cond) {
    }

    private record IndependenceCheck(Edge edge, Set<Node> cond) {
    }

    /**
     * A separator found for a pair, and the graph version it was found at; see {@link #sweepFoundAt}.
     */
    private record FoundAt(long version, Set<Node> sepset) {
    }

    /**
     * Outcome of one sweep against one view: the first test-confirmed separator
     * (or null), and whether any blocking search along the way was truncated by
     * a deadline or cap, so a null separator means "not found within budget"
     * rather than "none exists".
     */
    private record SweepOutcome(Set<Node> sepset, boolean indeterminate) {
    }

    /**
     * Outcome of a detection scan. {@code edge} is a test-confirmed spurious
     * discriminating-path leg (the first in canonical scan order), or null if
     * none was confirmed. {@code newEvidence} is true iff the scan recorded a
     * separator for a pair not previously confirmed -- the discharge trigger.
     * {@code indeterminate} is true if any pair's search was budget-truncated,
     * so a null {@code edge} means "no phantom confirmed within budget" rather
     * than "no phantom exists."
     */
    private record NongenuineScan(Edge edge, boolean newEvidence, boolean indeterminate) {
    }
}
