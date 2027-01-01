///////////////////////////////////////////////////////////////////////////////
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
///////////////////////////////////////////////////////////////////////////////

package edu.cmu.tetrad.search.score;

import edu.cmu.tetrad.annotation.Experimental;
import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.Edges;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.Node;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Scores a whole MAG in closed form from the local scores of any decomposable {@link Score}, with no iterative
 * fit. It is the imset score of Andrews, Cooper, Richardson and Spirtes (2022), in its simple form, which is
 * also the standard imset of Hu and Evans (2024).
 *
 * <p><b>The formula.</b> Write F(S) for the BIC of the saturated model on a set of variables S, so that a
 * local score is a difference, {@code localScore(v | C) = F(C with v) - F(C)}. Then</p>
 * <pre>
 *   score(G) = sum over heads H of G, sum over subsets W of H, of (-1)^|H minus W| * F(W with tail(H)).
 * </pre>
 * <p>For each head the inner sum is computed from local scores of one member v of the head: the sum, over
 * subsets S of H without v, of {@code (-1)^(|H| - 1 - |S|) * localScore(v | tail(H) with S)}. A head is a set H
 * of which no member is an ancestor of another, lying in one district of the subgraph on the ancestors of H;
 * its tail is the rest of that district together with the parents of the district (Richardson 2009).</p>
 *
 * <p><b>What this buys.</b> The only thing computed from data is a local score, so the same graph-side
 * formula serves any family for which Tetrad has a score: SEM BIC for linear models, Degenerate Gaussian BIC
 * for mixed data, the basis function BIC for nonlinear relations, a discrete BIC. The exact Gaussian MAG
 * BIC, {@link MagRicfBicScorer}, is tied to the linear model.</p>
 *
 * <p><b>Properties, and how far each is established.</b></p>
 * <ul>
 *   <li>On a DAG every head is a single variable with its parents as tail, so the score is the sum of the
 *   local scores, the wrapped score's own DAG score. By construction.</li>
 *   <li>Markov equivalent MAGs get the same score, up to rounding, whenever the wrapped local score is a
 *   difference F(C with v) - F(C) of one set function. Equivalent MAGs have the same imset (Hu and Evans
 *   2024, Corollary 3.3.1). SEM BIC, Degenerate Gaussian BIC and the discrete BIC are of this form. A score
 *   that fits one equation for the child only, such as the basis function BIC in its default setting, is
 *   not, and for it the score can differ a little between equivalent MAGs.</li>
 *   <li>The penalty, carried by the local scores, comes to the dimension of the MAG model: for SEM BIC the
 *   same penalty as {@link MagRicfBicScorer}, one unit per edge.</li>
 *   <li>The likelihood part is not the maximized likelihood. It equals it on a DAG and is otherwise an
 *   approximation that agrees with it in the large-sample limit when the imset represents the graph.</li>
 *   <li>The imset represents the graph exactly for MAGs with no head of more than two variables ("simple"
 *   MAGs; Hu and Evans 2024, Theorem 3.8). With larger heads it can fail. The known failures start with
 *   the bidirected cycle on five variables, which needs the composition property (true of Gaussians), and
 *   the bidirected cycle on six, for which Andrews et al. add an exclusion term to the formula. That
 *   general form is not implemented here.
 *   {@link #getGraphsWithLargeHeads()} counts the scored graphs that fall outside the simple case.</li>
 *   <li>Consistency with Degenerate Gaussian or basis function local scores is not proved.</li>
 * </ul>
 *
 * <p><b>Cost.</b> A head of h variables costs 2^(h-1) local scores, and a district can have many heads. A
 * graph with a head of more than {@link #setMaxHeadSize(int)} variables, or a district whose heads take
 * more than {@link #setMaxSetsPerDistrict(long)} steps to list, is refused: the score is NaN. Local scores
 * are cached.</p>
 *
 * <p>References. B. Andrews, G. F. Cooper, T. S. Richardson and P. Spirtes (2022), The m-connecting imset and
 * factorization for ADMG models, arXiv:2207.08963. Z. Hu and R. J. Evans (2024), Towards standard imsets for
 * maximal ancestral graphs, Bernoulli 30(3), 2026-2051. T. S. Richardson (2009), A factorization criterion for
 * acyclic directed mixed graphs, UAI.</p>
 *
 * @author Claude
 * @see MagRicfBicScorer
 * @see edu.cmu.tetrad.search.BossMagDescent
 */
@Experimental
public final class MagImsetBicScorer {

    /**
     * Code for no edge between i and j in a mark matrix.
     */
    public static final byte NONE = 0;
    /**
     * Code for i --&gt; j in a mark matrix.
     */
    public static final byte TO = 1;
    /**
     * Code for i &lt;-- j in a mark matrix.
     */
    public static final byte FROM = 2;
    /**
     * Code for i &lt;-&gt; j in a mark matrix.
     */
    public static final byte BI = 3;

    private final Score score;
    private final List<Node> variables;
    private final Map<String, Integer> indexByName = new HashMap<>();
    private final Map<LocalKey, Double> localCache = new ConcurrentHashMap<>();

    private final AtomicLong localScoresComputed = new AtomicLong();
    private final AtomicLong localScoresFromCache = new AtomicLong();
    private final AtomicLong graphsScored = new AtomicLong();
    private final AtomicLong graphsWithLargeHeads = new AtomicLong();
    private final AtomicLong graphsRefused = new AtomicLong();

    private volatile int largestHeadSeen = 0;
    private int maxHeadSize = 12;
    private long maxSetsPerDistrict = 200_000L;

    /**
     * Constructs the scorer over a decomposable score.
     *
     * @param score the score whose local scores are combined; its variables are the variables of the MAGs.
     */
    public MagImsetBicScorer(Score score) {
        if (score == null) throw new NullPointerException("Score not specified.");
        this.score = score;
        this.variables = score.getVariables();
        for (int i = 0; i < this.variables.size(); i++) this.indexByName.put(this.variables.get(i).getName(), i);
    }

    // ------------------------------------------------------------------------------------------
    // Scoring
    // ------------------------------------------------------------------------------------------

    /**
     * Scores a MAG. Higher is better, on the scale of the wrapped score.
     *
     * @param mag a graph with directed and bidirected edges only, over variables named as in the score. Not
     *            checked for being ancestral or maximal.
     * @return the score, or NaN if the graph is refused for size (see the class description) or a local score
     * is NaN.
     */
    public double score(Graph mag) {
        return score(marks(mag));
    }

    /**
     * Scores a MAG given as a mark matrix: {@code t[i][j]} is {@link #NONE}, {@link #TO} (i --&gt; j),
     * {@link #FROM} (i &lt;-- j) or {@link #BI} (i &lt;-&gt; j), with {@code t[j][i]} the mirror image. Indices
     * are those of the score's variables.
     *
     * @param t the mark matrix.
     * @return the score, or NaN as for {@link #score(Graph)}.
     */
    public double score(byte[][] t) {
        Accumulator acc = new Accumulator();
        boolean complete = walk(t, acc);
        this.graphsScored.incrementAndGet();

        if (acc.largestHead > this.largestHeadSeen) this.largestHeadSeen = acc.largestHead;
        if (acc.largestHead > 2) this.graphsWithLargeHeads.incrementAndGet();

        if (!complete || Double.isNaN(acc.total)) {
            if (!complete) this.graphsRefused.incrementAndGet();
            return Double.NaN;
        }

        return acc.total;
    }

    /**
     * Lists the heads of a MAG with their tails, as this scorer finds them.
     *
     * @param mag the graph, as for {@link #score(Graph)}.
     * @return the heads and tails, by variable name, each sorted in the order of the score's variables.
     * @throws IllegalArgumentException if the graph is too large to list (see the class description).
     */
    public List<HeadAndTail> headsAndTails(Graph mag) {
        List<HeadAndTail> out = new ArrayList<>();
        HeadVisitor collector = (head, tail) -> {
            List<String> h = new ArrayList<>(), tl = new ArrayList<>();
            for (int v : head) h.add(this.variables.get(v).getName());
            for (int v : tail) tl.add(this.variables.get(v).getName());
            out.add(new HeadAndTail(h, tl));
            return true;
        };

        if (!walk(marks(mag), collector)) {
            throw new IllegalArgumentException("The graph has a head or a district too large to list.");
        }

        return out;
    }

    /**
     * The size of the largest head of a MAG.
     *
     * @param mag the graph, as for {@link #score(Graph)}.
     * @return the size of the largest head; at most two means the MAG is simple, the case in which the imset
     * is known to represent the graph.
     */
    public int largestHead(Graph mag) {
        int max = 0;
        for (HeadAndTail ht : headsAndTails(mag)) max = Math.max(max, ht.head().size());
        return max;
    }

    /**
     * A head of a MAG and its tail, by variable name.
     *
     * @param head the head.
     * @param tail the tail.
     */
    public record HeadAndTail(List<String> head, List<String> tail) {
    }

    // ------------------------------------------------------------------------------------------
    // Heads and tails
    // ------------------------------------------------------------------------------------------

    private interface HeadVisitor {
        /**
         * @param head sorted variable indices of the head.
         * @param tail sorted variable indices of the tail.
         * @return false to stop the walk and refuse the graph.
         */
        boolean visit(int[] head, int[] tail);
    }

    private final class Accumulator implements HeadVisitor {
        double total = 0.0;
        int largestHead = 0;

        @Override
        public boolean visit(int[] head, int[] tail) {
            if (head.length > this.largestHead) this.largestHead = head.length;
            if (head.length > MagImsetBicScorer.this.maxHeadSize) return false;
            this.total += headTerm(head, tail);
            return true;
        }
    }

    /**
     * Visits every head of the graph with its tail. Returns false if the visitor stopped the walk or a
     * district was too large.
     */
    private boolean walk(byte[][] t, HeadVisitor visitor) {
        int n = t.length;

        if (n != this.variables.size()) {
            throw new IllegalArgumentException("The mark matrix has " + n + " variables; the score has "
                                               + this.variables.size() + ".");
        }

        int[][] parents = new int[n][];
        int[] district = new int[n];

        for (int i = 0; i < n; i++) {
            int count = 0;
            for (int j = 0; j < n; j++) if (t[i][j] == FROM) count++;
            int[] p = new int[count];
            int k = 0;
            for (int j = 0; j < n; j++) if (t[i][j] == FROM) p[k++] = j;
            parents[i] = p;
            district[i] = -1;
        }

        // Districts: the connected components of the bidirected part.
        int[] stack = new int[n];

        for (int start = 0; start < n; start++) {
            if (district[start] != -1) continue;

            int size = 0, top = 0;
            stack[top++] = start;
            district[start] = start;
            int[] members = new int[n];

            while (top > 0) {
                int i = stack[--top];
                members[size++] = i;
                for (int j = 0; j < n; j++) {
                    if (t[i][j] == BI && district[j] == -1) {
                        district[j] = start;
                        stack[top++] = j;
                    }
                }
            }

            if (size == 1) {
                // A variable with no spouse is a head by itself, with its parents as tail.
                if (!visitor.visit(new int[]{start}, parents[start])) return false;
            } else {
                int[] d = Arrays.copyOf(members, size);
                Arrays.sort(d);
                if (!walkDistrict(t, parents, d, visitor)) return false;
            }
        }

        return true;
    }

    /**
     * Heads inside one district D of the graph. A head H corresponds one to one to the set C, the district
     * of H in the subgraph on the ancestors of H: C is connected by bidirected edges, no bidirected edge
     * leaves C for another ancestor of C, and H is the set of members of C that are not ancestors of other
     * members. So the connected sets of the bidirected graph on D are listed, each once, and those closed in
     * that sense are kept.
     */
    private boolean walkDistrict(byte[][] t, int[][] parents, int[] d, HeadVisitor visitor) {
        int m = d.length;
        if (m > 62) return false;

        int n = t.length;
        int[] local = new int[n];
        Arrays.fill(local, -1);
        for (int k = 0; k < m; k++) local[d[k]] = k;

        long[] sib = new long[m];
        long[] anc = new long[m];   // ancestors of d[k] that lie in D, d[k] included
        boolean[] seen = new boolean[n];
        int[] stack = new int[n];

        for (int k = 0; k < m; k++) {
            for (int j = 0; j < n; j++) if (t[d[k]][j] == BI) sib[k] |= 1L << local[j];

            Arrays.fill(seen, false);
            int top = 0;
            stack[top++] = d[k];
            seen[d[k]] = true;

            while (top > 0) {
                int i = stack[--top];
                if (local[i] >= 0) anc[k] |= 1L << local[i];
                for (int p : parents[i]) {
                    if (!seen[p]) {
                        seen[p] = true;
                        stack[top++] = p;
                    }
                }
            }
        }

        DistrictWalk walk = new DistrictWalk(d, parents, sib, anc, visitor);

        for (int v = 0; v < m && !walk.stopped; v++) {
            long upTo = (1L << v) | ((1L << v) - 1);
            walk.extend(1L << v, sib[v] & ~upTo, upTo);
        }

        return !walk.stopped;
    }

    private final class DistrictWalk {
        private final int[] d;
        private final int[][] parents;
        private final long[] sib;
        private final long[] anc;
        private final HeadVisitor visitor;
        private long steps = 0;
        private boolean stopped = false;

        DistrictWalk(int[] d, int[][] parents, long[] sib, long[] anc, HeadVisitor visitor) {
            this.d = d;
            this.parents = parents;
            this.sib = sib;
            this.anc = anc;
            this.visitor = visitor;
        }

        /**
         * Lists each connected set containing the current least member exactly once: every set reached
         * through w is listed before w is excluded for the rest.
         */
        void extend(long set, long frontier, long excluded) {
            if (this.stopped) return;

            if (++this.steps > MagImsetBicScorer.this.maxSetsPerDistrict) {
                this.stopped = true;
                return;
            }

            consider(set);

            while (frontier != 0 && !this.stopped) {
                long w = Long.lowestOneBit(frontier);
                frontier &= ~w;
                int wi = Long.numberOfTrailingZeros(w);
                extend(set | w, frontier | (this.sib[wi] & ~set & ~excluded & ~w), excluded);
                excluded |= w;
            }
        }

        private void consider(long c) {
            long ancestors = 0L, spouses = 0L, properAncestors = 0L;

            for (long rest = c; rest != 0; rest &= rest - 1) {
                int k = Long.numberOfTrailingZeros(rest);
                ancestors |= this.anc[k];
                spouses |= this.sib[k];
                properAncestors |= this.anc[k] & ~(1L << k);
            }

            // Not a whole district of the subgraph on its ancestors.
            if ((spouses & ancestors & ~c) != 0) return;

            long h = c & ~properAncestors;
            int[] head = new int[Long.bitCount(h)];
            int i = 0;
            for (long rest = h; rest != 0; rest &= rest - 1) head[i++] = this.d[Long.numberOfTrailingZeros(rest)];

            // Tail: the rest of the set, and the parents of the set. No parent of the set is in the head.
            int[] buffer = new int[Long.bitCount(c & ~h)];
            int size = 0;
            for (long rest = c & ~h; rest != 0; rest &= rest - 1) {
                buffer[size++] = this.d[Long.numberOfTrailingZeros(rest)];
            }

            for (long rest = c; rest != 0; rest &= rest - 1) {
                for (int p : this.parents[this.d[Long.numberOfTrailingZeros(rest)]]) {
                    boolean present = false;
                    for (int q = 0; q < size; q++) {
                        if (buffer[q] == p) {
                            present = true;
                            break;
                        }
                    }
                    if (!present) {
                        if (size == buffer.length) buffer = Arrays.copyOf(buffer, Math.max(4, 2 * size));
                        buffer[size++] = p;
                    }
                }
            }

            int[] tail = Arrays.copyOf(buffer, size);
            Arrays.sort(tail);

            if (!this.visitor.visit(head, tail)) this.stopped = true;
        }
    }

    /**
     * The term of one head: the alternating sum over subsets of the head without its last member v of the
     * local score of v given the tail and the subset.
     */
    private double headTerm(int[] head, int[] tail) {
        int h = head.length - 1;
        int v = head[h];

        if (h == 0) return localScore(v, tail);

        double sum = 0.0;

        for (int mask = 0; mask < (1 << h); mask++) {
            int bits = Integer.bitCount(mask);
            int[] given = Arrays.copyOf(tail, tail.length + bits);
            int k = tail.length;
            for (int b = 0; b < h; b++) if ((mask & (1 << b)) != 0) given[k++] = head[b];
            Arrays.sort(given);

            double ls = localScore(v, given);
            sum += ((h - bits) % 2 == 0) ? ls : -ls;
        }

        return sum;
    }

    private double localScore(int v, int[] given) {
        LocalKey key = new LocalKey(v, given);
        Double cached = this.localCache.get(key);

        if (cached != null) {
            this.localScoresFromCache.incrementAndGet();
            return cached;
        }

        double value = this.score.localScore(v, given);
        this.localCache.put(key, value);
        this.localScoresComputed.incrementAndGet();
        return value;
    }

    private static final class LocalKey {
        private final int v;
        private final int[] given;
        private final int hash;

        LocalKey(int v, int[] given) {
            this.v = v;
            this.given = given;
            this.hash = 31 * v + Arrays.hashCode(given);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof LocalKey other && other.v == this.v && Arrays.equals(other.given, this.given);
        }

        @Override
        public int hashCode() {
            return this.hash;
        }
    }

    private byte[][] marks(Graph mag) {
        if (mag == null) throw new NullPointerException("Graph not specified.");

        int n = this.variables.size();
        byte[][] t = new byte[n][n];

        for (Edge e : mag.getEdges()) {
            Integer i = this.indexByName.get(e.getNode1().getName());
            Integer j = this.indexByName.get(e.getNode2().getName());

            if (i == null || j == null) {
                throw new IllegalArgumentException("Edge on a variable the score does not have: " + e);
            }

            if (Edges.isBidirectedEdge(e)) {
                t[i][j] = BI;
                t[j][i] = BI;
            } else if (Edges.isDirectedEdge(e)) {
                if (e.getEndpoint2() == Endpoint.ARROW) {
                    t[i][j] = TO;
                    t[j][i] = FROM;
                } else {
                    t[j][i] = TO;
                    t[i][j] = FROM;
                }
            } else {
                throw new IllegalArgumentException("Only directed and bidirected edges are allowed; found " + e);
            }
        }

        return t;
    }

    // ------------------------------------------------------------------------------------------
    // Settings and counts
    // ------------------------------------------------------------------------------------------

    /**
     * Sets the largest head scored. A graph with a larger head is refused (score NaN). A head of h variables
     * costs 2^(h-1) local scores.
     *
     * @param maxHeadSize the bound, at least 1 and at most 20; default 12.
     */
    public void setMaxHeadSize(int maxHeadSize) {
        if (maxHeadSize < 1 || maxHeadSize > 20) {
            throw new IllegalArgumentException("Largest head size must be from 1 to 20: " + maxHeadSize);
        }
        this.maxHeadSize = maxHeadSize;
    }

    /**
     * Sets the number of connected sets of bidirected edges examined in one district before the graph is
     * refused (score NaN).
     *
     * @param maxSetsPerDistrict the bound, at least 1; default 200,000.
     */
    public void setMaxSetsPerDistrict(long maxSetsPerDistrict) {
        if (maxSetsPerDistrict < 1) {
            throw new IllegalArgumentException("Bound must be at least 1: " + maxSetsPerDistrict);
        }
        this.maxSetsPerDistrict = maxSetsPerDistrict;
    }

    /**
     * The wrapped score.
     *
     * @return the score.
     */
    public Score getScore() {
        return this.score;
    }

    /**
     * The variables.
     *
     * @return the variables of the wrapped score.
     */
    public List<Node> getVariables() {
        return this.variables;
    }

    /**
     * The number of graphs scored, refused ones included.
     *
     * @return the count.
     */
    public long getGraphsScored() {
        return this.graphsScored.get();
    }

    /**
     * The number of graphs scored that had a head of more than two variables, the graphs for which the
     * imset is not known to represent the graph.
     *
     * @return the count.
     */
    public long getGraphsWithLargeHeads() {
        return this.graphsWithLargeHeads.get();
    }

    /**
     * The number of graphs refused for size.
     *
     * @return the count.
     */
    public long getGraphsRefused() {
        return this.graphsRefused.get();
    }

    /**
     * The size of the largest head met in any graph scored.
     *
     * @return the size.
     */
    public int getLargestHeadSeen() {
        return this.largestHeadSeen;
    }

    /**
     * The number of local scores computed by the wrapped score.
     *
     * @return the count.
     */
    public long getLocalScoresComputed() {
        return this.localScoresComputed.get();
    }

    /**
     * The number of local scores answered from the cache.
     *
     * @return the count.
     */
    public long getLocalScoresFromCache() {
        return this.localScoresFromCache.get();
    }

    /**
     * Empties the cache of local scores. Needed if a setting of the wrapped score, its penalty discount for
     * instance, is changed after graphs have been scored.
     */
    public void clearCache() {
        this.localCache.clear();
    }
}
