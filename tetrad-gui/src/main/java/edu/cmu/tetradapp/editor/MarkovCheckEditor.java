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

package edu.cmu.tetradapp.editor;

import edu.cmu.tetrad.algcomparison.independence.IndependenceWrapper;
import edu.cmu.tetrad.data.*;
import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.graph.GraphUtils;
import edu.cmu.tetrad.graph.IndependenceFact;
import edu.cmu.tetrad.graph.Node;
import edu.cmu.tetrad.search.ConditioningSetType;
import edu.cmu.tetrad.search.test.IndependenceResult;
import edu.cmu.tetrad.search.test.IndependenceTest;
import edu.cmu.tetrad.search.test.MsepTest;
import edu.cmu.tetrad.search.test.RowsSettable;
import edu.cmu.tetrad.util.*;
import edu.cmu.tetradapp.model.MarkovCheckIndTestModel;
import edu.cmu.tetradapp.ui.PaddingPanel;
import edu.cmu.tetradapp.ui.model.IndependenceTestModel;
import edu.cmu.tetradapp.ui.model.IndependenceTestModels;
import edu.cmu.tetradapp.util.*;
import edu.cmu.tetradapp.util.ExperimentalToggle;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.RowSorterEvent;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.lang.reflect.InvocationTargetException;
import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.*;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

import static edu.cmu.tetrad.util.StatUtils.fdrCutoff;
import static edu.cmu.tetradapp.util.ParameterComponents.toArray;

/**
 * A model for the Markov check. The Markov check for a given graph and dataset checks whether the graph is Markov with
 * respect to the dataset. The Markov check can be used to check whether a graph is Markov with respect to a dataset, or
 * whether a graph is Markov with respect to a dataset and a set of variables. The Markov check can also be used to
 * check whether a graph is Markov with respect to a dataset and a set of variables, given a set of knowledge. For facts
 * of the form X _||_ Y | Z, X and Y should be in the last tier of the knowledge, and Z should be in previous tiers.
 *
 * @author josephramsey
 * @version $Id: $Id
 */
public class MarkovCheckEditor extends JPanel {

    /**
     * The model for the Markov check.
     */
    private final MarkovCheckIndTestModel model;
    /**
     * The number format.
     */
    private final NumberFormat nf = NumberFormatUtil.getInstance().getNumberFormat();
    /**
     * The label for the fraction of p-values less than the alpha level.
     */
    private final JLabel markovTestLabel = new JLabel("Test:");
    /**
     * The combo box for the independence test.
     */
    private final JComboBox<IndependenceTestModel> indTestJComboBox = new JComboBox<>();
    /**
     * Local switch for listing experimental tests in this editor. Added 2026-8-24.
     */
    private final ExperimentalToggle experimentalToggle = new ExperimentalToggle(this::refreshTestList);
    /**
     * The combo box for the conditioning set type.
     */
    private final JComboBox<ConditioningSetType> conditioningSetTypeJComboBox = new JComboBox<>();
    /**
     * The label for the test.
     */
    private final JLabel testLabel = new JLabel("Independence Test:");
    /**
     * The label for the conditioning set.
     */
    private final JLabel conditioningLabelDep = new JLabel("(Unspecified)");
    /**
     * The label for the conditioning set.
     */
    private final JLabel conditioningLabelIndep = new JLabel("(Unspecified)");
    /**
     * The label for the fraction of p-values less than the alpha level.
     */
    private final DoubleTextField fraction;
    /**
     * A JCheckBox field in the MarkovCheckEditor class that allows the user to specify whether extraneous variables
     * should be removed in the analysis.
     */
    private final JCheckBox removeExtraneousVariables;
    /**
     * Checkbox enabling per-fact effective sample sizes computed from block structure (see
     * edu.cmu.tetrad.search.utils.PerFactEss). Added 2026-8-30.
     */
    private final JCheckBox perFactEssCheckBox = new JCheckBox("Per-Fact ESS");
    /**
     * Opens the chooser for the block-defining columns used by per-fact ESS.
     */
    private final JButton essBlocksButton = new JButton("Blocks...");
    /**
     * The block-defining columns for per-fact ESS.
     */
    private final java.util.List<String> essBlockColumns = new java.util.ArrayList<>();
//    /**
//     * A checkbox component that enables the user to toggle the inclusion or exclusion of the dependent distribution
//     * in the analysis.
//     */
//    private final JCheckBox checkDependentDistribution;
    /**
     * Whether verbose output should be printed to the log and console.
     */
    private final JCheckBox verbose;
    /**
     * The label for the fraction of p-values less than the alpha level.
     */
    boolean updatingTestModels = true;
    /**
     * The JTable variable containing the independent table.
     */
    private JTable tableIndep;
    /**
     * Represents a private JTable variable named tableDep.
     */
    private JTable tableDep;
    /**
     * The table model for the independence test.
     */
    private AbstractTableModel tableModelIndep;
    /**
     * The table model for the independence test.
     */
    private AbstractTableModel tableModelDep;
    /**
     * The label for the fraction of p-values less than the alpha level.
     */
    private JLabel fractionDepLabelIndep;
    /**
     * The label for the fraction of p-values less than the alpha level.
     */
    private JLabel fractionDepLabelDep;
    /**
     * The label for the Kolmogorov-Smirnov test.
     */
    private JLabel ksLabelDep;
    /**
     * The label for the Kolmogorov-Smirnov test.
     */
    private JLabel ksLabelIndep;
    /**
     * The label for the binomial test.
     */
    private JLabel binomialPLabelDep;
    /**
     * The label for the binomial test.
     */
    private JLabel binomialPLabelIndep;
    /**
     * The label for the Anderson-Darling test.
     */
    private JLabel andersonDarlingPLabelDep;
    /**
     * The label for the Anderson-Darling test.
     */
    private JLabel andersonDarlingPLabelIndep;
    /**
     * The label for the Fisher combined p.
     */
    private JLabel fisherCombinedPLabelDep;
    /**
     * The label for the Fisher combined p.
     */
    private JLabel fisherCombinedLabelIndep;
    /**
     * The label for the FDR p-value cutoff.
     */
    private JLabel fdrCutoffLabelDep;
    /**
     * The label for the FDR p-value cutoff.
     */
    private JLabel fdrCutoffLabelIndep;
    /**
     * Sort direction.
     */
    private int sortDir;
    /**
     * Last sort column.
     */
    private int lastSortCol;
    /**
     * Independence test model.
     */
    private IndependenceWrapper independenceWrapper;
    /**
     * The histogram panel.
     */
    private JPanel histogramPanelIndep;
    /**
     * The histogram panel.
     */
    private JPanel histogramPanelDep;

    /**
     * True until the constructor has finished, so that listeners fired while it restores saved selections do not
     * start work of their own.
     */
    private boolean constructing = true;

    /**
     * Constructs a new editor for the given model.
     *
     * @param model a {@link edu.cmu.tetradapp.model.MarkovCheckIndTestModel} object
     */
    public MarkovCheckEditor(MarkovCheckIndTestModel model) {
        if (model == null) {
            throw new NullPointerException("Expecting a model");
        }

        setPreferredSize(new Dimension(1100, 600));

        for (ConditioningSetType type : ConditioningSetType.values()) {
            conditioningSetTypeJComboBox.addItem(type);
        }

        conditioningSetTypeJComboBox.addActionListener(e -> {
            ConditioningSetType selectedItem = (ConditioningSetType) conditioningSetTypeJComboBox.getSelectedItem();
            model.getMarkovCheck().setSetType(selectedItem);
            model.setConditioningSetType(selectedItem);

            // The constructor restores the saved selection below, and a combo box fires this listener on every
            // setSelectedItem, changed or not. Rebuilding the test for each (twice) started two watched processes
            // alongside the one that runs the check, each with its own Stop dialog and each building the test
            // again; with a test that is slow to build, pressing Stop stopped one of them and left the rest.
            if (constructing) return;

            class MyWatchedProcess extends WatchedProcess {
                public void watch() {
                    if (model.getMarkovCheck().getSetType() == ConditioningSetType.GLOBAL_MARKOV && model.getVars().size() > 12) {
                        int ret = JOptionPane.showOptionDialog(MarkovCheckEditor.this,
                                "The all subsets option is exponential and can become extremely slow beyond 12"
                                        + "\nvariables. You may possibly be required to force quit Tetrad. Continue?", "Warning",
                                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null, null, null
                        );

                        if (ret == JOptionPane.NO_OPTION) {
                            return;
                        }
                    }

                    setTest();
                }
            }

            new MyWatchedProcess();
        });

        this.model = model;
        refreshTestList();

        indTestJComboBox.setToolTipText("Choose the independence test used in the Markov check.");

        indTestJComboBox.addActionListener(e -> {
            class MyWatchedProcess extends WatchedProcess {
                public void watch() {
                    setTest();
                }
            }

            new MyWatchedProcess();
        });

        setTest();

//        ConditioningSetType saved = model.getMarkovCheck().getSetType(); // reads from model, not MarkovCheck

        ConditioningSetType saved = model.getConditioningSetType();
        conditioningSetTypeJComboBox.setSelectedItem(
                saved != null ? saved : ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY);
        // Sync both MarkovCheck and model field to the resolved selection
        ConditioningSetType resolved = (ConditioningSetType) conditioningSetTypeJComboBox.getSelectedItem();
        model.getMarkovCheck().setSetType(resolved);
        model.setConditioningSetType(resolved);

        conditioningSetTypeJComboBox.setSelectedItem(
                saved != null ? saved : ConditioningSetType.ORDERED_LOCAL_MARKOV_PROPERTY);

        Graph _graph = model.getGraph();
        Graph graph = GraphUtils.replaceNodes(_graph, model.getMarkovCheck().getVariables(model.getGraph().getNodes(), model.getMarkovCheck().getIndependenceNodes(), model.getMarkovCheck().getConditioningNodes()));

        JPanel indep = buildGuiIndep();
        JPanel dep = buildGuiDep();

        tableModelIndep.fireTableDataChanged();
        tableModelDep.fireTableDataChanged();

        Graph sourceGraph = model.getGraph();
        List<Node> variables = model.getMarkovCheck().getVariables(model.getGraph().getNodes(), model.getMarkovCheck().getIndependenceNodes(), model.getMarkovCheck().getConditioningNodes());

        List<Node> newVars = new ArrayList<>();

        for (Node node : variables) {
            if (sourceGraph.getNode(node.getName()) != null) {
                newVars.add(node);
            }
        }

        sourceGraph = edu.cmu.tetrad.graph.GraphUtils.replaceNodes(sourceGraph, newVars);

        List<Node> missingVars = new ArrayList<>();

        for (Node w : sourceGraph.getNodes()) {
            if (model.getMarkovCheck().getVariable(w.getName()) == null) {
                missingVars.add(w);
                if (missingVars.size() >= 5) {
                    break;
                }
            }
        }

        if (!missingVars.isEmpty()) {
            throw new IllegalArgumentException("At least these variables in the DAG are missing from the data:"
                    + "\n    " + missingVars);
        }

        model.setVars(graph.getNodeNames());

        JButton params = new JButton("Params");
        JButton sample = new JButton("Run");
        JButton addSample = new JButton("Add Sample");

        if (model.getMarkovCheck().getIndependenceTest() instanceof RowsSettable
                && model.getMarkovCheck().getIndependenceTest().getData() instanceof DataSet) {
            this.fraction = new DoubleTextField(model.getFractionSample(), 4, new DecimalFormat("0.0###"));
            this.fraction.setEditable(true);
        } else {
            this.fraction = new DoubleTextField(1.0, 4, new DecimalFormat("0.0###"));
            this.fraction.setEditable(false);
        }

        JLabel fractionSampleLabel;
        if (!(model.getMarkovCheck().getIndependenceTest().canBeSubsampled())) {
            fractionSampleLabel = new JLabel("(Test cannot be subsampled)");
        } else if (model.getMarkovCheck().getIndependenceTest().getData() != null
                && model.getMarkovCheck().getIndependenceTest().getData() instanceof DataSet) {
            fractionSampleLabel = new JLabel("Fraction Sample:");
        } else {
            fractionSampleLabel = new JLabel("(Not tabular data)");
        }

        sample.addActionListener(e -> new WatchedProcess() {
            @Override
            public void watch() {
                refreshResult(model, tableIndep, tableDep, tableModelIndep, tableModelDep, fraction, true);
            }
        });

        addSample.addActionListener(e -> new WatchedProcess() {
            @Override
            public void watch() {
                refreshResult(model, tableIndep, tableDep, tableModelIndep, tableModelDep, fraction, false);
            }
        });

        fraction.setFilter((value, oldValue) -> {
            if (value < 0.0 || value > 1.0) {
                return oldValue;
            } else {
                model.setFractionSample(value);
                return value;
            }
        });

        setLabelTexts();

        params.addActionListener(e -> {
            JOptionPane dialog = new JOptionPane(createParamsPanel(independenceWrapper, model.getParameters()), JOptionPane.PLAIN_MESSAGE);
            dialog.createDialog(MarkovCheckEditor.this, "Set Parameters").setVisible(true);

            // Rebuilding the test can take long (an EM covariance estimate under the EM missing-data policy).
            // Done on this thread it froze the window with nothing to press; as a watched process it can be
            // stopped, as when the test is chosen from the list.
            new WatchedProcess() {
                @Override
                public void watch() {
                    setTest();
                }
            };
        });

        JLabel conditioningSetsLabel = new JLabel("Conditioning Sets:");

        removeExtraneousVariables = new JCheckBox("Smallest Subset Yielding M-Separation");
        removeExtraneousVariables.setSelected(false);
//        checkDependentDistribution = new JCheckBox("Check Dependent Distribution");
//        checkDependentDistribution.setSelected(false);

        verbose = new JCheckBox("Verbose");
        verbose.setSelected(false);

        verbose.addActionListener(e -> {
            model.setVerbose(verbose.isSelected());
        });

        perFactEssCheckBox.setToolTipText(
                "Test each implied fact at a block-based effective sample size (choose block "
                + "columns with Blocks...). Corrects anti-conservative dependence judgments "
                + "under block-structured serial dependence.");
        essBlocksButton.addActionListener(e -> chooseEssBlockColumns());

        JTextArea testDescTextArea = new JTextArea(getHelpMessage());
        testDescTextArea.setEditable(true);
        testDescTextArea.setLineWrap(true);
        testDescTextArea.setWrapStyleWord(true);
        JScrollPane scroll = new JScrollPane(testDescTextArea);
        scroll.setPreferredSize(new Dimension(600, 400));

        JTabbedPane pane = new JTabbedPane();

        // In a change listener:
        pane.addChangeListener(e -> {
            String v = (pane.getSelectedIndex() == 1) ? "dep" : "indep";
            model.setSelectedTab(v);
        });

        pane.addTab("Check Markov", indep);
//        pane.addTab("Check Dependent Distribution", dep);
        pane.addTab("Help", new PaddingPanel(scroll));

        // Restore saved tab from model
        String savedTab = model.getSelectedTab();
        pane.setSelectedIndex("dep".equals(savedTab) ? 1 : 0);

        new WatchedProcess() {
            @Override
            public void watch() {
                refreshResult(model, tableIndep, tableDep, tableModelIndep, tableModelDep, fraction, true);
            }
        };

        // Says which data set the tables are computed from, and lets the user change it, when the data box
        // holds more than one. Null (nothing shown) when there is only one.
        Box dataChooser = DataSetChooser.create(model.getDataModels(), model.getDataIndex(), index -> {
            DataType before = getDataType();
            model.setDataIndex(index);

            // The tests on offer depend on the kind of data. Left alone when the kind is unchanged, since
            // rebuilding the list resets the test through the combo box's listener.
            if (getDataType() != before) refreshTestList();

            // Rebuilds the test on the chosen data set, then reruns the check from scratch.
            refreshResult(model, tableIndep, tableDep, tableModelIndep, tableModelDep, fraction, true);
        });

        initComponents(params, sample, addSample, pane, conditioningSetsLabel, removeExtraneousVariables,
                verbose, fractionSampleLabel, dataChooser);

        this.constructing = false;
    }

    /**
     * <p>getHelpMessage.</p>
     *
     * @return a {@link java.lang.String} object
     */
    @NotNull
    public static String getHelpMessage() {
        return """
                This tool lets one plot statistics for independence tests of a pair of variables given some conditioning calculated for one of those variables for a given graph and dataset. Two tables are made, one in which the independence facts predicted by the graph using these conditioning sets are tested in the data and the other in which the graph's predicted dependence facts are tested. The first of these sets is a check for "Markov" (a check for implied independence facts) for the chosen conditioning sets; the is a check of the "Dependent Distribution." (a check of implied dependence facts)â
                
                Each table gives columns for the independence fact being checked, its test result, and its statistic. This statistic is either a p-value, ranging from 0 to 1, where p-values above the alpha level of the test are judged as independent, or a score bump, where this bump is negative for independent judgments and positive for dependent judgments.
                
                If the independence test yields a p-value, for instance, for the Fisher Z test (for the linear, Gaussian case) or else the Chi-Square test (for the multinomial case), then under the null hypothesis of independence and for a consistent test, these p-values should be distributed as Uniform(0, 1). That is, it should be just as likely to see p-values in any range of equal width. If the test is inconsistent or the graph is incorrect (i.e., the parents of some or all of the nodes in the graph are incorrect), then this distribution of p-values will not be Uniform. To visualize this, we display the histogram of the p-values with equally sized bins; the bars in this histogram, for this case, should ideally all be of equal height.
                
                If the first bar in this histogram is especially high (for the p-value case), that means that many tests are being judged as dependent. For checking the dependent distribution, one hopes that this list is non-empty, in which case this first bar will be especially high since high p-values are examples where the graph is unfaithful to the distribution. These are possibly for cases where paths in the graph cancel unfaithfully. But for checking Markov, one hopes that this first bar will be the same height as all of the other bars.
                
                To make it especially clear, we give two statistics in the interface. The first is the fraction of p-values judged dependent on the test. If an alpha level is used in the test, this number should be very close to the alpha level for the Local Markov check since the distribution of p-values under this condition is Uniform. For the second, we test the Uniformity of the p-values using a Kolmogorov-Smirnov test. The p-value returned by this test should be greater than the userâs preferred alpha level if the distribution of p-values is Uniform and less than this alpha level if the distribution of p-values is non-uniform.
                `
                If the independence test yields a bump in the score, this score should be negative for independence judgments and positive for dependence judgments. The histogram will reflect this.
                
                Feel free to select all of the data in the tables, copy it, and paste it into Excel. This will let you analyze the data yourself.
                
                A note about Markov Blankets: The "Markov Blanket" conditioning set choice implements the Markov blanket calculation in a way that is correct for DAGs, CPDAGs, MAGs, and PAGs. For all of these graph types, the list of m-connecting facts in the Faithfulness tab should be empty since the Markov blanket should screen off the target from any other variables in the dataset. It's possible that for some other graph types, this list may not be empty (i.e., the Markov blanket calculation may not be correct).
                
                Knowledge may be supplied to the Markov Checker. This will be interpreted as follows. For X _||_ Y | Z checked, X and Y will be drawn from the last tier of the knowledge, and the variables in Z will be drawn from all variables in tiers. Additional forbidden or required edges are not allowed.
                
                A field is provided, allowing the users to specify using regexes (regular expressions) to display only a subset of the rows in a table. The expressions used are slight deviations of usual regular expressions in that the characters '(', ')', and '|' do not need to be escaped '\\(', '\\)', '\\|") to match an expression with those characters. Rather, to use those characters to control the regexes, the escape sequences should be used. This is because independence facts like "Ind(X, Y | Z)" are common for Tetrad. Note that when a table is subsetted using regexes, the statistics at the bottom of the table will be updated to reflect the subsetted table. The regexes are separated by semicolons.               \s
                """;
    }

    @NotNull
    private static HistogramPanel getHistogramPanel(List<IndependenceResult> results) {
        DataSet dataSet = new BoxDataSet(new VerticalDoubleDataBox(results.size(), 1),
                Collections.singletonList(new ContinuousVariable("P-Value or Bump")));

        for (int i = 0; i < results.size(); i++) {
            dataSet.setDouble(i, 0, results.get(i).getPValue());
        }

        Histogram histogram = new Histogram(dataSet, "P-Value or Bump", false);
        histogram.setNumBins(10);
        HistogramPanel view = new HistogramPanel(histogram, true);
        view.setXAxisBounds(0.0, 1.0, true);  // <-- force [0,1], ignore outside


        Color fillColor = new Color(113, 165, 210);
        view.setBarColor(fillColor);

        view.setMinimumSize(new Dimension(300, 200));
        view.setMaximumSize(new Dimension(300, 200));
        return view;
    }

    /**
     * Creates a parameters panel for the given independence wrapper and parameters.
     *
     * @param independenceWrapper The independence wrapper implementation.
     * @param params              The parameters for the independence test.
     * @return The JPanel containing the parameters panel.
     */
    private static JPanel createParamsPanel(IndependenceWrapper independenceWrapper, Parameters params) {
        Set<String> testParameters = new HashSet<>(independenceWrapper.getParameters());
        return createParamsPanel(testParameters, params);
    }

    /**
     * Creates a parameters panel for the given set of parameters and Parameters object.
     *
     * @param params     The set of parameter names.
     * @param parameters The Parameters object containing the parameter values.
     * @return The JPanel containing the parameters panel.
     */
    public static JPanel createParamsPanel(Set<String> params, Parameters parameters) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createTitledBorder("Parameters"));

        Box paramsBox = Box.createVerticalBox();

        Box[] boxes = toArray(createParameterComponents(params, parameters));
        int lastIndex = boxes.length - 1;
        for (int i = 0; i < lastIndex; i++) {
            paramsBox.add(boxes[i]);
            paramsBox.add(Box.createVerticalStrut(10));
        }
        paramsBox.add(boxes[lastIndex]);

        panel.add(new PaddingPanel(paramsBox), BorderLayout.CENTER);

        return panel;
    }

    /**
     * Creates a map of parameter components for the given set of parameters and Parameters object.
     *
     * @param params     The set of parameter names.
     * @param parameters The Parameters object containing the parameter values.
     * @return A map of parameter names to Box components.
     */
    private static Map<String, Box> createParameterComponents(Set<String> params, Parameters parameters) {
        ParamDescriptions paramDescriptions = ParamDescriptions.getInstance();
        return params.stream()
                .collect(Collectors.toMap(
                        Function.identity(),
                        e -> createParameterComponent(e, parameters, paramDescriptions.get(e)),
                        (u, v) -> {
                            throw new IllegalStateException(String.format("Duplicate key %s.", u));
                        },
                        TreeMap::new));
    }

    /**
     * Creates a parameter component based on the given parameter, Parameters, and ParamDescription.
     *
     * @param parameter  The name of the parameter.
     * @param parameters The Parameters object containing the parameter values.
     * @param paramDesc  The ParamDescription object with information about the parameter.
     * @return A Box component representing the parameter component.
     * @throws IllegalArgumentException If the default value type is unexpected.
     */
    private static Box createParameterComponent(String parameter, Parameters parameters, ParamDescription paramDesc) {
        JComponent component;
        Object defaultValue = paramDesc.getDefaultValue();
        if (defaultValue instanceof Double) {
            double lowerBoundDouble = paramDesc.getLowerBoundDouble();
            double upperBoundDouble = paramDesc.getUpperBoundDouble();
            component = getDoubleField(parameter, parameters, (Double) defaultValue, lowerBoundDouble, upperBoundDouble);
        } else if (defaultValue instanceof Integer) {
            int lowerBoundInt = paramDesc.getLowerBoundInt();
            int upperBoundInt = paramDesc.getUpperBoundInt();
            component = getIntTextField(parameter, parameters, (Integer) defaultValue, lowerBoundInt, upperBoundInt);
        } else if (defaultValue instanceof Long) {
            long lowerBoundLong = paramDesc.getLowerBoundLong();
            long upperBoundLong = paramDesc.getUpperBoundLong();
            component = getLongTextField(parameter, parameters, (Long) defaultValue, lowerBoundLong, upperBoundLong);
        } else if (defaultValue instanceof Boolean) {
            component = getBooleanSelectionBox(parameter, parameters, (Boolean) defaultValue);
        } else if (defaultValue instanceof String) {
            if (!paramDesc.getAllowedValues().isEmpty()) {
                // A String parameter with a declared set of legal values (e.g., the missing-data policy) gets
                // a dropdown, as in the search editor's parameter panel, rather than a free text field whose
                // typed value only commits on Enter or focus change.
                component = ParameterComponents.getStringSelectionBox(parameter, parameters,
                        (String) defaultValue, paramDesc.getAllowedValues());
            } else {
                component = getStringField(parameter, parameters, (String) defaultValue);
            }
        } else {
            throw new IllegalArgumentException("Unexpected type: " + defaultValue.getClass());
        }

        Box paramRow = Box.createHorizontalBox();

        JLabel paramLabel = new JLabel(paramDesc.getShortDescription());
        String longDescription = paramDesc.getLongDescription();
        if (longDescription != null) {
            paramLabel.setToolTipText(longDescription);
        }
        paramRow.add(paramLabel);
        paramRow.add(Box.createHorizontalGlue());
        paramRow.add(component);

        return paramRow;
    }

    /**
     * Returns a DoubleTextField with specified parameters.
     */
    private static DoubleTextField getDoubleField(String parameter, Parameters parameters,
                                                  double defaultValue, double lowerBound, double upperBound) {
        return ParameterComponents.getDoubleField(parameter, parameters, defaultValue, lowerBound, upperBound);
    }

    /**
     * Returns an IntTextField with the specified parameters.
     */
    private static IntTextField getIntTextField(String parameter, Parameters parameters,
                                                int defaultValue, double lowerBound, double upperBound) {
        return ParameterComponents.getIntTextField(parameter, parameters, defaultValue, lowerBound, upperBound);
    }

    /**
     * Returns a LongTextField object with the specified parameters.
     */
    private static LongTextField getLongTextField(String parameter, Parameters parameters,
                                                  long defaultValue, long lowerBound, long upperBound) {
        LongTextField field = new LongTextField(parameters.getLong(parameter, defaultValue), 8);

        field.setFilter((value, oldValue) -> {
            if (value == field.getValue()) {
                return oldValue;
            }

            if (value < lowerBound) {
                return oldValue;
            }

            if (value > upperBound) {
                return oldValue;
            }

            try {
                parameters.set(parameter, value);
            } catch (Exception e) {
                // Ignore.
            }

            return value;
        });

        return field;
    }

    /**
     * Creates a boolean selection box with Yes and No radio buttons.
     */
    private static Box getBooleanSelectionBox(String parameter, Parameters parameters, boolean defaultValue) {
        Box selectionBox = Box.createHorizontalBox();

        JRadioButton yesButton = new JRadioButton("Yes");
        JRadioButton noButton = new JRadioButton("No");

        ButtonGroup selectionBtnGrp = new ButtonGroup();
        selectionBtnGrp.add(yesButton);
        selectionBtnGrp.add(noButton);

        boolean aBoolean = parameters.getBoolean(parameter, defaultValue);

        if (aBoolean) {
            yesButton.setSelected(true);
        } else {
            noButton.setSelected(true);
        }

        selectionBox.add(yesButton);
        selectionBox.add(noButton);

        yesButton.addActionListener((e) -> {
            JRadioButton button = (JRadioButton) e.getSource();
            if (button.isSelected()) {
                parameters.set(parameter, true);
            }
        });

        noButton.addActionListener((e) -> {
            JRadioButton button = (JRadioButton) e.getSource();
            if (button.isSelected()) {
                parameters.set(parameter, false);
            }
        });

        return selectionBox;
    }

    /**
     * Returns a StringTextField object with the specified parameters.
     */
    private static StringTextField getStringField(String parameter, Parameters parameters, String defaultValue) {
        return PathsAction.getStringField(parameter, parameters, defaultValue);
    }

    /**
     * Opens a multi-select chooser over the data columns for the per-fact ESS block-defining
     * variables.
     */
    private void chooseEssBlockColumns() {
        DataModel dataModel = model.getDataModel();
        if (!(dataModel instanceof DataSet dataSet)) {
            JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                    "Per-fact ESS requires tabular data.", "Per-Fact ESS", JOptionPane.WARNING_MESSAGE);
            return;
        }

        java.util.List<String> names = dataSet.getVariableNames();
        JList<String> list = new JList<>(names.toArray(new String[0]));
        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        for (int i = 0; i < names.size(); i++) {
            if (essBlockColumns.contains(names.get(i))) list.addSelectionInterval(i, i);
        }

        int option = JOptionPane.showConfirmDialog(JOptionUtils.centeringComp(),
                new JScrollPane(list),
                "Blocks are the distinct joint values of the selected columns",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);

        if (option == JOptionPane.OK_OPTION) {
            essBlockColumns.clear();
            essBlockColumns.addAll(list.getSelectedValuesList());
            showEssBlockSummary(JOptionUtils.centeringComp(), dataSet, essBlockColumns);
        }
    }

    /**
     * Summarizes the block structure implied by the selected columns: the number of blocks and
     * the median block size, with warnings when the blocks are nearly singletons (per-fact ESS
     * will have little effect) or very few (ICC estimates unstable). Added 2026-8-30.
     */
    static void showEssBlockSummary(java.awt.Component parent, edu.cmu.tetrad.data.DataSet dataSet,
                                            java.util.List<String> columns) {
        if (columns.isEmpty()) {
            JOptionPane.showMessageDialog(parent, "No block columns selected; per-fact ESS will not be applied.",
                    "Per-Fact ESS Blocks", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int[] ids = edu.cmu.tetrad.search.utils.PerFactEss.blockIds(dataSet, columns);
        int k = edu.cmu.tetrad.search.utils.PerFactEss.numBlocks(ids);
        int n = dataSet.getNumRows();

        int[] counts = new int[k];
        for (int id : ids) counts[id]++;
        java.util.Arrays.sort(counts);
        double median = (k % 2 == 1) ? counts[k / 2] : 0.5 * (counts[k / 2 - 1] + counts[k / 2]);

        String msg = k + " blocks; median block size " + (median == Math.rint(median)
                ? String.valueOf((int) median) : String.valueOf(median)) + " (n = " + n + ").";
        int type = JOptionPane.INFORMATION_MESSAGE;

        if (k > n / 2) {
            msg += "\n\nWarning: the blocks are nearly singletons, so per-fact ESS will have little "
                    + "effect. If that is not intended, a within-block-varying column may have been "
                    + "included by mistake.";
            type = JOptionPane.WARNING_MESSAGE;
        } else if (k < 10) {
            msg += "\n\nWarning: very few blocks; ICC estimates and block-level effective sample "
                    + "sizes will be unstable.";
            type = JOptionPane.WARNING_MESSAGE;
        }

        JOptionPane.showMessageDialog(parent, msg, "Per-Fact ESS Blocks", type);
    }


    private void initComponents(JButton params, JButton resample, JButton addSample, JTabbedPane pane,
                                JLabel conditioningSetsLabel, JCheckBox removeExtranenousVariables,
                                JCheckBox verbose,
                                JLabel fractionSampleLabel, Box dataChooser) {
        // A row of its own above the others; an empty, zero-height box when there is nothing to choose.
        Box dataRow = dataChooser != null ? dataChooser : Box.createHorizontalBox();
        int dataRowGap = dataChooser != null ? 6 : 0;

        GroupLayout layout = new GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(layout.createParallelGroup(GroupLayout.Alignment.LEADING)
                .addGroup(layout.createSequentialGroup()
                        .addContainerGap()
                        .addGroup(layout.createParallelGroup(GroupLayout.Alignment.LEADING)
                                .addComponent(pane)
                                .addComponent(dataRow, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                .addGroup(layout.createSequentialGroup()
                                        .addGroup(layout.createParallelGroup(GroupLayout.Alignment.LEADING)
                                                .addGroup(layout.createSequentialGroup()
                                                        .addComponent(conditioningSetsLabel)
                                                        .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                                                        .addComponent(conditioningSetTypeJComboBox, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                                        .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                                                        .addComponent(removeExtranenousVariables, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                                        .addComponent(verbose, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                                        .addComponent(perFactEssCheckBox, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                                        .addComponent(essBlocksButton)
                                                )
                                                .addGroup(layout.createSequentialGroup()
                                                        .addComponent(testLabel)
                                                        .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                                                        .addComponent(indTestJComboBox, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                                        .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                                                        .addComponent(experimentalToggle)
                                                        .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                                                        .addComponent(params)
                                                        .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                                                        .addComponent(resample)
                                                        .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                                                        .addComponent(fractionSampleLabel)
                                                        .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                                                        .addComponent(fraction, GroupLayout.PREFERRED_SIZE, 46, GroupLayout.PREFERRED_SIZE)))
                                        .addGap(0, 0, Short.MAX_VALUE)))
                        .addContainerGap())
        );
        layout.setVerticalGroup(layout.createParallelGroup(GroupLayout.Alignment.LEADING)
                        .addGroup(layout.createSequentialGroup()
                                .addContainerGap()
                                .addComponent(dataRow, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                .addGap(dataRowGap)
                                .addGroup(layout.createParallelGroup(GroupLayout.Alignment.BASELINE)
                                        .addComponent(testLabel)
                                        .addComponent(indTestJComboBox, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                        .addComponent(experimentalToggle)
                                        .addComponent(params)
                                        .addComponent(resample)
                                        .addComponent(fractionSampleLabel)
                                        .addComponent(fraction, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE))
                                .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                                .addGroup(layout.createParallelGroup(GroupLayout.Alignment.BASELINE)
                                                .addComponent(conditioningSetTypeJComboBox, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                                .addComponent(conditioningSetsLabel)
                                                .addComponent(removeExtranenousVariables, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
//                                .addComponent(checkDependentDistribution, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                                .addComponent(verbose, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                                .addComponent(perFactEssCheckBox, GroupLayout.PREFERRED_SIZE, GroupLayout.DEFAULT_SIZE, GroupLayout.PREFERRED_SIZE)
                                                .addComponent(essBlocksButton)
                                )
                                .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                                .addComponent(pane, GroupLayout.DEFAULT_SIZE, 442, Short.MAX_VALUE)
                                .addContainerGap())
        );
    }

    private void refreshResult(MarkovCheckIndTestModel model, JTable tableIndep, JTable tableDep,
                               AbstractTableModel tableModelIndep, AbstractTableModel tableModelDep,
                               DoubleTextField fraction, boolean clear) {
        new WatchedProcess() {
            @Override
            public void watch() {
                try {
                    setTest();
                } catch (Exception e) {
                    // Stopped by the user while the test was being built: not an error, so no error dialog.
                    // WatchedProcess recognizes the interruption and logs the stop.
                    if (ErrorDialogs.isInterruption(e)) throw new RuntimeException(e);

                    JOptionPane.showMessageDialog(JOptionUtils.centeringComp(), "Error creating independence test: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                    throw new RuntimeException(e);
                }

                if (model.getMarkovCheck().getIndependenceTest() instanceof PendingIndependenceTest pending) {
                    // The chosen test could not be constructed (e.g., missing values with no missing-data
                    // policy chosen), so there is nothing to run; state the reason rather than failing deep
                    // inside the check.
                    //
                    // The dialog MUST be queued with invokeLater rather than shown from this WatchedProcess
                    // thread. This guard runs at the very start of watch(), so a dialog shown directly from
                    // here races with the (already queued, not yet dispatched) setVisible of WatchedProcess's
                    // modal Stop dialog; if this dialog wins the race, the Stop dialog then opens on top,
                    // modally blocks this dialog's OK button, and is never disposed because watch() is
                    // blocked waiting for that OK -- a deadlock observed in practice. Queuing restores a safe
                    // order: the Stop dialog's setVisible was queued before this thread started, so it is
                    // dispatched first, this dialog then opens above it as the newest modal dialog and stays
                    // clickable, and watch() returns at once so the Stop dialog is disposed.
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                            pending.getMessage() + "\n\nParameters for the chosen test (including the "
                            + "missing-data policy) can be set using the Params button.",
                            "Independence Test Not Configured", JOptionPane.WARNING_MESSAGE));
                    return;
                }

                tableModelIndep.fireTableDataChanged();
                tableModelDep.fireTableDataChanged();

                model.getMarkovCheck().setFindSmallestSubset(removeExtraneousVariables.isSelected());

                model.getMarkovCheck().setFractionResample(fraction.getValue());

                try {
                    if (perFactEssCheckBox.isSelected()) {
                        if (essBlockColumns.isEmpty()) {
                            JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                                    "Per-fact ESS is checked, but no block columns are chosen; "
                                    + "choose them with Blocks... Proceeding without per-fact ESS.",
                                    "Per-Fact ESS", JOptionPane.WARNING_MESSAGE);
                            model.getMarkovCheck().setPerFactEss(false);
                        } else {
                            model.getMarkovCheck().setEssBlockColumns(essBlockColumns);
                            model.getMarkovCheck().setPerFactEss(true);
                        }
                    } else {
                        model.getMarkovCheck().setPerFactEss(false);
                    }
                } catch (IllegalArgumentException ex) {
                    JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                            ex.getMessage() + " Proceeding without per-fact ESS.",
                            "Per-Fact ESS", JOptionPane.WARNING_MESSAGE);
                    perFactEssCheckBox.setSelected(false);
                }

                try {
                    model.getMarkovCheck().generateResults(true, clear);
                } catch (Exception e) {
                    // As above: a stop is not an error.
                    if (ErrorDialogs.isInterruption(e)) throw new RuntimeException(e);

                    JOptionPane.showMessageDialog(JOptionUtils.centeringComp(), "Error generating results: "
                            + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                    throw new RuntimeException(e);
                }

                // An empty implied-fact set means there was nothing to check at all -- most often an empty
                // or near-empty graph was connected by mistake. Without this notice the run just leaves the
                // tables blank. Queued to the EDT, not shown from this WatchedProcess thread, for the
                // modality reasons documented at the pending-test guard above.
                if (model.getMarkovCheck().getImpliedFactCount() == 0) {
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                            "This graph implies no independence facts to check under the chosen conditioning"
                            + " set type, so there is nothing to test. (Is the graph empty, or nearly so?)",
                            "No Implied Facts", JOptionPane.INFORMATION_MESSAGE));
                    // Fall through so the (empty) tables still refresh, clearing any rows from an earlier
                    // run under a different conditioning set type.
                }

                // Facts whose test threw are skipped inside the check; without this notice, a run over data
                // the chosen test cannot handle (e.g., too few usable rows after deletion of missing values)
                // shows empty or thinned tables with no explanation. Queued to the EDT, not shown from this
                // WatchedProcess thread, for the modality reasons documented at the pending-test guard above.
                int failures = model.getMarkovCheck().getTestFailureCount();

                if (failures > 0) {
                    boolean empty = model.getResults(true).isEmpty();
                    String example = model.getMarkovCheck().getTestFailureExample();
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                            failures + " implied fact(s) could not be tested with the chosen test and settings"
                            + " and were skipped" + (empty ? ", so the tables are empty" : "") + "."
                            + (example == null ? "" : "\n\nFirst error: " + example),
                            "Some Facts Could Not Be Tested", JOptionPane.WARNING_MESSAGE));
                }

//                if (checkDependentDistribution.isSelected()) {
//                    if (clear) {
//                        model.getMarkovCheck().generateResults(true, true);
////                        model.getMarkovCheck().generateResults(false, false);
//                    } else {
//                        model.getMarkovCheck().generateResults(true, false);
////                        model.getMarkovCheck().generateResults(false, false);
//                    }
//                } else {
//                model.getMarkovCheck().generateResults(true, clear);
//                }

                tableModelIndep.fireTableDataChanged();
                tableModelDep.fireTableDataChanged();
                updateTables(model, tableIndep, tableDep);
            }
        };
    }

    private void setTest() {
        IndependenceTestModel selectedItem =
                (IndependenceTestModel) indTestJComboBox.getSelectedItem();

        Class<IndependenceWrapper> clazz = (selectedItem == null) ? null
                : (Class<IndependenceWrapper>) selectedItem.getIndependenceTest().clazz();
        IndependenceTest independenceTest;

        if (clazz != null) {
            try {
                independenceWrapper =
                        clazz.getDeclaredConstructor().newInstance();

                try {
                    independenceTest =
                            independenceWrapper.getTest(model.getDataModel(),
                                    model.getParameters());
                } catch (IllegalArgumentException e) {
                    // The test could not be constructed for this data with the current parameters--typically
                    // because the data contain missing values and no missing-data policy has been chosen yet
                    // (see MissingDataUtils.gate). Just opening the editor should not throw, so install a
                    // placeholder test that lets the editor open, tell the user what needs to be set, and let
                    // them fix it in the Params dialog; setTest() runs again when that dialog closes.
                    independenceTest = new PendingIndependenceTest(independenceWrapper.getDescription(),
                            e.getMessage(), model.getDataModel());
                }

                model.setIndependenceTest(independenceTest);

                // Reflect an unconfigurable test passively in the editor. A modal dialog must not be
                // shown from here: setTest runs both directly from the constructor and inside
                // WatchedProcess threads, and a queued modal dialog interleaves with WatchedProcess's
                // own modal "Stop Process" dialogs in a way that can wedge the whole UI (verified
                // empirically). The Run action's guard shows the full message instead.
                boolean pending = independenceTest instanceof PendingIndependenceTest;
                String pendingMessage = pending
                        ? ((PendingIndependenceTest) independenceTest).getMessage() : null;

                SwingUtilities.invokeLater(() -> {
                    markovTestLabel.setForeground(pending
                            ? Color.RED.darker() : UIManager.getColor("Label.foreground"));
                    markovTestLabel.setToolTipText(pending
                            ? "<html>" + pendingMessage.replace("\n", "<br>") + "</html>" : null);
                });

                if (this.fraction != null) {
                    boolean subsampleable = independenceTest instanceof RowsSettable
                            && independenceTest.getData() instanceof DataSet;
                    this.fraction.setEditable(subsampleable);
                }
                markovTestLabel.setText(
                        model.getMarkovCheck().getIndependenceTest().toString());

                // Remember the chosen test class in the model
                model.setIndependenceTestClass(clazz.getName());

                invalidate();
                repaint();
            } catch (InstantiationException | IllegalAccessException
                     | InvocationTargetException | NoSuchMethodException e1) {
                TetradLogger.getInstance().warn("Error: " + e1.getMessage());
                throw new RuntimeException(e1);
            }
        }
    }


    private JPanel buildGuiIndep() {
        Box tableBox = Box.createVerticalBox();

        ConditioningSetType setType = (ConditioningSetType) conditioningSetTypeJComboBox.getSelectedItem();

        conditioningLabelIndep.setText("Tests graphical predictions of Indep(X, Y | " + setType + ")");

        Box b = Box.createHorizontalBox();
        b.add(Box.createHorizontalGlue());
        b.add(conditioningLabelIndep);
        b.add(Box.createHorizontalGlue());

        tableBox.add(b, BorderLayout.NORTH);

        markovTestLabel.setText(model.getMarkovCheck().getIndependenceTest().toString());

        this.tableModelIndep = new AbstractTableModel() {
            public String getColumnName(int column) {
                if (column == 0) {
                    return "Index";
                } else if (column == 1) {
                    return "Graphical Prediction";
                } else if (column == 2) {
                    return "Test Result";
                } else if (column == 3) {
                    return "P-value or Bump";
                }

                return null;
            }

            public int getColumnCount() {
                return 4;
            }

            public int getRowCount() {
                List<IndependenceResult> results = model.getResults(true);
                return results.size();
            }

            public Object getValueAt(int rowIndex, int columnIndex) {
                if (columnIndex == 0) {
                    return rowIndex + 1;
                }

                if (rowIndex >= model.getResults(true).size()) {
                    return null;
                }

                IndependenceResult result = model.getResults(true).get(rowIndex);

                if (columnIndex == 1) {
                    IndependenceFact fact = model.getResults(true).get(rowIndex).getFact();
                    List<Node> Z = new ArrayList<>(fact.getZ());
                    String z = Z.stream().map(Node::getName).collect(Collectors.joining(", "));
                    return "Ind(" + fact.getX() + ", " + fact.getY() + (Z.isEmpty() ? "" : " | " + z) + ")";
                }

                if (columnIndex == 2) {
                    if (model.getMarkovCheck().getIndependenceTest() instanceof MsepTest) {
                        if (result.isIndependent()) {
                            return "M-SEPARATED";
                        } else {
                            return "m-connected";
                        }
                    } else {
                        if (result.isIndependent()) {
                            return "INDEPENDENT";
                        } else {
                            return "dependent";
                        }
                    }
                }

                if (columnIndex == 3) {
                    return nf.format(result.getPValue());
                }

                return null;
            }

            public Class<?> getColumnClass(int columnIndex) {
                if (columnIndex == 0) return Integer.class;
                if (columnIndex == 1) return String.class;
                if (columnIndex == 2) return String.class;
                if (columnIndex == 3) return Double.class;
                return Object.class;
            }
        };

        tableIndep = new JTable(tableModelIndep);

        tableModelIndep.addTableModelListener(e -> {
            if (e.getColumn() == 2) {
                tableIndep.revalidate();
                tableIndep.repaint();
            }
        });

        tableIndep.getColumnModel().getColumn(0).setMaxWidth(40);
        tableIndep.getColumnModel().getColumn(1).setPreferredWidth(200);
        tableIndep.getColumnModel().getColumn(1).setCellRenderer(new Renderer());
        tableIndep.getColumnModel().getColumn(2).setPreferredWidth(100);
        tableIndep.getColumnModel().getColumn(3).setPreferredWidth(100);
        tableIndep.getColumnModel().getColumn(2).setCellRenderer(new Renderer());
        tableIndep.getColumnModel().getColumn(3).setCellRenderer(new Renderer());

        tableIndep.getColumnModel().getColumn(2).setPreferredWidth(120);

        JTableHeader header = tableIndep.getTableHeader();

        header.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                JTableHeader header = (JTableHeader) e.getSource();
                Point point = e.getPoint();
                int col = header.columnAtPoint(point);
                int sortCol = header.getTable().convertColumnIndexToModel(col);

                MarkovCheckEditor.this.sortByColumn(sortCol, true);
            }
        });

        addFilterPanel(model, tableModelIndep, tableIndep, tableBox);

        Box b10 = Box.createHorizontalBox();
        b10.add(Box.createHorizontalGlue());
        JLabel label = new JLabel("Table contents can be selected and copied in to, e.g., Excel.");
        b10.add(label);
        b10.add(Box.createHorizontalStrut(20));

        JLabel label1 = new JLabel("# independencies = " + model.getResults(true).size());
        b10.add(label1);
        b10.add(Box.createHorizontalGlue());

        javax.swing.Timer timer = new javax.swing.Timer(1000,
                e -> label1.setText("# independencies = " + model.getResults(true).size()));
        timer.start();

        tableBox.add(b10, BorderLayout.SOUTH);

        setLabelTexts();

        Box a4 = Box.createVerticalBox();

        Box a4a = Box.createHorizontalBox();
        JLabel summaryTitle = new JLabel("Uniformity of p-values under H0");
        a4a.add(Box.createHorizontalGlue());
        a4a.add(summaryTitle);
        a4a.add(Box.createHorizontalGlue());
        a4.add(a4a);

        histogramPanelIndep = new JPanel();
        histogramPanelIndep.setLayout(new BorderLayout());
        histogramPanelIndep.setBorder(new EmptyBorder(10, 10, 10, 10));
        histogramPanelIndep.add(createHistogramPanel(model.getResults(true)), BorderLayout.CENTER);

        histogramPanelIndep.setToolTipText(
                "Histogram of p-values for implied independencies; " +
                        "if the graph is Markov and the test is calibrated, " +
                        "these should be roughly uniform."
        );

        a4.add(histogramPanelIndep);

        Box a5 = Box.createHorizontalBox();
        a5.add(Box.createHorizontalGlue());
        a5.add(fractionDepLabelIndep);
        a4.add(a5);

        Box a6 = Box.createHorizontalBox();
        a6.add(Box.createHorizontalGlue());
        a6.add(ksLabelIndep);
        a4.add(a6);

        Box a7 = Box.createHorizontalBox();
        a7.add(Box.createHorizontalGlue());
        a7.add(binomialPLabelIndep);
        a4.add(a7);

        Box a9 = Box.createHorizontalBox();
        a9.add(Box.createHorizontalGlue());
        a9.add(andersonDarlingPLabelIndep);
        a4.add(a9);

        Box a10 = Box.createHorizontalBox();
        a10.add(Box.createHorizontalGlue());
        a10.add(fisherCombinedLabelIndep);
        a4.add(a10);

        Box a11 = Box.createHorizontalBox();
        a11.add(Box.createHorizontalGlue());
        a11.add(fdrCutoffLabelIndep);
        a4.add(a11);

        JPanel checkMarkovPanel = new JPanel(new BorderLayout());
        checkMarkovPanel.add(new PaddingPanel(tableBox), BorderLayout.CENTER);
        checkMarkovPanel.add(new PaddingPanel(a4), BorderLayout.EAST);

        return checkMarkovPanel;
    }

    private void addFilterPanel(MarkovCheckIndTestModel model,
                                AbstractTableModel tableModel,
                                JTable table,
                                Box panel) {

        TableRowSorter<AbstractTableModel> sorter = new TableRowSorter<>(tableModel);
        table.setRowSorter(sorter);

        Box nodeSelectionBox = Box.createHorizontalBox();
        nodeSelectionBox.add(new JLabel("Node Selection: "));

        JComboBox<String> nodeSelection = new JComboBox<>();
        nodeSelection.addItem("All");

        List<String> names = model.getGraph().getNodes().stream()
                .map(Node::getName)
                .sorted()
                .toList();

        for (String name : names) nodeSelection.addItem(name);

        nodeSelection.addActionListener(e -> {
            String selectedNode = (String) nodeSelection.getSelectedItem();
            if (selectedNode == null || "All".equals(selectedNode)) {
                sorter.setRowFilter(null);
            } else {
                final String needle = selectedNode;

                sorter.setRowFilter(new RowFilter<>() {
                    @Override
                    public boolean include(Entry<? extends AbstractTableModel, ? extends Integer> entry) {
                        Object v = entry.getValue(1);
                        if (v == null) return false;
                        String s = v.toString();

                        return s.contains("(" + needle + ",")
                                || s.contains(", " + needle + " |")
                                || s.contains(", " + needle + ")")
                                || s.contains("| " + needle + ",")
                                || s.contains("| " + needle + ")");
                    }
                });
            }

            updateTables(model, tableIndep, tableDep);
        });

        nodeSelection.setMinimumSize(new Dimension(100, 20));
        nodeSelection.setMaximumSize(new Dimension(300, 20));

        nodeSelectionBox.add(nodeSelection);
        nodeSelectionBox.add(Box.createHorizontalGlue());

        sorter.addRowSorterListener(e -> {
            if (e.getType() == RowSorterEvent.Type.SORTED) {
                updateTables(model, tableIndep, tableDep);
            }
        });

        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(850, 400));
        scroll.setMaximumSize(new Dimension(850, 400));

        panel.add(nodeSelectionBox);
        panel.add(scroll);
    }

    private void updateTables(MarkovCheckIndTestModel model, JTable tableIndep, JTable tableDep) {

        {
            SwingUtilities.invokeLater(() -> {

                List<IndependenceResult> results = model.getResults(true);

                List<IndependenceResult> visiblePairs = new ArrayList<>();
                int rowCount = tableIndep.getRowCount();

                for (int i = 0; i < rowCount; i++) {
                    int modelIndex = tableIndep.convertRowIndexToModel(i);

                    if (modelIndex > -1 && modelIndex < results.size()) {
                        visiblePairs.add(results.get(modelIndex));
                    }
                }

                double fractionDependent = model.getMarkovCheck().getFractionDependent(visiblePairs);

                fractionDepLabelIndep.setText(
                        "Fraction dependent = " + ((Double.isNaN(fractionDependent)) ?
                                "NaN" : nf.format(fractionDependent))
                );

                ksLabelIndep.setText(
                        "KS p-value = " + nf.format(model.getMarkovCheck().getKsPValue(visiblePairs))
                );

                binomialPLabelIndep.setText(
                        "Binomial p-value = " + nf.format(model.getMarkovCheck().getBinomialPValue(visiblePairs))
                );

                andersonDarlingPLabelIndep.setText(
                        "Anderson-Darling p-value = " + nf.format(model.getMarkovCheck().getAndersonDarlingPValue(visiblePairs))
                );

                fisherCombinedLabelIndep.setText(
                        "Fisher combined p = " + nf.format(model.getMarkovCheck().getFisherCombinedPValue(visiblePairs))
                );

                fdrCutoffLabelIndep.setText(
                        "FDR p-value cutoff = " + nf.format(fdrCutoff(visiblePairs))
                );

                histogramPanelIndep.removeAll();
                histogramPanelIndep.add(createHistogramPanel(visiblePairs), BorderLayout.CENTER);
                histogramPanelIndep.validate();
                histogramPanelIndep.repaint();
            });
        }

        {
            SwingUtilities.invokeLater(() -> {

                List<IndependenceResult> results = model.getResults(false);

                List<IndependenceResult> visiblePairs = new ArrayList<>();
                int rowCount = tableDep.getRowCount();

                for (int i = 0; i < rowCount; i++) {
                    int modelIndex = tableDep.convertRowIndexToModel(i);

                    if (modelIndex > -1 && modelIndex < results.size()) {
                        visiblePairs.add(results.get(modelIndex));
                    }
                }

                double fractionDependent = model.getMarkovCheck().getFractionDependent(visiblePairs);

                fractionDepLabelDep.setText(
                        "Fraction dependent = " + ((Double.isNaN(fractionDependent)) ?
                                "NaN" : nf.format(fractionDependent))
                );

                ksLabelDep.setText(
                        "KS p-value = " + nf.format(model.getMarkovCheck().getKsPValue(visiblePairs))
                );

                binomialPLabelDep.setText(
                        "Binomial p-value = " + nf.format(model.getMarkovCheck().getBinomialPValue(visiblePairs))
                );

                andersonDarlingPLabelDep.setText(
                        "Anderson-Darling p-value = " + nf.format(model.getMarkovCheck().getAndersonDarlingPValue(visiblePairs))
                );

                fisherCombinedPLabelDep.setText(
                        "Fisher combined p = " + nf.format(model.getMarkovCheck().getFisherCombinedPValue(visiblePairs))
                );

                fdrCutoffLabelDep.setText(
                        "FDR p-value cutoff = " + nf.format(fdrCutoff(visiblePairs))
                );

                histogramPanelDep.removeAll();
                histogramPanelDep.add(createHistogramPanel(visiblePairs), BorderLayout.CENTER);
                histogramPanelDep.validate();
                histogramPanelDep.repaint();
            });
        }
    }

    /**
     * Performs the action of opening a session from a file.
     */
    private JPanel buildGuiDep() {
        Box tableBox = Box.createVerticalBox();

        ConditioningSetType setType = (ConditioningSetType) conditioningSetTypeJComboBox.getSelectedItem();

        conditioningLabelDep.setText("Tests graphical predictions of Dep(X, Y | " + setType + ")");
        tableBox.add(conditioningLabelDep, BorderLayout.NORTH);

        markovTestLabel.setText(model.getMarkovCheck().getIndependenceTest().toString());

        this.tableModelDep = new AbstractTableModel() {
            public String getColumnName(int column) {
                if (column == 0) {
                    return "Index";
                } else if (column == 1) {
                    return "Graphical Prediction";
                } else if (column == 2) {
                    return "Test Result";
                } else if (column == 3) {
                    return "P-value or Bump";
                }

                return null;
            }

            public int getColumnCount() {
                return 4;
            }

            public int getRowCount() {
                List<IndependenceResult> results = model.getResults(false);
                return results.size();
            }

            public Object getValueAt(int rowIndex, int columnIndex) {
                if (columnIndex == 0) {
                    return rowIndex + 1;
                }

                if (rowIndex >= model.getResults(false).size()) {
                    return null;
                }

                IndependenceResult result = model.getResults(false).get(rowIndex);

                if (columnIndex == 1) {
                    IndependenceFact fact = model.getResults(false).get(rowIndex).getFact();
                    List<Node> Z = new ArrayList<>(fact.getZ());
                    String z = Z.stream().map(Node::getName).collect(Collectors.joining(", "));
                    return "Ind(" + fact.getX() + ", " + fact.getY() + (Z.isEmpty() ? "" : " | " + z) + ")";
                }

                if (columnIndex == 2) {
                    if (model.getMarkovCheck().getIndependenceTest() instanceof MsepTest) {
                        if (result.isIndependent()) {
                            return "M-SEPARATED";
                        } else {
                            return "m-connected";
                        }
                    } else {
                        if (result.isIndependent()) {
                            return "INDEPENDENT";
                        } else {
                            return "dependent";
                        }
                    }
                }

                if (columnIndex == 3) {
                    return result.getPValue();   // raw double, not nf.format(...)
                }

                return null;
            }

            public Class<?> getColumnClass(int columnIndex) {
                if (columnIndex == 0) {
                    return Number.class;
                }
                if (columnIndex == 1) {
                    return String.class;
                } else {
                    return Number.class;
                }
            }
        };

        tableDep = new JTable(tableModelDep);

        tableModelDep.addTableModelListener(e -> {
            if (e.getColumn() == 2) {
                tableDep.revalidate();
                tableDep.repaint();
            }
        });

        tableDep.getColumnModel().getColumn(0).setMaxWidth(40);
        tableDep.getColumnModel().getColumn(1).setPreferredWidth(200);
        tableDep.getColumnModel().getColumn(1).setCellRenderer(new Renderer());
        tableDep.getColumnModel().getColumn(2).setPreferredWidth(100);
        tableDep.getColumnModel().getColumn(3).setPreferredWidth(100);
        tableDep.getColumnModel().getColumn(2).setCellRenderer(new Renderer());
        tableDep.getColumnModel().getColumn(3).setCellRenderer(new Renderer());
        tableDep.getColumnModel().getColumn(2).setPreferredWidth(120);

        JTableHeader header = tableDep.getTableHeader();

        header.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                JTableHeader header = (JTableHeader) e.getSource();
                Point point = e.getPoint();
                int col = header.columnAtPoint(point);
                int sortCol = header.getTable().convertColumnIndexToModel(col);

                MarkovCheckEditor.this.sortByColumn(sortCol, true);
            }
        });

        addFilterPanel(model, tableModelDep, tableDep, tableBox);

        Box b10 = Box.createHorizontalBox();
        b10.add(Box.createHorizontalGlue());
        JLabel label = new JLabel("Table contents can be selected and copied in to, e.g., Excel.");
        b10.add(label);
        b10.add(Box.createHorizontalStrut(20));

        JLabel label1 = new JLabel("# Dependencies = " + model.getResults(false).size());
        b10.add(label1);
        b10.add(Box.createHorizontalGlue());

        javax.swing.Timer timer = new javax.swing.Timer(1000,
                e -> label1.setText("# Dependencies = " + model.getResults(false).size()));
        timer.start();

        tableBox.add(b10, BorderLayout.SOUTH);

        setLabelTexts();

        Box a4 = Box.createVerticalBox();
        histogramPanelDep = new JPanel();
        histogramPanelDep.setLayout(new BorderLayout());
        histogramPanelDep.setBorder(new EmptyBorder(10, 10, 10, 10));
        histogramPanelDep.add(createHistogramPanel(model.getResults(false)), BorderLayout.CENTER);
        a4.add(histogramPanelDep);

        Box a5 = Box.createHorizontalBox();
        a5.add(Box.createHorizontalGlue());
        a5.add(fractionDepLabelDep);
        a4.add(a5);

        Box a6 = Box.createHorizontalBox();
        a6.add(Box.createHorizontalGlue());
        a6.add(ksLabelDep);
        a4.add(a6);

        Box a7 = Box.createHorizontalBox();
        a7.add(Box.createHorizontalGlue());
        a7.add(binomialPLabelDep);
        a4.add(a7);

        Box a9 = Box.createHorizontalBox();
        a9.add(Box.createHorizontalGlue());
        a9.add(andersonDarlingPLabelDep);
        a4.add(a9);

        Box a10 = Box.createHorizontalBox();
        a10.add(Box.createHorizontalGlue());
        a10.add(fisherCombinedPLabelDep);
        a4.add(a10);

        Box a11 = Box.createHorizontalBox();
        a11.add(Box.createHorizontalGlue());
        a11.add(fdrCutoffLabelDep);
        a4.add(a11);

        JPanel checkMarkovPanel = new JPanel(new BorderLayout());
        checkMarkovPanel.add(new PaddingPanel(tableBox), BorderLayout.CENTER);
        checkMarkovPanel.add(new PaddingPanel(a4), BorderLayout.EAST);

        return checkMarkovPanel;
    }

    /**
     * Sorts the table by the specified column in either ascending or descending order.
     *
     * @param sortCol The index of the column to sort by.
     * @param indep   {@code true} if sorting the independent table, {@code false} if sorting the dependent table.
     */
    private void sortByColumn(int sortCol, boolean indep) {
        if (sortCol == this.getLastSortCol()) {
            this.setSortDir(-1 * this.getSortDir());
        } else {
            this.setSortDir(1);
        }

        this.setLastSortCol(sortCol);
        model.getResults(indep).sort(Comparator.comparing(
                IndependenceResult::getFact));

        tableModelIndep.fireTableDataChanged();
        tableModelDep.fireTableDataChanged();

        invalidate();
        repaint();
    }

    /**
     * Sets the text of various JLabels in the class.
     */
    private void setLabelTexts() {
        if (ksLabelIndep == null) {
            ksLabelIndep = new JLabel();
        }

        if (ksLabelDep == null) {
            ksLabelDep = new JLabel();
        }

        if (binomialPLabelIndep == null) {
            binomialPLabelIndep = new JLabel();
        }

        if (binomialPLabelDep == null) {
            binomialPLabelDep = new JLabel();
        }

        if (andersonDarlingPLabelIndep == null) {
            andersonDarlingPLabelIndep = new JLabel();
        }

        if (andersonDarlingPLabelDep == null) {
            andersonDarlingPLabelDep = new JLabel();
        }

        if (fisherCombinedLabelIndep == null) {
            fisherCombinedLabelIndep = new JLabel();
        }

        if (fisherCombinedPLabelDep == null) {
            fisherCombinedPLabelDep = new JLabel();
        }

        if (fractionDepLabelIndep == null) {
            fractionDepLabelIndep = new JLabel();
        }

        if (fractionDepLabelDep == null) {
            fractionDepLabelDep = new JLabel();
        }

        ksLabelIndep.setText("P-value of KS Uniformity Test = "
                + ((Double.isNaN(model.getMarkovCheck().getKsPValue(true))
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(model.getMarkovCheck().getKsPValue(true)))));
        ksLabelDep.setText("P-value of KS Uniformity Test = "
                + ((Double.isNaN(model.getMarkovCheck().getKsPValue(false))
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(model.getMarkovCheck().getKsPValue(false)))));

        andersonDarlingPLabelIndep.setText("P-value of the Anderson-Darling test = "
                + ((Double.isNaN(model.getMarkovCheck().getAndersonDarlingP(true))
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(model.getMarkovCheck().getAndersonDarlingP(true)))));
        andersonDarlingPLabelDep.setText("P-value of the Anderson-Darling test = "
                + ((Double.isNaN(model.getMarkovCheck().getAndersonDarlingP(false))
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(model.getMarkovCheck().getAndersonDarlingP(false)))));
        fisherCombinedLabelIndep.setText("Fisher combined p = "
                + ((Double.isNaN(model.getMarkovCheck().getFisherCombinedP(true))
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(model.getMarkovCheck().getFisherCombinedP(true)))));
        fisherCombinedPLabelDep.setText("Fisher combined p = "
                + ((Double.isNaN(model.getMarkovCheck().getFisherCombinedP(false))
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(model.getMarkovCheck().getFisherCombinedP(false)))));
        binomialPLabelIndep.setText("P-value of Binomial Test = "
                + ((Double.isNaN(model.getMarkovCheck().getBinomialPValue_(true))
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(model.getMarkovCheck().getBinomialPValue_(true)))));
        binomialPLabelDep.setText("P-value of Binomial Test = "
                + ((Double.isNaN(model.getMarkovCheck().getBinomialPValue_(false))
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(model.getMarkovCheck().getBinomialPValue_(false)))));
        fractionDepLabelIndep.setText("Fraction dependent = "
                + ((Double.isNaN(model.getMarkovCheck().getFractionDependent(true))
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(model.getMarkovCheck().getFractionDependent(true)))));
        fractionDepLabelDep.setText("Fraction dependent = "
                + ((Double.isNaN(model.getMarkovCheck().getFractionDependent(false))
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(model.getMarkovCheck().getFractionDependent(false)))));

        if (fdrCutoffLabelIndep == null) {
            fdrCutoffLabelIndep = new JLabel();
        }

        if (fdrCutoffLabelDep == null) {
            fdrCutoffLabelDep = new JLabel();
        }

        double fdrCutoffIndep = fdrCutoff(model.getMarkovCheck().getResults(true));
        double fdrCutoffDep = fdrCutoff(model.getMarkovCheck().getResults(false));

        fdrCutoffLabelIndep.setText("FDR p-value cutoff = "
                + ((Double.isNaN(fdrCutoffIndep)
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(fdrCutoffIndep))));
        fdrCutoffLabelDep.setText("FDR p-value cutoff = "
                + ((Double.isNaN(fdrCutoffDep)
                ? "-"
                : NumberFormatUtil.getInstance().getNumberFormat().format(fdrCutoffDep))));

        conditioningLabelIndep.setText("Tests graphical predictions of Indep(X, Y | " + conditioningSetTypeJComboBox.getSelectedItem() + ")");
        conditioningLabelDep.setText("Tests graphical predictions of Dep(X, Y | " + conditioningSetTypeJComboBox.getSelectedItem() + ")");
    }

    /**
     * Returns the FDR p-value cutoff for the given results at the alpha level of the model's independence test, or NaN
     * if the test does not support an alpha level or the cutoff cannot be computed.
     *
     * @param results The results whose p-values are to be used.
     * @return The FDR p-value cutoff, or NaN.
     */
    private double fdrCutoff(List<IndependenceResult> results) {
        try {
            double alpha = model.getMarkovCheck().getIndependenceTest().getAlpha();
            return model.getMarkovCheck().getFdrCutoff(alpha, results, false);
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    private int getLastSortCol() {
        return this.lastSortCol;
    }

    /**
     * Sets the last sort column for the table.
     *
     * @param lastSortCol The last sort column. Must be between 0 and 4 (inclusive).
     * @throws IllegalArgumentException If the last sort column is out of range.
     */
    private void setLastSortCol(int lastSortCol) {
        if (lastSortCol < 0 || lastSortCol > 4) {
            throw new IllegalArgumentException();
        }

        this.lastSortCol = lastSortCol;
    }

    /**
     * Returns the sort direction for the table column.
     *
     * @return The sort direction for the table column. Must be either 1 (ascending) or -1 (descending).
     */
    private int getSortDir() {
        return this.sortDir;
    }

    /**
     * Sets the sort direction for the specified column in the table.
     *
     * @param sortDir The sort direction to set. Must be either 1 (ascending) or -1 (descending).
     * @throws IllegalArgumentException If the sort direction is not valid.
     */
    private void setSortDir(int sortDir) {
        if (!(sortDir == 1 || sortDir == -1)) {
            throw new IllegalArgumentException();
        }

        this.sortDir = sortDir;
    }

    /**
     * Creates a histogram panel to display the results.
     *
     * @param results The list of IndependenceResult objects to display in the histogram.
     * @return The Box containing the histogram panel.
     */
    private Box createHistogramPanel(List<IndependenceResult> results) {
        if (results.isEmpty()) {
            return Box.createVerticalBox();
        }

        HistogramPanel view = getHistogramPanel(results);
        Box box = Box.createVerticalBox();
        box.add(view);
        return box;
    }

    /**
     * Returns the data type of the data set.
     */
    private DataType getDataType() {
        DataModel dataSet = model.getDataModel();

        if (dataSet.isContinuous() && !(dataSet instanceof ICovarianceMatrix)) {
            return DataType.Continuous;
        } else if (dataSet.isDiscrete()) {
            return DataType.Discrete;
        } else if (dataSet.isMixed()) {
            return DataType.Mixed;
        } else if (dataSet instanceof ICovarianceMatrix) {
            return DataType.Covariance;
        } else {
            return null;
        }
    }

    /**
     * Refreshes the test list in the GUI.
     */
    private void refreshTestList() {
        DataType dataType = getDataType();

        this.indTestJComboBox.removeAllItems();

        IndependenceTestModels registry = IndependenceTestModels.getInstance(experimentalToggle.includeExperimental());
        List<IndependenceTestModel> models = registry.getModels(dataType);

        for (IndependenceTestModel m : models) {
            if (m.getName().equals("Probabilistic Test")) continue;
            if (m.getName().equals("Blocks-Test-TS (Trek separation)")) continue;
            this.indTestJComboBox.addItem(m);
        }

        this.updatingTestModels = false;
        this.indTestJComboBox.setEnabled(this.indTestJComboBox.getItemCount() > 0);

        // Try to restore the last-used test class from the model
        String savedClassName = model.getIndependenceTestClass();

        IndependenceTestModel toSelect = null;

        if (savedClassName != null) {
            for (IndependenceTestModel m : models) {
                if (m.getIndependenceTest().clazz().getName().equals(savedClassName)) {
                    toSelect = m;
                    break;
                }
            }
        }

        // Fallback to the default model for this data type
        if (toSelect == null) {
            toSelect = registry.getDefaultModel(dataType);
        }

        indTestJComboBox.setSelectedItem(toSelect);
    }

    /**
     * Custom renderer for the cells of a JTable.
     */
    static class Renderer extends DefaultTableCellRenderer {

        private JTable table;
        private boolean selected;

        public Renderer() {
        }

        public void setValue(Object value) {
            if (value == null) return;

            if (selected) {
                setForeground(table.getSelectionForeground());
                setBackground(table.getSelectionBackground());
            } else {
                setForeground(table.getForeground());
                setBackground(table.getBackground());
            }

            if (value instanceof Double d) {
                setText(NumberFormatUtil.getInstance().getNumberFormat().format(d));
            } else {
                setText(value.toString());
            }
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            this.table = table;
            selected = isSelected;
            return super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
        }
    }
}
