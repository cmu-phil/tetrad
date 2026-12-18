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


package edu.cmu.tetradapp.app;

import edu.cmu.tetrad.algcomparison.algorithm.AbstractBootstrapAlgorithm;
import edu.cmu.tetrad.algcomparison.algorithm.Algorithm;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.PagSamplingRfci;
import edu.cmu.tetrad.algcomparison.algorithm.oracle.pag.RfciBsc;
import edu.cmu.tetrad.algcomparison.utils.TakesIndependenceWrapper;
import edu.cmu.tetrad.algcomparison.utils.TakesScoreWrapper;
import edu.cmu.tetrad.util.ParamDescription;
import edu.cmu.tetrad.util.ParamDescriptions;
import edu.cmu.tetrad.util.Parameters;
import edu.cmu.tetrad.util.Params;
import edu.cmu.tetradapp.model.GeneralAlgorithmRunner;
import edu.cmu.tetradapp.model.GridSearchModel;
import edu.cmu.tetradapp.model.Simulation;
import edu.cmu.tetradapp.session.SessionNode;
import edu.cmu.tetradapp.util.ParameterFieldSync;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * The parameters of several session boxes taken together, so that a parameter can be given one value in all of them at
 * once. This is the model behind the Parameters for Selected item of the Edit menu; it has no Swing in it, so that it
 * can be tested without a display.
 * <p>
 * Two kinds of box are covered: a Search box in which an algorithm has been chosen, and a Simulation box. Both read
 * their parameters at the time the search or the simulation is run, so a new value takes effect the next time the box
 * is run, and nothing has to be rebuilt. Boxes of other kinds use their parameters when their contents are built; they
 * are listed as passed over, each with the reason.
 * <p>
 * Each parameter that applies in at least one covered box gives one {@link Row}. A row knows the boxes the parameter
 * applies in and its value in each. A new value for a row is set only in those boxes, so that a parameter of a test
 * does not land in a box whose search takes a score.
 * <p>
 * Reading the values changes nothing: a parameter that a box has not been given a value for is shown at its
 * registered default, without that default being written into the box.
 *
 * @author josephramsey
 * @author Claude
 */
public final class SelectedBoxParameters {

    private final List<Box> boxes = new ArrayList<>();
    private final List<Skipped> skipped = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private final Set<String> unregistered = new TreeSet<>();

    private SelectedBoxParameters() {
    }

    /**
     * Gathers the parameters of the given boxes.
     *
     * @param nodes the session nodes of the selected boxes, in the order they should be listed.
     * @return the parameters of those boxes taken together.
     */
    public static SelectedBoxParameters of(List<SessionNode> nodes) {
        SelectedBoxParameters gathered = new SelectedBoxParameters();

        for (SessionNode node : nodes) {
            gathered.add(node);
        }

        gathered.buildRows();
        return gathered;
    }

    /**
     * Returns the boxes that are covered.
     *
     * @return the covered boxes, in the order given.
     */
    public List<Box> getBoxes() {
        return Collections.unmodifiableList(this.boxes);
    }

    /**
     * Returns the selected boxes that are not covered, each with the reason.
     *
     * @return the boxes passed over.
     */
    public List<Skipped> getSkipped() {
        return Collections.unmodifiableList(this.skipped);
    }

    /**
     * Says which selected boxes are not covered and why, one line for each reason, with the names of the boxes it
     * holds for.
     *
     * @return the lines; empty if every selected box is covered.
     */
    public List<String> skippedLines() {
        Map<String, List<String>> namesByReason = new LinkedHashMap<>();

        for (Skipped box : this.skipped) {
            namesByReason.computeIfAbsent(box.reason(), k -> new ArrayList<>()).add(box.name());
        }

        List<String> lines = new ArrayList<>();

        for (Map.Entry<String, List<String>> entry : namesByReason.entrySet()) {
            lines.add("Passed over: " + String.join(", ", entry.getValue()) + ". " + entry.getKey());
        }

        return lines;
    }

    /**
     * Returns one row for each parameter that applies in at least one covered box. Parameters that apply in the most
     * boxes come first; within that, the rows are in the order of their short descriptions.
     *
     * @return the rows.
     */
    public List<Row> getRows() {
        return Collections.unmodifiableList(this.rows);
    }

    /**
     * Returns the names of parameters that a covered box lists but that have no registered description, or a
     * registered default of a kind that cannot be typed in. They are not given rows.
     *
     * @return those names.
     */
    public Set<String> getUnregistered() {
        return Collections.unmodifiableSet(this.unregistered);
    }

    /**
     * Returns the row for the given parameter.
     *
     * @param name the name of the parameter.
     * @return the row, or null if the parameter applies in none of the covered boxes.
     */
    public Row getRow(String name) {
        for (Row row : this.rows) {
            if (row.getName().equals(name)) {
                return row;
            }
        }

        return null;
    }

    /**
     * Sets each of the given parameters to the given value in every covered box the parameter applies in. A box that
     * already has the value is left alone. Parameter fields showing in open editors of those boxes are brought up to
     * date.
     *
     * @param values the new values by parameter name, each of the kind {@link #parse(String, String)} returns.
     * @return what was changed.
     */
    public Outcome apply(Map<String, Object> values) {
        List<Change> changes = new ArrayList<>();
        Set<Box> changedBoxes = new LinkedHashSet<>();

        for (Map.Entry<String, Object> entry : values.entrySet()) {
            Row row = getRow(entry.getKey());
            Object value = entry.getValue();

            if (row == null || value == null) {
                continue;
            }

            List<String> changedIn = new ArrayList<>();

            for (Box box : row.getBoxes()) {
                if (sameValue(box.value(row.getName()), value)) {
                    continue;
                }

                box.set(row.getName(), value);
                changedIn.add(box.getLabel());
                changedBoxes.add(box);
            }

            if (!changedIn.isEmpty()) {
                changes.add(new Change(row.getName(), row.getDescription().getShortDescription(), value, changedIn));
            }
        }

        List<String> outOfDate = new ArrayList<>();

        for (Box box : this.boxes) {
            if (changedBoxes.contains(box) && box.hasResults()) {
                outOfDate.add(box.getLabel());
            }
        }

        return new Outcome(changes, outOfDate);
    }

    /**
     * Turns text typed for a parameter into a value of the parameter's kind, checked against its registered range or
     * list of allowed values.
     *
     * @param name the name of a registered parameter.
     * @param text the text; Yes, No, true or false for a parameter that is on or off.
     * @return the value: a Boolean, Integer, Long, Double or String, as the registered default is.
     * @throws IllegalArgumentException if the text is not a value the parameter can take; the message says what the
     *                                  parameter needs, as the rest of a sentence that begins with its name.
     */
    public static Object parse(String name, String text) {
        ParamDescription description = ParamDescriptions.getInstance().get(name);
        Object defaultValue = description.getDefaultValue();
        String trimmed = text == null ? "" : text.trim();

        if (defaultValue instanceof Boolean) {
            if (trimmed.equalsIgnoreCase("yes") || trimmed.equalsIgnoreCase("true")) {
                return Boolean.TRUE;
            } else if (trimmed.equalsIgnoreCase("no") || trimmed.equalsIgnoreCase("false")) {
                return Boolean.FALSE;
            }

            throw new IllegalArgumentException("needs Yes or No");
        } else if (defaultValue instanceof Integer) {
            int value;

            try {
                value = Integer.parseInt(trimmed);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("needs a whole number" + range(description));
            }

            if (value < description.getLowerBoundInt() || value > description.getUpperBoundInt()) {
                throw new IllegalArgumentException("needs a whole number" + range(description));
            }

            return value;
        } else if (defaultValue instanceof Long) {
            long value;

            try {
                value = Long.parseLong(trimmed);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("needs a whole number" + range(description));
            }

            if (value < description.getLowerBoundLong() || value > description.getUpperBoundLong()) {
                throw new IllegalArgumentException("needs a whole number" + range(description));
            }

            return value;
        } else if (defaultValue instanceof Double) {
            double value;

            try {
                value = Double.parseDouble(trimmed);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("needs a number" + range(description));
            }

            if (Double.isNaN(value) || value < description.getLowerBoundDouble()
                || value > description.getUpperBoundDouble()) {
                throw new IllegalArgumentException("needs a number" + range(description));
            }

            return value;
        } else if (defaultValue instanceof String) {
            List<String> allowed = description.getAllowedValues();

            if (allowed.isEmpty()) {
                return trimmed;
            }

            for (String value : allowed) {
                if (value.equalsIgnoreCase(trimmed)) {
                    return value;
                }
            }

            throw new IllegalArgumentException("needs one of: " + String.join(", ", allowed));
        }

        throw new IllegalArgumentException("cannot be typed in");
    }

    /**
     * Returns the registered range of a parameter in words, for a parameter that is a number: " from 1 to 100", " of
     * 0 or more", " of 1 or less", or nothing where the range has no limits.
     *
     * @param description the description of the parameter.
     * @return the range, with a leading space, or the empty string.
     */
    public static String range(ParamDescription description) {
        Object defaultValue = description.getDefaultValue();
        String lower = null;
        String upper = null;

        if (defaultValue instanceof Integer) {
            lower = description.getLowerBoundInt() == Integer.MIN_VALUE ? null
                    : String.valueOf(description.getLowerBoundInt());
            upper = description.getUpperBoundInt() == Integer.MAX_VALUE ? null
                    : String.valueOf(description.getUpperBoundInt());
        } else if (defaultValue instanceof Long) {
            lower = description.getLowerBoundLong() == Long.MIN_VALUE ? null
                    : String.valueOf(description.getLowerBoundLong());
            upper = description.getUpperBoundLong() == Long.MAX_VALUE ? null
                    : String.valueOf(description.getUpperBoundLong());
        } else if (defaultValue instanceof Double) {
            lower = isLimit(description.getLowerBoundDouble()) ? String.valueOf(description.getLowerBoundDouble())
                    : null;
            upper = isLimit(description.getUpperBoundDouble()) ? String.valueOf(description.getUpperBoundDouble())
                    : null;
        }

        if (lower != null && upper != null) {
            return " from " + lower + " to " + upper;
        } else if (lower != null) {
            return " of " + lower + " or more";
        } else if (upper != null) {
            return " of " + upper + " or less";
        }

        return "";
    }

    private static boolean isLimit(double bound) {
        return !Double.isNaN(bound) && !Double.isInfinite(bound) && Math.abs(bound) < Double.MAX_VALUE;
    }

    /**
     * Returns a value as it is shown: Yes or No for a parameter that is on or off, otherwise the value as text.
     *
     * @param value the value.
     * @return the text.
     */
    public static String text(Object value) {
        if (value instanceof Boolean on) {
            return on ? "Yes" : "No";
        }

        return String.valueOf(value);
    }

    /**
     * True if two values of a parameter are the same. Numbers are compared as numbers, so that a whole number and
     * the same number held as a decimal count as the same.
     */
    static boolean sameValue(Object a, Object b) {
        if (a instanceof Number x && b instanceof Number y) {
            boolean whole = !(x instanceof Double || x instanceof Float || y instanceof Double || y instanceof Float);
            return whole ? x.longValue() == y.longValue() : Double.compare(x.doubleValue(), y.doubleValue()) == 0;
        }

        return Objects.equals(a, b);
    }

    //=============================== gathering ===============================//

    private void add(SessionNode node) {
        String name = node.getDisplayName();
        Object model = node.getModel();

        if (model == null) {
            this.skipped.add(new Skipped(name, "Empty."));
        } else if (model instanceof GeneralAlgorithmRunner runner) {
            Algorithm algorithm = runner.getAlgorithm();

            if (algorithm == null || runner.getParameters() == null) {
                this.skipped.add(new Skipped(name, "No algorithm chosen yet."));
                return;
            }

            List<?> graphs = runner.getGraphs();
            this.boxes.add(new Box(name, name + " (" + algorithmName(algorithm) + ")", runner.getParameters(),
                    node.getParam(model.getClass()), searchParameters(runner), graphs != null && !graphs.isEmpty()));
        } else if (model instanceof Simulation simulation) {
            edu.cmu.tetrad.algcomparison.simulation.Simulation chosen = simulation.getSimulation();

            if (chosen == null || simulation.getParams() == null) {
                this.skipped.add(new Skipped(name, "No simulation chosen yet."));
                return;
            }

            // The parameters the box's own Parameters tab lists.
            this.boxes.add(new Box(name, name + " (simulation)", simulation.getParams(),
                    node.getParam(model.getClass()), new LinkedHashSet<>(chosen.getParameters()),
                    chosen.getNumDataModels() > 0));
        } else if (model instanceof GridSearchModel) {
            this.skipped.add(new Skipped(name, "A grid search gives a parameter several values to compare; set "
                                               + "them in the box itself."));
        } else {
            this.skipped.add(new Skipped(name, "Boxes of this kind use their parameters when their contents are "
                                               + "built; use Edit Parameters on the box itself."));
        }
    }

    /**
     * Returns the parameters that apply to the search in a Search box: the ones the Parameters tab of the box shows,
     * so that nothing can be set here that could not be set there. This follows the choices made in
     * {@code AlgorithmParameterPanel.addToPanel}; a change to what that panel shows should be made here too.
     */
    static Set<String> searchParameters(GeneralAlgorithmRunner runner) {
        Algorithm algorithm = runner.getAlgorithm();
        Set<String> names = new LinkedHashSet<>();

        if (algorithm instanceof RfciBsc) {
            names.addAll(List.of(Params.DEPTH, Params.MAX_DISCRIMINATING_PATH_LENGTH, Params.COMPLETE_RULE_SET_USED,
                    Params.VERBOSE, Params.NUM_RANDOMIZED_SEARCH_MODELS, Params.NUM_BSC_BOOTSTRAP_SAMPLES,
                    Params.THRESHOLD_NO_RANDOM_CONSTRAIN_SEARCH, Params.LOWER_BOUND, Params.UPPER_BOUND,
                    Params.OUTPUT_RBD));
            return names;
        } else if (algorithm instanceof PagSamplingRfci) {
            names.add(Params.NUM_RANDOMIZED_SEARCH_MODELS);
            names.add(Params.VERBOSE);
            names.addAll(PagSamplingRfci.RFCI_PARAMETERS);
            names.addAll(PagSamplingRfci.PROBABILISTIC_TEST_PARAMETERS);
            return names;
        }

        names.addAll(algorithm.getParameters());

        boolean takesScore = algorithm instanceof TakesScoreWrapper;
        boolean takesTest = algorithm instanceof TakesIndependenceWrapper;

        if (takesScore && ((TakesScoreWrapper) algorithm).getScoreWrapper() != null) {
            names.addAll(((TakesScoreWrapper) algorithm).getScoreWrapper().getParameters());
        }

        if (takesTest && ((TakesIndependenceWrapper) algorithm).getIndependenceWrapper() != null) {
            names.addAll(((TakesIndependenceWrapper) algorithm).getIndependenceWrapper().getParameters());
        }

        Collection<?> dataModels = runner.getDataModelList();

        if (dataModels != null && dataModels.size() > 1 && algorithm instanceof AbstractBootstrapAlgorithm
            && (takesScore || takesTest)) {
            names.add(Params.POOL_DATA_SETS);

            if (takesTest) {
                names.add(Params.POOLED_TEST_METHOD);
            }
        }

        if (runner.getSourceGraph() == null && algorithm instanceof AbstractBootstrapAlgorithm) {
            names.addAll(Params.getBootstrappingParameters(algorithm));
        }

        return names;
    }

    private static String algorithmName(Algorithm algorithm) {
        edu.cmu.tetrad.annotation.Algorithm annotation
                = algorithm.getClass().getAnnotation(edu.cmu.tetrad.annotation.Algorithm.class);
        return annotation == null ? algorithm.getClass().getSimpleName() : annotation.name();
    }

    private void buildRows() {
        Set<String> registered = ParamDescriptions.getInstance().getNames();
        Map<String, List<Box>> boxesByName = new LinkedHashMap<>();

        for (Box box : this.boxes) {
            for (String name : box.applicable) {
                boxesByName.computeIfAbsent(name, k -> new ArrayList<>()).add(box);
            }
        }

        for (Map.Entry<String, List<Box>> entry : boxesByName.entrySet()) {
            String name = entry.getKey();

            // ParamDescriptions.get makes up a description for a name it does not know, so ask for the names.
            if (!registered.contains(name)) {
                this.unregistered.add(name);
                continue;
            }

            ParamDescription description = ParamDescriptions.getInstance().get(name);
            Object defaultValue = description.getDefaultValue();

            if (!(defaultValue instanceof Boolean || defaultValue instanceof Integer || defaultValue instanceof Long
                  || defaultValue instanceof Double || defaultValue instanceof String)) {
                this.unregistered.add(name);
                continue;
            }

            this.rows.add(new Row(name, description, entry.getValue()));
        }

        this.rows.sort(Comparator.comparingInt((Row row) -> -row.getBoxes().size())
                .thenComparing(row -> row.getDescription().getShortDescription(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Row::getName));
    }

    //=============================== the parts ===============================//

    /**
     * A selected box that is covered.
     */
    public static final class Box {
        private final String name;
        private final String label;
        private final Parameters parameters;
        private final Parameters nodeParameters;
        private final Set<String> applicable;
        private final boolean hasResults;

        private Box(String name, String label, Parameters parameters, Parameters nodeParameters,
                    Set<String> applicable, boolean hasResults) {
            this.name = name;
            this.label = label;
            this.parameters = parameters;
            this.nodeParameters = nodeParameters;
            this.applicable = applicable;
            this.hasResults = hasResults;
        }

        /**
         * Returns the name of the box.
         *
         * @return the name.
         */
        public String getName() {
            return this.name;
        }

        /**
         * Returns the name of the box with what is in it: the algorithm of a search box, or that it is a simulation.
         *
         * @return the label.
         */
        public String getLabel() {
            return this.label;
        }

        /**
         * True if the box holds results: the graphs of a search that has been run, or simulated data.
         *
         * @return true if so.
         */
        public boolean hasResults() {
            return this.hasResults;
        }

        /**
         * True if the given parameter applies in this box.
         *
         * @param name the name of the parameter.
         * @return true if so.
         */
        public boolean appliesHere(String name) {
            return this.applicable.contains(name);
        }

        /**
         * Returns the value the box has for a parameter, or the registered default if it has been given none. Nothing
         * is written into the box.
         *
         * @param name the name of a registered parameter.
         * @return the value.
         */
        public Object value(String name) {
            if (this.parameters.getNumValues(name) > 0) {
                Object value = this.parameters.getValues(name)[0];

                if (value != null) {
                    return value;
                }
            }

            return ParamDescriptions.getInstance().get(name).getDefaultValue();
        }

        private void set(String name, Object value) {
            this.parameters.set(name, value);

            // The box starts a rebuilt model from its own copy, which is nearly always the same object.
            if (this.nodeParameters != null && this.nodeParameters != this.parameters) {
                this.nodeParameters.set(name, value);
            }

            ParameterFieldSync.valueChanged(this.parameters, name, null);
        }
    }

    /**
     * A selected box that is not covered.
     *
     * @param name   the name of the box.
     * @param reason why it is not covered, as a sentence that reads the same for one such box or several.
     */
    public record Skipped(String name, String reason) {
    }

    /**
     * One parameter, with the boxes it applies in and its value in each.
     */
    public static final class Row {
        private final String name;
        private final ParamDescription description;
        private final List<Box> boxes;

        private Row(String name, ParamDescription description, List<Box> boxes) {
            this.name = name;
            this.description = description;
            this.boxes = Collections.unmodifiableList(boxes);
        }

        /**
         * Returns the name of the parameter.
         *
         * @return the name.
         */
        public String getName() {
            return this.name;
        }

        /**
         * Returns the registered description of the parameter.
         *
         * @return the description.
         */
        public ParamDescription getDescription() {
            return this.description;
        }

        /**
         * Returns the covered boxes the parameter applies in.
         *
         * @return the boxes.
         */
        public List<Box> getBoxes() {
            return this.boxes;
        }

        /**
         * True if the parameter has the same value in every box it applies in.
         *
         * @return true if so.
         */
        public boolean isAgreed() {
            return distinctValues().size() == 1;
        }

        /**
         * Returns the different values the parameter has across its boxes, in the order the boxes are listed. There
         * is one value if the boxes agree.
         *
         * @return the values.
         */
        public List<Object> distinctValues() {
            List<Object> values = new ArrayList<>();

            for (Box box : this.boxes) {
                Object value = box.value(this.name);
                boolean seen = false;

                for (Object earlier : values) {
                    if (sameValue(earlier, value)) {
                        seen = true;
                        break;
                    }
                }

                if (!seen) {
                    values.add(value);
                }
            }

            return values;
        }

        /**
         * Returns the present value as shown in the table: the value, if the boxes agree, and otherwise the different
         * values, separated by commas.
         *
         * @return the text.
         */
        public String currentText() {
            List<String> texts = new ArrayList<>();

            for (Object value : distinctValues()) {
                texts.add(text(value));
            }

            return String.join(", ", texts);
        }

        /**
         * Returns the value in each box, one box to a line.
         *
         * @return the text.
         */
        public String valuesByBox() {
            StringBuilder text = new StringBuilder();

            for (Box box : this.boxes) {
                if (!text.isEmpty()) {
                    text.append('\n');
                }

                text.append(box.getLabel()).append(": ").append(text(box.value(this.name)));
            }

            return text.toString();
        }
    }

    /**
     * A parameter given a new value.
     *
     * @param name             the name of the parameter.
     * @param shortDescription the short description of the parameter.
     * @param value            the new value.
     * @param boxes            the labels of the boxes whose value was changed.
     */
    public record Change(String name, String shortDescription, Object value, List<String> boxes) {
    }

    /**
     * What setting the values changed.
     *
     * @param changes   the parameters whose value changed in at least one box.
     * @param outOfDate the labels of the boxes that were changed and hold results made with the old values.
     */
    public record Outcome(List<Change> changes, List<String> outOfDate) {

        /**
         * Says what was changed, and which boxes need to be run again, in words for the user.
         *
         * @return the message.
         */
        public String message() {
            if (this.changes.isEmpty()) {
                return "Nothing was changed. The boxes already had the values given.";
            }

            StringBuilder message = new StringBuilder("Set:\n");

            for (Change change : this.changes) {
                message.append("\n  ").append(change.shortDescription()).append(" (").append(change.name())
                        .append(") = ").append(text(change.value())).append("\n      in ")
                        .append(String.join(", ", change.boxes())).append('\n');
            }

            if (!this.outOfDate.isEmpty()) {
                message.append("\nThese boxes still hold results made with the old values. Run each of them again "
                               + "to bring it up to date:\n\n  ")
                        .append(String.join("\n  ", this.outOfDate)).append('\n');
            }

            return message.toString();
        }
    }
}
