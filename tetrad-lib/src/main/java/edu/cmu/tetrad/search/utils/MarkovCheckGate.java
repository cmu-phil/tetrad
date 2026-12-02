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

package edu.cmu.tetrad.search.utils;

import edu.cmu.tetrad.data.GeneralAndersonDarlingTest;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.IndependenceFact;
import edu.cmu.tetrad.search.ConditioningSetType;
import edu.cmu.tetrad.search.MarkovCheck;
import edu.cmu.tetrad.search.test.IndependenceResult;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.search.test.MsepTest;
import edu.cmu.tetrad.util.TetradLogger;
import edu.cmu.tetrad.util.UniformityTest;
import org.apache.commons.math3.distribution.BinomialDistribution;
import org.apache.commons.math3.distribution.UniformRealDistribution;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A per-commit gate that judges a candidate graph the way the Markov checker ({@link MarkovCheck}) would, so that
 * a search that removes edges from a start graph which passes the Markov check does not commit a removal that
 * would make the graph fail it.
 *
 * <p><b>What is computed.</b> For a graph, the gate takes the same independence facts the Markov checker tests on
 * the implied-independence side: {@link MarkovCheck#computeAllImpliedFacts(Graph, ConditioningSetType)} for the
 * conditioning set type (the ordered local Markov property by default, the checker's own default), kept only if
 * m-separated in the graph as given, which is the checker's filter. It tests each with the search's independence
 * test, remembering every result so that a fact is tested once per run, and summarizes the p-values with the
 * checker's statistics: the fraction judged dependent, the Anderson-Darling and Kolmogorov-Smirnov p-values
 * against Uniform(0, 1), and a binomial p-value for the number of p-values at or below the test's alpha.</p>
 *
 * <p><b>The rule.</b> For each statistic in use, a candidate is acceptable if its value is at least the threshold
 * ({@link #setThreshold(double)}, default 0.05), or at least the committed graph's value. A candidate is accepted
 * iff every statistic in use finds it acceptable. So if the start graph passes on a statistic, every committed
 * graph passes on it; if the start graph already fails on a statistic, no committed removal makes that statistic
 * worse. A statistic that is undefined for the candidate (too few facts) does not veto.</p>
 *
 * <p>The binomial p-value here is the upper tail only (too many small p-values). The Markov checker reports a
 * two-sided value, which is also small when there are too few; the gate does not veto a removal for making the
 * graph look too Markov.</p>
 *
 * <p>For a test that does not report calibrated p-values (a score used as a test, or an m-separation oracle), the
 * uniformity statistics are undefined, as they are in the Markov checker, and the rule is that the number of
 * facts judged dependent must not rise. Under an m-separation oracle and a Markov start that number stays zero.</p>
 *
 * <p><b>What this does and does not establish.</b> BY CONSTRUCTION: every committed graph satisfies the rule above
 * for the facts and p-values this class computed. NOT ESTABLISHED: that the graph is Markov to the distribution.
 * The statistics are those of a goodness-of-fit check on dependent p-values from the same data the search used;
 * passing them after selecting on them is weaker evidence than passing a check the search never saw. The gate
 * only vetoes removals, so it cannot repair a start graph that fails; {@link #begin(Graph)} logs a warning in
 * that case. A veto keeps an edge, so the gate trades adjacency precision for Markov-check fit.</p>
 *
 * <p><b>Cost.</b> One enumeration of the implied facts per candidate. For the ordered local Markov property that
 * enumeration is exponential in the size of a node's optional Markov blanket, as it is in the Markov checker.</p>
 *
 * <p><b>Which facts.</b> The guarantee is for the conditioning set type the gate is given, and does not carry
 * over to another. The ordered local Markov facts together imply every independence the graph implies. The
 * recursive blocking type gives one or two separating sets for each non-adjacent pair, found by
 * {@code RecursiveBlocking} on the graph as given; that is less than the graph implies, and it costs one
 * blocking search per ordered non-adjacent pair per candidate. MEASURED 2026-12-02 (linear Gaussian, N = 1000,
 * Fisher Z at 0.01, SEM BIC penalty discount 1): on 40 models of 15 measured and 3 latent variables, results
 * gated on recursive blocking failed the checker run with the ordered local Markov type in 7 runs, against 2 for
 * results gated on that type; results gated on the ordered local Markov type failed the checker run with
 * recursive blocking in 5, against 4. The checker's recursive blocking type sets a five-second limit on each
 * blocking search and gives no fact for a pair whose search runs out, so on graphs where a search can take that
 * long the facts, and so the gate, can depend on the machine.</p>
 *
 * <p>Not thread-safe; one instance per search run.</p>
 *
 * @author josephramsey
 * @author Claude
 * @see MarkovCheck
 * @see CorrectnessGates
 */
public final class MarkovCheckGate {

    /**
     * The statistics the gate can judge by.
     */
    public enum Statistic {
        /**
         * The Anderson-Darling p-value of the implied-independence p-values against Uniform(0, 1).
         */
        ANDERSON_DARLING,
        /**
         * The Kolmogorov-Smirnov p-value of the implied-independence p-values against Uniform(0, 1).
         */
        KOLMOGOROV_SMIRNOV,
        /**
         * The upper-tail binomial p-value of the number of p-values at or below the test's alpha.
         */
        BINOMIAL
    }

    /**
     * The Markov-check summary of one graph.
     *
     * @param numFacts          the number of implied independence facts tested.
     * @param numDependent      the number of them the test judged dependent.
     * @param andersonDarlingP  the Anderson-Darling p-value, NaN if undefined.
     * @param kolmogorovSmirnovP the Kolmogorov-Smirnov p-value, NaN if undefined.
     * @param binomialUpperP    the upper-tail binomial p-value, NaN if undefined.
     * @param calibrated        whether the test reports p-values the uniformity statistics can use.
     */
    public record Summary(int numFacts, int numDependent, double andersonDarlingP, double kolmogorovSmirnovP,
                          double binomialUpperP, boolean calibrated) {

        /**
         * Returns the fraction of the implied independence facts judged dependent.
         *
         * @return the fraction, NaN if there are no facts.
         */
        public double fractionDependent() {
            return numFacts == 0 ? Double.NaN : numDependent / (double) numFacts;
        }

        /**
         * Returns the value of the given statistic.
         *
         * @param statistic the statistic.
         * @return its value, NaN if undefined.
         */
        public double value(Statistic statistic) {
            return switch (statistic) {
                case ANDERSON_DARLING -> andersonDarlingP;
                case KOLMOGOROV_SMIRNOV -> kolmogorovSmirnovP;
                case BINOMIAL -> binomialUpperP;
            };
        }

        @Override
        public String toString() {
            return String.format("%d implied independencies, %d judged dependent (fraction %.4f), "
                                 + "Anderson-Darling p = %.4f, Kolmogorov-Smirnov p = %.4f, binomial upper-tail p = %.4f",
                    numFacts, numDependent, fractionDependent(), andersonDarlingP, kolmogorovSmirnovP,
                    binomialUpperP);
        }
    }

    private final IndependenceTest test;
    private final Map<IndependenceFact, IndependenceResult> results = new HashMap<>();
    private ConditioningSetType setType = ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY;
    private EnumSet<Statistic> statistics = EnumSet.allOf(Statistic.class);
    private double threshold = 0.05;
    private boolean verbose = false;
    private Summary start = null;
    private Summary committed = null;
    private Summary pending = null;
    private int candidates = 0, vetoes = 0, testsRun = 0, testFailures = 0;

    /**
     * Constructs the gate for a search using the given independence test.
     *
     * @param test the test the implied independence facts are tested with.
     */
    public MarkovCheckGate(IndependenceTest test) {
        if (test == null) throw new NullPointerException("Test is null");
        this.test = test;
    }

    // ---- configuration ----

    /**
     * Sets the threshold a statistic must reach for a graph to pass on it.
     *
     * @param threshold the threshold, in (0, 1). Default 0.05.
     */
    public void setThreshold(double threshold) {
        if (!(threshold > 0 && threshold < 1)) {
            throw new IllegalArgumentException("The Markov-check gate threshold must be in (0, 1): " + threshold);
        }
        this.threshold = threshold;
    }

    /**
     * Returns the threshold.
     *
     * @return the threshold a statistic must reach for a graph to pass on it.
     */
    public double threshold() {
        return threshold;
    }

    /**
     * Sets which implied independence facts are tested, by the Markov checker's conditioning set type. See the
     * class comment on what the choice does and does not carry over to.
     *
     * @param setType the type. Default the ordered local Markov property, which is the Markov checker's default.
     *                The all-subsets type is refused, since the checker computes it by another route.
     */
    public void setConditioningSetType(ConditioningSetType setType) {
        if (setType == null) throw new NullPointerException("Conditioning set type is null");
        if (setType == ConditioningSetType.GLOBAL_MARKOV) {
            throw new IllegalArgumentException("The Markov-check gate does not support the all-subsets type.");
        }
        this.setType = setType;
    }

    /**
     * Sets which statistics the gate judges by, for a test with calibrated p-values.
     *
     * @param statistics a nonempty set. Default all three.
     */
    public void setStatistics(Set<Statistic> statistics) {
        if (statistics == null || statistics.isEmpty()) {
            throw new IllegalArgumentException("At least one statistic is required.");
        }
        this.statistics = EnumSet.copyOf(statistics);
    }

    /**
     * Sets whether gate decisions are logged.
     *
     * @param verbose whether gate decisions are logged.
     */
    public void setVerbose(boolean verbose) {
        this.verbose = verbose;
    }

    // ---- run protocol ----

    /**
     * Clears all per-run state, the remembered test results included.
     */
    public void reset() {
        results.clear();
        start = committed = pending = null;
        candidates = vetoes = testsRun = testFailures = 0;
    }

    /**
     * Begins a run: summarizes the start graph and takes it as the committed graph.
     *
     * @param startGraph the start graph.
     * @throws InterruptedException if interrupted.
     */
    public void begin(Graph startGraph) throws InterruptedException {
        start = committed = summarize(startGraph);
        pending = null;

        TetradLogger.getInstance().log("Markov-check gate, start graph: " + start + ".");

        if (start.calibrated()) {
            List<String> failing = new ArrayList<>();
            for (Statistic s : statistics) {
                double v = start.value(s);
                if (!Double.isNaN(v) && v < threshold) failing.add(s.toString());
            }
            if (!failing.isEmpty()) {
                TetradLogger.getInstance().warn("Markov-check gate: the start graph already fails the Markov check "
                        + "at threshold " + threshold + " on " + failing + ". The gate only vetoes removals, so it "
                        + "cannot repair this; it will keep these statistics from getting worse. A start graph "
                        + "that leaves out true edges fails in this way, and a smaller penalty discount is the "
                        + "usual remedy.");
            }
        } else if (start.numDependent() > 0) {
            TetradLogger.getInstance().warn("Markov-check gate: the start graph has " + start.numDependent()
                    + " implied independencies judged dependent. The gate only vetoes removals, so it cannot "
                    + "repair this; it will keep the number from rising.");
        }
    }

    /**
     * Whether a candidate graph is acceptable given the committed graph; see the class comment for the rule. On a
     * true return the candidate's summary is held, and {@link #committed(Graph)} adopts it.
     *
     * @param candidate the candidate graph.
     * @param what      a description of the move, for logging.
     * @return true iff the candidate passes.
     * @throws InterruptedException if interrupted.
     */
    public boolean accepts(Graph candidate, String what) throws InterruptedException {
        if (committed == null) {
            throw new IllegalStateException("The Markov-check gate was asked about a candidate before begin().");
        }

        candidates++;
        pending = null;

        Summary trial;

        try {
            trial = summarize(candidate);
        } catch (InterruptedException e) {
            throw e;
        } catch (RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("Interrupted in the Markov-check gate.");
            }
            // No implied facts could be computed for the candidate (for instance, it has no Zhang MAG).
            vetoes++;
            if (verbose) {
                TetradLogger.getInstance().log("\tMarkov-check gate: could not compute the implied "
                        + "independencies for " + what + " (" + e.getMessage() + "); vetoed.");
            }
            return false;
        }

        String reason = null;

        if (trial.numFacts() == 0) {
            // Nothing is asserted, so nothing can be violated.
        } else if (!trial.calibrated()) {
            if (trial.numDependent() > committed.numDependent()) {
                reason = "implied independencies judged dependent would rise from " + committed.numDependent()
                         + " to " + trial.numDependent();
            }
        } else {
            for (Statistic s : statistics) {
                double v = trial.value(s);
                if (Double.isNaN(v) || v >= threshold) continue;
                double was = committed.value(s);
                if (!Double.isNaN(was) && v >= was) continue;
                reason = s + " p would be " + String.format("%.4g", v) + ", below the threshold " + threshold
                         + (Double.isNaN(was) ? "" : " and below the committed " + String.format("%.4g", was));
                break;
            }
        }

        if (reason != null) {
            vetoes++;
            if (verbose) {
                TetradLogger.getInstance().log("\tMarkov-check gate: " + what + " vetoed; " + reason + ".");
            }
            return false;
        }

        pending = trial;
        return true;
    }

    /**
     * Forgets the summary held by the last {@link #accepts(Graph, String)}, for a caller that will not commit the
     * candidate after all.
     */
    public void discardPending() {
        pending = null;
    }

    /**
     * Records a commit.
     *
     * @param committedGraph the committed graph.
     * @throws InterruptedException if interrupted.
     */
    public void committed(Graph committedGraph) throws InterruptedException {
        committed = pending != null ? pending : summarize(committedGraph);
        pending = null;
    }

    /**
     * Returns the summary of the start graph.
     *
     * @return the summary of the start graph, null before {@link #begin(Graph)}.
     */
    public Summary startSummary() {
        return start;
    }

    /**
     * Returns the summary of the committed graph.
     *
     * @return the summary of the committed graph, null before {@link #begin(Graph)}.
     */
    public Summary committedSummary() {
        return committed;
    }

    /**
     * One line describing the gate, for a search's start-of-run log.
     *
     * @return the description.
     */
    public String describe() {
        return "Markov-check gate (" + setType + ") at threshold " + threshold + " on " + statistics;
    }

    /**
     * Logs the end-of-run summary.
     *
     * @param prefix the search's name, for the log lines.
     */
    public void logSummary(String prefix) {
        TetradLogger.getInstance().log(prefix + " Markov-check gate summary (threshold " + threshold
                + "): legal candidates checked = " + candidates + ", vetoed = " + vetoes
                + ", implied independencies tested = " + testsRun
                + (testFailures > 0 ? ", tests that failed and were skipped = " + testFailures : "") + ".");
        if (committed != null) {
            TetradLogger.getInstance().log(prefix + " Markov-check gate, final graph: " + committed + ".");
        }
    }

    /**
     * Computes the Markov-check summary of a graph with this gate's test, facts, and remembered results. Usable on
     * any graph over the test's variables.
     *
     * @param graph the graph.
     * @return its summary.
     * @throws InterruptedException if interrupted.
     */
    public Summary summarize(Graph graph) throws InterruptedException {
        List<IndependenceFact> facts = new ArrayList<>();
        MsepTest msep = new MsepTest(graph);

        Set<IndependenceFact> implied;

        try {
            implied = MarkovCheck.computeAllImpliedFacts(graph, setType);
        } catch (RuntimeException e) {
            // The recursive blocking types report an interruption unchecked. Give it back as what it is, so
            // that a caller holding a trial state restores it and stops.
            if (Thread.currentThread().isInterrupted() || causedByInterrupt(e)) {
                throw new InterruptedException("Interrupted in the Markov-check gate.");
            }
            throw e;
        }

        for (IndependenceFact fact : implied) {
            // The Markov checker tests, on its implied-independence side, the facts m-separated in the graph as
            // given.
            if (msep.isMSeparated(fact.getX(), fact.getY(), fact.getZ())) facts.add(fact);
        }

        // A fixed order, so that a run does not depend on hash order.
        facts.sort(Comparator.comparing(IndependenceFact::toString));

        boolean calibrated = test.isPValueAProbability() && usableAlpha(test.getAlpha());
        List<Double> pValues = new ArrayList<>();
        int dependent = 0;

        for (IndependenceFact fact : facts) {
            IndependenceResult r = result(fact);
            if (r == null) continue;

            // The Markov checker drops a negative value from a test that reports probabilities.
            if (test.isPValueAProbability() && r.getPValue() < 0.0) continue;

            pValues.add(r.getPValue());
            if (!r.isIndependent()) dependent++;
        }

        int n = pValues.size();
        double adP = Double.NaN, ksP = Double.NaN, binP = Double.NaN;

        if (calibrated && n > 0) {
            double alpha = test.getAlpha();
            int k = 0;
            for (double p : pValues) if (p <= alpha) k++;
            binP = 1.0 - new BinomialDistribution(n, alpha).cumulativeProbability(k - 1);

            ksP = UniformityTest.getKsPValue(pValues, 0, 1);

            // As in the Markov checker: the uncorrected A-squared against the fully specified Uniform(0, 1) null.
            // The constructor sorts its argument, so it gets a copy.
            GeneralAndersonDarlingTest ad = new GeneralAndersonDarlingTest(new ArrayList<>(pValues),
                    new UniformRealDistribution(0, 1));
            adP = 1.0 - ad.getProbTail(n, ad.getASquared());
        }

        return new Summary(n, dependent, adP, ksP, binP, calibrated);
    }

    // ---- internals ----

    private IndependenceResult result(IndependenceFact fact) throws InterruptedException {
        if (results.containsKey(fact)) return results.get(fact);

        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("Interrupted in the Markov-check gate.");
        }

        IndependenceResult r;

        try {
            r = test.checkIndependence(fact.getX(), fact.getY(), fact.getZ());
            testsRun++;
        } catch (InterruptedException e) {
            throw e;
        } catch (RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("Interrupted in the Markov-check gate.");
            }
            // As in the Markov checker, a fact whose test fails is skipped rather than counted either way.
            testFailures++;
            r = null;
        }

        results.put(fact, r);
        return r;
    }

    private static boolean causedByInterrupt(Throwable t) {
        int guard = 0;
        for (Throwable cur = t; cur != null && guard++ < 100; cur = cur.getCause()) {
            if (cur instanceof InterruptedException) return true;
            if (cur.getCause() == cur) break;
        }
        return false;
    }

    private static boolean usableAlpha(double alpha) {
        return !Double.isNaN(alpha) && alpha >= 0.0 && alpha <= 1.0;
    }
}
