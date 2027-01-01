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

package edu.cmu.tetrad.data;

import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.util.NaturalSort;
import edu.cmu.tetrad.util.TetradSerializable;

import java.io.CharArrayWriter;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.Serial;
import java.rmi.MarshalledObject;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Stores information about required and forbidden edges and common causes for use in algorithm. This information can be
 * set edge by edge or else globally via temporal tiers. When setting temporal tiers, all edges from later tiers to
 * earlier tiers are forbidden.
 * <p>
 * For this class, all variable names are referenced by name only. This is because the same Knowledge object is intended
 * to plug into different graphs with MyNodes that possibly have the same names. Thus, if the Knowledge object forbids
 * the edge X --&gt; Y, then it forbids any edge which connects a MyNode named "X" to a MyNode named "Y", even if the
 * underlying MyNodes themselves named "X" and "Y", respectively, are not the same.
 * <p>
 * In place of variable names, wildcard expressions containing the wildcard '*' may be substituted. These will be
 * matched to as many myNodes as possible. The '*' wildcard matches any string of consecutive characters up until the
 * following character is encountered. Thus, "X*a" will match "X123a" and "X45a".
 *
 * @author josephramsey
 * @author Kevin V. Bui (kvb2@pitt.edu)
 * @version $Id: $Id
 */
public final class Knowledge implements TetradSerializable {

    @Serial
    private static final long serialVersionUID = 23L;

    /**
     * The comma delimiter.
     */
    private static final Pattern COMMA_DELIM = Pattern.compile(",");

    /**
     * The variable names.
     */
    private final Set<String> variables;

    /**
     * This needs to be a list for backward compatibility. Need to check when adding a new spec whether it's already in
     * the list.
     */
    private final List<OrderedPair<Set<String>>> forbiddenRulesSpecs;

    /**
     * This needs to be a list for backward compatibility. Need to check when adding a new spec whether it's already in
     * the list.
     */
    private final List<OrderedPair<Set<String>>> requiredRulesSpecs;

    /**
     * The tier specs.
     */
    private final List<Set<String>> tierSpecs;

    /**
     * The knowledge groups. These are enforced directly, as groups, by {@link #isForbidden} and
     * {@link #isRequired} (through {@link #isForbiddenByGroups} and {@link #isRequiredByGroups});
     * they are not compiled into {@link #forbiddenRulesSpecs} or {@link #requiredRulesSpecs}.
     * (Formerly they were mirrored into those lists, which made removing a group delete any
     * identical explicitly set rule; {@link #readObject} migrates old serialized objects.)
     */
    private final List<KnowledgeGroup> knowledgeGroups;

    /**
     * The resolved extents of the knowledge groups: for each group, the pair of variable sets its
     * from- and to-specs matched when the group was added or last set. Wildcards are resolved
     * against the variables known at that time.
     */
    private final Map<KnowledgeGroup, OrderedPair<Set<String>>> knowledgeGroupRules;

    /**
     * Additional, named tier structures, independent of the main tiers and of one another; see
     * {@link KnowledgeTierStructure}. May be null in objects serialized before this field existed;
     * always accessed through {@link #tierStructures()}.
     */
    private List<KnowledgeTierStructure> tierStructures;

    /**
     * The default to knowledge layout.
     */
    private boolean defaultToKnowledgeLayout;
    /**
     * Represents an ancillary dataset associated with this knowledge object, which can be used, e.g.,
     * for testing purposes. Can be null.
     */
    private edu.cmu.tetrad.data.DataSet testingData = null;
    /**
     * True if the tiers are to be read as the tiered background knowledge of Andrews, Spirtes and Cooper (2020);
     * see {@link #asTieredBackgroundKnowledge(Collection)}. False in objects serialized before this field existed.
     */
    private boolean tieredBackgroundKnowledge;

    /**
     * <p>Constructor for Knowledge.</p>
     */
    public Knowledge() {
        this.variables = new HashSet<>();
        this.forbiddenRulesSpecs = new ArrayList<>();
        this.requiredRulesSpecs = new ArrayList<>();
        this.tierSpecs = new ArrayList<>();
        this.knowledgeGroups = new LinkedList<>();
        this.knowledgeGroupRules = new HashMap<>();
        this.tierStructures = new ArrayList<>();
    }

    /**
     * <p>Constructor for Knowledge.</p>
     *
     * @param nodes a {@link java.util.Collection} object
     */
    public Knowledge(Collection<String> nodes) {
        this();

        nodes.forEach(node -> {
            if (checkVarName(node)) {
                this.variables.add(node);
            } else {
                throw new IllegalArgumentException(String.format("Bad variable node %s.", node));
            }
        });
    }

    /**
     * <p>Constructor for Knowledge.</p>
     *
     * @param knowledge a {@link edu.cmu.tetrad.data.Knowledge} object
     */
    public Knowledge(Knowledge knowledge) {
        if (knowledge == null) {
            throw new IllegalArgumentException("Knowledge is null.");
        }

        try {
            Knowledge copy = new MarshalledObject<>(knowledge).get();

            this.defaultToKnowledgeLayout = copy.defaultToKnowledgeLayout;
            this.variables = copy.variables;
            this.forbiddenRulesSpecs = copy.forbiddenRulesSpecs;
            this.requiredRulesSpecs = copy.requiredRulesSpecs;
            this.tierSpecs = copy.tierSpecs;
            this.knowledgeGroups = copy.knowledgeGroups;
            this.knowledgeGroupRules = copy.knowledgeGroupRules;
            this.tierStructures = copy.tierStructures();
            this.tieredBackgroundKnowledge = copy.tieredBackgroundKnowledge;
        } catch (IOException | ClassNotFoundException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Generates a simple exemplar of this class to test serialization.
     *
     * @return a {@link edu.cmu.tetrad.data.Knowledge} object
     */
    public static Knowledge serializableInstance() {
        return new Knowledge();
    }

    /**
     * The additional tier structures, never null. Objects serialized before the field existed
     * deserialize with it null; this lazily supplies the empty list.
     */
    private List<KnowledgeTierStructure> tierStructures() {
        if (this.tierStructures == null) {
            this.tierStructures = new ArrayList<>();
        }

        return this.tierStructures;
    }

    /**
     * Migrates serialized objects from before knowledge groups were enforced directly: the pairwise
     * rules that mirrored each group are removed from the forbidden and required rule lists, so
     * that the groups (still present, and now consulted directly) are not double-counted and
     * editing or removing a group behaves as it does for newly built objects. This matches the old
     * {@code removeKnowledgeGroup}, which removed the mirrored rule on removal. Also ensures every
     * group has a cached extent.
     *
     * @param in the stream to read from.
     * @throws IOException            if the stream cannot be read.
     * @throws ClassNotFoundException if a class in the stream cannot be found.
     */
    @Serial
    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        in.defaultReadObject();

        if (this.knowledgeGroups != null && this.knowledgeGroupRules != null) {

            // The old code added each distinct rule to the lists once, however many groups shared
            // it, so each distinct rule is removed once; removing it per group could delete an
            // identical explicitly set rule as well.
            Set<OrderedPair<Set<String>>> removed = new HashSet<>();

            for (KnowledgeGroup group : this.knowledgeGroups) {
                OrderedPair<Set<String>> rule = this.knowledgeGroupRules.get(group);

                if (rule == null) {
                    this.knowledgeGroupRules.put(group, getGroupRule(group));
                    continue;
                }

                if (!removed.add(rule)) {
                    continue;
                }

                if (this.forbiddenRulesSpecs != null) {
                    this.forbiddenRulesSpecs.remove(rule);
                }

                if (this.requiredRulesSpecs != null) {
                    this.requiredRulesSpecs.remove(rule);
                }
            }
        }
    }

    // Checking this spec can cause the drag and drop feature to fail.
    private boolean checkVarName(String name) {
        return true;
//        return Knowledge.VARNAME_PATTERN.matcher(name).matches();
    }

    // Checking this spec can cause the drag and drop feature to fail.
    private String checkSpec(String spec) {
//        Matcher matcher = Knowledge.SPEC_PATTERN.matcher(spec);
//        if (!matcher.matches()) {
//            throw new IllegalArgumentException(spec + ": Cpdag names can consist of alphabetic "
//                    + "characters plus :, _, -, and .. A wildcard '*' may be included to match a "
//                    + "string of such characters.");
//        }

        return spec;//.replace(".", "\\.");
    }

    private Set<String> getExtent(String spec) {
        Set<String> vars = new HashSet<>();

        if (spec.contains("*")) {
            split(spec).stream()
                    .map(Knowledge::wildcardToRegex)
                    .forEach(e -> {
                        Pattern cpdag = Pattern.compile(e);
                        this.variables.stream()
                                .filter(var -> cpdag.matcher(var).matches())
                                .collect(Collectors.toCollection(() -> vars));
                    });
        } else {
            if (this.variables.contains(spec)) {
                vars.add(spec);
            }
        }

        return vars;
    }

    /**
     * Translates a wildcard expression into a regular expression in which '*' matches any string
     * of characters and every other character, including regex metacharacters such as '.' and
     * '(', is matched literally. This keeps variable names containing such characters from being
     * misread as regex syntax, which formerly caused wildcard specs either to match the wrong
     * variables (a spec like "X.*" also matching "Xa1") or to throw a PatternSyntaxException
     * outright (a spec like "V(*"). This matches the semantics of the knowledge editor's own
     * wildcard matching.
     */
    private static String wildcardToRegex(String glob) {
        StringBuilder sb = new StringBuilder();
        int start = 0;
        int star;
        while ((star = glob.indexOf('*', start)) >= 0) {
            if (star > start) {
                sb.append(Pattern.quote(glob.substring(start, star)));
            }
            sb.append(".*");
            start = star + 1;
        }
        if (start < glob.length()) {
            sb.append(Pattern.quote(glob.substring(start)));
        }
        return sb.toString();
    }

    private Set<String> split(String spec) {
        return Arrays.stream(Knowledge.COMMA_DELIM.split(spec))
                .map(String::trim)
                .filter(e -> !e.isEmpty())
                .collect(Collectors.toSet());
    }

    private void ensureTiers(int tier) {
        for (int i = this.tierSpecs.size(); i <= tier; i++) {
            this.tierSpecs.add(new HashSet<>());
        }
    }

    private OrderedPair<Set<String>> getGroupRule(KnowledgeGroup group) {
        Set<String> fromExtent = new HashSet<>();
        group.getFromVariables()
                .forEach(e -> fromExtent.addAll(getExtent(e)));

        Set<String> toExtent = new HashSet<>();
        group.getToVariables()
                .forEach(e -> toExtent.addAll(getExtent(e)));

        return new OrderedPair<>(fromExtent, toExtent);
    }

    private List<OrderedPair<Set<String>>> forbiddenTierRules() {
        List<OrderedPair<Set<String>>> rules = new ArrayList<>();

        for (int i = 0; i < this.tierSpecs.size(); i++) {
            if (isTierForbiddenWithin(i)) {
                rules.add(new OrderedPair<>(this.tierSpecs.get(i), this.tierSpecs.get(i)));
            }
        }

        for (int i = 0; i < this.tierSpecs.size(); i++) {
            if (isOnlyCanCauseNextTier(i)) {
                for (int j = i + 2; j < this.tierSpecs.size(); j++) {
                    rules.add(new OrderedPair<>(this.tierSpecs.get(i), this.tierSpecs.get(j)));
                }
            }
        }

        for (int i = 0; i < this.tierSpecs.size(); i++) {
            for (int j = i + 1; j < this.tierSpecs.size(); j++) {
                rules.add(new OrderedPair<>(this.tierSpecs.get(j), this.tierSpecs.get(i)));
            }
        }

        return rules;
    }

    /**
     * Adds the given variable or wildcard cpdag to the given tier. The tier is a non-negative integer.
     *
     * @param tier a int
     * @param spec a {@link java.lang.String} object
     */
    public void addToTier(int tier, String spec) {
        if (tier < 0) {
            throw new IllegalArgumentException();
        }

        if (spec == null) {
            throw new NullPointerException();
        }

        addVariable(spec);
        spec = checkSpec(spec);
        ensureTiers(tier);

        Set<String> extent = getExtent(spec);

        for (Set<String> tierSpec : tierSpecs) {
            for (String var : extent) {
                tierSpec.remove(var);
            }
        }

        for (String var : extent) {
            tierSpecs.get(tier).add(var);
        }
    }

    /**
     * Puts a variable into tier i if its name is xxx:ti for some xxx and some i.
     *
     * @param varNames a {@link java.util.List} object
     */
    public void addToTiersByVarNames(List<String> varNames) {
        if (!this.variables.containsAll(varNames)) {
            varNames.forEach(e -> {
                if (checkVarName(e)) {
                    this.variables.add(e);
                } else {
                    throw new IllegalArgumentException(String.format("Bad variable node %s.", e));
                }
            });
        }

        varNames.forEach(e -> {
            int index = e.lastIndexOf(":t");
            if (index >= 0) {
                addToTier(Integer.parseInt(e.substring(index + 2)), e);
            }
        });
    }

    /**
     * Adds a knowledge group. The group is enforced directly by {@link #isForbidden} and
     * {@link #isRequired}; nothing is compiled into the pairwise rule lists. Plain (non-wildcard)
     * member names are added as variables, so a group over names the object has not seen is not
     * silently inert.
     *
     * @param group a {@link edu.cmu.tetrad.data.KnowledgeGroup} object
     */
    public void addKnowledgeGroup(KnowledgeGroup group) {
        if (group == null) throw new NullPointerException("Knowledge group is null.");

        addGroupVariables(group);

        this.knowledgeGroups.add(group);
        this.knowledgeGroupRules.put(group, getGroupRule(group));
    }

    /**
     * Adds the plain (non-wildcard) member names of the group as variables, so that resolving the
     * group's extent finds them.
     */
    private void addGroupVariables(KnowledgeGroup group) {
        group.getFromVariables().forEach(e -> {
            if (!e.contains("*")) addVariable(e);
        });
        group.getToVariables().forEach(e -> {
            if (!e.contains("*")) addVariable(e);
        });
    }

    /**
     * <p>addVariable.</p>
     *
     * @param varName a {@link java.lang.String} object
     */
    public void addVariable(String varName) {
        this.variables.add(varName);
    }

    /**
     * Removes explicit knowledge and tier information.
     */
    public void clear() {
        this.variables.clear();
        this.forbiddenRulesSpecs.clear();
        this.requiredRulesSpecs.clear();
        this.tierSpecs.clear();
        this.knowledgeGroups.clear();
        this.knowledgeGroupRules.clear();
        tierStructures().clear();
    }

    /**
     * Iterator over the KnowledgeEdge's representing forbidden edges.
     *
     * @return a {@link java.util.Iterator} object
     */
    public Iterator<KnowledgeEdge> forbiddenEdgesIterator() {
        List<KnowledgeEdge> forbiddenEdges = getListOfForbiddenEdges();
        return forbiddenEdges.iterator();
    }

    /**
     * <p>Getter for the field <code>knowledgeGroups</code>.</p>
     *
     * @return a shallow copy of the list of group rules.
     */
    public List<KnowledgeGroup> getKnowledgeGroups() {
        return new ArrayList<>(this.knowledgeGroups);
    }

    /**
     * Get a list of variables.
     *
     * @return a copy of the list of variable, in alphabetical order.
     */
    public List<String> getVariables() {
        return this.variables.stream()
                .sorted()
                .collect(Collectors.toList());
    }

    /**
     * <p>getVariablesNotInTiers.</p>
     *
     * @return the list of edges not in any tier.
     */
    public List<String> getVariablesNotInTiers() {
        List<String> notInTier = new ArrayList<>(this.variables);

        for (Set<String> tier : this.tierSpecs) {
            notInTier.removeAll(tier);
        }

        return notInTier;
    }

    /**
     * <p>getTier.</p>
     *
     * @param tier the index of the desired tier
     * @return a copy of this tier
     */
    public List<String> getTier(int tier) {
        ensureTiers(tier);

        try {
            List<String> list = new ArrayList<>(tierSpecs.get(tier));
            list.sort(NaturalSort.naturalComparator());
            return list;
        } catch (Exception e) {
            throw new RuntimeException("Expecting tiered knowledge", e);
        }
    }

    /**
     * <p>getNumTiers.</p>
     *
     * @return the number of temporal tiers
     */
    public int getNumTiers() {
        return this.tierSpecs.size();
    }

    /**
     * <p>isDefaultToKnowledgeLayout.</p>
     *
     * @return a boolean
     */
    public boolean isDefaultToKnowledgeLayout() {
        return this.defaultToKnowledgeLayout;
    }

    /**
     * <p>Setter for the field <code>defaultToKnowledgeLayout</code>.</p>
     *
     * @param defaultToKnowledgeLayout a boolean
     */
    public void setDefaultToKnowledgeLayout(boolean defaultToKnowledgeLayout) {
        this.defaultToKnowledgeLayout = defaultToKnowledgeLayout;
    }

    private boolean isForbiddenByRules(String var1, String var2) {
        for (OrderedPair<Set<String>> o : this.forbiddenRulesSpecs) {
            if (o.getFirst().contains(var1) && o.getSecond().contains(var2)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Determines whether the edge var1 --&gt; var2 is forbidden.
     *
     * @param var1 a {@link java.lang.String} object
     * @param var2 a {@link java.lang.String} object
     * @return a boolean
     */
    public boolean isForbidden(String var1, String var2) {
        return isForbiddenByRules(var1, var2) || isForbiddenByGroups(var1, var2)
               || isForbiddenByTiers(var1, var2);
    }

    /**
     * Determines whether the edge var1 --&gt; var2 is forbidden by some forbidden knowledge group.
     *
     * @param var1 a {@link java.lang.String} object
     * @param var2 a {@link java.lang.String} object
     * @return a boolean
     */
    public boolean isForbiddenByGroups(String var1, String var2) {
        for (KnowledgeGroup group : this.knowledgeGroups) {
            if (group.getType() == KnowledgeGroup.FORBIDDEN) {
                OrderedPair<Set<String>> o = this.knowledgeGroupRules.get(group);
                if (o == null) o = getGroupRule(group);
                if (o.getFirst().contains(var1) && o.getSecond().contains(var2)) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * Determines whether the edge var1 --&gt; var2 is forbidden by the temporal tiers.
     *
     * @param var1 a {@link java.lang.String} object
     * @param var2 a {@link java.lang.String} object
     * @return a boolean
     */
    public boolean isForbiddenByTiers(String var1, String var2) {
        for (int i = tierSpecs.size() - 1; i >= 0; i--) {
            for (int j = i - 1; j >= 0; j--) {
                if (tierSpecs.get(i).contains(var1) && tierSpecs.get(j).contains(var2)) {
                    return true;
                }
            }
        }

        for (KnowledgeTierStructure structure : tierStructures()) {
            if (structure.isForbidden(var1, var2)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Determines whether the edge var1 --&gt; var2 is required.
     *
     * @param var1 a {@link java.lang.String} object
     * @param var2 a {@link java.lang.String} object
     * @return a boolean
     */
    public boolean isRequired(String var1, String var2) {
        for (OrderedPair<Set<String>> o : this.requiredRulesSpecs) {
            if (o.getFirst().contains(var1) && o.getSecond().contains(var2)) {
                return true;
            }
        }

        return isRequiredByGroups(var1, var2);
    }

    /**
     * Determines whether the edge var1 --&gt; var2 is required by some required knowledge group.
     *
     * @param var1 a {@link java.lang.String} object
     * @param var2 a {@link java.lang.String} object
     * @return a boolean
     */
    public boolean isRequiredByGroups(String var1, String var2) {
        for (KnowledgeGroup group : this.knowledgeGroups) {
            if (group.getType() == KnowledgeGroup.REQUIRED) {
                OrderedPair<Set<String>> o = this.knowledgeGroupRules.get(group);
                if (o == null) o = getGroupRule(group);
                if (o.getFirst().contains(var1) && o.getSecond().contains(var2)) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * true if there is no background knowledge recorded.
     *
     * @return a boolean
     */
    public boolean isEmpty() {
        return this.forbiddenRulesSpecs.isEmpty()
               && this.requiredRulesSpecs.isEmpty()
               && this.tierSpecs.isEmpty()
               && this.knowledgeGroups.stream().allMatch(g ->
                g.getFromVariables().isEmpty() || g.getToVariables().isEmpty())
               && tierStructures().stream().allMatch(KnowledgeTierStructure::isEmpty);
    }

    /**
     * Checks whether it is the case that any variable is forbidden by any other variable within a given tier.
     *
     * @param tier a int
     * @return a boolean
     */
    public boolean isTierForbiddenWithin(int tier) {
        ensureTiers(tier);

        Set<String> varsInTier = this.tierSpecs.get(tier);
        if (varsInTier.isEmpty()) {
            return false;
        }

        return this.forbiddenRulesSpecs.contains(new OrderedPair<>(varsInTier, varsInTier));
    }

    /**
     * <p>isViolatedBy.</p>
     *
     * @param graph a {@link edu.cmu.tetrad.graph.Graph} object
     * @return a boolean
     */
    public boolean isViolatedBy(Graph graph) {
        if (graph == null) {
            throw new NullPointerException("Sorry, a graph hasn't been provided.");
        }

        for (Edge edge : graph.getEdges()) {
            if (edge.isDirected()) {
                Node from = Edges.getDirectedEdgeTail(edge);
                Node to = Edges.getDirectedEdgeHead(edge);

                if (isForbidden(from.getName(), to.getName())) {
                    return true;
                }
            } else if (Edges.isUndirectedEdge(edge)) {
                // An undirected edge in a CPDAG/PDAG stands for "either orientation in some member
                // of the class." If BOTH orientations are forbidden, no member is legal, so the
                // edge violates the knowledge. (Previously this method filtered to directed edges
                // only, so, e.g., an undirected edge between two variables in a forbidden-within
                // tier passed the check.) If exactly one direction is forbidden the edge is not a
                // violation of the class per se - it is under-oriented - and callers that require
                // knowledge-compiled graphs should check for that case themselves.
                String a = edge.getNode1().getName();
                String b = edge.getNode2().getName();

                if (isForbidden(a, b) && isForbidden(b, a)) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * <p>noEdgeRequired.</p>
     *
     * @param x a {@link java.lang.String} object
     * @param y a {@link java.lang.String} object
     * @return a boolean
     */
    public boolean noEdgeRequired(String x, String y) {
        return !(isRequired(x, y) || isRequired(y, x));
    }

    /**
     * Removes the given variable by name or search string from all tiers.
     *
     * @param spec a {@link java.lang.String} object
     */
    public void removeFromTiers(String spec) {
        if (spec == null) {
            throw new NullPointerException();
        }

        spec = checkSpec(spec);
        Set<String> extent = getExtent(spec);

        for (Set<String> tier : this.tierSpecs) {
            for (String s : extent) {
                tier.remove(s);
            }
        }
    }

    /**
     * Removes the knowledge group at the given index. Explicitly set rules and tiers are
     * untouched, even where they coincide with the group.
     *
     * @param index a int
     */
    public void removeKnowledgeGroup(int index) {
        KnowledgeGroup removed = this.knowledgeGroups.remove(index);
        this.knowledgeGroupRules.remove(removed);
    }

    /**
     * Iterator over the KnowledgeEdge's representing required edges.
     *
     * @return a {@link java.util.Iterator} object
     */
    public Iterator<KnowledgeEdge> requiredEdgesIterator() {
        return getListOfRequiredEdges().iterator();
    }

    /**
     * Marks the edge var1 --&gt; var2 as forbid.
     *
     * @param var1 a {@link java.lang.String} object
     * @param var2 a {@link java.lang.String} object
     */
    public void setForbidden(String var1, String var2) {
        if (isForbidden(var1, var2)) return;

        addVariable(var1);
        addVariable(var2);

        var1 = checkSpec(var1);
        var2 = checkSpec(var2);

        Set<String> f1 = getExtent(var1);
        Set<String> f2 = getExtent(var2);

        OrderedPair<Set<String>> o = new OrderedPair<>(f1, f2);

        if (!forbiddenRulesSpecs.contains(o)) {
            if (!forbiddenRulesSpecs.contains(o)) {
                this.forbiddenRulesSpecs.add(o);
            }
        }
    }

    /**
     * Marks the edge var1 --&gt; var2 as not forbid.
     *
     * @param var1 a {@link java.lang.String} object
     * @param var2 a {@link java.lang.String} object
     */
    public void removeForbidden(String var1, String var2) {
        var1 = checkSpec(var1);
        var2 = checkSpec(var2);

        Set<String> f1 = getExtent(var1);
        Set<String> f2 = getExtent(var2);

        this.forbiddenRulesSpecs.remove(new OrderedPair<>(f1, f2));
    }

    /**
     * Marks the edge var1 --&gt; var2 as required.
     *
     * @param var1 a {@link java.lang.String} object
     * @param var2 a {@link java.lang.String} object
     */
    public void setRequired(String var1, String var2) {
        if (isRequired(var1, var1)) return;

        addVariable(var1);
        addVariable(var2);

        var1 = checkSpec(var1);
        var2 = checkSpec(var2);

        Set<String> f1 = getExtent(var1);
        Set<String> f2 = getExtent(var2);

        f1.forEach(s -> {
            if (checkVarName(s)) {
                this.variables.add(s);
            }
        });
        f2.forEach(s -> {
            if (checkVarName(s)) {
                this.variables.add(s);
            }
        });

        OrderedPair<Set<String>> o = new OrderedPair<>(f1, f2);

        if (!requiredRulesSpecs.contains(o)) {
            this.requiredRulesSpecs.add(o);
        }
    }

    /**
     * Marks the edge var1 --&gt; var2 as not required.
     *
     * @param var1 a {@link java.lang.String} object
     * @param var2 a {@link java.lang.String} object
     */
    public void removeRequired(String var1, String var2) {
        var1 = checkSpec(var1);
        var2 = checkSpec(var2);

        Set<String> f1 = getExtent(var1);
        Set<String> f2 = getExtent(var2);

        this.requiredRulesSpecs.remove(new OrderedPair<>(f1, f2));
    }

    /**
     * Replaces the knowledge group at the given index. Explicitly set rules and tiers are
     * untouched.
     *
     * @param index a int
     * @param group a {@link edu.cmu.tetrad.data.KnowledgeGroup} object
     */
    public void setKnowledgeGroup(int index, KnowledgeGroup group) {
        addGroupVariables(group);

        KnowledgeGroup old = this.knowledgeGroups.set(index, group);

        if (!this.knowledgeGroups.contains(old)) {
            this.knowledgeGroupRules.remove(old);
        }

        this.knowledgeGroupRules.put(group, getGroupRule(group));
    }

    /**
     * Sets the variable in a given tier to the specified list.
     *
     * @param tier a int
     * @param vars a {@link java.util.List} object
     */
    public void setTier(int tier, List<String> vars) {
        ensureTiers(tier);
        Set<String> varsInTier = this.tierSpecs.get(tier);
        if (varsInTier != null) {
            varsInTier.clear();
        }

        vars.forEach(var -> addToTier(tier, var));
    }

    /**
     * Forbids any variable from being parent of any other variable within the given tier, or cancels this forbidding.
     *
     * @param tier      a int
     * @param forbidden a boolean
     */
    public void setTierForbiddenWithin(int tier, boolean forbidden) {
        ensureTiers(tier);
        Set<String> varsInTier = this.tierSpecs.get(tier);

        OrderedPair<Set<String>> o = new OrderedPair<>(varsInTier, varsInTier);

        if (forbidden) {
            if (!forbiddenRulesSpecs.contains(o)) {
                this.forbiddenRulesSpecs.add(o);
            }
        } else {
            this.forbiddenRulesSpecs.remove(o);
        }
    }

    /**
     * <p>getMaxTierForbiddenWithin.</p>
     *
     * @return the largest indes of a tier in which every variable is forbidden by every other variable, or -1 if there
     * is not such tier.
     */
    public int getMaxTierForbiddenWithin() {
        for (int tier = this.tierSpecs.size(); tier >= 0; tier--) {
            if (isTierForbiddenWithin(tier)) {
                return tier;
            }
        }

        return -1;
    }

    /**
     * Makes a shallow copy.
     *
     * @return a {@link edu.cmu.tetrad.data.Knowledge} object
     */
    public Knowledge copy() {
        return new Knowledge(this);
    }

    /**
     * Returns the index of the tier of node if it's in a tier, otherwise -1.
     *
     * @param node a {@link edu.cmu.tetrad.graph.Node} object
     * @return a int
     */
    public int isInWhichTier(Node node) {
        for (int i = 0; i < this.tierSpecs.size(); i++) {
            Set<String> tier = this.tierSpecs.get(i);

            for (String myNode : tier) {
                if (myNode.equals(node.getName())) {
                    return i;
                }
            }
        }

        return -1;
    } // added by DMalinsky for tsFCI on 4/20/16

    /**
     * <p>getListOfRequiredEdges.</p>
     *
     * @return a {@link java.util.List} object
     */
    public List<KnowledgeEdge> getListOfRequiredEdges() {
        Set<KnowledgeEdge> edges = new HashSet<>();

        this.requiredRulesSpecs.forEach(e -> e.getFirst().forEach(e1 -> e.getSecond().forEach(e2 -> {
            if (!e1.equals(e2)) {
                edges.add(new KnowledgeEdge(e1, e2));
            }
        })));

        for (KnowledgeGroup group : this.knowledgeGroups) {
            if (group.getType() != KnowledgeGroup.REQUIRED) continue;
            OrderedPair<Set<String>> rule = this.knowledgeGroupRules.get(group);
            if (rule == null) rule = getGroupRule(group);

            for (String e1 : rule.getFirst()) {
                for (String e2 : rule.getSecond()) {
                    if (!e1.equals(e2)) {
                        edges.add(new KnowledgeEdge(e1, e2));
                    }
                }
            }
        }

        return new ArrayList<>(edges);
    }

    /**
     * <p>getListOfExplicitlyRequiredEdges.</p>
     *
     * @return a {@link java.util.List} object
     */
    public List<KnowledgeEdge> getListOfExplicitlyRequiredEdges() {
        return getListOfRequiredEdges();
    }

    /**
     * <p>getListOfForbiddenEdges.</p>
     *
     * @return a {@link java.util.List} object
     */
    public List<KnowledgeEdge> getListOfForbiddenEdges() {
        Set<KnowledgeEdge> edges = new HashSet<>();

        for (int i = 0; i < tierSpecs.size(); i++) {
            if (isTierForbiddenWithin(i)) {
                Set<String> tier = tierSpecs.get(i);
                for (String x : tier) {
                    for (String y : tier) {
                        if (!x.equals(y)) {
                            edges.add(new KnowledgeEdge(x, y));
                        }
                    }
                }
            }
        }

        for (int i = this.tierSpecs.size() - 1; i >= 0; i--) {

            // Make sure this iterates from i - 1 to 0 or else all directed edges will be
            // forbidden within tiers!
            for (int j = i - 1; j >= 0; j--) {
                Set<String> tieri = this.tierSpecs.get(i);
                Set<String> tierj = this.tierSpecs.get(j);

                for (String x : tieri) {
                    for (String y : tierj) {
                        edges.add(new KnowledgeEdge(x, y));
                    }
                }
            }
        }

        this.forbiddenRulesSpecs.forEach(o -> o.getFirst().forEach(s1 -> o.getSecond().forEach(s2 -> {
            if (!s1.equals(s2)) {
                edges.add(new KnowledgeEdge(s1, s2));
            }
        })));

        for (KnowledgeGroup group : this.knowledgeGroups) {
            if (group.getType() != KnowledgeGroup.FORBIDDEN) continue;
            OrderedPair<Set<String>> rule = this.knowledgeGroupRules.get(group);
            if (rule == null) rule = getGroupRule(group);

            for (String e1 : rule.getFirst()) {
                for (String e2 : rule.getSecond()) {
                    if (!e1.equals(e2)) {
                        edges.add(new KnowledgeEdge(e1, e2));
                    }
                }
            }
        }

        for (KnowledgeTierStructure structure : tierStructures()) {
            Set<String> vars = structure.getVariables();

            for (String x : vars) {
                for (String y : vars) {
                    if (!x.equals(y) && structure.isForbidden(x, y)) {
                        edges.add(new KnowledgeEdge(x, y));
                    }
                }
            }
        }

        return new ArrayList<>(edges);
    }

    /**
     * <p>getListOfExplicitlyForbiddenEdges.</p>
     *
     * @return a {@link java.util.List} object
     */
    public List<KnowledgeEdge> getListOfExplicitlyForbiddenEdges() {

        // Group rules are no longer mirrored into the forbidden rules list, so, unlike before,
        // there are no group rules to subtract here; only the tier-flag rules are.
        Set<OrderedPair<Set<String>>> copy = new HashSet<>(this.forbiddenRulesSpecs);
        forbiddenTierRules().forEach(copy::remove);

        Set<KnowledgeEdge> edges = new HashSet<>();
        for (OrderedPair<Set<String>> e : copy)
            e.getFirst().forEach(e1 -> e.getSecond().forEach(e2 -> edges.add(new KnowledgeEdge(e1, e2))));

        return new ArrayList<>(edges);
    }

    /**
     * <p>isOnlyCanCauseNextTier.</p>
     *
     * @param tier a int
     * @return a boolean
     */
    public boolean isOnlyCanCauseNextTier(int tier) {
        ensureTiers(tier);

        Set<String> varsInTier = this.tierSpecs.get(tier);
        if (varsInTier.isEmpty()) {
            return false;
        }

        if (tier + 2 >= this.tierSpecs.size()) {
            return false;
        }

        // all successive tiers > tier + 2 must be forbidden
        for (int tierN = tier + 2; tierN < this.tierSpecs.size(); tierN++) {
            Set<String> varsInTierN = this.tierSpecs.get(tierN);
            OrderedPair<Set<String>> o = new OrderedPair<>(varsInTier, varsInTierN);

            if (!this.forbiddenRulesSpecs.contains(o)) {
                return false;
            }
        }

        return true;
    }

    /**
     * <p>setOnlyCanCauseNextTier.</p>
     *
     * @param tier           a int
     * @param onlyCausesNext a boolean
     */
    public void setOnlyCanCauseNextTier(int tier, boolean onlyCausesNext) {
        ensureTiers(tier);

        Set<String> varsInTier = this.tierSpecs.get(tier);

        for (int tierN = tier + 2; tierN < this.tierSpecs.size(); tierN++) {
            Set<String> varsInTierN = this.tierSpecs.get(tierN);
            OrderedPair<Set<String>> o = new OrderedPair<>(varsInTier, varsInTierN);

            if (onlyCausesNext) {
                this.forbiddenRulesSpecs.add(o);
            } else {
                this.forbiddenRulesSpecs.remove(o);
            }
        }
    }

    // --- Additional tier structures ---

    /**
     * Returns the additional tier structures, in order, as a shallow copy of the list. The
     * structures themselves are the live objects, and editing one in place edits this knowledge;
     * see {@link KnowledgeTierStructure}.
     *
     * @return a copy of the list of tier structures
     */
    public List<KnowledgeTierStructure> getTierStructures() {
        return new ArrayList<>(tierStructures());
    }

    /**
     * Adds an additional tier structure. Its member variable names are added as variables of this
     * knowledge.
     *
     * @param structure a {@link edu.cmu.tetrad.data.KnowledgeTierStructure} object
     */
    public void addTierStructure(KnowledgeTierStructure structure) {
        if (structure == null) {
            throw new NullPointerException("Tier structure is null.");
        }

        structure.getVariables().forEach(this::addVariable);
        tierStructures().add(structure);
    }

    /**
     * Removes the additional tier structure at the given index.
     *
     * @param index a int
     */
    public void removeTierStructure(int index) {
        tierStructures().remove(index);
    }

    /**
     * Returns the number of additional tier structures.
     *
     * @return the number of tier structures
     */
    public int getNumTierStructures() {
        return tierStructures().size();
    }

    /**
     * Whether the tiers of this knowledge are to be read as the tiered background knowledge of Andrews, Spirtes and
     * Cooper (2020). Set only by {@link #asTieredBackgroundKnowledge(Collection)}.
     *
     * @return True if so.
     */
    public boolean isTieredBackgroundKnowledge() {
        return this.tieredBackgroundKnowledge;
    }

    /**
     * Returns a copy of this knowledge whose tiers a search for a PAG reads as the tiered background knowledge of
     * Andrews, Spirtes and Cooper (2020), "On the Completeness of Causal Discovery in the Presence of Latent
     * Confounding with Tiered Background Knowledge", AISTATS 2020, PMLR 108:4002-4011.
     * <p>
     * The two readings of a tier. Ordinarily Tetrad reads tiers as saying that a variable in a later tier is not a
     * cause of a variable in an earlier tier, and a search for a PAG puts an arrowhead at the later variable of an
     * adjacent pair: A o-&gt; B or A --&gt; B or A &lt;-&gt; B. The paper's definition is stronger: for A in an
     * earlier tier and B in a later tier, either A is an ancestor of B or A and B are not adjacent. Equivalently
     * (Lemma 1 of the paper's supplement) the MAG has no A &lt;-&gt; B and no B --&gt; A. A search then orients
     * every adjacent pair across tiers as A --&gt; B. A --&gt; B does not rule out a latent common cause of A and
     * B in addition; what the stronger reading rules out is a latent common cause that makes an earlier and a
     * later variable adjacent without the earlier causing the later. The paper's examples are an instrument,
     * variables for context and intervention, and time-ordered data in which any latent confounding is within a
     * time; it notes that a latent at one time causing a latent at the next makes the knowledge inapplicable. The
     * paper assumes no selection bias, and its completeness result is for an independence oracle.
     * <p>
     * The paper's procedure, FciTiers, runs FCI once for each tier over that tier and the earlier ones. A search
     * given this knowledge instead applies the reading in one run over all the variables. CHECKED under an oracle:
     * the same PAG as FciTiers on 500 random models, and the PAGs printed in the paper's Figures 3 and 7. ARGUED,
     * not proved, in general.
     * <p>
     * The paper's knowledge is a partition of all the variables into two or more tiers and nothing else, so this
     * method refuses knowledge of any other sort; see {@link #tieredBackgroundKnowledgeProblems(Collection)}. The
     * check is made here, once; changes made to the returned copy afterwards are not checked.
     *
     * @param variables The names of all the variables of the search.
     * @return A copy of this knowledge, marked to be read as tiered background knowledge.
     * @throws IllegalArgumentException If this knowledge is not tiered background knowledge over those variables;
     *                                  the message says why.
     */
    public Knowledge asTieredBackgroundKnowledge(Collection<String> variables) {
        List<String> problems = tieredBackgroundKnowledgeProblems(variables);

        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("This knowledge cannot be used as the tiered background knowledge "
                                               + "of Andrews, Spirtes and Cooper (2020), which is a division of "
                                               + "all the variables into two or more tiers and nothing else: "
                                               + String.join(" ", problems)
                                               + " Change the knowledge, or turn the option off.");
        }

        Knowledge copy = copy();
        copy.tieredBackgroundKnowledge = true;
        return copy;
    }

    /**
     * As {@link #asTieredBackgroundKnowledge(Collection)}, for the variables of a data model. A search given an
     * independence oracle has no data model; then the variables are those this knowledge itself lists.
     *
     * @param dataModel The data model of the search, or null if it has none.
     * @return A copy of this knowledge, marked to be read as tiered background knowledge.
     * @throws IllegalArgumentException If this knowledge is not tiered background knowledge over those variables.
     */
    public Knowledge asTieredBackgroundKnowledgeFor(DataModel dataModel) {
        return asTieredBackgroundKnowledge(dataModel == null ? this.variables : dataModel.getVariableNames());
    }

    /**
     * The reasons this knowledge is not tiered background knowledge in the sense of Andrews, Spirtes and Cooper
     * (2020) over the given variables: fewer than two tiers with a variable in them, a variable in no tier, or
     * anything besides the tiers (a forbidden or required edge, a forbidden or required group, a tier marked
     * "forbidden within" or "can cause only next tier", or an additional tier structure).
     *
     * @param variables The names of all the variables of the search.
     * @return The reasons, one sentence each; empty if there are none.
     */
    public List<String> tieredBackgroundKnowledgeProblems(Collection<String> variables) {
        List<String> problems = new ArrayList<>();
        Set<String> tiered = new HashSet<>();
        int nonempty = 0;

        for (Set<String> tier : this.tierSpecs) {
            if (!tier.isEmpty()) nonempty++;
            tiered.addAll(tier);
        }

        if (nonempty < 2) {
            problems.add("There must be at least two tiers with variables in them; there " + (nonempty == 1
                    ? "is 1." : "are " + nonempty + "."));
        }

        List<String> untiered = new ArrayList<>();
        for (String variable : variables) if (!tiered.contains(variable)) untiered.add(variable);

        if (!untiered.isEmpty()) {
            untiered.sort(NaturalSort.naturalComparator());
            int shown = Math.min(untiered.size(), 10);
            problems.add(untiered.size() + (untiered.size() == 1 ? " variable is" : " variables are")
                         + " in no tier (" + String.join(", ", untiered.subList(0, shown))
                         + (untiered.size() > shown ? ", ..." : "") + ").");
        }

        for (int i = 0; i < this.tierSpecs.size(); i++) {
            if (isTierForbiddenWithin(i)) {
                problems.add("Tier " + (i + 1) + " is marked forbidden within.");
            }

            if (isOnlyCanCauseNextTier(i)) {
                problems.add("Tier " + (i + 1) + " is marked as able to cause only the next tier.");
            }
        }

        int forbidden = getListOfExplicitlyForbiddenEdges().size();
        if (forbidden > 0) {
            problems.add("There " + (forbidden == 1 ? "is 1 forbidden edge" : "are " + forbidden
                                                                             + " forbidden edges") + " besides the tiers.");
        }

        int required = getListOfRequiredEdges().size();
        if (required > 0) {
            problems.add("There " + (required == 1 ? "is 1 required edge." : "are " + required + " required edges."));
        }

        if (this.knowledgeGroups.stream().anyMatch(g -> !g.getFromVariables().isEmpty()
                                                        && !g.getToVariables().isEmpty())) {
            problems.add("There are forbidden or required groups.");
        }

        if (tierStructures().stream().anyMatch(t -> !t.isEmpty())) {
            problems.add("There are additional tier structures.");
        }

        return problems;
    }

    // --- IS helpers ---

    /**
     * Sets the testing data for this instance. Can be null.
     *
     * @param ds the DataSet object to be used as testing data
     */
    public void setTestingData(DataSet ds) { this.testingData = ds; }

    /**
     * Retrieves the testing dataset. Can be null.
     *
     * @return the DataSet object representing the testing data
     */
    public DataSet getTestingData() { return testingData; }

    /**
     * Computes a hashcode.
     *
     * @return a int
     */
    public int hashCode() {
        int hash = 37;
        hash += 17 * this.variables.hashCode() + 37;
        hash += 17 * this.forbiddenRulesSpecs.hashCode() + 37;
        hash += 17 * this.requiredRulesSpecs.hashCode() + 37;
        hash += 17 * this.tierSpecs.hashCode() + 37;
        hash += 17 * this.knowledgeGroups.hashCode() + 37;
        hash += 17 * tierStructures().hashCode() + 37;
        if (this.tieredBackgroundKnowledge) hash += 17;
        return hash;
    }

    /**
     * Compares this Knowledge object with the specified object for equality.
     *
     * @param o the object to compare this Knowledge with
     * @return true if the specified object is equal to this Knowledge, false otherwise
     */
    public boolean equals(Object o) {
        if (!(o instanceof Knowledge that)) {
            return false;
        }

        return this.forbiddenRulesSpecs.equals(that.forbiddenRulesSpecs)
               && this.requiredRulesSpecs.equals(that.requiredRulesSpecs)
               && this.tierSpecs.equals(that.tierSpecs)
               && this.knowledgeGroups.equals(that.knowledgeGroups)
               && tierStructures().equals(that.tierStructures())
               && this.tieredBackgroundKnowledge == that.tieredBackgroundKnowledge;
    }

    /**
     * <p>toString.</p>
     *
     * @return the contents of this Knowledge object in String form.
     */
    public String toString() {
        try {
            CharArrayWriter out = new CharArrayWriter();
            DataWriter.saveKnowledge(this, out);
            return out.toString();
        } catch (IOException e) {
            throw new IllegalStateException("Could not render knowledge.");
        }
    }

}

