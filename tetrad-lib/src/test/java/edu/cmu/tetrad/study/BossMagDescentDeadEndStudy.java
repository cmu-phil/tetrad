package edu.cmu.tetrad.study;

import edu.cmu.tetrad.graph.Edge;
import edu.cmu.tetrad.graph.EdgeListGraph;
import edu.cmu.tetrad.graph.Endpoint;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphNode;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.BossMagDescent;
import edu.cmu.tetrad.search.test.MsepTest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Dead ends of the BOSS-MAG Descent move, and whether any lies beneath a DAG that BOSS can return. A hand-run
 * study; not a test.
 *
 * <p>For a true directed MAG H on at most six variables, a <i>dead end</i> is a directed MAG M such that M is an
 * I-map of H, M is not Markov equivalent to H, and no member of M's equivalence class has an edge whose deletion
 * leaves a MAG that is an I-map of H. The descent cannot leave a dead end. The assumption under which the descent
 * is correct from an oracle is that no dead end lies <i>beneath</i> the DAG that BOSS returns, that is, has all of
 * its adjacencies among that DAG's adjacencies.</p>
 *
 * <p>The program does four things for each truth.</p>
 * <ol>
 * <li>It lists every directed MAG that is an I-map of the truth, by trying every marking of every skeleton that
 * contains the truth's skeleton. An I-map must contain the truth's skeleton, since a MAG separates every pair it
 * does not join. Each graph's independence model is computed in full from the definition of m-separation, and
 * graphs with the same model form a class. No deletion lemma and no pairwise Markov property is used.</li>
 * <li>It finds the dead ends, and for every class whether some sequence of descent moves from it ends in one.</li>
 * <li>For every order of the variables it builds the minimal I-map DAG of that order, which is what a permutation
 * search scores, and reports whether a dead end lies beneath it and whether a sequence of moves from it can
 * stall. Orders that no move of a single variable improves are marked, since BOSS stops only at such an order.</li>
 * <li>It runs {@link BossMagDescent} itself from the oracle with the variables listed in every order, and reports
 * what BOSS started from and whether the true class was returned.</li>
 * </ol>
 *
 * <p>Arguments: any number of truths, each one quoted, as a list of edges over the variables 0 to 5, for instance
 * {@code "0->1 1<->2 3->2"}. With no argument the two six-node truths of the generalized Meek counterexample are
 * run: K with ten edges, and the seven-edge truth with which the dead end was first found.</p>
 *
 * @author Claude
 */
public final class BossMagDescentDeadEndStudy {

    private static final String TRUTH_K = "0<->2 1->0 1->2 1->3 1->4 3->2 4->0 4->2 4->5 5->0";
    private static final String TRUTH_H7 = "0<->2 0<->4 1->4 2<->3 2<->4 3->1 4->5";

    private static final int NONE = 0, FORWARD = 1, BACKWARD = 2, BOTH = 3;

    // The problem.
    private final int n;
    private final int numPairs;
    private final int[] pairI, pairJ;
    private final int[][] pairOf;
    private final int setsPerPair;
    private final int[][] conditioningSet;   // [pair][k] as a mask over the variables
    private final int[][] indexOfSet;        // [pair][mask] to k
    private final int truthCode;
    private final int truthSkeleton;
    private final boolean[] truthIndependent;
    private final int[] dependentStatements, independentStatements;

    // Every I-map MAG, by skeleton: sorted entries, the graph's code in the high half and its class in the low.
    private final Map<Integer, long[]> entriesBySkeleton = new HashMap<>();
    private final Map<Model, Integer> classOfModel = new HashMap<>();
    private final List<ClassInfo> classes = new ArrayList<>();
    private long numImapMags;

    // Scratch for the enumeration.
    private final int[] pa, ch, sp, an;
    private int[] skeletonPairs;
    private int skeletonMask;
    private LongList collecting;

    private BossMagDescentDeadEndStudy(String truth) {
        int max = 0;
        for (String token : truth.trim().split("\\s+")) {
            for (String part : token.split("<->|->")) max = Math.max(max, Integer.parseInt(part));
        }
        this.n = Math.max(3, max + 1);
        if (this.n > 6) throw new IllegalArgumentException("At most six variables, numbered 0 to 5.");

        this.numPairs = this.n * (this.n - 1) / 2;
        this.pairI = new int[this.numPairs];
        this.pairJ = new int[this.numPairs];
        this.pairOf = new int[this.n][this.n];
        for (int i = 0, p = 0; i < this.n; i++) {
            for (int j = i + 1; j < this.n; j++, p++) {
                this.pairI[p] = i;
                this.pairJ[p] = j;
                this.pairOf[i][j] = p;
                this.pairOf[j][i] = p;
            }
        }

        this.setsPerPair = 1 << (this.n - 2);
        this.conditioningSet = new int[this.numPairs][this.setsPerPair];
        this.indexOfSet = new int[this.numPairs][1 << this.n];
        for (int p = 0; p < this.numPairs; p++) {
            int[] others = new int[this.n - 2];
            for (int v = 0, k = 0; v < this.n; v++) if (v != this.pairI[p] && v != this.pairJ[p]) others[k++] = v;
            for (int k = 0; k < this.setsPerPair; k++) {
                int mask = 0;
                for (int b = 0; b < others.length; b++) if ((k >> b & 1) != 0) mask |= 1 << others[b];
                this.conditioningSet[p][k] = mask;
                this.indexOfSet[p][mask] = k;
            }
        }

        this.pa = new int[this.n];
        this.ch = new int[this.n];
        this.sp = new int[this.n];
        this.an = new int[this.n];

        int code = 0;
        for (String token : truth.trim().split("\\s+")) {
            boolean bidirected = token.contains("<->");
            String[] parts = token.split("<->|->");
            int a = Integer.parseInt(parts[0]), b = Integer.parseInt(parts[1]);
            int mark = bidirected ? BOTH : (a < b ? FORWARD : BACKWARD);
            code |= mark << 2 * this.pairOf[a][b];
        }
        this.truthCode = code;
        this.truthSkeleton = skeletonOf(code);

        load(code);
        if (!ancestral()) throw new IllegalArgumentException("The truth is not ancestral: " + truth);
        int numStatements = this.numPairs * this.setsPerPair;
        this.truthIndependent = new boolean[numStatements];
        int numDependent = 0;
        for (int s = 0; s < numStatements; s++) {
            int p = s / this.setsPerPair;
            this.truthIndependent[s] = !connected(this.pairI[p], this.pairJ[p],
                    this.conditioningSet[p][s % this.setsPerPair]);
            if (!this.truthIndependent[s]) numDependent++;
        }
        this.dependentStatements = new int[numDependent];
        this.independentStatements = new int[numStatements - numDependent];
        for (int s = 0, d = 0, i = 0; s < numStatements; s++) {
            if (this.truthIndependent[s]) this.independentStatements[i++] = s;
            else this.dependentStatements[d++] = s;
        }
        for (int p = 0; p < this.numPairs; p++) {
            if ((this.truthSkeleton >> p & 1) == 0 && !separable(p, this.truthIndependent)) {
                throw new IllegalArgumentException("The truth is not maximal: " + truth);
            }
        }
    }

    /**
     * Runs the study.
     *
     * @param args truths as quoted edge lists; none for the two six-node truths.
     * @throws InterruptedException if the thread is interrupted.
     */
    public static void main(String[] args) throws InterruptedException {
        Map<String, String> truths = new TreeMap<>();
        if (args.length == 0) {
            truths.put("1. K, ten edges", TRUTH_K);
            truths.put("2. H, seven edges", TRUTH_H7);
        } else {
            for (int i = 0; i < args.length; i++) truths.put((i + 1) + ". argument", args[i]);
        }

        for (Map.Entry<String, String> truth : truths.entrySet()) {
            System.out.println("==========================================================================");
            System.out.println("Truth " + truth.getKey() + ":  " + truth.getValue());
            System.out.println("==========================================================================");
            new BossMagDescentDeadEndStudy(truth.getValue()).run();
            System.out.println();
        }
    }

    // ------------------------------------------------------------------------------------------
    // The run
    // ------------------------------------------------------------------------------------------

    private void run() throws InterruptedException {
        checkSeparationAgainstTetrad(this.truthCode);

        // 1. Every I-map MAG.
        long start = System.currentTimeMillis();
        int free = ~this.truthSkeleton & (1 << this.numPairs) - 1;
        int numSkeletons = 0;
        for (int extra = free; ; extra = (extra - 1) & free) {
            enumerate(this.truthSkeleton | extra);
            numSkeletons++;
            if (extra == 0) break;
        }
        System.out.printf(Locale.ROOT, "%nI-map MAGs: %,d, in %,d classes, on %d skeletons.  %.1f s%n",
                this.numImapMags, this.classes.size(), numSkeletons, (System.currentTimeMillis() - start) / 1000.0);

        int truthClass = classOf(this.truthCode);
        if (truthClass < 0) throw new IllegalStateException("The truth was not listed among its own I-maps.");

        // 2. Descent arcs between classes, dead ends, and the classes from which a path can stall.
        start = System.currentTimeMillis();
        for (long[] entries : this.entriesBySkeleton.values()) {
            for (long entry : entries) {
                int code = (int) (entry >>> 32);
                ClassInfo from = this.classes.get((int) entry);
                for (int p = 0; p < this.numPairs; p++) {
                    if ((code >> 2 * p & 3) == NONE || (this.truthSkeleton >> p & 1) != 0) continue;
                    int to = classOf(code & ~(3 << 2 * p));
                    if (to >= 0) from.targets.add(to);
                }
            }
        }

        Integer[] byEdges = new Integer[this.classes.size()];
        for (int c = 0; c < byEdges.length; c++) byEdges[c] = c;
        Arrays.sort(byEdges, (a, b) -> Integer.compare(this.classes.get(a).edges, this.classes.get(b).edges));

        List<Integer> deadEnds = new ArrayList<>();
        for (int c : byEdges) {
            ClassInfo info = this.classes.get(c);
            info.deadEnd = c != truthClass && info.targets.isEmpty();
            info.canStall = info.deadEnd;
            for (int to : info.targets) info.canStall |= this.classes.get(to).canStall;
            if (info.deadEnd) deadEnds.add(c);
        }

        int truthEdges = Integer.bitCount(this.truthSkeleton);
        System.out.printf(Locale.ROOT, "Descent arcs and dead ends.  %.1f s%n%n",
                (System.currentTimeMillis() - start) / 1000.0);
        System.out.println("edges   classes       MAGs   dead ends   classes from which a path can stall");
        for (int e = truthEdges; e <= this.numPairs; e++) {
            int numClasses = 0, numDead = 0, numStall = 0;
            long numMags = 0;
            for (ClassInfo info : this.classes) {
                if (info.edges != e) continue;
                numClasses++;
                numMags += info.size;
                if (info.deadEnd) numDead++;
                if (info.canStall) numStall++;
            }
            System.out.printf(Locale.ROOT, "%5d %9d %10d %11d %9d%n", e, numClasses, numMags, numDead, numStall);
        }
        if (this.classes.stream().filter(info -> info.edges == truthEdges).count() != 1) {
            System.out.println("NOTE: more than one class on the truth's own skeleton. Rigidity says one.");
        }

        System.out.println();
        System.out.println("Dead ends: " + deadEnds.size());
        for (int d = 0; d < deadEnds.size(); d++) {
            ClassInfo info = this.classes.get(deadEnds.get(d));
            if (d < 25) {
                System.out.printf(Locale.ROOT, "  %2d. %d edges, class of %d, extra adjacencies %s%n      %s%n", d + 1,
                        info.edges, info.size, pairsToString(info.skeleton & ~this.truthSkeleton),
                        codeToString(info.representative));
            }
        }
        if (deadEnds.size() > 25) System.out.println("  ... and " + (deadEnds.size() - 25) + " more.");

        recheckDeadEndsWithTetrad(deadEnds);

        // 3. The minimal I-map DAG of every variable order.
        List<int[]> orders = new ArrayList<>();
        permute(new int[this.n], new boolean[this.n], 0, orders);
        Map<Integer, Integer> edgesOfOrder = new HashMap<>();
        Map<Integer, Integer> codeOfOrder = new HashMap<>();
        for (int[] order : orders) {
            int code = minimalImapDag(order);
            if (classOf(code) < 0) throw new IllegalStateException("A permutation DAG is not a listed I-map.");
            codeOfOrder.put(key(order), code);
            edgesOfOrder.put(key(order), Integer.bitCount(skeletonOf(code)));
        }

        System.out.println();
        System.out.println("The minimal I-map DAG of each of the " + orders.size() + " variable orders.");
        System.out.println("'Local' counts the orders that no move of one variable improves; BOSS stops only at these.");
        System.out.println();
        System.out.println("edges   orders   dead end beneath   a path can stall |   local   dead end beneath   a path can stall");
        TreeMap<Integer, int[]> table = new TreeMap<>();
        Set<Integer> allDags = new HashSet<>(), localDags = new HashSet<>();
        for (int[] order : orders) {
            int code = codeOfOrder.get(key(order));
            int edges = edgesOfOrder.get(key(order));
            boolean beneath = deadEndBeneath(skeletonOf(code), deadEnds);
            boolean stall = this.classes.get(classOf(code)).canStall;
            boolean local = locallyOptimal(order, edgesOfOrder);
            int[] row = table.computeIfAbsent(edges, e -> new int[6]);
            row[0]++;
            if (beneath) row[1]++;
            if (stall) row[2]++;
            allDags.add(code);
            if (local) {
                row[3]++;
                if (beneath) row[4]++;
                if (stall) row[5]++;
                localDags.add(code);
            }
        }
        for (Map.Entry<Integer, int[]> row : table.entrySet()) {
            int[] r = row.getValue();
            System.out.printf(Locale.ROOT, "%5d %8d %18d %18d | %7d %18d %18d%n", row.getKey(), r[0], r[1], r[2], r[3],
                    r[4], r[5]);
        }
        System.out.println("Distinct DAGs: " + allDags.size() + " over all orders, " + localDags.size()
                           + " over the local ones. The truth has " + truthEdges + " edges.");

        // 4. The search itself.
        System.out.println();
        System.out.println("BossMagDescent from the oracle, the variables listed in each of the " + orders.size()
                           + " orders.");
        for (boolean unlimited : new boolean[]{false, true}) {
            int exact = 0, notListed = 0, startBeneath = 0, startStall = 0, startIsPermutationDag = 0;
            TreeMap<Integer, Integer> startEdges = new TreeMap<>();
            Set<Integer> distinctStarts = new LinkedHashSet<>();
            for (int[] order : orders) {
                BossMagDescent search = new BossMagDescent(toGraph(this.truthCode, order));
                if (unlimited) {
                    search.setMaxMarkChanges(100);
                    search.setMaxStatesPerPass(1_000_000);
                }
                search.search();
                int startCode = toCode(search.getStartGraph());
                int finalClass = classOf(toCode(search.getFinalMag()));
                if (finalClass == truthClass) exact++;
                if (finalClass < 0) notListed++;
                distinctStarts.add(startCode);
                startEdges.merge(Integer.bitCount(skeletonOf(startCode)), 1, Integer::sum);
                if (allDags.contains(startCode)) startIsPermutationDag++;
                if (deadEndBeneath(skeletonOf(startCode), deadEnds)) startBeneath++;
                int startClass = classOf(startCode);
                if (startClass >= 0 && this.classes.get(startClass).canStall) startStall++;
            }
            System.out.println();
            System.out.println(unlimited ? "  100 mark changes, cap of one million:" : "  Defaults (2 mark changes, cap of 1000):");
            System.out.println("    true class returned:                      " + exact + " of " + orders.size());
            if (notListed > 0) System.out.println("    final graph not a listed I-map MAG:       " + notListed);
            System.out.println("    BOSS starts by number of edges:           " + startEdges);
            System.out.println("    distinct BOSS starts:                     " + distinctStarts.size());
            System.out.println("    starts that are some order's minimal DAG: " + startIsPermutationDag);
            System.out.println("    starts with a dead end beneath:           " + startBeneath);
            System.out.println("    starts from which a path can stall:       " + startStall);
        }
    }

    // ------------------------------------------------------------------------------------------
    // Enumeration of the I-map MAGs on one skeleton
    // ------------------------------------------------------------------------------------------

    private void enumerate(int skeleton) {
        this.skeletonMask = skeleton;
        this.skeletonPairs = new int[Integer.bitCount(skeleton)];
        for (int p = 0, k = 0; p < this.numPairs; p++) if ((skeleton >> p & 1) != 0) this.skeletonPairs[k++] = p;
        Arrays.fill(this.pa, 0);
        Arrays.fill(this.ch, 0);
        Arrays.fill(this.sp, 0);
        this.collecting = new LongList();
        assign(0, 0);
        long[] entries = this.collecting.toArray();
        Arrays.sort(entries);
        this.entriesBySkeleton.put(skeleton, entries);
        this.numImapMags += entries.length;
    }

    private void assign(int depth, int code) {
        if (depth == this.skeletonPairs.length) {
            leaf(code);
            return;
        }
        int p = this.skeletonPairs[depth];
        int i = this.pairI[p], j = this.pairJ[p];

        // i --> j
        this.pa[j] |= 1 << i;
        this.ch[i] |= 1 << j;
        if (ancestral()) assign(depth + 1, code | FORWARD << 2 * p);
        this.pa[j] &= ~(1 << i);
        this.ch[i] &= ~(1 << j);

        // j --> i
        this.pa[i] |= 1 << j;
        this.ch[j] |= 1 << i;
        if (ancestral()) assign(depth + 1, code | BACKWARD << 2 * p);
        this.pa[i] &= ~(1 << j);
        this.ch[j] &= ~(1 << i);

        // i <-> j
        this.sp[i] |= 1 << j;
        this.sp[j] |= 1 << i;
        if (ancestral()) assign(depth + 1, code | BOTH << 2 * p);
        this.sp[i] &= ~(1 << j);
        this.sp[j] &= ~(1 << i);
    }

    /**
     * The graph in the scratch arrays is ancestral and has the current skeleton. Keeps it if it is an I-map of
     * the truth and maximal, and files it under its independence model.
     */
    private void leaf(int code) {
        // I-map: whatever is dependent in the truth must be dependent here.
        for (int s : this.dependentStatements) {
            int p = s / this.setsPerPair;
            if (!connected(this.pairI[p], this.pairJ[p], this.conditioningSet[p][s % this.setsPerPair])) return;
        }

        boolean[] independent = new boolean[this.truthIndependent.length];
        for (int s : this.independentStatements) {
            int p = s / this.setsPerPair;
            independent[s] = !connected(this.pairI[p], this.pairJ[p], this.conditioningSet[p][s % this.setsPerPair]);
        }

        // Maximal: every pair that is not adjacent is separated by some set.
        for (int p = 0; p < this.numPairs; p++) {
            if ((this.skeletonMask >> p & 1) == 0 && !separable(p, independent)) return;
        }

        Model model = Model.of(independent);
        Integer c = this.classOfModel.get(model);
        if (c == null) {
            c = this.classes.size();
            this.classOfModel.put(model, c);
            this.classes.add(new ClassInfo(this.skeletonMask, code));
        }
        this.classes.get(c).size++;
        this.collecting.add((long) code << 32 | c);
    }

    private boolean separable(int pair, boolean[] independent) {
        for (int k = 0; k < this.setsPerPair; k++) if (independent[pair * this.setsPerPair + k]) return true;
        return false;
    }

    // ------------------------------------------------------------------------------------------
    // Graph routines on the scratch arrays
    // ------------------------------------------------------------------------------------------

    private void load(int code) {
        Arrays.fill(this.pa, 0);
        Arrays.fill(this.ch, 0);
        Arrays.fill(this.sp, 0);
        for (int p = 0; p < this.numPairs; p++) {
            int i = this.pairI[p], j = this.pairJ[p];
            switch (code >> 2 * p & 3) {
                case FORWARD -> {
                    this.pa[j] |= 1 << i;
                    this.ch[i] |= 1 << j;
                }
                case BACKWARD -> {
                    this.pa[i] |= 1 << j;
                    this.ch[j] |= 1 << i;
                }
                case BOTH -> {
                    this.sp[i] |= 1 << j;
                    this.sp[j] |= 1 << i;
                }
                default -> {
                }
            }
        }
    }

    /**
     * No directed cycle, and no variable with a spouse among its ancestors.
     */
    private boolean ancestral() {
        System.arraycopy(this.pa, 0, this.an, 0, this.n);
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int v = 0; v < this.n; v++) {
                int a = this.an[v], b = a;
                for (int m = a; m != 0; m &= m - 1) b |= this.an[Integer.numberOfTrailingZeros(m)];
                if (b != a) {
                    this.an[v] = b;
                    changed = true;
                }
            }
        }
        for (int v = 0; v < this.n; v++) {
            if ((this.an[v] >> v & 1) != 0 || (this.an[v] & this.sp[v]) != 0) return false;
        }
        return true;
    }

    /**
     * M-connection of i and j given z, from the definition in its walk form: there is a walk from i to j on which
     * every collider is in z and every other interior variable is outside z. Reached variables are kept in two
     * sets, by whether the walk arrives with an arrowhead or with a tail.
     */
    private boolean connected(int i, int j, int z) {
        int head = this.ch[i] | this.sp[i];
        int tail = this.pa[i];
        int target = 1 << j;
        while (true) {
            if (((head | tail) & target) != 0) return true;
            int newHead = head, newTail = tail;
            for (int m = head; m != 0; m &= m - 1) {
                int v = Integer.numberOfTrailingZeros(m);
                if ((z >> v & 1) == 0) {
                    newHead |= this.ch[v];                 // arrives with an arrowhead, leaves with a tail
                } else {
                    newTail |= this.pa[v];                 // a collider, in z
                    newHead |= this.sp[v];
                }
            }
            for (int m = tail; m != 0; m &= m - 1) {
                int v = Integer.numberOfTrailingZeros(m);
                if ((z >> v & 1) == 0) {                   // arrives with a tail, so never a collider
                    newHead |= this.ch[v] | this.sp[v];
                    newTail |= this.pa[v];
                }
            }
            if (newHead == head && newTail == tail) return false;
            head = newHead;
            tail = newTail;
        }
    }

    // ------------------------------------------------------------------------------------------
    // Lookups
    // ------------------------------------------------------------------------------------------

    private int skeletonOf(int code) {
        int skeleton = 0;
        for (int p = 0; p < this.numPairs; p++) if ((code >> 2 * p & 3) != NONE) skeleton |= 1 << p;
        return skeleton;
    }

    /**
     * The class of a graph, or -1 if it is not a MAG that is an I-map of the truth.
     */
    private int classOf(int code) {
        long[] entries = this.entriesBySkeleton.get(skeletonOf(code));
        if (entries == null) return -1;
        int low = 0, high = entries.length - 1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            int midCode = (int) (entries[mid] >>> 32);
            if (midCode < code) low = mid + 1;
            else if (midCode > code) high = mid - 1;
            else return (int) entries[mid];
        }
        return -1;
    }

    private boolean deadEndBeneath(int skeleton, List<Integer> deadEnds) {
        for (int d : deadEnds) if ((this.classes.get(d).skeleton & ~skeleton) == 0) return true;
        return false;
    }

    // ------------------------------------------------------------------------------------------
    // Variable orders
    // ------------------------------------------------------------------------------------------

    private void permute(int[] order, boolean[] used, int depth, List<int[]> out) {
        if (depth == this.n) {
            out.add(order.clone());
            return;
        }
        for (int v = 0; v < this.n; v++) {
            if (used[v]) continue;
            used[v] = true;
            order[depth] = v;
            permute(order, used, depth + 1, out);
            used[v] = false;
        }
    }

    private int key(int[] order) {
        int key = 0;
        for (int v : order) key = key * 8 + v;
        return key;
    }

    private boolean truthSeparates(int i, int j, int z) {
        int p = this.pairOf[i][j];
        return this.truthIndependent[p * this.setsPerPair + this.indexOfSet[p][z]];
    }

    /**
     * The minimal I-map DAG of a variable order: each variable's parents are the smallest set of its predecessors
     * that separates it from the rest of them (Verma and Pearl). Checked against the other form of the same set,
     * the predecessors not separated from the variable by all the other predecessors.
     */
    private int minimalImapDag(int[] order) {
        int code = 0, before = 0;
        for (int v : order) {
            int best = -1;
            for (int sub = before; ; sub = (sub - 1) & before) {
                boolean separates = true;
                for (int m = before & ~sub; m != 0 && separates; m &= m - 1) {
                    separates = truthSeparates(v, Integer.numberOfTrailingZeros(m), sub);
                }
                if (separates && (best < 0 || Integer.bitCount(sub) < Integer.bitCount(best))) best = sub;
                if (sub == 0) break;
            }
            int other = 0;
            for (int m = before; m != 0; m &= m - 1) {
                int u = Integer.numberOfTrailingZeros(m);
                if (!truthSeparates(v, u, before & ~(1 << u))) other |= 1 << u;
            }
            if (other != best) throw new IllegalStateException("The two forms of the parent set disagree.");
            for (int m = best; m != 0; m &= m - 1) {
                int u = Integer.numberOfTrailingZeros(m);
                code |= (u < v ? FORWARD : BACKWARD) << 2 * this.pairOf[u][v];
            }
            before |= 1 << v;
        }
        return code;
    }

    private boolean locallyOptimal(int[] order, Map<Integer, Integer> edgesOfOrder) {
        int edges = edgesOfOrder.get(key(order));
        for (int from = 0; from < this.n; from++) {
            for (int to = 0; to < this.n; to++) {
                if (to == from) continue;
                int[] moved = new int[this.n];
                for (int k = 0, w = 0; k < this.n; k++) {
                    if (k == from) continue;
                    if (w == to) w++;
                    moved[w++] = order[k];
                }
                moved[to] = order[from];
                if (edgesOfOrder.get(key(moved)) < edges) return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------------------------------
    // Tetrad
    // ------------------------------------------------------------------------------------------

    private Graph toGraph(int code, int[] order) {
        Node[] nodes = new Node[this.n];
        List<Node> listed = new ArrayList<>();
        for (int v : order) {
            nodes[v] = new GraphNode("V" + v);
            listed.add(nodes[v]);
        }
        Graph graph = new EdgeListGraph(listed);
        for (int p = 0; p < this.numPairs; p++) {
            Node a = nodes[this.pairI[p]], b = nodes[this.pairJ[p]];
            switch (code >> 2 * p & 3) {
                case FORWARD -> graph.addDirectedEdge(a, b);
                case BACKWARD -> graph.addDirectedEdge(b, a);
                case BOTH -> graph.addBidirectedEdge(a, b);
                default -> {
                }
            }
        }
        return graph;
    }

    private int[] identity() {
        int[] order = new int[this.n];
        for (int v = 0; v < this.n; v++) order[v] = v;
        return order;
    }

    private int toCode(Graph graph) {
        int code = 0;
        for (Edge edge : graph.getEdges()) {
            int a = Integer.parseInt(edge.getNode1().getName().substring(1));
            int b = Integer.parseInt(edge.getNode2().getName().substring(1));
            boolean headA = edge.getEndpoint1() == Endpoint.ARROW, headB = edge.getEndpoint2() == Endpoint.ARROW;
            boolean tailA = edge.getEndpoint1() == Endpoint.TAIL, tailB = edge.getEndpoint2() == Endpoint.TAIL;
            int mark;
            if (headA && headB) mark = BOTH;
            else if (tailA && headB) mark = a < b ? FORWARD : BACKWARD;
            else if (headA && tailB) mark = b < a ? FORWARD : BACKWARD;
            else throw new IllegalStateException("Not a directed or bidirected edge: " + edge);
            code |= mark << 2 * this.pairOf[a][b];
        }
        return code;
    }

    private void checkSeparationAgainstTetrad(int code) throws InterruptedException {
        Graph graph = toGraph(code, identity());
        MsepTest test = new MsepTest(graph);
        load(code);
        int checked = 0;
        for (int p = 0; p < this.numPairs; p++) {
            for (int k = 0; k < this.setsPerPair; k++) {
                int z = this.conditioningSet[p][k];
                Set<Node> given = new HashSet<>();
                for (int m = z; m != 0; m &= m - 1) given.add(graph.getNode("V" + Integer.numberOfTrailingZeros(m)));
                boolean tetrad = test.checkIndependence(graph.getNode("V" + this.pairI[p]),
                        graph.getNode("V" + this.pairJ[p]), given).isIndependent();
                if (tetrad == connected(this.pairI[p], this.pairJ[p], z)) {
                    throw new IllegalStateException("Separation disagrees with Tetrad's MsepTest on "
                                                    + codeToString(code) + ", pair " + this.pairI[p] + ", "
                                                    + this.pairJ[p] + ", given " + given);
                }
                checked++;
            }
        }
        if (code == this.truthCode) {
            System.out.println("Separation in the truth agrees with Tetrad's MsepTest on all " + checked
                               + " statements; " + this.independentStatements.length + " are independencies.");
        }
    }

    /**
     * A second opinion on each dead end from Tetrad's own classes: the representative is a legal MAG, it is an
     * I-map of the truth, its separations agree with MsepTest, and the descent started on it makes no move.
     */
    private void recheckDeadEndsWithTetrad(List<Integer> deadEnds) throws InterruptedException {
        if (deadEnds.isEmpty()) return;
        Graph truth = toGraph(this.truthCode, identity());
        int checked = 0, agree = 0;
        for (int d : deadEnds) {
            if (checked == 50) break;
            int code = this.classes.get(d).representative;
            checkSeparationAgainstTetrad(code);
            Graph graph = toGraph(code, identity());
            BossMagDescent search = new BossMagDescent(truth);
            search.setMaxMarkChanges(100);
            search.setMaxStatesPerPass(1_000_000);
            search.descend(graph);
            boolean same = BossMagDescent.isLegalDirectedMag(graph) && BossMagDescent.isImap(graph, truth)
                           && search.getMoves().isEmpty()
                           && search.getStatesVisited() == this.classes.get(d).size;
            if (same) agree++;
            else System.out.println("  Tetrad disagrees on dead end " + codeToString(code) + ": moves "
                                    + search.getMoves() + ", states " + search.getStatesVisited());
            checked++;
        }
        System.out.println("Rechecked with BossMagDescent (legal MAG, I-map, no move, whole class visited): " + agree
                           + " of " + checked + " agree.");
    }

    // ------------------------------------------------------------------------------------------
    // Printing
    // ------------------------------------------------------------------------------------------

    private String codeToString(int code) {
        StringBuilder out = new StringBuilder();
        for (int p = 0; p < this.numPairs; p++) {
            int i = this.pairI[p], j = this.pairJ[p];
            switch (code >> 2 * p & 3) {
                case FORWARD -> out.append(i).append("->").append(j).append(' ');
                case BACKWARD -> out.append(j).append("->").append(i).append(' ');
                case BOTH -> out.append(i).append("<->").append(j).append(' ');
                default -> {
                }
            }
        }
        return out.toString().trim();
    }

    private String pairsToString(int pairs) {
        StringBuilder out = new StringBuilder();
        for (int p = 0; p < this.numPairs; p++) {
            if ((pairs >> p & 1) != 0) out.append(this.pairI[p]).append('-').append(this.pairJ[p]).append(' ');
        }
        return out.toString().trim();
    }

    // ------------------------------------------------------------------------------------------
    // Small types
    // ------------------------------------------------------------------------------------------

    private record Model(long a, long b, long c, long d) {
        static Model of(boolean[] independent) {
            long[] words = new long[4];
            for (int s = 0; s < independent.length; s++) if (independent[s]) words[s >> 6] |= 1L << (s & 63);
            return new Model(words[0], words[1], words[2], words[3]);
        }
    }

    private static final class ClassInfo {
        final int skeleton;
        final int edges;
        final int representative;
        final Set<Integer> targets = new HashSet<>();
        int size;
        boolean deadEnd;
        boolean canStall;

        ClassInfo(int skeleton, int representative) {
            this.skeleton = skeleton;
            this.edges = Integer.bitCount(skeleton);
            this.representative = representative;
        }
    }

    private static final class LongList {
        private long[] values = new long[1024];
        private int size;

        void add(long value) {
            if (this.size == this.values.length) this.values = Arrays.copyOf(this.values, this.size * 2);
            this.values[this.size++] = value;
        }

        long[] toArray() {
            return Arrays.copyOf(this.values, this.size);
        }
    }
}
