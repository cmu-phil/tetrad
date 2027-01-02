/// ////////////////////////////////////////////////////////////////////////////
// For information as to what this class does, see the Javadoc, below.       //
//                                                                           //
// Copyright (C) 2026 by Joseph Ramsey, Peter Spirtes, Clark Glymour,        //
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

import edu.cmu.tetrad.annotation.Experimental;
import edu.cmu.tetrad.data.CovarianceMatrix;
import edu.cmu.tetrad.data.DataSet;
import edu.cmu.tetrad.data.ICovarianceMatrix;
import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.search.score.*;
import edu.cmu.tetrad.search.test.MsepTest;
import edu.cmu.tetrad.search.utils.MagToPag;
import edu.cmu.tetrad.util.MillisecondTimes;
import edu.cmu.tetrad.util.TetradLogger;

import java.util.*;

/**
 * Deprecating this due to performance issues. jdramsey 2026-12-10
 *
 * BOSS followed by a score-only backward step in MAG space. A latent-variable search with no
 * independence test anywhere: the edge removals and the orientations that hybrid searches (GFCI,
 * BFCI, FCIT) get from tests and separating sets are here decided by one whole-model score
 * comparison each.
 *
 * <p><b>The search.</b></p>
 * <ol>
 *   <li>Run BOSS with the linear Gaussian BIC and take its DAG. A DAG is a legal MAG, and on a DAG
 *   the MAG BIC of {@link MagRicfBicScorer} equals the SEM BIC, so the two steps use one score and
 *   one penalty.</li>
 *   <li>Repeat. From the current MAG, look at the Markov equivalent MAGs reachable by at most
 *   {@code maxMarkChanges} class-preserving changes (below). From each, try deleting one edge. A
 *   deletion is a candidate only if the result is still maximal, so every candidate is a legal
 *   MAG. Take the candidate with the highest MAG BIC, if it beats the current score by more than
 *   {@code minImprovement}; stop when none does.</li>
 *   <li>Return the PAG of the final MAG. All marks come from the selected MAG's class; no
 *   separating set is recorded and no orientation rule is run on test output.</li>
 * </ol>
 *
 * <p><b>The class-preserving changes.</b> Zhang and Spirtes (2005), Lemma 1: in a directed MAG,
 * changing {@code a -> b} to {@code a <-> b}, or back, gives a Markov equivalent MAG if and only if
 * (t1) there is no directed path from a to b other than the edge, (t2) every parent of a is a parent
 * of b and every spouse of a is a parent or spouse of b, and (t3) there is no discriminating path
 * for a on which b is the endpoint adjacent to a. Their Lemma 2: reversing {@code a -> b} preserves
 * equivalence if and only if Pa(b) = Pa(a) + {a} and Sp(b) = Sp(a). A reversal is two Lemma 1
 * changes; it is offered as one step so that moving between the DAG members of BOSS's class costs
 * one step each. Equivalent MAGs have the same score, so these changes need no fit.</p>
 *
 * <p><b>Why a deletion needs a mark change first.</b> A DAG that is an I-map of a latent projection
 * carries extra edges that cover for the bidirected edges it cannot draw. With truth
 * {@code c -> a <-> b <- d}, the sparsest DAGs are {@code c -> a, a -> b, c -> b, d -> b} and its
 * mirror. No single deletion from that DAG is an I-map. Change {@code a -> b} to {@code a <-> b}
 * (legitimate, since Pa(a) = {c} is inside Pa(b)), and {@code c -> b} becomes redundant.</p>
 *
 * <p><b>An optional second kind of move: a mark change that leaves the class. Off by default.</b> From
 * sample, BOSS often leaves the covering edge out, because all it carries is a weak dependence induced
 * through a collider. With truth {@code x --> y <-> z <-- w} the start is then usually the chain
 * {@code x --> y --> z <-- w}: the right adjacencies, nothing to delete, and no class-preserving change
 * that helps. With {@code markChangeMargin} set to zero or more, each pass also tries changing ONE mark
 * where Zhang and Spirtes' conditions fail, that is, where the change gives a MAG outside the current
 * class: a directed edge to a bidirected one, or a bidirected edge to a directed one. The two graphs
 * have the same adjacencies and the same number of parameters, so the MAG BIC compares them on
 * likelihood alone. The change is a candidate if the result is a legal MAG and the score rises by more
 * than the margin. In the large-sample limit this move does nothing from a start that contains the
 * truth, since all such graphs tie on likelihood; it is a finite-sample device.</p>
 *
 * <p>Why it is off by default. The gain from such a change can be no larger than the evidence for the
 * edge BOSS left out, which by BOSS's own decision was below the BIC penalty. So the move acts on
 * evidence weaker than an edge needs, at a threshold the margin sets, and it is tried at many places.
 * In first measurements at sample size 1000 it raised recovery of {@code x --> y <-> z <-- w} from 63
 * to 139 of 200 at a margin of 2, and on random models of 15 and 30 measured variables it added a few
 * correct arrowheads and more incorrect ones at every margin tried below 10.</p>
 *
 * <p><b>Locality.</b> To keep the candidate set small, the second and later changes of a sequence
 * must touch a node already touched by the sequence, and the deletion after a sequence must be of an
 * edge at a touched node. With no change, every edge is a deletion candidate. The same rule limits
 * where a class-leaving mark change is tried. {@link #setLocalMarkChanges(boolean)} with false drops the rule: every
 * change allowed by Zhang and Spirtes' conditions is followed from every MAG visited, and every edge of every
 * MAG visited is a deletion candidate. The bound on changes and the cap on MAGs visited still apply.</p>
 *
 * <p><b>Cost.</b> No equivalent MAG is visited twice in a pass, so a pass costs at most the size of the
 * part of the class it can reach, whatever {@code maxMarkChanges} is. That part is small where colliders
 * pin most orientations down and can be very large otherwise, so each pass also stops after
 * {@code maxStatesPerPass} equivalent MAGs. The visit is breadth-first; the cap cuts off the farthest.</p>
 *
 * <p><b>What is and is not established.</b></p>
 * <ul>
 *   <li>By construction: every state is a legal directed MAG, and the score never decreases.</li>
 *   <li>Risk of the optional second kind of move: at equal size any gain in likelihood counts, so
 *   where the evidence either way is weak a mark can be set by noise. The margin is the only guard.</li>
 *   <li>In the large-sample limit, with a consistent score and faithfulness: a deletion is accepted
 *   only if the result still contains the true distribution, so no true adjacency is removed, and
 *   the output is an I-map of the truth. This is the usual BIC argument, not a new proof.</li>
 *   <li>NOT established: that the search reaches the true class. "Change representative, then delete
 *   one edge" is exactly the move the six-node counterexample to the transformational form of the
 *   generalized Meek conjecture defeats, and the locality restriction and the bound on mark changes
 *   narrow the move further. A stall leaves extra adjacencies; it does not remove true ones.</li>
 *   <li>NOT established: anything from sample. That this is gentler on BOSS's output than a testing
 *   step is a hypothesis to be measured.</li>
 * </ul>
 *
 * <p><b>Background knowledge.</b> Knowledge is read edge by edge, as elsewhere in Tetrad: a required
 * {@code x --> y} must be in the graph, and where {@code x --> y} is forbidden an edge between x and y
 * must have an arrowhead at x, so it is {@code x <-- y} or {@code x <-> y}. Tiers are forbidden edges
 * from later to earlier tiers. BOSS is given the knowledge, so its DAG respects it, and every move of
 * the backward step keeps it: a required edge is never deleted, made bidirected or reversed; a
 * bidirected edge is never turned into a forbidden directed edge; a directed edge is never reversed
 * into a forbidden one. Knowledge is also given to the final conversion to a PAG, which may then
 * orient marks the equivalence class alone leaves as circles. Knowledge restricts which equivalent
 * MAGs can be visited, so it can also block a deletion that would otherwise be found. One limit to
 * know: if both directions between two variables are forbidden, BOSS leaves them non-adjacent, and
 * since there is no forward step the bidirected edge a latent common cause would call for is never
 * added.</p>
 *
 * <p><b>From an oracle.</b> Constructed from a true graph, the search uses no data. BOSS runs on
 * {@link GraphScore}, the m-separation oracle score. In the backward step "the score goes up" is
 * replaced by what the score decides in the large-sample limit: a deletion is accepted exactly when the
 * graph after it is still an I-map of the truth, that is, when every separation it asserts holds in
 * the true graph. The I-map check uses the pairwise Markov property: a MAG is an I-map of the truth if
 * and only if, for each of its nonadjacent pairs x and y, the truth separates x and y given the
 * ancestors of x and y in the MAG. That equivalence holds for maximal ancestral graphs when the
 * independence model is a compositional graphoid (Sadeghi and Lauritzen, 2014), which m-separation
 * is; the implementation is also tested against a brute-force check. All acceptable deletions tie, and
 * the first one found is taken, so a run from the oracle follows one path of the limit algorithm, not
 * all of them. The optional mark change does nothing from an oracle, since graphs of equal size tie.</p>
 *
 * <p>From a covariance matrix or a data set the model is linear: the score is the RICF likelihood, the
 * Gaussian maximum likelihood, which stays consistent for linear models with other error distributions
 * since it depends on the data through the covariance matrix alone. True edges that BOSS missed are not
 * restored; there is no forward step.</p>
 *
 * <p><b>With another score.</b> Constructed from a {@link Score}, the search runs BOSS with that score
 * and the backward step with {@link MagImsetBicScorer} over the same score: a closed-form MAG score built
 * from the score's local scores (Andrews, Cooper, Richardson and Spirtes, 2022), which on a DAG is the
 * score BOSS used. This is the way to drop the linear model: a Degenerate Gaussian score for mixed data,
 * a basis function score for nonlinear relations, a discrete score. The penalty is the given score's own;
 * {@link #setPenaltyDiscount(double)} has no effect. The imset score is exact for MAGs with no head of
 * more than two variables and can be wrong for some with larger heads; see that class for what is and is
 * not established. Candidates it refuses for size are passed over.</p>
 *
 * <p><b>Staged.</b> With {@link #setStaged(boolean)} on, the backward step is run once per variable instead of
 * once for the whole graph. The variables are taken in a causal order of the BOSS DAG. Each in turn enters with
 * arrows from its parents in that DAG, and the backward step is then run on the variables entered so far,
 * with mark changes anywhere among them and with deletions tried only at the new variable or between two of
 * its parents. Those are the only deletions that can succeed at that point if the graph on the earlier
 * variables is right, so the restriction is a saving and not a change in what is found. What is established:
 * for an order consistent with a MAG of the true class, with that MAG in place on the earlier variables, a
 * stage can always be finished by deletions at the new variable. NOT established: that a stage can never
 * stall for other orders, or when the earlier graph is only equivalent to the true one; no case of a stall is
 * known from an oracle with every equivalent MAG visited. The bound on mark changes, the cap on MAGs visited
 * and the locality rule apply in each stage as they do above, and they can stop a stage short. From sample
 * nothing is established, and an error made at an early variable is not revisited.</p>
 *
 * <p><b>Staged, from every DAG of BOSS's class.</b> With {@link #setStagedDags(int)} other than 1, the staged
 * backward step is run once from each of several DAGs Markov equivalent to the BOSS DAG, found breadth-first by
 * reversals of covered edges, BOSS's own DAG first; 0 means all of them. Each run takes a causal order of its
 * DAG, following BOSS's order where it can. The result with the best score is kept, which from an oracle is the
 * one with the fewest edges; on a tie the earlier run wins. Why: if no DAG of the class of BOSS's DAG has an edge whose removal leaves an I-map, which is where BOSS's
 * backward step stops and is so in particular for a DAG with the fewest edges, some DAG of
 * its class has its causal orders consistent with a MAG of the true class, and for such an order only the first
 * of the two things marked NOT established above is needed. The cost is one staged run per DAG, and the class
 * can be very large: a set of k variables that are all adjacent with no unshielded collider among them has k
 * factorial orientations. All the DAGs found are held in memory. The counts of MAGs visited and candidates
 * scored are totals over the runs; the moves, the stage order and the count of class-changing mark changes are
 * those of the run that was kept. Knowledge limits which reversals are made.</p>
 *
 * <p><b>Staged, by the orientation rules.</b> With {@link #setStagedByRules(boolean)} on, a stage is not a walk
 * over equivalent MAGs. Every MAG it handles is consistent with the stage order: each arrow points from the
 * earlier variable to the later. A move deletes one edge at the new variable and rebuilds the marks from
 * scratch: an arrowhead at the later variable of every edge; the unshielded colliders, which are those of the
 * current MAG that are still unshielded triples together with a choice for each triple the deletion has just
 * unshielded; and Zhang's rules R1 to R4 and R8 to R10, with R4 taken both ways. Each finished choice is made
 * into a MAG by turning the marks still open into tails, kept if it is a MAG with the unshielded colliders that
 * were put in, and scored; the best is taken if it improves the score. Marks that the order and the rules fix
 * for the current class are used to settle choices in advance. What is established, and machine-checked in
 * Lean up to cited results: the rules set no wrong mark here; and for every MAG one deletion away that is
 * consistent with the order, keeps the old unshielded colliders and has the marks fixed in advance, a Markov
 * equivalent MAG is among those scored, with the open marks turned into tails. Every MAG of the current class
 * that is consistent with the order, less one edge, is such a MAG if what is left is a MAG. So
 * {@link #setStagedAllCompletions(boolean)} is not needed for that. NOT established: that taking the
 * best-scoring move at each step is enough; see {@link #setStagedExhaustive(boolean)} for the stage that does
 * not rely on it. A run whose
 * order is consistent with no MAG of the true class cannot end at the true class in this mode, so it is best
 * used with several DAGs staged from. At most 12 unsettled triples are chosen among at one deletion.</p>
 *
 * @author Claude
 * @see MagRicfBicScorer
 * @see MagImsetBicScorer
 */
@Experimental
@Deprecated(since = "2026-12-10", forRemoval = false)
public final class BossMagDescent {

    private static final byte NONE = 0, TO = 1, FROM = 2, BI = 3;

    private final ICovarianceMatrix cov;
    private final List<Node> variables;
    private final MagRicfBicScorer scorer;

    // Score mode: BOSS on the given score, the backward step on the imset MAG score built from it.
    private final Score givenScore;
    private final MagImsetBicScorer imsetScorer;

    // Oracle mode: the true graph, its m-separation oracle, and a cache of the oracle's answers.
    private final Graph trueGraph;
    private final MsepTest oracle;
    private final Map<OracleQuery, Boolean> oracleAnswers = new HashMap<>();
    private final List<String> moves = new ArrayList<>();
    private double penaltyDiscount = 2.0;
    private int maxMarkChanges = 2;
    private int maxStatesPerPass = 1000;
    private double minImprovement = 1e-4;
    private double markChangeMargin = -1.0;
    private int numStarts = 1;
    private boolean useBes = true;
    private boolean localMarkChanges = true;
    private boolean verbose = false;
    private Knowledge knowledge = new Knowledge();
    private Graph startDag;
    private Graph finalMag;
    private double startScore = Double.NaN;
    private double finalScore = Double.NaN;
    private long candidatesScored;
    private long statesVisited;
    private int maxStatesInAPass;
    private int passesCapped;
    private int startKnowledgeViolations;
    private int classChangingMarkChanges;
    private long candidatesRefused;

    // Staged mode: whether it is on, the stage being run (null outside a stage), and the order last used.
    private boolean staged = false;
    private Stage stage;
    private List<Node> stageOrder = new ArrayList<>();

    // Staged from several DAGs of BOSS's class: how many (1 = BOSS's own only, 0 = all), and what the last run did.
    private int stagedDags = 1;
    private int stagedDagsTried;
    private boolean stagedClassExhausted;
    private int stagedRunsAtBest;
    private int stagedBestDag;
    private long stagedMillis;
    // Staged by rules: a stage deletes an edge at the new variable and rebuilds the marks by the orientation
    // rules under the stage order, in place of the walk over equivalent MAGs.
    private boolean stagedByRules = false;
    private boolean stagedAllCompletions = false;
    private long ruleLeaves;
    private long ruleBranches;
    private long ruleChoicesCapped;
    private boolean stagedExhaustive = false;
    private long ruleMagsExpanded;
    /**
     * Whether the results of stages are kept and reused by later staged runs of this object. See
     * {@link #setStageCache(boolean)}.
     */
    private boolean stageCache = false;
    private final Map<String, Mag> stageCacheMap = new HashMap<>();
    private long stageCacheHits;
    /**
     * Whether the summary line of a staged run is left out of the log. See {@link #setQuiet(boolean)}.
     */
    private boolean quiet = false;
    // The name that verbose lines begin with, and whether the moves of a stage are logged as they are made. The
    // moves are left out while several DAGs of a class are projected, where they would be the moves of every DAG.
    private String logName = null;
    private boolean logMoves = true;

    /**
     * Constructs the search for a covariance matrix.
     *
     * @param cov the covariance matrix, with its sample size.
     */
    public BossMagDescent(ICovarianceMatrix cov) {
        this.cov = Objects.requireNonNull(cov, "Covariance matrix not specified.");
        this.variables = cov.getVariables();
        this.scorer = new MagRicfBicScorer(cov);
        this.scorer.setSkipChecks(true);
        this.givenScore = null;
        this.imsetScorer = null;
        this.trueGraph = null;
        this.oracle = null;
    }

    /**
     * Constructs the search for a score: BOSS runs on the score, and the backward step on the imset MAG
     * score built from the same score. See the class description.
     *
     * @param score a decomposable score over the variables to search. Its penalty settings are used as
     *              they stand.
     */
    public BossMagDescent(Score score) {
        this.givenScore = Objects.requireNonNull(score, "Score not specified.");
        this.imsetScorer = new MagImsetBicScorer(score);
        this.variables = score.getVariables();
        this.cov = null;
        this.scorer = null;
        this.trueGraph = null;
        this.oracle = null;
    }

    /**
     * Constructs the search for an oracle: no data, every decision made by m-separation in a true graph.
     * See the class description.
     *
     * @param trueGraph the truth: a DAG, which may have latent variables, or a MAG over measured variables.
     *                  The search is over its measured variables.
     */
    public BossMagDescent(Graph trueGraph) {
        this.trueGraph = Objects.requireNonNull(trueGraph, "True graph not specified.");

        for (Edge edge : trueGraph.getEdges()) {
            if (!Edges.isDirectedEdge(edge) && !Edges.isBidirectedEdge(edge)) {
                throw new IllegalArgumentException("To serve as an oracle the graph must be a DAG or a MAG, with "
                        + "directed and bidirected edges only; found " + edge + ".");
            }
        }

        this.oracle = new MsepTest(trueGraph);
        this.variables = new ArrayList<>(trueGraph.getNodes());
        this.variables.removeIf(node -> node.getNodeType() == NodeType.LATENT);
        this.cov = null;
        this.scorer = null;
        this.givenScore = null;
        this.imsetScorer = null;
    }

    /**
     * Constructs the search for a continuous data set.
     *
     * @param dataSet a continuous data set with no missing values.
     */
    public BossMagDescent(DataSet dataSet) {
        this(new CovarianceMatrix(Objects.requireNonNull(dataSet, "Data set not specified.")));
    }

    // ------------------------------------------------------------------------------------------
    // Search
    // ------------------------------------------------------------------------------------------

    /**
     * Zhang and Spirtes (2005), Lemma 1, for {@code a -> b}: whether changing it to {@code a <-> b}
     * gives a Markov equivalent MAG.
     *
     * @param mag a directed MAG containing {@code a -> b}.
     * @param a   the tail node.
     * @param b   the head node.
     * @return true iff the change is legitimate.
     */
    public static boolean legitimateToBidirected(Graph mag, Node a, Node b) {
        List<Node> nodes = mag.getNodes();
        return Mag.of(mag, nodes).legitimateToBidirected(nodes.indexOf(a), nodes.indexOf(b));
    }

    /**
     * Zhang and Spirtes (2005), Lemma 1, read backward for {@code a <-> b}: whether changing it to
     * {@code a -> b} gives a Markov equivalent MAG.
     *
     * @param mag a directed MAG containing {@code a <-> b}.
     * @param a   the node that gets the tail.
     * @param b   the node that keeps the arrowhead.
     * @return true iff the change is legitimate.
     */
    public static boolean legitimateToDirected(Graph mag, Node a, Node b) {
        List<Node> nodes = mag.getNodes();
        return Mag.of(mag, nodes).legitimateToDirected(nodes.indexOf(a), nodes.indexOf(b));
    }

    /**
     * Zhang and Spirtes (2005), Lemma 2, for {@code a -> b}: whether reversing it gives a Markov
     * equivalent MAG.
     *
     * @param mag a directed MAG containing {@code a -> b}.
     * @param a   the tail node.
     * @param b   the head node.
     * @return true iff the reversal is legitimate.
     */
    public static boolean legitimateReversal(Graph mag, Node a, Node b) {
        List<Node> nodes = mag.getNodes();
        return Mag.of(mag, nodes).legitimateReversal(nodes.indexOf(a), nodes.indexOf(b));
    }

    /**
     * Whether a directed MAG is an I-map of a true graph, by the check the oracle mode uses: the pairwise
     * Markov property, each statement answered by m-separation in the truth. Exposed so that it can be
     * tested against a brute-force comparison of the two separation models, and for use in harnesses.
     *
     * @param mag   a legal MAG with directed and bidirected edges only, over the measured variables of the
     *              truth (matched by name).
     * @param truth the true graph: a DAG, possibly with latent variables, or a MAG.
     * @return true iff every separation the MAG asserts holds in the truth.
     */
    public static boolean isImap(Graph mag, Graph truth) {
        List<Node> measured = new ArrayList<>(truth.getNodes());
        measured.removeIf(node -> node.getNodeType() == NodeType.LATENT);
        MsepTest test = new MsepTest(truth);
        Mag m = Mag.of(mag, measured);

        return m.pairwiseMarkov(null, (i, j, given) -> {
            Set<Node> z = new HashSet<>();
            for (int k = given.nextSetBit(0); k >= 0; k = given.nextSetBit(k + 1)) z.add(measured.get(k));
            return test.isMSeparated(measured.get(i), measured.get(j), z);
        });
    }

    /**
     * Whether a graph with directed and bidirected edges only is a legal MAG, by this class's own checks
     * (ancestral, then maximal). Exposed so that the checks can be tested against
     * {@code graph.paths().isLegalMag()}.
     *
     * @param graph a graph with directed and bidirected edges only.
     * @return true iff it is ancestral and maximal.
     */
    public static boolean isLegalDirectedMag(Graph graph) {
        Mag m = Mag.of(graph, graph.getNodes());
        return m.isAncestral() && m.isMaximal();
    }

    /**
     * Runs BOSS, then the backward step, and returns the PAG of the final MAG.
     *
     * @return the PAG.
     * @throws InterruptedException if the thread is interrupted.
     */
    public Graph search() throws InterruptedException {
        Score score;

        if (isOracle()) {
            score = new GraphScore(this.trueGraph);
        } else if (this.givenScore != null) {
            score = this.givenScore;
        } else {
            SemBicScore semBicScore = new SemBicScore(this.cov);
            semBicScore.setPenaltyDiscount(this.penaltyDiscount);
            score = semBicScore;
        }

        Boss boss = new Boss(score);
        boss.setUseBes(this.useBes);
        boss.setNumStarts(this.numStarts);
        boss.setNumThreads(isOracle() ? 1 : Runtime.getRuntime().availableProcessors());
        boss.setVerbose(false);

        PermutationSearch permutationSearch = new PermutationSearch(boss);
        permutationSearch.setKnowledge(this.knowledge);

        long bossStart = MillisecondTimes.timeMillis();
        Graph dag = permutationSearch.search(false);

        if (this.verbose) {
            TetradLogger.getInstance().log(tag(false) + ": BOSS returned a DAG with " + dag.getNumEdges()
                    + " edges over " + dag.getNumNodes() + " variables in "
                    + (MillisecondTimes.timeMillis() - bossStart) + " ms.");
        }

        Graph mag = this.staged ? descendStaged(dag, permutationSearch.getOrder()) : descend(dag);

        MagToPag magToPag = new MagToPag(mag);
        magToPag.setKnowledge(this.knowledge);
        return magToPag.convert(false, true);
    }

    /**
     * Runs the backward step alone from a given directed MAG (a DAG, for instance) and returns the
     * final MAG, over this search's variables. The run's statistics are available afterwards from
     * the getters.
     *
     * @param start a legal MAG with directed and bidirected edges only, over variables named as in
     *              the covariance matrix.
     * @return the final MAG.
     * @throws InterruptedException if the thread is interrupted.
     */
    public Graph descend(Graph start) throws InterruptedException {
        return descend(start, false, null);
    }

    /**
     * Runs the backward step in stages from a given DAG and returns the final MAG, over this search's
     * variables. See the class description. The order of the stages is a causal order of the DAG: at each
     * step, of the variables whose parents have all entered, the one that comes first in the preferred order.
     * So a preferred order that is itself a causal order of the DAG is used as it stands. The order used is
     * available afterwards from {@link #getStageOrder()}.
     *
     * @param dag            a DAG over variables named as this search's are.
     * @param preferredOrder an order of the variables, or null for the order of this search's variable list.
     * @return the final MAG.
     * @throws InterruptedException if the thread is interrupted.
     */
    public Graph descendStaged(Graph dag, List<Node> preferredOrder) throws InterruptedException {
        return descend(dag, true, preferredOrder);
    }

    private Graph descend(Graph start, boolean inStages, List<Node> preferredOrder) throws InterruptedException {
        this.stage = null;
        this.stageOrder = new ArrayList<>();
        if (this.scorer != null) this.scorer.setPenaltyDiscount(this.penaltyDiscount);
        this.moves.clear();
        this.candidatesRefused = 0;
        this.candidatesScored = 0;
        this.statesVisited = 0;
        this.maxStatesInAPass = 0;
        this.passesCapped = 0;
        this.classChangingMarkChanges = 0;
        this.stagedDagsTried = 0;
        this.stagedClassExhausted = false;
        this.stagedRunsAtBest = 0;
        this.stagedBestDag = 0;
        this.stagedMillis = 0L;
        this.ruleLeaves = 0;
        this.ruleBranches = 0;
        this.ruleChoicesCapped = 0;
        this.ruleMagsExpanded = 0;

        this.startDag = GraphUtils.replaceNodes(start, this.variables);
        Mag cur = Mag.of(this.startDag, this.variables);

        // Knowledge, edge by edge: forbidden[i][j] and required[i][j] are about the directed edge i --> j.
        int n = cur.n;
        boolean[][] forbidden = new boolean[n][n];
        boolean[][] required = new boolean[n][n];
        // Tiered background knowledge (Andrews, Spirtes and Cooper 2020): keepDirected[i][j] says that i is in
        // an earlier tier than j, so that i --> j, if present, may be deleted but not made bidirected. BOSS is
        // given the tiers, so every edge across tiers starts out directed from the earlier to the later.
        boolean[][] keepDirected = new boolean[n][n];
        boolean tieredBackgroundKnowledge = this.knowledge.isTieredBackgroundKnowledge();
        boolean anyKnowledge = !this.knowledge.isEmpty();
        this.startKnowledgeViolations = 0;

        if (anyKnowledge) {
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    if (i == j) continue;
                    forbidden[i][j] = this.knowledge.isForbidden(name(i), name(j));
                    required[i][j] = this.knowledge.isRequired(name(i), name(j));
                    keepDirected[i][j] = tieredBackgroundKnowledge
                            && this.knowledge.isForbiddenByTiers(name(j), name(i));
                    if (forbidden[i][j] && cur.t[i][j] == TO) this.startKnowledgeViolations++;
                    if (required[i][j] && cur.t[i][j] != TO) this.startKnowledgeViolations++;
                }
            }

            if (this.startKnowledgeViolations > 0) {
                TetradLogger.getInstance().log("BOSS-MD: the start graph violates the knowledge in "
                        + this.startKnowledgeViolations + " place(s). The backward step "
                        + "adds no further violations but does not repair these.");
            }
        }

        double curScore = score(cur);
        this.startScore = curScore;
        this.finalScore = curScore;

        if (inStages && this.stagedDags != 1) {
            cur = descendInStagesOverClass(cur, preferredOrder, forbidden, required, keepDirected);
        } else if (inStages) {
            Mag dagBefore = this.verbose ? cur.copy() : null;
            cur = descendInStages(cur, preferredOrder, forbidden, required, keepDirected);
            if (dagBefore != null) logChanges(dagBefore, cur, "BOSS's DAG");
        } else {
            cur = descendFrom(cur, curScore, forbidden, required, keepDirected);
        }

        // A stage taken from the cache does not set the final score, so it is set here.
        if (inStages && this.stageCache) this.finalScore = score(cur);

        if (inStages && this.stagedByRules && !this.quiet) {
            TetradLogger.getInstance().log("BOSS-MD-Staged, by the rules: MAGs built " + this.ruleLeaves
                    + "; candidates scored " + this.candidatesScored + "; R4 taken both ways " + this.ruleBranches
                    + " time(s)" + (this.ruleChoicesCapped > 0 ? "; deletions with more than 12 unsettled triples: "
                    + this.ruleChoicesCapped : "")
                    + (this.stagedExhaustive ? "; MAGs followed from " + this.ruleMagsExpanded
                    + (this.passesCapped > 0 ? "; stages stopped at the cap: " + this.passesCapped : "") : "") + ".");
        }

        this.finalMag = cur.toGraph(this.variables);
        return this.finalMag;
    }

    /**
     * The staged backward step. The graph is built up over a causal order of the DAG; each variable enters
     * with arrows from its parents in the DAG, and the backward step is run on the variables entered so far.
     */
    private Mag descendInStages(Mag dag, List<Node> preferredOrder, boolean[][] forbidden, boolean[][] required,
                                boolean[][] keepDirected) throws InterruptedException {
        int n = dag.n;

        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (dag.t[i][j] == BI) {
                    throw new IllegalArgumentException("The staged search starts from a DAG; found "
                            + dag.edgeString(i, j, this.variables) + ".");
                }
            }
        }

        // Rank by the preferred order; a variable it does not list comes after those it does.
        int[] rank = new int[n];
        for (int i = 0; i < n; i++) rank[i] = n + i;

        if (preferredOrder != null) {
            Map<String, Integer> position = new HashMap<>();
            for (Node node : preferredOrder) position.putIfAbsent(node.getName(), position.size());
            for (int i = 0; i < n; i++) {
                Integer at = position.get(name(i));
                if (at != null) rank[i] = at;
            }
        }

        int[] order = dag.causalOrder(rank);
        if (order == null) throw new IllegalArgumentException("The staged search starts from a DAG; found a cycle.");
        for (int v : order) this.stageOrder.add(this.variables.get(v));
        int[] position = new int[n];
        for (int k = 0; k < n; k++) position[order[k]] = k;

        Mag cur = new Mag(n);
        boolean[] entered = new boolean[n];

        // The graph after a stage depends only on the variables entered so far, in their order, each with its
        // parents in the DAG. That sequence is the key under which the graph is kept when the cache is on.
        StringBuilder prefix = this.stageCache ? new StringBuilder() : null;

        try {
            for (int v : order) {
                entered[v] = true;
                boolean[] boundary = new boolean[n];
                boolean any = false;
                if (prefix != null) prefix.append(v).append(':');

                for (int u = 0; u < n; u++) {
                    if (dag.t[u][v] == TO) {
                        cur.set(u, v, TO);
                        boundary[u] = true;
                        any = true;
                        if (prefix != null) prefix.append(u).append(',');
                    }
                }

                if (prefix != null) prefix.append(';');

                // A variable with no parents adds no edge: the graph is as the last stage left it.
                if (!any) continue;

                if (prefix != null) {
                    Mag kept = this.stageCacheMap.get(prefix.toString());

                    if (kept != null) {
                        cur = kept.copy();
                        this.stageCacheHits++;
                        continue;
                    }
                }

                this.stage = new Stage(v, boundary, entered);
                cur = this.stagedByRules
                        ? stageByRules(cur, v, position, forbidden, required, keepDirected)
                        : descendFrom(cur, score(cur), forbidden, required, keepDirected);

                if (prefix != null) {
                    if (this.stageCacheMap.size() >= 20000) this.stageCacheMap.clear();
                    this.stageCacheMap.put(prefix.toString(), cur.copy());
                }
            }
        } finally {
            this.stage = null;
        }

        return cur;
    }

    /**
     * The staged backward step, run once from each of several DAGs of the start DAG's Markov equivalence class,
     * keeping the result with the best score. See the class description.
     */
    private Mag descendInStagesOverClass(Mag dag, List<Node> preferredOrder, boolean[][] forbidden,
                                         boolean[][] required, boolean[][] keepDirected) throws InterruptedException {
        long start = MillisecondTimes.timeMillis();
        List<Mag> dags = dagsOfClass(dag, forbidden, required, keepDirected);

        if (this.verbose) {
            TetradLogger.getInstance().log(tag(true) + ": " + dags.size() + " DAG(s) of BOSS's class to project"
                    + (this.stagedClassExhausted ? " (the whole class)." : " (the class has more).")
                    + (dags.size() > 1 ? " Moves are not listed DAG by DAG; what the kept MAG changed is listed "
                    + "at the end." : ""));
        }

        boolean logMovesBefore = this.logMoves;
        this.logMoves = dags.size() == 1;
        long lastProgress = start;

        Mag best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        List<String> bestMoves = new ArrayList<>();
        List<Node> bestOrder = new ArrayList<>();
        int bestChanges = 0;
        double[] scores = new double[dags.size()];

        for (int k = 0; k < dags.size(); k++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();

            this.moves.clear();
            this.stageOrder = new ArrayList<>();
            this.classChangingMarkChanges = 0;

            Mag m = descendInStages(dags.get(k), preferredOrder, forbidden, required, keepDirected);
            double sc = score(m);
            scores[k] = sc;
            this.stagedDagsTried++;

            boolean newBest = best == null || sc > bestScore;

            // With many DAGs a line each is too much: then only a new best, and the count every five seconds.
            if (this.verbose) {
                long now = MillisecondTimes.timeMillis();

                if (dags.size() <= 20 || newBest) {
                    TetradLogger.getInstance().log(tag(true) + ": DAG " + (k + 1) + " of " + dags.size() + ": "
                            + (m.numEdges() == dags.get(k).numEdges() ? "no edge removed, " + m.numEdges()
                            + " edges" : dags.get(k).numEdges() + " edges down to " + m.numEdges()) + ", score "
                            + String.format(Locale.ROOT, "%.3f", sc) + (!newBest || k == 0 ? ""
                            : sc - bestScore < 0.0005 ? "  (new best, by less than 0.001)" : "  (new best)")
                            + ".");
                    lastProgress = now;
                } else if (now - lastProgress >= 5000L) {
                    TetradLogger.getInstance().log(tag(true) + ": " + (k + 1) + " of " + dags.size()
                            + " DAGs projected; best so far " + best.numEdges() + " edges, score "
                            + String.format(Locale.ROOT, "%.3f", bestScore) + ".");
                    lastProgress = now;
                }
            }

            if (newBest) {
                best = m;
                bestScore = sc;
                bestMoves = new ArrayList<>(this.moves);
                bestOrder = this.stageOrder;
                bestChanges = this.classChangingMarkChanges;
                this.stagedBestDag = k + 1;
            }
        }

        for (double sc : scores) {
            if (sc >= bestScore - this.minImprovement) this.stagedRunsAtBest++;
        }

        this.moves.clear();
        this.moves.addAll(bestMoves);
        this.stageOrder = bestOrder;
        this.classChangingMarkChanges = bestChanges;
        this.finalScore = bestScore;
        this.stagedMillis = MillisecondTimes.timeMillis() - start;
        this.logMoves = logMovesBefore;

        if (this.verbose && best != null) {
            logChanges(dags.get(this.stagedBestDag - 1), best, "DAG " + this.stagedBestDag);
        }

        if (!this.quiet) TetradLogger.getInstance().log("BOSS-MD-Staged: staged from " + this.stagedDagsTried + " DAG(s) of BOSS's class"
                + (this.stagedClassExhausted ? " (the whole class)" : " (the class has more)") + " in "
                + this.stagedMillis + " ms. Runs that reached the best score: " + this.stagedRunsAtBest
                + ". Kept the result from DAG "
                + this.stagedBestDag + " (BOSS's own is 1), with " + (best == null ? 0 : best.numEdges())
                + " edges. Equivalent MAGs visited in all: " + this.statesVisited + "; candidates scored: "
                + this.candidatesScored + ".");

        return best;
    }

    /**
     * The name verbose lines begin with: the name set, or the name of this search.
     */
    private String tag(boolean stagedLine) {
        if (this.logName != null) return this.logName;
        return stagedLine ? "BOSS-MD-Staged" : "BOSS-MD";
    }

    /**
     * Logs what the kept MAG changed in the DAG it was projected from: the edges removed and the edges now
     * bidirected. Read off the two graphs, so it is complete where the list of moves is not: a stage taken from
     * the cache records no moves.
     */
    private void logChanges(Mag dag, Mag mag, String from) {
        List<String> removed = new ArrayList<>();
        List<String> bidirected = new ArrayList<>();

        for (int i = 0; i < dag.n; i++) {
            for (int j = i + 1; j < dag.n; j++) {
                if (dag.t[i][j] != NONE && mag.t[i][j] == NONE) removed.add(dag.edgeString(i, j, this.variables));
                if (mag.t[i][j] == BI) bidirected.add(mag.edgeString(i, j, this.variables));
            }
        }

        TetradLogger.getInstance().log(tag(true) + ": kept the MAG from " + from + ". Edges removed ("
                + removed.size() + ")" + (removed.isEmpty() ? "." : ": " + String.join("; ", removed) + "."));
        TetradLogger.getInstance().log(tag(true) + ": edges bidirected in the kept MAG (" + bidirected.size() + ")"
                + (bidirected.isEmpty() ? "." : ": " + String.join("; ", bidirected) + "."));
    }

    /**
     * One stage, by the orientation rules. The new variable v is the last of the variables entered so far, and
     * every MAG handled is consistent with the stage order: each arrow points from the earlier variable to the
     * later. A move deletes one edge at v. The marks of what is left are then rebuilt from scratch: an arrowhead
     * at the later variable of every edge, the unshielded colliders, and Zhang's rules R1 to R4 and R8 to R10.
     * The unshielded colliders are those of the current MAG that are still unshielded triples, together with a
     * choice for each triple the deletion has just unshielded; rule R4 is taken both ways. Each finished
     * choice is made into a MAG and scored, and the best is kept if it improves the score.
     */
    private Mag stageByRules(Mag cur, int v, int[] position, boolean[][] forbidden, boolean[][] required,
                             boolean[][] keepDirected) throws InterruptedException {
        int n = cur.n;
        int count = 0;
        for (int i = 0; i < n; i++) if (this.stage.entered[i]) count++;
        int[] act = new int[count];
        for (int i = 0, k = 0; i < n; i++) if (this.stage.entered[i]) act[k++] = i;

        double curScore = score(cur);

        if (this.stagedExhaustive) {
            return stageByRulesExhaustive(cur, curScore, v, position, act, forbidden, required, keepDirected);
        }

        while (true) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();

            Marks pag = orderedPag(cur, position, act);

            Mag best = null;
            String bestWhat = null;
            double bestScore = curScore + this.minImprovement;

            for (int u : act) {
                if (u == v || cur.t[u][v] == NONE) continue;
                if (required[u][v] || required[v][u]) continue;

                for (Mag leaf : leavesByRules(cur, pag, u, v, position, act)) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    this.ruleLeaves++;
                    if (addsKnowledgeViolation(leaf, cur, forbidden, required, keepDirected)) continue;
                    double sc = score(leaf);
                    this.candidatesScored++;

                    if (sc > bestScore) {
                        bestScore = sc;
                        best = leaf;
                        bestWhat = "delete " + cur.edgeString(u, v, this.variables) + " and re-orient by the rules";
                    }
                }
            }

            if (best == null) break;

            String move = "stage " + name(v) + ": " + bestWhat
                    + String.format(Locale.ROOT, "  (score +%.3f)", bestScore - curScore);
            this.moves.add(move);
            if (this.verbose && this.logMoves) TetradLogger.getInstance().log(tag(false) + ": " + move);

            cur = best;
            curScore = bestScore;
        }

        this.finalScore = curScore;
        return cur;
    }

    /**
     * The MAGs one deletion away, by the rules: one for each choice of colliders among the triples that deleting
     * u - v unshields and each way of taking rule R4, where the result is a MAG with the unshielded colliders
     * that were put in. Where the marks fixed for the current class (pag, which may be null) already settle a
     * choice, only that way is taken.
     */
    /**
     * The marks that the stage order and the rules fix for the class of a MAG whose arrows follow the stage order.
     * Used only to cut branches. Null if the rules run into a conflict, in which case nothing is cut.
     */
    private Marks orderedPag(Mag cur, int[] position, int[] act) {
        Marks pag = Marks.start(cur, position, act);
        pag.colliders(cur);
        while (true) {
            pag.close();
            int[] r4 = pag.conflict ? null : pag.findR4();
            if (r4 == null) break;
            pag.applyR4(r4[0], r4[1], r4[2], cur.arrowAt(r4[0], r4[1]) && cur.arrowAt(r4[2], r4[1]));
        }
        return pag.conflict ? null : pag;
    }

    /** A MAG reached in an exhaustive stage, with the MAG it was reached from and the move that reached it. */
    private record Reached(Mag m, double score, Reached from, String what) {
    }

    /**
     * A stage by the rules that is not greedy. Every MAG the tree offers that scores better than the MAG it was
     * built from is followed in its turn, breadth first, each MAG once; the best-scoring MAG reached is the result,
     * the first found on a tie. From an oracle a MAG is followed exactly when it is an I-map of the truth, so the
     * stage reaches every I-map that a sequence of such deletions at the new variable leads to, and returns one
     * with the fewest edges. At most {@code maxStatesPerPass} MAGs are followed from in one stage.
     */
    private Mag stageByRulesExhaustive(Mag start, double startScore, int v, int[] position, int[] act,
                                       boolean[][] forbidden, boolean[][] required, boolean[][] keepDirected)
            throws InterruptedException {
        Reached best = new Reached(start, startScore, null, null);
        Deque<Reached> queue = new ArrayDeque<>();
        queue.add(best);
        Set<String> followed = new HashSet<>();
        followed.add(start.key());
        Map<String, Double> scores = new HashMap<>();
        int expanded = 0;

        while (!queue.isEmpty()) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();

            if (expanded >= this.maxStatesPerPass) {
                this.passesCapped++;
                if (this.verbose) {
                    TetradLogger.getInstance().log(tag(false) + ": stage " + name(v) + " stopped at the cap of "
                            + this.maxStatesPerPass + " MAGs followed.");
                }
                break;
            }

            Reached s = queue.poll();
            expanded++;
            this.ruleMagsExpanded++;
            Marks pag = orderedPag(s.m, position, act);

            for (int u : act) {
                if (u == v || s.m.t[u][v] == NONE) continue;
                if (required[u][v] || required[v][u]) continue;

                for (Mag leaf : leavesByRules(s.m, pag, u, v, position, act)) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    this.ruleLeaves++;
                    String key = leaf.key();
                    if (followed.contains(key)) continue;
                    if (addsKnowledgeViolation(leaf, s.m, forbidden, required, keepDirected)) continue;

                    Double known = scores.get(key);
                    double sc;

                    if (known == null) {
                        sc = score(leaf);
                        this.candidatesScored++;
                        scores.put(key, sc);
                    } else {
                        sc = known;
                    }

                    if (sc > s.score + this.minImprovement) {
                        followed.add(key);
                        Reached next = new Reached(leaf, sc, s, "delete " + s.m.edgeString(u, v, this.variables)
                                + " and re-orient by the rules"
                                + String.format(Locale.ROOT, "  (score +%.3f)", sc - s.score));
                        queue.add(next);
                        if (sc > best.score) best = next;
                    }
                }
            }
        }

        List<String> path = new ArrayList<>();
        for (Reached r = best; r.from != null; r = r.from) path.add(0, "stage " + name(v) + ": " + r.what);

        for (String move : path) {
            this.moves.add(move);
            if (this.verbose && this.logMoves) TetradLogger.getInstance().log(tag(false) + ": " + move);
        }

        if (this.verbose && this.logMoves && expanded > 1) {
            TetradLogger.getInstance().log(tag(false) + ": stage " + name(v) + " followed " + expanded + " MAGs.");
        }

        this.finalScore = best.score;
        return best.m;
    }

    private List<Mag> leavesByRules(Mag g, Marks pag, int u, int v, int[] position, int[] act) {
        List<Mag> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        Mag skeleton = g.copy();
        skeleton.set(u, v, NONE);

        // The triples the deletion unshields, and which of them the current marks already settle.
        List<Integer> free = new ArrayList<>();
        List<Integer> forcedColliders = new ArrayList<>();

        for (int w : act) {
            if (w == u || w == v || g.t[w][u] == NONE || g.t[w][v] == NONE) continue;

            if (pag != null && pag.mk[w][u] == Marks.ARROW && pag.mk[w][v] == Marks.ARROW) {
                forcedColliders.add(w);
            } else if (pag == null || (pag.mk[w][u] != Marks.TAIL && pag.mk[w][v] != Marks.TAIL)) {
                free.add(w);
            }
        }

        // More than 12 free triples at one deletion are not searched in full: the first 12 are chosen among,
        // and the rest are taken as noncolliders.
        int choices = Math.min(free.size(), 12);
        if (free.size() > choices) this.ruleChoicesCapped++;

        for (long subset = 0; subset < (1L << choices); subset++) {
            boolean[] head = new boolean[g.n];
            for (int w : forcedColliders) head[w] = true;
            for (int k = 0; k < choices; k++) if ((subset >> k & 1L) != 0) head[free.get(k)] = true;

            Marks q = Marks.start(skeleton, position, act);
            List<int[]> spec = new ArrayList<>();

            for (int b : act) {
                for (int a : act) {
                    if (a == b || skeleton.t[a][b] == NONE) continue;
                    for (int c : act) {
                        if (c <= a || c == b || skeleton.t[c][b] == NONE || skeleton.t[a][c] != NONE) continue;
                        boolean isNew = (a == u && c == v) || (a == v && c == u);
                        boolean collider = isNew ? head[b] : g.arrowAt(a, b) && g.arrowAt(c, b);
                        spec.add(new int[]{a, b, c, collider ? 1 : 0});
                        if (collider) {
                            q.mk[b][a] = Marks.ARROW;
                            q.mk[b][c] = Marks.ARROW;
                        }
                    }
                }
            }

            resolveByRules(q, pag, spec, out, seen);
        }

        return out;
    }

    private void resolveByRules(Marks q, Marks pag, List<int[]> spec, List<Mag> out, Set<String> seen) {
        q.close();
        if (q.conflict) return;

        int[] r4 = q.findR4();

        if (r4 != null) {
            int a = r4[0], b = r4[1], c = r4[2];
            byte fixed = pag == null ? Marks.CIRCLE : pag.mk[b][c];

            if (fixed == Marks.CIRCLE) this.ruleBranches++;

            for (int k = 0; k < 2; k++) {
                boolean collider = k == 0;
                if (fixed != Marks.CIRCLE && collider != (fixed == Marks.ARROW)) continue;
                Marks next = q.copy();
                next.applyR4(a, b, c, collider);
                if (next.conflict) continue;
                resolveByRules(next, pag, spec, out, seen);
            }

            return;
        }

        // Finished. Every remaining circle a tail; or, if asked, every way of filling the circles in.
        List<int[]> circles = new ArrayList<>();
        for (int x : q.act) {
            for (int y : q.act) if (x != y && q.adj[x][y] && q.mk[x][y] == Marks.CIRCLE) circles.add(new int[]{x, y});
        }

        long ways = this.stagedAllCompletions && circles.size() <= 16 ? 1L << circles.size() : 1L;

        for (long mask = 0; mask < ways; mask++) {
            Mag m = new Mag(q.n);
            boolean ok = true;

            for (int x : q.act) {
                for (int y : q.act) {
                    if (y <= x || !q.adj[x][y]) continue;
                    byte mx = q.mk[x][y], my = q.mk[y][x];
                    if (mx == Marks.CIRCLE) mx = Marks.TAIL;
                    if (my == Marks.CIRCLE) my = Marks.TAIL;

                    if (mx == Marks.TAIL && my == Marks.ARROW) m.set(x, y, TO);
                    else if (mx == Marks.ARROW && my == Marks.TAIL) m.set(x, y, FROM);
                    else if (mx == Marks.ARROW && my == Marks.ARROW) m.set(x, y, BI);
                    else ok = false;
                }
            }

            for (int k = 0; k < circles.size() && ok; k++) {
                if ((mask >> k & 1L) != 0) m.set(circles.get(k)[0], circles.get(k)[1], BI);
            }

            if (!ok || !m.isAncestral() || !m.isMaximal()) continue;

            for (int[] t : spec) {
                if ((m.arrowAt(t[0], t[1]) && m.arrowAt(t[2], t[1])) != (t[3] == 1)) {
                    ok = false;
                    break;
                }
            }

            if (ok && seen.add(m.key())) out.add(m);
        }
    }

    /**
     * Whether a MAG breaks the knowledge somewhere the current MAG does not: a forbidden arrow, a required arrow
     * that is no longer an arrow, or an arrow across tiers made bidirected.
     */
    private static boolean addsKnowledgeViolation(Mag m, Mag cur, boolean[][] forbidden, boolean[][] required,
                                                  boolean[][] keepDirected) {
        for (int i = 0; i < m.n; i++) {
            for (int j = 0; j < m.n; j++) {
                if (i == j || m.t[i][j] == cur.t[i][j]) continue;
                if (forbidden[i][j] && m.t[i][j] == TO) return true;
                if (required[i][j] && m.t[i][j] != TO) return true;
                if (keepDirected[i][j] && m.t[i][j] == BI) return true;
            }
        }

        return false;
    }

    /**
     * The DAGs Markov equivalent to a DAG, found breadth-first by reversals of covered edges, the DAG itself
     * first; at most {@code stagedDags} of them unless that is zero. A reversal that knowledge rules out is
     * not made, so with knowledge this is the part of the class that can be reached without breaking it.
     */
    private List<Mag> dagsOfClass(Mag dag, boolean[][] forbidden, boolean[][] required, boolean[][] keepDirected)
            throws InterruptedException {
        List<Mag> found = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        found.add(dag);
        seen.add(dag.key());
        this.stagedClassExhausted = true;

        for (int at = 0; at < found.size(); at++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            Mag m = found.get(at);

            for (int a = 0; a < m.n; a++) {
                for (int b = 0; b < m.n; b++) {
                    if (m.t[a][b] != TO) continue;
                    if (required[a][b] || keepDirected[a][b] || forbidden[b][a]) continue;
                    if (!m.legitimateReversal(a, b)) continue;

                    Mag next = m.copy();
                    next.set(a, b, FROM);
                    if (!seen.add(next.key())) continue;

                    if (this.stagedDags > 0 && found.size() >= this.stagedDags) {
                        this.stagedClassExhausted = false;
                        return found;
                    }

                    found.add(next);
                }
            }
        }

        return found;
    }

    /**
     * Whether an edge may be deleted: any edge outside a stage; in a stage, one at the new variable or between
     * two of the parents it entered with.
     */
    private boolean mayDelete(int i, int j) {
        Stage s = this.stage;
        return s == null || i == s.v || j == s.v || (s.boundary[i] && s.boundary[j]);
    }

    /**
     * The backward step from a MAG with a given score: passes of class-preserving changes and one accepted
     * move each, until no move is accepted. In a stage, over the variables entered so far.
     */
    private Mag descendFrom(Mag cur, double curScore, boolean[][] forbidden, boolean[][] required,
                            boolean[][] keepDirected) throws InterruptedException {
        while (true) {
            Mag best = null;
            String bestWhat = null;
            boolean bestIsMarkChange = false;
            double bestScore = curScore + this.minImprovement;
            boolean markChangesOn = this.markChangeMargin >= 0.0;
            double markChangeBar = curScore + this.markChangeMargin;

            Set<String> seenStates = new HashSet<>();
            Set<String> seenCandidates = new HashSet<>();
            Deque<State> queue = new ArrayDeque<>();
            queue.add(new State(cur, new boolean[cur.n], 0, ""));
            seenStates.add(cur.key());
            int statesThisPass = 0;

            while (!queue.isEmpty()) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();

                // The cap. The queue is breadth-first, so what is cut off is the MAGs farthest from the current one.
                if (statesThisPass >= this.maxStatesPerPass) {
                    this.passesCapped++;
                    if (this.verbose) {
                        TetradLogger.getInstance().log("BOSS-MD: pass stopped at the cap of "
                                + this.maxStatesPerPass + " equivalent MAGs.");
                    }
                    break;
                }

                State s = queue.poll();
                statesThisPass++;
                this.statesVisited++;
                Mag m = s.m;

                for (int i = 0; i < m.n; i++) {
                    for (int j = i + 1; j < m.n; j++) {
                        if (m.t[i][j] == NONE) continue;
                        if (this.localMarkChanges && s.depth > 0 && !s.touched[i] && !s.touched[j]) continue;

                        // Delete i - j, if the result is maximal (it is ancestral already). A required edge
                        // stays.
                        Mag c = m.copy();
                        c.set(i, j, NONE);

                        if (!required[i][j] && !required[j][i] && mayDelete(i, j) && !c.inducingPath(i, j)
                                && seenCandidates.add(c.key())) {
                            double sc = score(c);
                            this.candidatesScored++;

                            if (sc > bestScore) {
                                bestScore = sc;
                                best = c;
                                bestIsMarkChange = false;
                                bestWhat = s.what + "delete " + m.edgeString(i, j, this.variables);
                            }
                        }

                        boolean expand = s.depth < this.maxMarkChanges;

                        // Changes of one mark of i - j. Where Zhang and Spirtes' conditions hold the change
                        // stays in the class: it costs nothing and leads to another MAG to visit. Where they
                        // fail it leaves the class (or is not a MAG), and is a candidate move in its own right.
                        for (int k = 0; k < 2; k++) {
                            int a = k == 0 ? i : j, b = k == 0 ? j : i;
                            byte to;
                            String what;

                            // Knowledge: a required a --> b is left as it is; nothing becomes a forbidden
                            // directed edge.
                            if (m.t[a][b] == TO) {
                                if (required[a][b] || keepDirected[a][b]) continue;

                                to = BI;
                                what = name(a) + " --> " + name(b) + " to <->";
                                boolean staysInClass = m.legitimateToBidirected(a, b);

                                if (expand && staysInClass) {
                                    Mag next = m.copy();
                                    next.set(a, b, to);
                                    enqueue(queue, seenStates, s, next, a, b, what);
                                }

                                if (expand && !forbidden[b][a] && m.legitimateReversal(a, b)) {
                                    Mag next = m.copy();
                                    next.set(a, b, FROM);
                                    enqueue(queue, seenStates, s, next, a, b, "reverse " + name(a) + " --> " + name(b));
                                }

                                if (staysInClass) continue;
                            } else if (m.t[a][b] == BI && !forbidden[a][b] && !required[b][a]) {
                                to = TO;
                                what = name(a) + " <-> " + name(b) + " to -->";

                                if (m.legitimateToDirected(a, b)) {
                                    if (expand) {
                                        Mag next = m.copy();
                                        next.set(a, b, to);
                                        enqueue(queue, seenStates, s, next, a, b, what);
                                    }
                                    continue;
                                }
                            } else {
                                continue;
                            }

                            // Not class-preserving. Same adjacencies, same number of parameters: likelihood
                            // decides, with a margin. Maximality is the costly check, so it comes last.
                            if (!markChangesOn) continue;

                            Mag c2 = m.copy();
                            c2.set(a, b, to);

                            if (seenCandidates.add(c2.key()) && c2.isAncestral()) {
                                double sc = score(c2);
                                this.candidatesScored++;

                                if (sc > bestScore && sc > markChangeBar && c2.isMaximal()) {
                                    bestScore = sc;
                                    best = c2;
                                    bestIsMarkChange = true;
                                    bestWhat = s.what + "change " + what + " (leaves the class)";
                                }
                            }
                        }
                    }
                }
            }

            this.maxStatesInAPass = Math.max(this.maxStatesInAPass, statesThisPass);

            if (best == null) break;
            if (bestIsMarkChange) this.classChangingMarkChanges++;

            String move = (this.stage == null ? "" : "stage " + name(this.stage.v) + ": ")
                    + bestWhat + String.format(Locale.ROOT, "  (score +%.3f)", bestScore - curScore);
            this.moves.add(move);
            if (this.verbose) TetradLogger.getInstance().log("BOSS-MD: " + move);

            cur = best;
            curScore = bestScore;
        }

        this.finalScore = curScore;
        return cur;
    }

    private void enqueue(Deque<State> queue, Set<String> seenStates, State from, Mag next, int a, int b,
                         String what) {
        if (!seenStates.add(next.key())) return;
        boolean[] touched = from.touched.clone();
        touched[a] = true;
        touched[b] = true;
        queue.add(new State(next, touched, from.depth + 1, from.what + what + "; "));
    }

    /**
     * From data, the MAG BIC. From an oracle, minus the number of edges if the graph is an I-map of the
     * truth and minus infinity if not, which is what the BIC comes to in the large-sample limit: among
     * graphs that contain the truth the one with fewer edges wins, and a graph that does not contain it
     * loses to any that does.
     */
    private double score(Mag m) {
        if (this.imsetScorer != null) {
            // NaN means refused for size, or a local score that could not be computed: never accepted.
            double sc = this.imsetScorer.score(m.t);
            if (Double.isNaN(sc)) {
                this.candidatesRefused++;
                return Double.NEGATIVE_INFINITY;
            }
            return sc;
        }

        if (!isOracle()) return this.scorer.score(m.toGraph(this.variables));
        return isImapOfTruth(m) ? -m.numEdges() : Double.NEGATIVE_INFINITY;
    }

    private boolean isOracle() {
        return this.oracle != null;
    }

    // ------------------------------------------------------------------------------------------
    // The Zhang-Spirtes conditions, exposed for testing
    // ------------------------------------------------------------------------------------------

    /**
     * The pairwise Markov property against the oracle: for each nonadjacent pair, the truth must separate
     * the two given their ancestors in m. In a stage, for pairs of variables entered so far: the graph on
     * those is then compared with the truth's marginal over them, which the oracle answers directly.
     */
    private boolean isImapOfTruth(Mag m) {
        return m.pairwiseMarkov(this.stage == null ? null : this.stage.entered, (i, j, given) -> {
            OracleQuery query = new OracleQuery(i, j, given);
            Boolean answer = this.oracleAnswers.get(query);

            if (answer == null) {
                Set<Node> z = new HashSet<>();
                for (int k = given.nextSetBit(0); k >= 0; k = given.nextSetBit(k + 1)) z.add(this.variables.get(k));
                answer = this.oracle.isMSeparated(this.variables.get(i), this.variables.get(j), z);
                this.oracleAnswers.put(query, answer);
            }

            return answer;
        });
    }

    private String name(int i) {
        return this.variables.get(i).getName();
    }

    /**
     * Sets the penalty discount, used by the BOSS step and the backward step alike. Default 2. No effect
     * when the search was constructed from a score, whose own penalty is used.
     *
     * @param penaltyDiscount the multiplier on the BIC penalty.
     */
    public void setPenaltyDiscount(double penaltyDiscount) {
        this.penaltyDiscount = penaltyDiscount;
    }

    /**
     * Sets the largest number of class-preserving changes tried before a deletion. Zero means plain
     * single-edge deletions only. Default 2. No equivalent MAG is visited twice in a pass, so the work is
     * bounded by the part of the equivalence class that connected local changes can reach, and by
     * {@link #setMaxStatesPerPass(int)}; where the class is large, cost grows quickly with this number up to
     * that cap.
     *
     * @param maxMarkChanges zero or more.
     */
    public void setMaxMarkChanges(int maxMarkChanges) {
        if (maxMarkChanges < 0) throw new IllegalArgumentException("maxMarkChanges must be at least 0.");
        this.maxMarkChanges = maxMarkChanges;
    }

    /**
     * Sets the largest number of equivalent MAGs visited in one pass, the current one included. Default 1000.
     * This is what keeps a large {@code maxMarkChanges} safe on a graph whose equivalence class is large (a
     * clique of six alone has 720 DAG members). The visit is breadth-first, so a pass that reaches the cap has
     * seen the MAGs nearest the current one and skipped the farthest. With 1, only plain single-edge deletions
     * are tried.
     *
     * @param maxStatesPerPass one or more.
     */
    public void setMaxStatesPerPass(int maxStatesPerPass) {
        if (maxStatesPerPass < 1) throw new IllegalArgumentException("maxStatesPerPass must be at least 1.");
        this.maxStatesPerPass = maxStatesPerPass;
    }

    // ------------------------------------------------------------------------------------------
    // A directed MAG as a matrix of edge types
    // ------------------------------------------------------------------------------------------

    /**
     * Sets how much a deletion must raise the score to be accepted. Default 1e-4, which is above the
     * numerical noise of the RICF fits and far below a BIC penalty.
     *
     * @param minImprovement a nonnegative amount.
     */
    public void setMinImprovement(double minImprovement) {
        if (!(minImprovement >= 0.0)) throw new IllegalArgumentException("minImprovement must be nonnegative.");
        this.minImprovement = minImprovement;
    }

    // ------------------------------------------------------------------------------------------
    // Settings and results
    // ------------------------------------------------------------------------------------------

    /**
     * Sets how much a mark change that leaves the equivalence class must raise the score to be accepted.
     * Such a change keeps the adjacencies and the number of parameters, so the score difference is twice
     * the difference in log likelihood. Default -1, which turns this kind of move off and leaves deletions
     * only. A margin of zero or more turns it on; a larger margin asks for more evidence before a mark is
     * changed. See the class description for why it is off by default.
     *
     * @param markChangeMargin the margin, or a negative number for none of these moves.
     */
    public void setMarkChangeMargin(double markChangeMargin) {
        this.markChangeMargin = markChangeMargin;
    }

    /**
     * The number of accepted moves of the last run that were mark changes leaving the equivalence class,
     * as against deletions.
     *
     * @return the count.
     */
    public int getClassChangingMarkChanges() {
        return this.classChangingMarkChanges;
    }

    /**
     * Sets the number of BOSS starts. Default 1.
     *
     * @param numStarts one or more.
     */
    public void setNumStarts(int numStarts) {
        this.numStarts = numStarts;
    }

    /**
     * Sets whether BOSS finishes with BES. Default true, as for the hybrid searches.
     *
     * @param useBes true to use BES.
     */
    public void setUseBes(boolean useBes) {
        this.useBes = useBes;
    }

    /**
     * Sets whether the backward step is run in stages, one variable of a causal order of the BOSS DAG at a
     * time. Default false. See the class description for what is and is not established about it.
     *
     * @param staged true for the staged backward step.
     */
    public void setStaged(boolean staged) {
        this.staged = staged;
    }

    /**
     * The order in which the variables entered in the last staged run.
     *
     * @return the order; empty if the last run was not staged.
     */
    public List<Node> getStageOrder() {
        return Collections.unmodifiableList(this.stageOrder);
    }

    /**
     * Sets how many DAGs of the BOSS DAG's Markov equivalence class the staged backward step is run from. Default
     * 1: BOSS's own DAG only. With more, the DAGs are found breadth-first by reversals of covered edges, BOSS's
     * own first, and the result with the best score is kept. Zero means every DAG of the class, which can be a
     * very large number. No effect unless the search is staged. See the class description.
     *
     * @param stagedDags zero for all, or the largest number of DAGs to stage from.
     */
    public void setStagedDags(int stagedDags) {
        if (stagedDags < 0) throw new IllegalArgumentException("stagedDags must be at least 0.");
        this.stagedDags = stagedDags;
    }

    /**
     * Sets whether a stage is run by the orientation rules. Default false. With it on, a stage does not walk
     * over equivalent MAGs. It deletes an edge at the new variable, puts an arrowhead at the later variable of
     * every remaining edge, puts in the unshielded colliders, choosing among the triples the deletion has just
     * unshielded, closes under Zhang's rules R1 to R4 and R8 to R10 with R4 taken both ways, and scores the MAG
     * each finished choice gives. No effect unless the search is staged. The bound on mark changes, the cap on
     * MAGs visited and the mark change margin do not apply. See the class description.
     *
     * @param stagedByRules true to run each stage by the rules.
     */
    public void setStagedByRules(boolean stagedByRules) {
        this.stagedByRules = stagedByRules;
    }

    /**
     * Whether a stage run by the rules follows every improving deletion, not only the best. Off by default. With
     * it off a stage is greedy: of the MAGs one deletion away it takes the best and goes on from there, and that
     * it cannot stall short of the truth is a conjecture. With it on, every MAG that scores better than the one it
     * was built from is followed, each once, and the best MAG reached is the result. From an oracle, and from an
     * order that fits a MAG of the true class, a path of single deletions at the new variable to the true class
     * exists (the stage theorem), so a stage that follows every such deletion reaches it; with no cap hit, that
     * needs no conjecture, and {@link #setStagedAllCompletions(boolean)} need not be on. The price is time:
     * the number of MAGs followed can grow quickly with the number of surplus edges at the new variable. At most
     * {@link #setMaxStatesPerPass(int)} MAGs are followed from in a stage. No effect unless
     * {@link #setStagedByRules(boolean)} is on.
     *
     * @param stagedExhaustive true to follow every improving deletion.
     */
    public void setStagedExhaustive(boolean stagedExhaustive) {
        this.stagedExhaustive = stagedExhaustive;
    }

    /**
     * Sets whether the results of stages are kept and reused. The graph after a stage depends only on the
     * variables entered so far, in their order, each with its parents in the DAG. So two staged runs that begin
     * with the same variables and parents give the same graphs up to the point where they part, and the second
     * can take them from the first. That is the case for two orders that differ by a tuck: the stages before the
     * place the variable moves to are the same.
     *
     * <p>Off by default, and when off nothing is kept. The cache assumes that the settings of this search, its
     * knowledge included, are not changed while it is in use; turning it on or off clears it. The moves and the
     * counts reported for a run then cover only the stages that were run and not those taken from the cache.</p>
     *
     * @param stageCache true to keep and reuse the results of stages.
     */
    public void setStageCache(boolean stageCache) {
        this.stageCache = stageCache;
        this.stageCacheMap.clear();
        this.stageCacheHits = 0;
    }

    /**
     * Returns how many stages have been taken from the cache since it was last turned on.
     *
     * @return this number.
     */
    public long getStageCacheHits() {
        return this.stageCacheHits;
    }

    /**
     * Sets whether the summary line of each staged run by the rules is left out of the log. For a caller that
     * makes many staged runs, as LV-GRaSP and LV-SP do. Off by default.
     *
     * @param quiet true to leave the line out.
     */
    public void setQuiet(boolean quiet) {
        this.quiet = quiet;
    }

    /**
     * Sets the name that verbose lines begin with. A search built on this one sets its own name.
     *
     * @param logName the name, or null for this search's own.
     */
    public void setLogName(String logName) {
        this.logName = logName;
    }

    /**
     * The number of MAGs an exhaustive stage went on from, over all stages and all DAGs staged from.
     *
     * @return the count; zero unless {@link #setStagedExhaustive(boolean)} is on.
     */
    public long getRuleMagsExpanded() {
        return this.ruleMagsExpanded;
    }

    /**
     * Whether the walk over equivalent MAGs keeps to the locality rule. With true, the default, the second and
     * later mark changes of a sequence must touch a node the sequence has already touched, and the deletion
     * after a sequence must be of an edge at a touched node. With false every class-preserving change is followed
     * from every MAG visited and every edge of every MAG visited is a deletion candidate, so that, up to the bound
     * on mark changes and the cap on MAGs visited, a pass looks at every member of the current class. That is the
     * walk the staged theory speaks of. It is slower, and it has no effect on a stage run by the orientation
     * rules.
     *
     * @param localMarkChanges false to drop the locality rule.
     */
    public void setLocalMarkChanges(boolean localMarkChanges) {
        this.localMarkChanges = localMarkChanges;
    }

    /**
     * Sets how a finished choice is made into a MAG when stages are run by the rules. Default false: every mark
     * the rules leave open is made a tail, and that one graph is tried. True: every way of filling the open marks
     * in is tried, up to 16 open marks, and each that gives a MAG with the right unshielded colliders is scored.
     * The second is the form covered by a proof; the first has never been seen to miss.
     *
     * @param stagedAllCompletions true to try every completion.
     */
    public void setStagedAllCompletions(boolean stagedAllCompletions) {
        this.stagedAllCompletions = stagedAllCompletions;
    }

    /**
     * How many MAGs the stages built by the rules in the last run, over all runs if several DAGs were staged from.
     *
     * @return the count; zero if stages were not run by the rules.
     */
    public long getRuleLeaves() {
        return this.ruleLeaves;
    }

    /**
     * How many times rule R4 was taken both ways in the last run.
     *
     * @return the count; zero if stages were not run by the rules.
     */
    public long getRuleBranches() {
        return this.ruleBranches;
    }

    /**
     * How many deletions in the last run unshielded more than 12 triples that the current marks did not settle,
     * so that not every choice of colliders among them was tried.
     *
     * @return the count; zero if stages were not run by the rules.
     */
    public long getRuleChoicesCapped() {
        return this.ruleChoicesCapped;
    }

    /**
     * How many DAGs the last staged run was run from, when {@link #setStagedDags(int)} was not 1.
     *
     * @return the count; zero otherwise.
     */
    public int getStagedDagsTried() {
        return this.stagedDagsTried;
    }

    /**
     * Whether the DAGs the last staged run was run from were the whole of the class that reversals of covered
     * edges reach, and not a part cut off by {@link #setStagedDags(int)}.
     *
     * @return true iff the class was exhausted; false when only one DAG was asked for.
     */
    public boolean isStagedClassExhausted() {
        return this.stagedClassExhausted;
    }

    /**
     * Of the runs counted by {@link #getStagedDagsTried()}, how many ended at the best score found.
     *
     * @return the count.
     */
    public int getStagedRunsAtBest() {
        return this.stagedRunsAtBest;
    }

    /**
     * Which of the DAGs gave the result that was kept, counting from 1; BOSS's own DAG is 1.
     *
     * @return the position; zero when only one DAG was asked for.
     */
    public int getStagedBestDag() {
        return this.stagedBestDag;
    }

    /**
     * The time the staged runs took in the last search, when {@link #setStagedDags(int)} was not 1.
     *
     * @return milliseconds; zero otherwise.
     */
    public long getStagedMillis() {
        return this.stagedMillis;
    }

    /**
     * Sets the background knowledge: forbidden and required directed edges, and tiers. See the class
     * description for how each move respects it. Default: none.
     *
     * @param knowledge the knowledge; null means none.
     */
    public void setKnowledge(Knowledge knowledge) {
        this.knowledge = knowledge == null ? new Knowledge() : new Knowledge(knowledge);
    }

    /**
     * The number of places where the start graph of the last backward step violated the knowledge: a
     * forbidden directed edge present, or a required one absent. Zero when BOSS could satisfy the
     * knowledge, which is the usual case.
     *
     * @return the count.
     */
    public int getStartKnowledgeViolations() {
        return this.startKnowledgeViolations;
    }

    /**
     * Sets whether accepted moves are logged.
     *
     * @param verbose true to log.
     */
    public void setVerbose(boolean verbose) {
        this.verbose = verbose;
    }

    /**
     * The graph the last backward step started from, over this search's variables.
     *
     * @return the start graph, or null before a run.
     */
    public Graph getStartGraph() {
        return this.startDag;
    }

    /**
     * The MAG the last backward step ended at.
     *
     * @return the final MAG, or null before a run.
     */
    public Graph getFinalMag() {
        return this.finalMag;
    }

    /**
     * The MAG BIC of the start graph of the last run.
     *
     * @return the score.
     */
    public double getStartScore() {
        return this.startScore;
    }

    /**
     * The MAG BIC of the final MAG of the last run.
     *
     * @return the score.
     */
    public double getFinalScore() {
        return this.finalScore;
    }

    /**
     * The accepted moves of the last run, in order, each with its mark changes, its deletion and its
     * score gain.
     *
     * @return the moves.
     */
    public List<String> getMoves() {
        return Collections.unmodifiableList(this.moves);
    }

    /**
     * The number of deletion candidates scored in the last run.
     *
     * @return the count.
     */
    public long getCandidatesScored() {
        return this.candidatesScored;
    }

    /**
     * The number of equivalent MAGs visited in the last run, the current one included, summed over
     * passes.
     *
     * @return the count.
     */
    public long getStatesVisited() {
        return this.statesVisited;
    }

    /**
     * The largest number of equivalent MAGs visited in any one pass of the last run.
     *
     * @return the count.
     */
    public int getMaxStatesInAPass() {
        return this.maxStatesInAPass;
    }

    /**
     * The number of passes of the last run that stopped at the cap on equivalent MAGs visited.
     *
     * @return the count.
     */
    public int getPassesCapped() {
        return this.passesCapped;
    }

    /**
     * Whether this search was constructed from a true graph and runs from its m-separation oracle.
     *
     * @return true for oracle mode.
     */
    public boolean isOracleMode() {
        return isOracle();
    }

    /**
     * The scorer, for callers that want to score other graphs against the same covariance matrix.
     *
     * @return the scorer, or null in oracle mode or when the search was constructed from a score.
     */
    public MagRicfBicScorer getScorer() {
        return this.scorer;
    }

    /**
     * The imset MAG scorer, when the search was constructed from a score. It reports how many of the graphs
     * it scored had a head of more than two variables, the case in which the imset score is not known to be
     * exact.
     *
     * @return the scorer, or null if the search was not constructed from a score.
     */
    public MagImsetBicScorer getImsetScorer() {
        return this.imsetScorer;
    }

    /**
     * The number of candidate graphs in the last run that the imset MAG score refused, for a head or a
     * district too large to score, and that were passed over for that reason.
     *
     * @return the count; zero unless the search was constructed from a score.
     */
    public long getCandidatesRefused() {
        return this.candidatesRefused;
    }

    /**
     * An answer to "are i and j independent given this set?".
     */
    private interface Separation {
        boolean holds(int i, int j, BitSet given);
    }

    private record OracleQuery(int i, int j, BitSet given) {
    }

    private record State(Mag m, boolean[] touched, int depth, String what) {
    }

    /**
     * A stage of the staged backward step: the variable that has just entered, the parents it entered with,
     * and the variables entered so far, itself included.
     */
    private record Stage(int v, boolean[] boundary, boolean[] entered) {
    }

    /**
     * {@code t[i][j]} is NONE, TO (i -> j), FROM (i <- j) or BI (i <-> j); {@code t[j][i]} mirrors it.
     */
    private static final class Mag {
        final int n;
        final byte[][] t;

        Mag(int n) {
            this.n = n;
            this.t = new byte[n][n];
        }

        static Mag of(Graph g, List<Node> nodes) {
            Mag m = new Mag(nodes.size());
            Map<String, Integer> index = new HashMap<>();
            for (int i = 0; i < nodes.size(); i++) index.put(nodes.get(i).getName(), i);

            for (Edge e : g.getEdges()) {
                Integer i = index.get(e.getNode1().getName()), j = index.get(e.getNode2().getName());
                if (i == null || j == null) {
                    throw new IllegalArgumentException("Edge on a variable not in the covariance matrix: " + e);
                }
                if (Edges.isBidirectedEdge(e)) {
                    m.set(i, j, BI);
                } else if (Edges.isDirectedEdge(e)) {
                    if (e.getEndpoint2() == Endpoint.ARROW) m.set(i, j, TO);
                    else m.set(j, i, TO);
                } else {
                    throw new IllegalArgumentException("Only directed and bidirected edges are allowed; found " + e);
                }
            }

            return m;
        }

        void set(int i, int j, byte type) {
            this.t[i][j] = type;
            this.t[j][i] = type == TO ? FROM : type == FROM ? TO : type;
        }

        /**
         * Whether the edge between from and at has an arrowhead at {@code at}.
         */
        boolean arrowAt(int from, int at) {
            return this.t[from][at] == TO || this.t[from][at] == BI;
        }

        Mag copy() {
            Mag m = new Mag(this.n);
            for (int i = 0; i < this.n; i++) System.arraycopy(this.t[i], 0, m.t[i], 0, this.n);
            return m;
        }

        String key() {
            char[] c = new char[this.n * (this.n - 1) / 2];
            int k = 0;
            for (int i = 0; i < this.n; i++) {
                for (int j = i + 1; j < this.n; j++) c[k++] = (char) ('0' + this.t[i][j]);
            }
            return new String(c);
        }

        Graph toGraph(List<Node> nodes) {
            Graph g = new EdgeListGraph(nodes);
            for (int i = 0; i < this.n; i++) {
                for (int j = i + 1; j < this.n; j++) {
                    switch (this.t[i][j]) {
                        case TO -> g.addEdge(Edges.directedEdge(nodes.get(i), nodes.get(j)));
                        case FROM -> g.addEdge(Edges.directedEdge(nodes.get(j), nodes.get(i)));
                        case BI -> g.addEdge(Edges.bidirectedEdge(nodes.get(i), nodes.get(j)));
                        default -> {
                        }
                    }
                }
            }
            return g;
        }

        String edgeString(int i, int j, List<Node> nodes) {
            String a = nodes.get(i).getName(), b = nodes.get(j).getName();
            return switch (this.t[i][j]) {
                case TO -> a + " --> " + b;
                case FROM -> b + " --> " + a;
                case BI -> a + " <-> " + b;
                default -> a + " (none) " + b;
            };
        }

        /**
         * Whether there is a directed path from a to b, not counting the single edge a -> b.
         */
        boolean directedPathBesidesEdge(int a, int b) {
            boolean[] seen = new boolean[this.n];
            Deque<Integer> stack = new ArrayDeque<>();
            seen[a] = true;

            for (int v = 0; v < this.n; v++) {
                if (v != b && this.t[a][v] == TO) {
                    seen[v] = true;
                    stack.push(v);
                }
            }

            while (!stack.isEmpty()) {
                int u = stack.pop();
                for (int v = 0; v < this.n; v++) {
                    if (this.t[u][v] != TO) continue;
                    if (v == b) return true;
                    if (!seen[v]) {
                        seen[v] = true;
                        stack.push(v);
                    }
                }
            }

            return false;
        }

        /**
         * Conditions (t1) to (t3) of Lemma 1 for the pair with the tail (to be) at a and the arrowhead at
         * b. They read the same whether the edge is currently a -> b or a <-> b.
         */
        private boolean lemma1(int a, int b) {
            if (directedPathBesidesEdge(a, b)) return false;

            for (int c = 0; c < this.n; c++) {
                if (c == b) continue;
                if (this.t[c][a] == TO && this.t[c][b] != TO) return false;
                if (this.t[c][a] == BI && this.t[c][b] != TO && this.t[c][b] != BI) return false;
            }

            return !discriminatingPathFor(a, b);
        }

        boolean legitimateToBidirected(int a, int b) {
            return this.t[a][b] == TO && lemma1(a, b);
        }

        boolean legitimateToDirected(int a, int b) {
            return this.t[a][b] == BI && lemma1(a, b);
        }

        boolean legitimateReversal(int a, int b) {
            if (this.t[a][b] != TO) return false;

            for (int c = 0; c < this.n; c++) {
                if (c == a || c == b) continue;
                if ((this.t[c][a] == TO) != (this.t[c][b] == TO)) return false;
                if ((this.t[c][a] == BI) != (this.t[c][b] == BI)) return false;
            }

            return true;
        }

        /**
         * Whether there is a discriminating path x, q1, ..., qm, a, b for a: m at least 1, x not adjacent
         * to b, and every q a collider on the path and a parent of b.
         */
        boolean discriminatingPathFor(int a, int b) {
            boolean[] reached = new boolean[this.n];
            Deque<Integer> stack = new ArrayDeque<>();

            // The q next to a: a parent of b with an arrowhead at it from a.
            for (int q = 0; q < this.n; q++) {
                if (q != a && this.t[q][b] == TO && (this.t[a][q] == TO || this.t[a][q] == BI)) {
                    reached[q] = true;
                    stack.push(q);
                }
            }

            while (!stack.isEmpty()) {
                int q = stack.pop();

                for (int x = 0; x < this.n; x++) {
                    if (x == a || x == b) continue;
                    boolean arrowAtQ = this.t[x][q] == TO || this.t[x][q] == BI;
                    if (!arrowAtQ) continue;

                    // x ends the path if it is not adjacent to b.
                    if (this.t[x][b] == NONE) return true;

                    // Otherwise x extends it if x is itself a collider (so x <-> q) and a parent of b.
                    if (this.t[x][q] == BI && this.t[x][b] == TO && !reached[x]) {
                        reached[x] = true;
                        stack.push(x);
                    }
                }
            }

            return false;
        }

        /**
         * A causal order of a DAG: at each step, of the nodes whose parents have all been placed, the one of
         * lowest rank. Null if there is a directed cycle.
         */
        int[] causalOrder(int[] rank) {
            int[] order = new int[this.n];
            boolean[] placed = new boolean[this.n];

            for (int k = 0; k < this.n; k++) {
                int pick = -1;

                for (int v = 0; v < this.n; v++) {
                    if (placed[v]) continue;
                    boolean ready = true;
                    for (int u = 0; u < this.n && ready; u++) {
                        if (this.t[u][v] == TO && !placed[u]) ready = false;
                    }
                    if (ready && (pick < 0 || rank[v] < rank[pick])) pick = v;
                }

                if (pick < 0) return null;
                placed[pick] = true;
                order[k] = pick;
            }

            return order;
        }

        int numEdges() {
            int count = 0;
            for (int i = 0; i < this.n; i++) {
                for (int j = i + 1; j < this.n; j++) if (this.t[i][j] != NONE) count++;
            }
            return count;
        }

        /**
         * Whether every statement of the pairwise Markov property holds: for each nonadjacent pair i, j,
         * that i and j are separated given the ancestors of i and of j, less i and j themselves. With
         * {@code among} not null, only pairs of nodes it marks are looked at.
         */
        boolean pairwiseMarkov(boolean[] among, Separation separation) {
            BitSet[] anc = new BitSet[this.n];
            Deque<Integer> stack = new ArrayDeque<>();

            for (int s = 0; s < this.n; s++) {
                anc[s] = new BitSet(this.n);
                stack.push(s);
                while (!stack.isEmpty()) {
                    int u = stack.pop();
                    for (int p = 0; p < this.n; p++) {
                        if (this.t[p][u] == TO && !anc[s].get(p)) {
                            anc[s].set(p);
                            stack.push(p);
                        }
                    }
                }
            }

            for (int i = 0; i < this.n; i++) {
                for (int j = i + 1; j < this.n; j++) {
                    if (this.t[i][j] != NONE) continue;
                    if (among != null && !(among[i] && among[j])) continue;
                    BitSet given = (BitSet) anc[i].clone();
                    given.or(anc[j]);
                    given.clear(i);
                    given.clear(j);
                    if (!separation.holds(i, j, given)) return false;
                }
            }

            return true;
        }

        /**
         * Whether the graph is ancestral: no directed cycle, and no bidirected edge between a node and one
         * of its ancestors.
         */
        boolean isAncestral() {
            boolean[][] reach = new boolean[this.n][this.n];
            Deque<Integer> stack = new ArrayDeque<>();

            for (int s = 0; s < this.n; s++) {
                stack.push(s);
                while (!stack.isEmpty()) {
                    int u = stack.pop();
                    for (int v = 0; v < this.n; v++) {
                        if (this.t[u][v] == TO && !reach[s][v]) {
                            if (v == s) return false;
                            reach[s][v] = true;
                            stack.push(v);
                        }
                    }
                }
            }

            for (int i = 0; i < this.n; i++) {
                for (int j = i + 1; j < this.n; j++) {
                    if (this.t[i][j] == BI && (reach[i][j] || reach[j][i])) return false;
                }
            }

            return true;
        }

        /**
         * Whether the (ancestral) graph is maximal: no inducing path between any two nonadjacent nodes.
         */
        boolean isMaximal() {
            for (int i = 0; i < this.n; i++) {
                for (int j = i + 1; j < this.n; j++) {
                    if (this.t[i][j] == NONE && inducingPath(i, j)) return false;
                }
            }

            return true;
        }

        /**
         * Whether there is an inducing path between the nonadjacent x and y: a path on which every
         * interior node is a collider and an ancestor of x or y. Its existence means the graph is not
         * maximal.
         */
        boolean inducingPath(int x, int y) {
            boolean[] anc = new boolean[this.n];
            Deque<Integer> stack = new ArrayDeque<>();
            stack.push(x);
            stack.push(y);

            while (!stack.isEmpty()) {
                int u = stack.pop();
                for (int p = 0; p < this.n; p++) {
                    if (this.t[p][u] == TO && !anc[p]) {
                        anc[p] = true;
                        stack.push(p);
                    }
                }
            }

            anc[x] = false;
            anc[y] = false;

            boolean[] reached = new boolean[this.n];

            for (int v = 0; v < this.n; v++) {
                if (anc[v] && (this.t[x][v] == TO || this.t[x][v] == BI)) {
                    reached[v] = true;
                    stack.push(v);
                }
            }

            while (!stack.isEmpty()) {
                int v = stack.pop();
                if (this.t[y][v] == TO || this.t[y][v] == BI) return true;

                for (int w = 0; w < this.n; w++) {
                    if (anc[w] && !reached[w] && this.t[v][w] == BI) {
                        reached[w] = true;
                        stack.push(w);
                    }
                }
            }

            return false;
        }
    }

    /**
     * Marks on a skeleton, and Zhang's orientation rules R1 to R4 and R8 to R10, for stages run by the rules.
     * {@code mk[x][y]} is the mark at x on the edge between x and y. The mark at the later variable of every
     * edge is an arrowhead from the start, so a circle is always at the earlier variable.
     */
    private static final class Marks {
        static final byte CIRCLE = 0, TAIL = 1, ARROW = 2;
        final int n;
        final int[] act;
        final boolean[][] adj;
        final byte[][] mk;
        boolean conflict;
        private boolean changed;

        private Marks(int n, int[] act, boolean[][] adj) {
            this.n = n;
            this.act = act;
            this.adj = adj;
            this.mk = new byte[n][n];
        }

        /**
         * The skeleton of a MAG with an arrowhead at the later variable of every edge and circles elsewhere.
         */
        static Marks start(Mag skeleton, int[] position, int[] act) {
            int n = skeleton.n;
            boolean[][] adj = new boolean[n][n];
            Marks m = new Marks(n, act, adj);

            for (int i : act) {
                for (int j : act) {
                    if (i == j || skeleton.t[i][j] == NONE) continue;
                    adj[i][j] = true;
                    if (position[i] > position[j]) m.mk[i][j] = ARROW;
                }
            }

            return m;
        }

        Marks copy() {
            Marks m = new Marks(this.n, this.act, this.adj);
            for (int i = 0; i < this.n; i++) System.arraycopy(this.mk[i], 0, m.mk[i], 0, this.n);
            m.conflict = this.conflict;
            return m;
        }

        /**
         * Rule R0: arrowheads at the middle of every unshielded collider of the MAG.
         */
        void colliders(Mag g) {
            for (int b : this.act) {
                for (int a : this.act) {
                    if (a == b || !this.adj[a][b] || !g.arrowAt(a, b)) continue;
                    for (int c : this.act) {
                        if (c <= a || c == b || !this.adj[c][b] || this.adj[a][c] || !g.arrowAt(c, b)) continue;
                        this.mk[b][a] = ARROW;
                        this.mk[b][c] = ARROW;
                    }
                }
            }
        }

        private void set(int x, int y, byte mark) {
            if (this.mk[x][y] == CIRCLE) {
                this.mk[x][y] = mark;
                this.changed = true;
            } else if (this.mk[x][y] != mark) {
                this.conflict = true;
            }
        }

        private boolean arrow(int x, int y) {
            return this.mk[x][y] == TAIL && this.mk[y][x] == ARROW;
        }

        /**
         * Closes under R1, R2, R3, R8, R9 and R10. Sets {@code conflict} if a rule asks for the opposite of a
         * mark already there.
         */
        void close() {
            do {
                this.changed = false;

                for (int b : this.act) {
                    for (int a : this.act) {
                        if (a == b || !this.adj[a][b]) continue;

                        for (int c : this.act) {
                            if (c == a || c == b || !this.adj[b][c]) continue;

                            if (!this.adj[a][c]) {
                                // R1: a *-> b o-* c, a and c not adjacent: b --> c.
                                if (this.mk[b][a] == ARROW && this.mk[b][c] == CIRCLE) {
                                    set(b, c, TAIL);
                                    set(c, b, ARROW);
                                }

                                // R3: a *-> b <-* c, a *-o d o-* c, d *-o b: d *-> b.
                                if (a < c && this.mk[b][a] == ARROW && this.mk[b][c] == ARROW) {
                                    for (int d : this.act) {
                                        if (d == a || d == b || d == c) continue;
                                        if (this.adj[d][a] && this.adj[d][c] && this.adj[d][b]
                                                && this.mk[d][a] == CIRCLE && this.mk[d][c] == CIRCLE
                                                && this.mk[b][d] == CIRCLE) {
                                            set(b, d, ARROW);
                                        }
                                    }
                                }
                            } else if (this.mk[c][a] == CIRCLE) {
                                // R2: a --> b *-> c or a *-> b --> c, and a *-o c: a *-> c.
                                if ((arrow(a, b) && this.mk[c][b] == ARROW) || (this.mk[b][a] == ARROW && arrow(b, c))) {
                                    set(c, a, ARROW);
                                }
                            }
                        }
                    }
                }

                for (int a : this.act) {
                    for (int c : this.act) {
                        if (a == c || !this.adj[a][c] || this.mk[a][c] != CIRCLE || this.mk[c][a] != ARROW) continue;
                        if (r8(a, c) || r9(a, c) || r10(a, c)) set(a, c, TAIL);
                    }
                }
            } while (this.changed && !this.conflict);
        }

        // R8: a --> b --> c and a o-> c.
        private boolean r8(int a, int c) {
            for (int b : this.act) {
                if (b != a && b != c && this.adj[a][b] && this.adj[b][c] && arrow(a, b) && arrow(b, c)) return true;
            }
            return false;
        }

        // R9: a o-> c and an uncovered potentially directed path a, b, ..., c with b not adjacent to c.
        private boolean r9(int a, int c) {
            for (int b : this.act) {
                if (b == a || b == c || this.adj[b][c] || !potentiallyDirected(a, b)) continue;
                if (uncoveredPath(a, b, c, new boolean[this.n][this.n])) return true;
            }
            return false;
        }

        // R10: a o-> c, b --> c <-- d, uncovered potentially directed paths from a to b and from a to d whose
        // first vertices after a are distinct and not adjacent.
        private boolean r10(int a, int c) {
            for (int b : this.act) {
                if (b == a || b == c || !this.adj[b][c] || !arrow(b, c)) continue;

                for (int d : this.act) {
                    if (d == a || d == c || d == b || !this.adj[d][c] || !arrow(d, c)) continue;

                    for (int x : this.act) {
                        if (x == a || x == c || !pathFrom(a, x, b)) continue;

                        for (int y : this.act) {
                            if (y == a || y == c || y == x || this.adj[x][y]) continue;
                            if (pathFrom(a, y, d)) return true;
                        }
                    }
                }
            }

            return false;
        }

        private boolean potentiallyDirected(int x, int y) {
            return this.adj[x][y] && this.mk[x][y] != ARROW && this.mk[y][x] != TAIL;
        }

        private boolean pathFrom(int a, int x, int target) {
            if (!potentiallyDirected(a, x)) return false;
            return x == target || uncoveredPath(a, x, target, new boolean[this.n][this.n]);
        }

        /**
         * Whether an uncovered potentially directed path goes on from prev, cur to the target. Such a path runs
         * from earlier to later variables, since the mark at the later variable is always an arrowhead, so it
         * never returns to a variable and the pairs already tried need not be tried again.
         */
        private boolean uncoveredPath(int prev, int cur, int target, boolean[][] tried) {
            if (tried[prev][cur]) return false;
            tried[prev][cur] = true;

            for (int z : this.act) {
                if (z == prev || z == cur || !potentiallyDirected(cur, z) || this.adj[prev][z]) continue;
                if (z == target || uncoveredPath(cur, z, target, tried)) return true;
            }

            return false;
        }

        /**
         * A place where R4 applies: a, b, c with a discriminating path ..., a, b, c for b and a circle at b on
         * the edge to c. Null if there is none.
         */
        int[] findR4() {
            for (int b : this.act) {
                for (int c : this.act) {
                    if (b == c || !this.adj[b][c] || this.mk[b][c] != CIRCLE) continue;

                    for (int a : this.act) {
                        if (a == b || a == c || !this.adj[a][b] || !this.adj[a][c]) continue;
                        if (!arrow(a, c) || this.mk[a][b] != ARROW) continue;
                        if (discriminates(a, b, c)) return new int[]{a, b, c};
                    }
                }
            }

            return null;
        }

        /**
         * Whether a chain of colliders that are parents of c leads back from a to a variable not adjacent to c.
         */
        private boolean discriminates(int a, int b, int c) {
            boolean[] reached = new boolean[this.n];
            Deque<Integer> stack = new ArrayDeque<>();
            reached[a] = true;
            stack.push(a);

            while (!stack.isEmpty()) {
                int w = stack.pop();

                for (int z : this.act) {
                    if (z == b || z == c || z == w || !this.adj[z][w] || this.mk[w][z] != ARROW) continue;
                    if (!this.adj[z][c]) return true;

                    if (!reached[z] && arrow(z, c) && this.mk[z][w] == ARROW) {
                        reached[z] = true;
                        stack.push(z);
                    }
                }
            }

            return false;
        }

        /**
         * Rule R4 at a, b, c: as a collider, a <-> b <-> c; as a noncollider, b --> c.
         */
        void applyR4(int a, int b, int c, boolean collider) {
            if (collider) {
                set(b, c, ARROW);
                set(b, a, ARROW);
                set(c, b, ARROW);
            } else {
                set(b, c, TAIL);
                set(c, b, ARROW);
            }
        }
    }
}
