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

package edu.cmu.tetrad.graph;

import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.search.utils.GraphSearchUtils;
import edu.cmu.tetrad.util.*;

import javax.swing.*;
import java.text.NumberFormat;
import java.util.*;

import static java.util.Collections.sort;

/**
 * <p>LayoutUtil class.</p>
 *
 * @author josephramsey
 * @version $Id: $Id
 */
public class LayoutUtil {

    // ---- Circle layout constants ----
    // Gap kept between the boxes of any two nodes, in pixels. Mirrors the
    // workbench's overlap margin so lib and GUI agree on what "not touching" means.
    private static final double NODE_GAP = 10.0;
    // The shortest an edge between two nodes of the circle may be, in pixels, measured from box to box along the
    // line between their centers. Without it the circle is only as large as keeps the boxes NODE_GAP apart, which
    // leaves an edge between neighbors about as long as its own arrowhead; with two or three nodes the whole
    // picture is cramped.
    private static final double MIN_EDGE_LENGTH = 50.0;
    // The largest radius the circle is given for the sake of MIN_EDGE_LENGTH alone. The minimum is for circles of
    // a few nodes; applied to every circle it would make the large ones nearly half again as wide (20 nodes: about
    // 800 pixels across instead of 560), so beyond this radius only the boxes' not overlapping sets the size, as
    // before.
    private static final double MIN_EDGE_LENGTH_MAX_RADIUS = 160.0;
    // Margin between the canvas edge and the nearest node box.
    private static final double LAYOUT_MARGIN = 20.0;

    // ---- Causal order layout constants ----
    // Gap between the boxes of neighboring nodes in a row, and between one row's boxes and the next row's, in
    // pixels.
    private static final double CAUSAL_ORDER_X_GAP = 25.0;
    private static final double CAUSAL_ORDER_Y_GAP = 30.0;

    // ---- Latent placement constants ----
    // Ring search steps outward from the anchor by RING_STEP until it finds a
    // spot whose box clears every other box by NODE_GAP, giving up after MAX_RINGS.
    private static final double LATENT_RING_STEP = 15.0;
    private static final int LATENT_MAX_RINGS = 30;
    private static final int LATENT_RING_SECTORS = 16;

    /**
     * Supplies the rendered box size of each node, so a layout can space nodes
     * by what they actually take up on screen. The GUI supplies display-node
     * sizes; headless callers use {@link #estimatedNodeSize()}.
     */
    public interface NodeSize {
        /**
         * Returns the width of the rendered box of the specified node in pixels.
         *
         * @param node the node for which the box width is to be determined
         * @return the width of the node's box in pixels
         */
        double width(Node node);

        /**
         * Returns the height of the rendered box of the given node in pixels.
         *
         * @param node the node whose box height is to be determined
         * @return the height of the node's box in pixels
         */
        double height(Node node);
    }

    /**
     * A size estimate for use when no display sizes are available: about 8 px
     * per character of the name plus padding, with the same 60 px floor and
     * ~30 px height the workbench's measured node boxes use.
     *
     * @return the estimate
     */
    public static NodeSize estimatedNodeSize() {
        return new NodeSize() {
            @Override
            public double width(Node node) {
                return Math.max(60.0, 8.0 * node.getName().length() + 14.0);
            }

            @Override
            public double height(Node node) {
                return 30.0;
            }
        };
    }

    /**
     * Constructor.
     */
    public LayoutUtil() {
    }

    /**
     * Arranges the nodes of the given graph in tiers based on their grouping
     * as defined in the provided knowledge object. Nodes not assigned to any
     * tier are arranged first, followed by nodes in each tier, with both groups
     * laid out in a 2D space with horizontal and vertical spacing. Latent nodes
     * are repositioned after arranging other nodes.
     *
     * @param graph    the graph whose nodes are to be arranged and positioned.
     * @param knowledge the knowledge object containing tier information and
     *                  ungrouped variables for the graph nodes.
     */
    public static void layoutByKnowledgeTiers(Graph graph, Knowledge knowledge) {
        if (knowledge.getNumTiers() == 0) {
            throw new IllegalArgumentException("There are no Tiers to arrange.");
        }
        int ySpace = 80;
        List<String> notInTier = knowledge.getVariablesNotInTiers();
        sort(notInTier);
        int x = 60;
        int y = 60;

        if (!notInTier.isEmpty()) {
            for (String name : notInTier) {
                Node node = graph.getNode(name);
                if (node != null) {
                    node.setCenterX(x);
                    node.setCenterY(y);
                    x += 90;
                }
            }
            y += ySpace;
        }

        for (int i = 0; i < knowledge.getNumTiers(); i++) {
            List<String> tier = knowledge.getTier(i);
            tier.sort(NaturalSort.naturalComparator());

            x = 60;
            for (String name : tier) {
                Node node = graph.getNode(name);
                if (node != null) {
                    node.setCenterX(x);
                    node.setCenterY(y);
                    x += 90;
                }
            }
            y += ySpace;
        }

        GraphSearchUtils.repositionLatents(graph);
        repositionLatents(graph);
    }

    /**
     * Returns the lag index encoded in a lagged variable name of the form {@code base:k} (as produced by
     * TsUtils.createLagData), or 0 if the name carries no integer lag suffix. Names whose suffix after the last colon
     * is not a non-negative integer are treated as unlagged rather than throwing.
     *
     * @param name the variable name.
     * @return the lag index, or 0.
     */
    public static int lagIndex(String name) {
        int i = name.lastIndexOf(':');
        if (i < 0 || i == name.length() - 1) return 0;
        String suffix = name.substring(i + 1);
        for (int k = 0; k < suffix.length(); k++) {
            if (!Character.isDigit(suffix.charAt(k))) return 0;
        }
        try {
            return Integer.parseInt(suffix);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Returns true if the graph is a lagged (time-series) graph, i.e., at least one node has a positive lag index
     * in its name. Such graphs should be laid out by {@link #layoutByKnowledgeIndices(Graph)}, with the current time
     * slice in the bottom row and each earlier lag in a row above, regardless of any knowledge tiers.
     *
     * @param graph the graph.
     * @return true if some node name has a lag suffix {@code :k} with k &gt; 0.
     */
    public static boolean isLaggedGraph(Graph graph) {
        for (Node node : graph.getNodes()) {
            if (lagIndex(node.getName()) > 0) return true;
        }
        return false;
    }

    /**
     * Arranges the nodes of the given graph in tiers based on numerical indices
     * derived from the node names, and positions them accordingly in a 2D layout.
     * The method processes the nodes to determine their tier, sorts them, and
     * spaces them in both horizontal and vertical directions. Latent nodes are
     * repositioned after arranging all other nodes.
     *
     * @param graph the graph whose nodes are to be arranged and positioned.
     */
    public static void layoutByKnowledgeIndices(Graph graph) {
        int maxLag = 0;

        for (Node node : graph.getNodes()) {
            int index = lagIndex(node.getName());

            if (index >= maxLag) {
                maxLag = index;
            }
        }

        List<List<Node>> tiers = new ArrayList<>();

        for (int i = 0; i <= maxLag; i++) {
            tiers.add(new ArrayList<>());
        }

        for (Node node : graph.getNodes()) {
            int index = lagIndex(node.getName());

            if (!tiers.get(index).contains(node)) {
                tiers.get(index).add(node);
            }
        }

        for (int i = 0; i <= maxLag; i++) {
            tiers.get(i).sort(NaturalSort.naturalComparator());
        }

        int ySpace = 80;
        int y = 60;

        for (int i = maxLag; i >= 0; i--) {
            List<Node> tier = tiers.get(i);
            int x = 60;

            for (Node node : tier) {
                node.setCenterX(x);
                node.setCenterY(y);
                x += 90;
            }

            y += ySpace;

        }

        GraphSearchUtils.repositionLatents(graph);
        repositionLatents(graph);
    }

    // ========================================================================
    // Progress listener interface (decouples layout from Swing)
    // ========================================================================

    /**
     * Callback interface for reporting layout progress. Implementations can
     * tie into Swing, a logger, or simply do nothing (headless use).
     */
    public interface LayoutProgressListener {
        /**
         * Reports the progress of a layout operation.
         *
         * @param percent the completion percentage of the layout process, ranging from 0 to 100
         * @param message a descriptive message providing additional information about the current state of progress
         */
        void onProgress(int percent, String message);

        /**
         * Determines if the layout operation has been canceled.
         *
         * @return {@code true} if the layout operation has been canceled, {@code false} otherwise.
         */
        boolean isCanceled();
    }

    /**
     * No-op listener for headless / non-GUI use.
     */
    public static class NoOpProgressListener implements LayoutProgressListener {

        /**
         * A no-operation implementation of the LayoutProgressListener interface.
         * This listener performs no actions and is intended for use in non-interactive
         * or headless environments where progress updates are unnecessary.
         */
        public NoOpProgressListener() {}

        @Override
        public void onProgress(int percent, String message) {
            // do nothing
        }

        @Override
        public boolean isCanceled() {
            return false;
        }
    }

    /**
     * Swing adapter that wraps a {@link ProgressMonitor}.
     */
    public static class SwingProgressListener implements LayoutProgressListener {
        private final ProgressMonitor monitor;

        /**
         * Constructs a SwingProgressListener instance. This listener acts as a Swing adapter
         * that wraps a {@link ProgressMonitor}, providing a visual progress indication for
         * tasks that report progress.
         *
         * The constructed {@link ProgressMonitor} is initialized with the following settings:
         * - No parent component (null).
         * - Title message: "Energy settling...".
         * - Initial note: "Energy = ?".
         * - Minimum progress value: 0.
         * - Maximum progress value: 100.
         * - Time to decide to pop up: 10 milliseconds.
         * - Time to pop up: 0 milliseconds.
         * - Initial progress: 0%.
         */
        public SwingProgressListener() {
            this.monitor = new ProgressMonitor(null, "Energy settling...",
                    "Energy = ?", 0, 100);
            monitor.setMillisToDecideToPopup(10);
            monitor.setMillisToPopup(0);
            monitor.setProgress(0);
        }

        @Override
        public void onProgress(int percent, String message) {
            monitor.setProgress(percent);
            monitor.setNote(message);
        }

        @Override
        public boolean isCanceled() {
            return monitor.isCanceled();
        }
    }

    // ========================================================================
    // Public static layout entry points
    // ========================================================================

    /**
     * <p>kamadaKawaiLayout.</p>
     *
     * @param graph               a {@link edu.cmu.tetrad.graph.Graph} object
     * @param randomlyInitialized a boolean
     * @param naturalEdgeLength   a double
     * @param springConstant      a double
     * @param stopEnergy          a double
     */
    public static void kamadaKawaiLayout(Graph graph, boolean randomlyInitialized,
                                         double naturalEdgeLength, double springConstant,
                                         double stopEnergy) {
        kamadaKawaiLayout(graph, randomlyInitialized, naturalEdgeLength,
                springConstant, stopEnergy, null);
    }

    /**
     * Overload that accepts an optional progress listener.
     *
     * @param graph               a {@link edu.cmu.tetrad.graph.Graph} object
     * @param randomlyInitialized a boolean
     * @param naturalEdgeLength   a double
     * @param springConstant      a double
     * @param stopEnergy          a double
     * @param listener            a {@link LayoutProgressListener}, or null for Swing default
     */
    public static void kamadaKawaiLayout(Graph graph, boolean randomlyInitialized,
                                         double naturalEdgeLength, double springConstant,
                                         double stopEnergy,
                                         LayoutProgressListener listener) {
        KamadaKawaiLayout layout = new KamadaKawaiLayout(graph);
        layout.setRandomlyInitialized(randomlyInitialized);
        layout.setNaturalEdgeLength(naturalEdgeLength);
        layout.setSpringConstant(springConstant);
        layout.setStopEnergy(stopEnergy);
        if (listener != null) {
            layout.setProgressListener(listener);
        }
        layout.doLayout();
    }

    /**
     * <p>fruchtermanReingoldLayout.</p>
     *
     * @param graph a {@link edu.cmu.tetrad.graph.Graph} object
     */
    public static void fruchtermanReingoldLayout(Graph graph) {
        fruchtermanReingoldLayout(graph, 0.0);
    }

    /**
     * Fruchterman-Reingold with a chosen natural edge length: the clearance between two node boxes at which the pull
     * along an edge and the push between its endpoints balance. Center to center, edges settle to roughly 100 pixels
     * for the boxes plus two to three times this value (on a 59-node measurement model: 20 gives a mean edge of
     * about 155 pixels, 40 about 185, 80 about 260); below about 40 the box size takes over and edges shorten little
     * further, and indicators stay grouped around their latents at every value. Zero or less means automatic, 20 +
     * 20 times the average degree; 20 to 40 keeps a latent measurement model compact.
     *
     * @param graph             the graph.
     * @param naturalEdgeLength the natural edge length in pixels, or 0 for automatic.
     */
    public static void fruchtermanReingoldLayout(Graph graph, double naturalEdgeLength) {
        FruchtermanReingoldLayout layout = new FruchtermanReingoldLayout(graph);
        layout.setNaturalEdgeLength(naturalEdgeLength);
        layout.doLayout();
    }

    /**
     * <p>arrangeByLayout.</p>
     *
     * @param graph  a {@link edu.cmu.tetrad.graph.Graph} object
     * @param layout a {@link java.util.HashMap} object
     */
    public static void arrangeByLayout(Graph graph, HashMap<String, PointXy> layout) {
        for (Node node : graph.getNodes()) {
            PointXy point = layout.get(node.getName());
            node.setCenter(point.getX(), point.getY());
        }
    }

    /**
     * The layouts that can serve as the default layout: the ones that need
     * nothing but the graph. See {@link #setDefaultLayout(DefaultLayout)}.
     */
    public enum DefaultLayout {

        /**
         * Richard's layout; see {@link #richardsLayout(Graph, NodeSize)}.
         */
        RICHARDS,

        /**
         * The circle; see {@link #circleLayout(Graph, NodeSize)}.
         */
        CIRCLE,

        /**
         * The square; see {@link #squareLayout(Graph)}.
         */
        SQUARE,

        /**
         * Fruchterman-Reingold; see {@link FruchtermanReingoldLayout}.
         */
        FRUCHTERMAN_REINGOLD,

        /**
         * Kamada-Kawai, with its standard parameters (natural edge length 80, spring constant 0.2, stop energy 1,
         * not randomly initialized); see {@link #kamadaKawaiLayout(Graph, boolean, double, double, double)}.
         */
        KAMADA_KAWAI,

        /**
         * Rows by causal order; see {@link #layoutByCausalOrder(Graph, NodeSize)}.
         */
        CAUSAL_ORDER
    }

    /**
     * The layout used by {@link #defaultLayout(Graph)} and
     * {@link #defaultLayoutConditional(Graph)}. Richard's layout unless an
     * application sets another; the Tetrad interface sets it from the user's
     * choice in the Layout menu.
     */
    private static volatile DefaultLayout defaultLayout = DefaultLayout.RICHARDS;

    /**
     * Returns the layout used for graphs that have not been laid out.
     *
     * @return the default layout.
     */
    public static DefaultLayout getDefaultLayout() {
        return LayoutUtil.defaultLayout;
    }

    /**
     * Sets the layout used for graphs that have not been laid out, for this
     * process. It starts as Richard's layout.
     *
     * @param layout the default layout; null for Richard's layout.
     */
    public static void setDefaultLayout(DefaultLayout layout) {
        LayoutUtil.defaultLayout = layout == null ? DefaultLayout.RICHARDS : layout;
    }

    /**
     * Whether the default layout works from the graph alone, without reading the positions the nodes already
     * have, so that running it a second time gives what running it once gives. This is so for Richard's layout
     * and for rows by causal order. It is not so for the force-directed layouts (Fruchterman-Reingold and
     * Kamada-Kawai), which start from the positions the nodes have, and it is not claimed for the circle and the
     * square, which place a latent by the positions of its neighbors.
     *
     * @return true if the default layout does not read the positions of the nodes.
     */
    public static boolean defaultLayoutIgnoresPositions() {
        DefaultLayout layout = LayoutUtil.defaultLayout;
        return layout == DefaultLayout.RICHARDS || layout == DefaultLayout.CAUSAL_ORDER;
    }

    /**
     * Arranges the nodes using the default layout unless they all have
     * positions already.
     *
     * @param graph the graph to be arranged.
     */
    public static void defaultLayoutConditional(Graph graph) {
        if (!isLaidOut(graph)) {
            defaultLayout(graph);
        }
    }

    /**
     * Arranges the nodes using Richard's layout unless they all have
     * positions already. The force-directed layouts start from this, not from
     * the default layout, which may be one of them.
     */
    private static void seedLayoutConditional(Graph graph) {
        if (!isLaidOut(graph)) {
            richardsLayout(graph);
        }
    }

    private static boolean isLaidOut(Graph graph) {
        for (Node node : graph.getNodes()) {
            if (node.getCenterX() == -1 || node.getCenterY() == -1) {
                return false;
            }
        }

        return true;
    }

    /**
     * Arranges the nodes in the graph by the default layout (see
     * {@link #setDefaultLayout(DefaultLayout)}), with estimated node sizes.
     *
     * @param graph the graph to be arranged.
     */
    public static void defaultLayout(Graph graph) {
        defaultLayout(graph, estimatedNodeSize());
    }

    /**
     * Arranges the nodes in the graph by the default layout (see
     * {@link #setDefaultLayout(DefaultLayout)}), with the given node sizes
     * for the layouts that use them.
     *
     * @param graph the graph to be arranged.
     * @param size  supplies the rendered box size of each node.
     */
    public static void defaultLayout(Graph graph, NodeSize size) {
        switch (LayoutUtil.defaultLayout) {
            case CIRCLE -> circleLayout(graph, size);
            case SQUARE -> squareLayout(graph);
            case FRUCHTERMAN_REINGOLD -> fruchtermanReingoldLayout(graph);
            // A default layout runs wherever a graph arrives without positions, so never with a progress monitor.
            case KAMADA_KAWAI -> kamadaKawaiLayout(graph, false, 80.0, 0.2, 1.0, new NoOpProgressListener());
            case CAUSAL_ORDER -> layoutByCausalOrder(graph, size);
            default -> richardsLayout(graph, size);
        }
    }

    /**
     * Arranges the nodes in the graph in a circle, using an estimate of each
     * node's rendered size. See {@link #circleLayout(Graph, NodeSize)}.
     *
     * @param graph the graph to be arranged.
     */
    public static void circleLayout(Graph graph) {
        circleLayout(graph, estimatedNodeSize());
    }

    /**
     * Arranges the non-latent nodes in a circle just large enough that no two
     * node boxes overlap and, for a circle of a few nodes, an edge between any two of them would be at least
     * {@code MIN_EDGE_LENGTH} long from box to box (see {@code MIN_EDGE_LENGTH_MAX_RADIUS}), places each latent
     * near its adjacent nodes without
     * overlapping anything, and shifts the result so the bounding box of all
     * node boxes sits at ({@code LAYOUT_MARGIN}, {@code LAYOUT_MARGIN}) — i.e.
     * comfortably in the top-left of the canvas.
     *
     * <p>The radius is chosen from the node boxes: two boxes at angles a and b
     * on a circle of radius r are separated by r|cos a − cos b| horizontally
     * and r|sin a − sin b| vertically, and are apart if either separation
     * exceeds the corresponding box extent plus the gap. The smallest such r is
     * computed for every pair (not only neighbors — with wide labels and few
     * nodes, the node across the circle is the binding one), and the radius is
     * the largest of those.
     *
     * <p>The edge between two nodes runs along the line between their centers,
     * which are r times the unit-circle distance d between their angles apart,
     * and the part of it inside a w by h box is the lesser of (w / 2) / |ux|
     * and (h / 2) / |uy| for the line's unit direction (ux, uy). The direction
     * does not depend on r, so the smallest r that leaves the edge the minimum
     * length is (minimum + the two parts inside the boxes) / d.
     *
     * @param graph the graph to be arranged.
     * @param size  supplies each node's rendered box size.
     */
    public static void circleLayout(Graph graph, NodeSize size) {
        if (graph == null) {
            return;
        }

        List<Node> ring = new ArrayList<>();

        for (Node node : graph.getNodes()) {
            if (node.getNodeType() != NodeType.LATENT) {
                ring.add(node);
            }
        }

        ring.sort(NaturalSort.naturalComparator());
        int n = ring.size();

        if (n > 0) {
            double[] angle = new double[n];
            double step = 2.0 * Math.PI / n;

            for (int i = 0; i < n; i++) {
                angle[i] = 1.5 * Math.PI + i * step; // start from 12 o'clock
            }

            double radius = 0.0;
            double edgeRadius = 0.0;

            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    double wNeed = (size.width(ring.get(i)) + size.width(ring.get(j))) / 2.0 + NODE_GAP;
                    double hNeed = (size.height(ring.get(i)) + size.height(ring.get(j))) / 2.0 + NODE_GAP;

                    double dcos = Math.abs(Math.cos(angle[i]) - Math.cos(angle[j]));
                    double dsin = Math.abs(Math.sin(angle[i]) - Math.sin(angle[j]));

                    double byWidth = dcos > 1e-9 ? wNeed / dcos : Double.POSITIVE_INFINITY;
                    double byHeight = dsin > 1e-9 ? hNeed / dsin : Double.POSITIVE_INFINITY;
                    double pairRadius = Math.min(byWidth, byHeight);

                    if (Double.isFinite(pairRadius)) {
                        radius = Math.max(radius, pairRadius);
                    }

                    // Large enough also that an edge between these two would not be too short.
                    double d = Math.hypot(dcos, dsin);

                    if (d > 1e-9) {
                        double inside = boxExit(size.width(ring.get(i)), size.height(ring.get(i)), dcos / d, dsin / d)
                                        + boxExit(size.width(ring.get(j)), size.height(ring.get(j)), dcos / d, dsin / d);
                        edgeRadius = Math.max(edgeRadius, (MIN_EDGE_LENGTH + inside) / d);
                    }
                }
            }

            radius = Math.max(radius, Math.min(edgeRadius, MIN_EDGE_LENGTH_MAX_RADIUS));

            // Provisional center; the whole layout is shifted to the margin below.
            // Positions are rounded to integers, which can shave a pixel off the
            // binding pair's separation, so verify the box constraint on the rounded
            // positions and grow the radius by a pixel at a time until it holds.
            double cx = radius, cy = radius;

            for (int attempt = 0; attempt < 100; attempt++) {
                for (int i = 0; i < n; i++) {
                    ring.get(i).setCenter((int) Math.round(cx + radius * Math.cos(angle[i])),
                            (int) Math.round(cy + radius * Math.sin(angle[i])));
                }

                if (ringClears(ring, size)) {
                    break;
                }

                radius += 1.0;
                cx = radius;
                cy = radius;
            }
        }

        repositionLatents(graph, size);
        shiftToMargin(graph, size);
    }

    /**
     * @return how far it is from the center of a box of the given width and height to its boundary, along the
     * direction with the given components (both nonnegative, not both zero).
     */
    private static double boxExit(double width, double height, double ux, double uy) {
        double byWidth = ux > 1e-9 ? width / 2.0 / ux : Double.POSITIVE_INFINITY;
        double byHeight = uy > 1e-9 ? height / 2.0 / uy : Double.POSITIVE_INFINITY;
        return Math.min(byWidth, byHeight);
    }

    /**
     * @return true if every pair of ring nodes' boxes, at their current integer
     * centers, is separated by at least {@code NODE_GAP} on some axis.
     */
    private static boolean ringClears(List<Node> ring, NodeSize size) {
        for (int i = 0; i < ring.size(); i++) {
            Node a = ring.get(i);

            for (int j = i + 1; j < ring.size(); j++) {
                Node b = ring.get(j);
                double needX = (size.width(a) + size.width(b)) / 2.0 + NODE_GAP;
                double needY = (size.height(a) + size.height(b)) / 2.0 + NODE_GAP;

                if (Math.abs(a.getCenterX() - b.getCenterX()) < needX
                        && Math.abs(a.getCenterY() - b.getCenterY()) < needY) {
                    return false;
                }
            }
        }

        return true;
    }

    /**
     * Translates every node so that the bounding box of all node boxes has its
     * top-left corner at ({@code LAYOUT_MARGIN}, {@code LAYOUT_MARGIN}).
     *
     * @param graph the graph
     * @param size  supplies each node's rendered box size
     */
    private static void shiftToMargin(Graph graph, NodeSize size) {
        double minLeft = Double.POSITIVE_INFINITY;
        double minTop = Double.POSITIVE_INFINITY;

        for (Node node : graph.getNodes()) {
            minLeft = Math.min(minLeft, node.getCenterX() - size.width(node) / 2.0);
            minTop = Math.min(minTop, node.getCenterY() - size.height(node) / 2.0);
        }

        if (!Double.isFinite(minLeft) || !Double.isFinite(minTop)) {
            return;
        }

        int dx = (int) Math.round(LAYOUT_MARGIN - minLeft);
        int dy = (int) Math.round(LAYOUT_MARGIN - minTop);

        if (dx == 0 && dy == 0) {
            return;
        }

        for (Node node : graph.getNodes()) {
            node.setCenter(node.getCenterX() + dx, node.getCenterY() + dy);
        }
    }

    /**
     * <p>squareLayout.</p>
     *
     * @param graph a {@link edu.cmu.tetrad.graph.Graph} object
     */
    public static void squareLayout(Graph graph) {
        List<Node> nodes = new ArrayList<>(graph.getNodes());

        nodes.sort(NaturalSort.naturalComparator());

        int bufferx = 70;
        int buffery = 50;
        int spacex = 70;
        int spacey = 50;

        int side = nodes.size() / 4;

        if (nodes.size() % 4 != 0) {
            side++;
        }

        for (int i = 0; i < side; i++) {
            if (i >= nodes.size()) {
                break;
            }
            Node node = nodes.get(i);
            node.setCenterX(bufferx + spacex * i);
            node.setCenterY(buffery);
        }

        for (int i = 0; i < side; i++) {
            if (i + side >= nodes.size()) {
                break;
            }
            Node node = nodes.get(i + side);
            node.setCenterX(bufferx + spacex * side);
            node.setCenterY(buffery + i * spacey);
        }

        for (int i = 0; i < side; i++) {
            if (i + 2 * side >= nodes.size()) {
                break;
            }
            Node node = nodes.get(i + 2 * side);
            node.setCenterX(bufferx + spacex * (side - i));
            node.setCenterY(buffery + spacey * side);
        }

        for (int i = 0; i < side; i++) {
            if (i + 3 * side >= nodes.size()) {
                break;
            }
            Node node = nodes.get(i + 3 * side);
            node.setCenterX(bufferx);
            node.setCenterY(buffery + spacey * (side - i));
        }

        repositionLatents(graph);
    }

    /**
     * Lays the graph out in rows by causal order, using an estimate of each node's rendered size. See
     * {@link #layoutByCausalOrder(Graph, NodeSize)}.
     *
     * @param graph a {@link edu.cmu.tetrad.graph.Graph} object
     */
    public static void  layoutByCausalOrder(Graph graph) {
        layoutByCausalOrder(graph, estimatedNodeSize());
    }

    /**
     * Lays the graph out in rows by causal order: the nodes with no parents in the top row, then the nodes all of
     * whose parents are above, and so on down. The nodes within each row are ordered to reduce edge crossings, by
     * the ordering step of Richard's layout. Each row is centered on the widest row. (The rows used to all start
     * at the left margin, so that a row of one or two nodes sat at the far left above or below a wide row, and the
     * edges between them ran at a long slant.)
     *
     * <p>The nodes of a row are spaced by their own box widths, with {@code CAUSAL_ORDER_X_GAP} between neighbors,
     * and the rows by the tallest box, with {@code CAUSAL_ORDER_Y_GAP} between rows. (Every node used to be
     * allowed 80 pixels whatever its label, so that nodes with long names overlapped.) For boxes of the default
     * size, 60 by 30, the spacing is what it was.
     *
     * @param graph a {@link edu.cmu.tetrad.graph.Graph} object
     * @param size  supplies each node's rendered box size.
     */
    public static void layoutByCausalOrder(Graph graph, NodeSize size) {
        List<Node> allNodes = graph.getNodes();
        Map<Node, Integer> nodeIndex = new HashMap<>();
        for (int i = 0; i < allNodes.size(); i++) nodeIndex.put(allNodes.get(i), i);

        // A deterministic start, in the graph's node order; then the rows are ordered to reduce the crossings of
        // the edges between them, as in Richard's layout. (The rows used to come out in hash order.)
        List<List<Node>> tiers = new ArrayList<>();

        for (List<Node> tier : getTiers(graph)) {
            List<Node> sorted = new ArrayList<>(tier);
            sorted.sort(Comparator.comparingInt(nodeIndex::get));
            tiers.add(sorted);
        }

        layoutInCenteredRows(orderTiers(graph, allNodes, tiers).tiers(), size);
    }

    /**
     * Places the given rows of nodes one under another, top row first, each row centered on the widest row. The
     * nodes of a row are spaced by their own box widths, with {@code CAUSAL_ORDER_X_GAP} between neighbors, and the
     * rows by the tallest box of all, with {@code CAUSAL_ORDER_Y_GAP} between rows; an empty row takes no space.
     * This is the arrangement of the causal order layout, and of any other layout that sorts the nodes into rows
     * (the workbench's distance-from-selected layout, for one).
     *
     * @param tiers the rows, top row first; nodes not in any row are not moved.
     * @param size  supplies each node's rendered box size.
     */
    public static void layoutInCenteredRows(List<List<Node>> tiers, NodeSize size) {
        double[] tierWidths = new double[tiers.size()];
        double widest = 0.0;
        double tallest = 0.0;

        for (int t = 0; t < tiers.size(); t++) {
            List<Node> tier = tiers.get(t);

            for (Node node : tier) {
                tierWidths[t] += size.width(node);
                tallest = Math.max(tallest, size.height(node));
            }

            tierWidths[t] += CAUSAL_ORDER_X_GAP * Math.max(0, tier.size() - 1);
            widest = Math.max(widest, tierWidths[t]);
        }

        // The center line of the first row leaves the same space above it as there is between rows.
        double y = CAUSAL_ORDER_Y_GAP + tallest / 2.0;

        for (int t = 0; t < tiers.size(); t++) {
            // The left edge of this row, then of each node in turn.
            double left = LAYOUT_MARGIN + (widest - tierWidths[t]) / 2.0;

            for (Node node : tiers.get(t)) {
                double width = size.width(node);
                node.setCenter((int) Math.round(left + width / 2.0), (int) Math.round(y));
                left += width + CAUSAL_ORDER_X_GAP;
            }

            if (!tiers.get(t).isEmpty()) {
                y += tallest + CAUSAL_ORDER_Y_GAP;
            }
        }
    }

    /**
     * Finds the set of nodes which have no children, followed by the set of
     * their parents, then the set of the parents' parents, and so on.  The
     * result is returned as a List of Lists.
     *
     * @return the tiers of this digraph.
     */
    private static List<List<Node>> getTiers(Graph graph) {
        Set<Node> found = new HashSet<>();
        List<List<Node>> tiers = new LinkedList<>();

        // first copy all the nodes into 'notFound'.
        Set<Node> notFound = new HashSet<>(graph.getNodes());

        // repeatedly run through the nodes left in 'notFound'.  If any node
        // has all of its parents already in 'found', then add it to the
        // getModel tier.
        while (!notFound.isEmpty()) {
            List<Node> thisTier = new LinkedList<>();

            for (Node node : notFound) {
                List<Node> nodesInTo = graph.getNodesInTo(node, Endpoint.ARROW);
                nodesInTo.removeAll(graph.getNodesOutTo(node, Endpoint.ARROW));

                if (found.containsAll(nodesInTo)) {
                    thisTier.add(node);
                }
            }

            if (thisTier.isEmpty()) {
                tiers.add(new ArrayList<>(notFound));
                break;
            }

            // shift all the nodes in this tier from 'notFound' to 'found'.
            thisTier.forEach(notFound::remove);
            found.addAll(thisTier);

            // add the getModel tier to the list of tiers.
            tiers.add(thisTier);
        }

        return tiers;
    }

    //==================== Richard's layout ==============================//

    /**
     * Tiers by causal depth, like {@link #getTiers(Graph)}, but for graphs
     * whose directed structure may be cyclic. The parent relation is the
     * same (nodes with an arrow into a node, less those the node also has an
     * arrow into, so two-cycles and bidirected edges do not count). A
     * depth-first search from the parentless nodes, in graph node order,
     * finds the back edges; with those set aside the relation is acyclic,
     * and each node's tier is its longest-path depth in what remains. For
     * an acyclic graph there are no back edges and the tiers are those of
     * {@link #getTiers(Graph)}.
     */
    private static List<List<Node>> getTiersBreakingCycles(Graph graph) {
        List<Node> nodes = graph.getNodes();
        Map<Node, Integer> index = new HashMap<>();
        for (int i = 0; i < nodes.size(); i++) index.put(nodes.get(i), i);

        List<List<Integer>> children = new ArrayList<>();
        boolean[] hasParent = new boolean[nodes.size()];
        for (int i = 0; i < nodes.size(); i++) children.add(new ArrayList<>());

        for (int i = 0; i < nodes.size(); i++) {
            Node node = nodes.get(i);
            Set<Node> parents = new HashSet<>(graph.getNodesInTo(node, Endpoint.ARROW));
            graph.getNodesOutTo(node, Endpoint.ARROW).forEach(parents::remove);
            parents.remove(node);

            for (Node p : parents) {
                Integer pi = index.get(p);
                if (pi == null) continue;
                children.get(pi).add(i);
                hasParent[i] = true;
            }
        }

        for (List<Integer> c : children) sort(c);

        int[] tier = layerBreakingCycles(children, hasParent);

        int numTiers = 0;
        for (int t : tier) numTiers = Math.max(numTiers, t + 1);

        List<List<Node>> tiers = new ArrayList<>();
        for (int t = 0; t < numTiers; t++) tiers.add(new ArrayList<>());
        for (int i = 0; i < nodes.size(); i++) tiers.get(tier[i]).add(nodes.get(i));

        return tiers;
    }

    /**
     * Longest-path layering of a directed graph given by child lists, after
     * setting aside the back edges of a depth-first search (iterative, so
     * deep graphs do not overflow the stack). The search starts from the
     * parentless nodes first, in index order, then from any node not yet
     * reached, which happens only for cycles with no parentless ancestor.
     *
     * @return the tier of each node, zero-based.
     */
    static int[] layerBreakingCycles(List<List<Integer>> children, boolean[] hasParent) {
        int n = children.size();
        int[] state = new int[n];        // 0 = unvisited, 1 = on the stack, 2 = done
        int[] next = new int[n];         // next child position to look at
        int[] finished = new int[n];     // nodes in order of finishing
        int numFinished = 0;
        List<Set<Integer>> back = new ArrayList<>();
        for (int i = 0; i < n; i++) back.add(new HashSet<>());

        int[] stack = new int[n];

        for (int pass = 0; pass < 2; pass++) {
            for (int root = 0; root < n; root++) {
                if (state[root] != 0) continue;
                if (pass == 0 && hasParent[root]) continue;

                int top = 0;
                stack[top] = root;
                state[root] = 1;

                while (top >= 0) {
                    int u = stack[top];
                    List<Integer> ch = children.get(u);

                    if (next[u] < ch.size()) {
                        int v = ch.get(next[u]++);

                        if (state[v] == 0) {
                            state[v] = 1;
                            stack[++top] = v;
                        } else if (state[v] == 1) {
                            back.get(u).add(v);
                        }
                    } else {
                        state[u] = 2;
                        finished[numFinished++] = u;
                        top--;
                    }
                }
            }
        }

        // Reverse finishing order is a topological order once the back
        // edges are set aside.
        int[] tier = new int[n];

        for (int k = n - 1; k >= 0; k--) {
            int u = finished[k];

            for (int v : children.get(u)) {
                if (back.get(u).contains(v)) continue;
                tier[v] = Math.max(tier[v], tier[u] + 1);
            }
        }

        return tier;
    }

    /**
     * Arranges the graph the way Richard lays out a graph for presentation:
     * layered by causal depth, with each layer shifted a bit further right
     * than the one above it, so that the flow reads down and to the right,
     * and with within-layer orderings chosen by barycenter sweeps to reduce
     * edge crossings. Node sizes are estimated; see
     * {@link #richardsLayout(Graph, NodeSize)} to supply real display sizes.
     *
     * @param graph the graph to be arranged.
     */
    public static void richardsLayout(Graph graph) {
        richardsLayout(graph, estimatedNodeSize());
    }

    /**
     * Richard's layout with the given node sizes and default spacing: a
     * 30 px horizontal gap between node boxes, 90 px between layer
     * centerlines, and a 50 px rightward shear per layer.
     *
     * @param graph the graph to be arranged.
     * @param size  supplies the rendered box size of each node.
     */
    public static void richardsLayout(Graph graph, NodeSize size) {
        richardsLayout(graph, size, 30.0, 90.0, 50.0, true);
    }

    /**
     * Richard's layout, fully parameterized.
     *
     * <p>The method is deterministic: the same graph in the same node order
     * gives the same layout every time. It proceeds in four steps:</p>
     *
     * <ol>
     * <li><b>Layering.</b> Nodes are assigned to layers by causal depth
     * using the directed structure only (each node goes in the first layer
     * where all of the nodes with arrows into it are already placed). If
     * the directed structure has cycles, one edge per cycle found by a
     * depth-first search is set aside for the layering, so those edges, and
     * only those, are drawn pointing up; everything downstream of a cycle is
     * still layered by depth. For PAGs this means
     * an edge like x o-&gt; y places y below x, which matches the
     * "y is not an ancestor of x" reading of the arrowhead.</li>
     * <li><b>Crossing reduction.</b> Alternating down and up barycenter
     * sweeps reorder each layer by the mean position of its neighbors in the
     * adjacent layer, and after each sweep every layer is walked and any two
     * adjacent nodes whose exchange reduces the crossing count are exchanged,
     * until no exchange helps (the transpose step of Gansner et al.), which
     * removes the crossings the barycenter sort alone leaves behind. The
     * barycenter of a node is the mean position of its neighbors in the
     * sweep direction; all edge types vote here, including edges that span
     * more than one layer. The ordering with the fewest straight-line
     * crossings seen over all sweeps is kept. Crossings are counted here with
     * every layer spread over the same width; after the coordinates are
     * assigned and sheared, neighbors in a layer are exchanged once more
     * wherever that reduces the crossings of the edges as actually placed,
     * which matters for edges that span more than one layer; this is done
     * before and again after the nudge described below.</li>
     * <li><b>Coordinate assignment.</b> Within each layer, nodes are packed
     * by their actual box widths, then pulled toward the mean x of their
     * neighbors over several relaxation passes, preserving the layer order
     * and minimum separation, so children line up under their parents.</li>
     * <li><b>Shear.</b> Each layer is shifted right by
     * {@code shearPerLayer * layerIndex}, so exogenous variables sit at the
     * upper left and downstream variables render down and to the right.</li>
     * </ol>
     *
     * @param graph         the graph to be arranged.
     * @param size          supplies the rendered box size of each node.
     * @param xGap          horizontal gap kept between node boxes in a layer.
     * @param yGap          vertical distance between layer centerlines.
     * @param shearPerLayer rightward shift added per layer of depth.
     */
    public static void richardsLayout(Graph graph, NodeSize size, double xGap,
                                      double yGap, double shearPerLayer) {
        richardsLayout(graph, size, xGap, yGap, shearPerLayer, true);
    }

    /**
     * Richard's layout, with the nudge pass switchable. When {@code nudge}
     * is false, the post-processing step that moves nodes sideways off the
     * straight lines of long edges is skipped.
     *
     * @param graph         the graph to be arranged.
     * @param size          supplies the rendered box size of each node.
     * @param xGap          horizontal gap kept between node boxes in a layer.
     * @param yGap          vertical distance between layer centerlines.
     * @param shearPerLayer rightward shift added per layer of depth.
     * @param nudge         whether to nudge nodes off long edge lines.
     */
    public static void richardsLayout(Graph graph, NodeSize size, double xGap,
                                      double yGap, double shearPerLayer, boolean nudge) {
        if (graph == null) return;

        List<Node> allNodes = graph.getNodes();
        Map<Node, Integer> nodeIndex = new HashMap<>();
        for (int i = 0; i < allNodes.size(); i++) nodeIndex.put(allNodes.get(i), i);

        // Unattached variables are set aside and placed in a block at the
        // top right, so the main layout can hug the upper left.
        Set<Node> attached = new HashSet<>();

        for (Edge e : graph.getEdges()) {
            if (e.getNode1() != e.getNode2()) {
                attached.add(e.getNode1());
                attached.add(e.getNode2());
            }
        }

        List<Node> isolated = new ArrayList<>();

        for (Node n : allNodes) {
            if (!attached.contains(n)) isolated.add(n);
        }

        List<List<Node>> tiers = getTiersBreakingCycles(graph);
        for (List<Node> tier : tiers) tier.removeAll(isolated);
        tiers.removeIf(List::isEmpty);

        if (tiers.isEmpty()) {
            placeIsolatedGrid(isolated, size, LAYOUT_MARGIN, xGap);
            return;
        }

        // Deterministic start: order each tier by the graph's node order.
        for (List<Node> tier : tiers) tier.sort(Comparator.comparingInt(nodeIndex::get));

        // Nodes joined within a tier by edges that do not determine depth
        // (o-o, ---, <->, and any cyclic remainder) would otherwise sit in
        // one row with those edges drawn along it. Split each such tier
        // into sub-rows so that no edge joins two nodes in the same row.
        tiers = splitTiersForSameTierEdges(graph, tiers, nodeIndex);

        // Order each tier to reduce edge crossings; see orderTiers.
        TierOrder order = orderTiers(graph, allNodes, tiers);
        tiers = order.tiers();
        Map<Node, Integer> tierOf = order.tierOf();
        Map<Node, List<Node>> upNbrs = order.upNbrs();
        Map<Node, List<Node>> downNbrs = order.downNbrs();
        CrossIndex index = order.index();
        boolean trackCrossings = order.trackCrossings();

        // Coordinate assignment: pack each tier by real widths, then pull
        // nodes toward the mean x of their neighbors, preserving order and
        // separation, so children line up under their parents.
        Map<Node, Double> x = new HashMap<>();

        for (List<Node> tier : tiers) {
            double cx = 0.0;

            for (int i = 0; i < tier.size(); i++) {
                Node n = tier.get(i);
                double half = size.width(n) / 2.0;
                cx += half;
                x.put(n, cx);
                cx += half + xGap;
            }
        }

        for (int pass = 0; pass < 6; pass++) {
            boolean downPass = pass % 2 == 0;

            for (int ti = 0; ti < tiers.size(); ti++) {
                int t = downPass ? ti : tiers.size() - 1 - ti;
                List<Node> tier = tiers.get(t);
                int m = tier.size();

                double[] desired = new double[m];

                for (int i = 0; i < m; i++) {
                    Node n = tier.get(i);
                    List<Node> nbrs = downPass ? upNbrs.get(n) : downNbrs.get(n);

                    if (nbrs.isEmpty()) {
                        nbrs = new ArrayList<>(upNbrs.get(n));
                        nbrs.addAll(downNbrs.get(n));
                    }

                    if (nbrs.isEmpty()) {
                        desired[i] = x.get(n);
                    } else {
                        double s = 0.0;
                        for (Node q : nbrs) s += x.get(q);
                        desired[i] = s / nbrs.size();
                    }
                }

                // Two feasible placements -- one biased right, one biased
                // left -- averaged. Both satisfy every separation
                // constraint, and the constraints are linear, so the
                // average does too.
                double[] right = new double[m];
                double[] left = new double[m];

                for (int i = 0; i < m; i++) {
                    double minX = (i == 0) ? Double.NEGATIVE_INFINITY
                            : right[i - 1] + size.width(tier.get(i - 1)) / 2.0
                              + xGap + size.width(tier.get(i)) / 2.0;
                    right[i] = Math.max(desired[i], minX);
                }

                for (int i = m - 1; i >= 0; i--) {
                    double maxX = (i == m - 1) ? Double.POSITIVE_INFINITY
                            : left[i + 1] - size.width(tier.get(i + 1)) / 2.0
                              - xGap - size.width(tier.get(i)) / 2.0;
                    left[i] = Math.min(desired[i], maxX);
                }

                for (int i = 0; i < m; i++) {
                    x.put(tier.get(i), (right[i] + left[i]) / 2.0);
                }
            }
        }

        // Shear, then nudge nodes sideways so that no long edge's straight
        // line passes through a node box, then shift so the top-left node
        // box sits at the layout margin.
        for (int t = 0; t < tiers.size(); t++) {
            for (Node n : tiers.get(t)) {
                x.put(n, x.get(n) + t * shearPerLayer);
            }
        }

        // The ordering above counts crossings with every layer spread over
        // the same width; now that the nodes have their coordinates, an edge
        // spanning several layers may cross other edges than it did there.
        if (trackCrossings) {
            transposeByCoordinates(tiers, index, x, size);
        }

        if (nudge) {
            nudgeOffEdgeLines(tiers, index, trackCrossings, x, size, xGap);
        }

        // The nudge moves nodes, which can open exchanges that reduce the
        // crossings further; and an exchange can put a node back on an edge
        // line, so nudge once more afterwards.
        if (trackCrossings && nudge) {
            transposeByCoordinates(tiers, index, x, size);
            nudgeOffEdgeLines(tiers, index, true, x, size, xGap);
        }

        double minLeft = Double.POSITIVE_INFINITY;

        for (int t = 0; t < tiers.size(); t++) {
            for (Node n : tiers.get(t)) {
                minLeft = Math.min(minLeft, x.get(n) - size.width(n) / 2.0);
            }
        }

        double topHalf = 0.0;
        for (Node n : tiers.get(0)) topHalf = Math.max(topHalf, size.height(n) / 2.0);

        for (int t = 0; t < tiers.size(); t++) {
            double y = LAYOUT_MARGIN + topHalf + t * yGap;

            for (Node n : tiers.get(t)) {
                n.setCenterX((int) Math.round(x.get(n) - minLeft + LAYOUT_MARGIN));
                n.setCenterY((int) Math.round(y));
            }
        }

        if (!isolated.isEmpty()) {
            double maxRight = 0.0;

            for (Map.Entry<Node, Double> entry : x.entrySet()) {
                maxRight = Math.max(maxRight, entry.getValue() - minLeft
                        + LAYOUT_MARGIN + size.width(entry.getKey()) / 2.0);
            }

            placeIsolatedGrid(isolated, size, maxRight + 2 * xGap, xGap);
        }
    }

    /**
     * Orders the nodes within each of the given rows to reduce the crossings of the edges between rows, by the
     * ordering step of Richard's layout (see {@link #orderTiers(Graph, List, List)}). Edges within a row are not
     * counted. The given lists are not changed.
     *
     * @param graph the graph; every node in the rows must be one of its nodes.
     * @param rows  the rows, top first.
     * @return the rows, reordered, as new lists.
     */
    public static List<List<Node>> orderRowsToReduceCrossings(Graph graph, List<List<Node>> rows) {
        List<List<Node>> copies = new ArrayList<>();
        for (List<Node> row : rows) copies.add(new ArrayList<>(row));
        return orderTiers(graph, graph.getNodes(), copies).tiers();
    }

    /**
     * The result of {@link #orderTiers(Graph, List, List)}: the reordered tiers, and the bookkeeping built for
     * them, which Richard's layout goes on to use.
     */
    /**
     * How many tests of whether two edges cross the transpose step of the ordering may make for one layout,
     * each transpose step by coordinates, and each nudge. The tests are what Richard's layout spends its time
     * on for a graph of several hundred nodes, and their number grows a good deal faster than the square of the
     * number of edges, so a step that has made this many leaves the rest of its exchanges undone (the nudge:
     * chooses the remaining sides without counting crossings). The steps are counted, not timed, so the layout
     * of a graph is the same on every machine and every run. A graph of up to about 300 nodes and 600 edges
     * stays within all three and is laid out as before.
     */
    private static final long ORDERING_TESTS = 400_000_000L;
    private static final long COORDINATE_TESTS = 60_000_000L;
    private static final long NUDGE_TESTS = 20_000_000L;

    private record TierOrder(List<List<Node>> tiers, Map<Node, Integer> tierOf, Map<Node, List<Node>> upNbrs,
                             Map<Node, List<Node>> downNbrs, CrossIndex index, boolean trackCrossings) {
    }

    /**
     * Orders the nodes within each tier to reduce the crossings of the edges between tiers: alternating down and
     * up barycenter sweeps, twice from the same start, the second time with the transpose step after each sweep,
     * keeping the ordering with the fewest crossings seen. Crossings are counted with every tier spread over the
     * same width, which is exact for edges between neighboring tiers. This is the ordering step of Richard's
     * layout (see {@link #richardsLayout(Graph, NodeSize, double, double, double, boolean)}), also used by the
     * causal order layout.
     *
     * @param graph    the graph.
     * @param allNodes the nodes of the graph.
     * @param tiers    the tiers, in their starting order; the lists may be reordered.
     * @return the ordered tiers and the bookkeeping built for them.
     */
    private static TierOrder orderTiers(Graph graph, List<Node> allNodes, List<List<Node>> tiers) {
        Map<Node, Integer> tierOf = new HashMap<>();
        for (int t = 0; t < tiers.size(); t++) {
            for (Node n : tiers.get(t)) tierOf.put(n, t);
        }

        // Neighbor lists over all edges that connect different tiers. Every
        // edge type votes in the ordering; only the tier assignment above is
        // restricted to the directed structure.
        Map<Node, List<Node>> upNbrs = new HashMap<>();
        Map<Node, List<Node>> downNbrs = new HashMap<>();
        for (Node n : allNodes) {
            upNbrs.put(n, new ArrayList<>());
            downNbrs.put(n, new ArrayList<>());
        }

        List<Node[]> crossEdges = new ArrayList<>();

        for (Edge e : graph.getEdges()) {
            Node a = e.getNode1();
            Node b = e.getNode2();
            Integer ta = tierOf.get(a);
            Integer tb = tierOf.get(b);
            if (ta == null || tb == null || ta.intValue() == tb.intValue()) continue;
            Node hi = ta < tb ? a : b;
            Node lo = ta < tb ? b : a;
            downNbrs.get(hi).add(lo);
            upNbrs.get(lo).add(hi);
            crossEdges.add(new Node[]{hi, lo});
        }

        // Barycenter sweeps; keep the ordering with the fewest crossings.
        // Crossing counting is O(E^2), so above this many cross-tier edges
        // the sweeps still run but the keep-best bookkeeping, and the
        // transpose step that depends on counting, are skipped.
        final int maxEdgesForCrossingCounts = 2000;
        boolean trackCrossings = crossEdges.size() <= maxEdgesForCrossingCounts;

        // The cross-tier edges in array form, with the edges at each node, for
        // the crossing counts and the transpose step: exchanging two nodes
        // changes only crossings that involve an edge at one of them.
        CrossIndex index = new CrossIndex(allNodes, tierOf, crossEdges);
        index.allow(ORDERING_TESTS);

        int bestCrossings = trackCrossings
                ? index.countCrossings(index.normalizedPositions(tiers))
                : Integer.MAX_VALUE;
        List<List<Node>> bestTiers = copyTiers(tiers);
        List<List<Node>> startTiers = copyTiers(tiers);

        // Two runs of the sweeps from the same start, the second with the
        // transpose step after each sweep. The transpose step usually ends
        // lower, but it also changes the ordering the next sweep starts from,
        // and on some graphs that path ends higher; the best over both runs
        // is never worse than the sweeps alone. Without crossing counts
        // there is no transpose step and nothing to choose by, so one run.
        for (int run = 0; run < (trackCrossings ? 2 : 1); run++) {
            boolean transpose = run == 1;
            if (run > 0) tiers = copyTiers(startTiers);

            for (int sweep = 0; sweep < 12 && bestCrossings > 0; sweep++) {
                boolean downSweep = sweep % 2 == 0;

                for (int ti = 0; ti < tiers.size(); ti++) {
                    int t = downSweep ? ti : tiers.size() - 1 - ti;
                    List<Node> tier = tiers.get(t);
                    if (tier.size() < 2) continue;

                    Map<Node, Double> pos = normalizedPositions(tiers);
                    Map<Node, Double> key = new HashMap<>();

                    for (Node n : tier) {
                        List<Node> nbrs = downSweep ? upNbrs.get(n) : downNbrs.get(n);

                        if (nbrs.isEmpty()) {
                            nbrs = new ArrayList<>(upNbrs.get(n));
                            nbrs.addAll(downNbrs.get(n));
                        }

                        if (nbrs.isEmpty()) {
                            key.put(n, pos.get(n));
                        } else {
                            double s = 0.0;
                            for (Node m : nbrs) s += pos.get(m);
                            key.put(n, s / nbrs.size());
                        }
                    }

                    tier.sort(Comparator.comparingDouble(key::get));
                }

                // The barycenter sort does not look at crossings, so it can leave
                // a layer where exchanging two neighbors would remove some (ties
                // in the barycenter, above all). Exchange adjacent nodes while
                // that strictly reduces the count.
                if (transpose) {
                    transposeTiers(tiers, index);
                }

                if (trackCrossings) {
                    int c = index.countCrossings(index.normalizedPositions(tiers));

                    if (c < bestCrossings) {
                        bestCrossings = c;
                        bestTiers = copyTiers(tiers);
                    }
                }
            }
        }

        if (trackCrossings) {
            tiers = bestTiers;
        }

        return new TierOrder(tiers, tierOf, upNbrs, downNbrs, index, trackCrossings);
    }

    /**
     * Places unattached variables in a top-aligned grid, roughly square,
     * in reading order, starting at the given left edge.
     */
    private static void placeIsolatedGrid(List<Node> isolated, NodeSize size,
                                          double startX, double xGap) {
        if (isolated.isEmpty()) return;

        int cols = (int) Math.ceil(Math.sqrt(isolated.size()));
        double y = LAYOUT_MARGIN;
        int i = 0;

        while (i < isolated.size()) {
            double cx = startX;
            double rowHeight = 0.0;

            for (int c = 0; c < cols && i < isolated.size(); c++, i++) {
                Node n = isolated.get(i);
                double half = size.width(n) / 2.0;
                cx += half;
                n.setCenterX((int) Math.round(cx));
                n.setCenterY((int) Math.round(y + size.height(n) / 2.0));
                cx += half + xGap;
                rowHeight = Math.max(rowHeight, size.height(n));
            }

            y += rowHeight + 20.0;
        }
    }

    /**
     * Post-processing: where a straight edge spanning two or more layers
     * would pass through (or too close to) the box of a node in an
     * intermediate layer, the node is pushed sideways until the line
     * clears its box. For each node, the forbidden horizontal intervals
     * from all such edge lines crossing its row are merged, and the node
     * moves to one end of the block it sits in: the end at which its own
     * edges cross fewer other edges, then, on a tie, the nearer end, then,
     * on a tie, the end given by the parity of the layer, which staggers
     * chains whose skip edges would otherwise be drawn on top of them.
     * (With more cross-layer edges than crossings are counted for, only the
     * last two rules apply.) After each round
     * of moves, within-layer order and minimum separation are re-imposed,
     * and the process repeats until there are no violations or the round
     * limit is reached, so clearance is best effort in crowded regions.
     */
    private static void nudgeOffEdgeLines(List<List<Node>> tiers, CrossIndex index, boolean countCrossings,
                                          Map<Node, Double> x, NodeSize size, double xGap) {
        // The positions and widths as arrays by node, and the layers as arrays of nodes; the positions are
        // written back to x at the end. An edge line crossing a layer forbids an interval of the same half
        // width to a given node wherever it crosses, so each layer keeps the crossing points of the lines
        // through it, sorted, once for all of its nodes, rather than a sorted list of intervals per node; the
        // intervals merged for a node are the same ones, in the same order. Changed 2026-12-8: with a list of
        // intervals per node, this step took 12 seconds for a graph of 3000 nodes and 6000 edges.
        int numTiers = tiers.size();
        int[][] tierIds = new int[numTiers][];
        double[] xs = index.positions(tiers, x);
        double[] width = new double[index.numNodes()];

        for (int t = 0; t < numTiers; t++) {
            List<Node> tier = tiers.get(t);
            tierIds[t] = new int[tier.size()];

            for (int i = 0; i < tier.size(); i++) {
                int v = index.id(tier.get(i));
                tierIds[t][i] = v;
                width[v] = size.width(tier.get(i));
            }
        }

        double[][] lines = new double[numTiers][];
        int[] numLines = new int[numTiers];
        index.allow(NUDGE_TESTS);

        for (int round = 0; round < 12; round++) {
            Arrays.fill(numLines, 0);

            for (int e = 0; e < index.numEdges(); e++) {
                int hi = index.hi(e);
                int lo = index.lo(e);
                int tHi = index.tierOf(hi);
                int tLo = index.tierOf(lo);
                if (tLo - tHi < 2) continue;

                double xHi = xs[hi];
                double xLo = xs[lo];

                for (int t = tHi + 1; t < tLo; t++) {
                    // Where the straight edge crosses this layer's centerline.
                    double segX = xHi + (xLo - xHi) * (t - tHi) / (double) (tLo - tHi);

                    if (lines[t] == null) {
                        lines[t] = new double[16];
                    } else if (numLines[t] == lines[t].length) {
                        lines[t] = Arrays.copyOf(lines[t], 2 * lines[t].length);
                    }

                    lines[t][numLines[t]++] = segX;
                }
            }

            boolean moved = false;

            for (int t = 0; t < numTiers; t++) {
                int k = numLines[t];
                if (k == 0) continue;

                double[] line = lines[t];
                Arrays.sort(line, 0, k);

                for (int v : tierIds[t]) {
                    // Merge the overlapping intervals, then find the component
                    // containing the node, if any.
                    double clearance = width[v] / 2.0 + xGap / 2.0;
                    double xv = xs[v];
                    double left = Double.NaN;
                    double right = Double.NaN;
                    double curLo = line[0] - clearance;
                    double curHi = line[0] + clearance;

                    for (int i = 1; i <= k; i++) {
                        if (i < k && line[i] - clearance <= curHi) {
                            curHi = Math.max(curHi, line[i] + clearance);
                        } else {
                            if (xv > curLo && xv < curHi) {
                                left = curLo;
                                right = curHi;
                                break;
                            }

                            if (i < k) {
                                curLo = line[i] - clearance;
                                curHi = line[i] + clearance;
                            }
                        }
                    }

                    if (Double.isNaN(left)) continue;

                    double moveLeft = xv - left;
                    double moveRight = right - xv;
                    double target;

                    // The side at which the node's own edges cross fewer other edges, if that can be counted
                    // and differs between the sides. Pushed to the wrong side, a node clears the lines through
                    // its row only to have every one of its edges cross them.
                    int crossLeft = -1;
                    int crossRight = -1;

                    if (countCrossings && index.hasEdges(v) && !index.spent()) {
                        crossLeft = index.crossingsAt(v, left, xs);
                        crossRight = index.crossingsAt(v, right, xs);
                    }

                    if (crossLeft != crossRight) {
                        target = crossLeft < crossRight ? left : right;
                    } else if (Math.abs(moveLeft - moveRight) < 1e-9) {
                        target = (t % 2 == 0) ? right : left;
                    } else {
                        target = moveLeft < moveRight ? left : right;
                    }

                    xs[v] = target;
                    moved = true;
                }
            }

            if (!moved) break;

            // Re-impose within-layer order and minimum separation, biased
            // as little as possible around the moved positions.
            for (int[] tier : tierIds) {
                int m = tier.length;
                if (m < 2) continue;

                double[] desired = new double[m];
                for (int i = 0; i < m; i++) desired[i] = xs[tier[i]];

                double[] right = new double[m];
                double[] left = new double[m];

                for (int i = 0; i < m; i++) {
                    double minX = (i == 0) ? Double.NEGATIVE_INFINITY
                            : right[i - 1] + width[tier[i - 1]] / 2.0
                              + xGap + width[tier[i]] / 2.0;
                    right[i] = Math.max(desired[i], minX);
                }

                for (int i = m - 1; i >= 0; i--) {
                    double maxX = (i == m - 1) ? Double.POSITIVE_INFINITY
                            : left[i + 1] - width[tier[i + 1]] / 2.0
                              - xGap - width[tier[i]] / 2.0;
                    left[i] = Math.min(desired[i], maxX);
                }

                for (int i = 0; i < m; i++) {
                    xs[tier[i]] = (right[i] + left[i]) / 2.0;
                }
            }
        }

        index.store(tiers, xs, x);
    }

    /**
     * Splits any tier containing edges between its own members into
     * sub-rows via greedy (Welsh-Powell) coloring, so that no edge joins
     * two nodes in the same row. In CPDAGs and PAGs, variables connected
     * only by edges that do not determine causal depth (o-o, ---, &lt;-&gt;)
     * share a tier, and without this step those edges would all be drawn
     * along the row, overlapping one another and the node boxes. The
     * sub-rows then take part in crossing minimization and coordinate
     * assignment like any other layer.
     */
    private static List<List<Node>> splitTiersForSameTierEdges(
            Graph graph, List<List<Node>> tiers, Map<Node, Integer> nodeIndex) {
        List<List<Node>> expanded = new ArrayList<>();

        for (List<Node> tier : tiers) {
            if (tier.size() < 2) {
                expanded.add(tier);
                continue;
            }

            Set<Node> members = new HashSet<>(tier);
            Map<Node, Set<Node>> adj = new HashMap<>();
            for (Node n : tier) adj.put(n, new HashSet<>());
            boolean anyEdges = false;

            for (Edge e : graph.getEdges()) {
                Node a = e.getNode1();
                Node b = e.getNode2();

                if (a != b && members.contains(a) && members.contains(b)) {
                    adj.get(a).add(b);
                    adj.get(b).add(a);
                    anyEdges = true;
                }
            }

            if (!anyEdges) {
                expanded.add(tier);
                continue;
            }

            // Highest degree first, ties by the graph's node order, so the
            // split is deterministic.
            List<Node> order = new ArrayList<>(tier);
            order.sort(Comparator.comparingInt((Node n) -> -adj.get(n).size())
                    .thenComparingInt(nodeIndex::get));

            Map<Node, Integer> color = new HashMap<>();
            int numColors = 0;

            for (Node n : order) {
                Set<Integer> used = new HashSet<>();

                for (Node m : adj.get(n)) {
                    Integer c = color.get(m);
                    if (c != null) used.add(c);
                }

                int c = 0;
                while (used.contains(c)) c++;
                color.put(n, c);
                numColors = Math.max(numColors, c + 1);
            }

            for (int c = 0; c < numColors; c++) {
                List<Node> subRow = new ArrayList<>();

                for (Node n : tier) {
                    if (color.get(n) == c) subRow.add(n);
                }

                expanded.add(subRow);
            }
        }

        return expanded;
    }

    /**
     * The position of each node within its tier, normalized to (0, 1) so
     * that tiers of different sizes are comparable.
     */
    private static Map<Node, Double> normalizedPositions(List<List<Node>> tiers) {
        Map<Node, Double> pos = new HashMap<>();

        for (List<Node> tier : tiers) {
            for (int i = 0; i < tier.size(); i++) {
                pos.put(tier.get(i), (i + 0.5) / tier.size());
            }
        }

        return pos;
    }

    /**
     * The transpose step: for each tier, walks the adjacent pairs and exchanges
     * the two nodes whenever that strictly reduces the number of crossings,
     * repeating over the tier until a full walk makes no exchange. Only the
     * crossings that involve an edge at one of the two nodes can change, so
     * those are what is counted, before and after the exchange, with straight
     * edges in (normalized position, tier) space as in countCrossings. The
     * tiers are modified in place.
     */
    private static void transposeTiers(List<List<Node>> tiers, CrossIndex index) {
        // Walks over one tier are capped, so a pathological tier cannot run
        // away; in practice a tier settles in a few walks.
        final int maxWalksPerTier = 20;

        // An exchange moves the two nodes into each other's places and leaves
        // every other position as it was, so the positions are kept up to
        // date here rather than worked out again from the tiers for each pair.
        double[] pos = index.normalizedPositions(tiers);

        for (List<Node> tier : tiers) {
            if (tier.size() < 2) continue;

            for (int walk = 0; walk < maxWalksPerTier; walk++) {
                boolean improved = false;

                for (int i = 0; i + 1 < tier.size(); i++) {
                    int u = index.id(tier.get(i));
                    int v = index.id(tier.get(i + 1));

                    // Nothing can change if neither node has a cross-tier edge.
                    if (!index.hasEdges(u) && !index.hasEdges(v)) continue;

                    // See ORDERING_TESTS.
                    if (index.spent()) return;

                    int before = index.crossingsInvolving(u, v, pos);

                    double pu = pos[u];
                    pos[u] = pos[v];
                    pos[v] = pu;
                    int after = index.crossingsInvolving(u, v, pos);

                    if (after < before) {
                        Node first = tier.get(i);
                        tier.set(i, tier.get(i + 1));
                        tier.set(i + 1, first);
                        improved = true;
                    } else {
                        pos[v] = pos[u];
                        pos[u] = pu;
                    }
                }

                if (!improved) break;
            }
        }
    }

    /**
     * The transpose step again, on the coordinates the nodes have been given
     * rather than on their ranks within their tiers. The ordering stage draws
     * every tier across the same width, which is exact for edges between
     * neighboring tiers (they cross according to order alone) but not for an
     * edge spanning several tiers, whose crossings depend on where the nodes
     * actually are. Here the tiers are walked down and then up, repeatedly;
     * two neighbors in a tier exchange places, keeping the stretch of the row
     * the two of them occupy, whenever that strictly reduces the number of
     * crossings of straight edges in (x, tier) space, until a full round
     * over all tiers makes no exchange. The tiers and x are modified in
     * place.
     */
    private static void transposeByCoordinates(List<List<Node>> tiers, CrossIndex index,
                                               Map<Node, Double> x, NodeSize size) {
        // Each exchange lowers the total count, so the rounds end on their
        // own; the cap is a guard.
        final int maxRounds = 20;

        double[] xs = index.positions(tiers, x);
        index.allow(COORDINATE_TESTS);

        for (int round = 0; round < maxRounds; round++) {
            boolean improved = false;
            boolean down = round % 2 == 0;

            for (int ti = 0; ti < tiers.size() && !index.spent(); ti++) {
                List<Node> tier = tiers.get(down ? ti : tiers.size() - 1 - ti);

                for (int i = 0; i + 1 < tier.size() && !index.spent(); i++) {
                    Node nodeU = tier.get(i);
                    Node nodeV = tier.get(i + 1);
                    int u = index.id(nodeU);
                    int v = index.id(nodeV);

                    if (!index.hasEdges(u) && !index.hasEdges(v)) continue;

                    int before = index.crossingsInvolving(u, v, xs);

                    double xu = xs[u];
                    double xv = xs[v];
                    double left = xu - size.width(nodeU) / 2.0;
                    double right = xv + size.width(nodeV) / 2.0;

                    xs[v] = left + size.width(nodeV) / 2.0;
                    xs[u] = right - size.width(nodeU) / 2.0;

                    if (index.crossingsInvolving(u, v, xs) < before) {
                        tier.set(i, nodeV);
                        tier.set(i + 1, nodeU);
                        improved = true;
                    } else {
                        xs[u] = xu;
                        xs[v] = xv;
                    }
                }
            }

            if (!improved || index.spent()) break;
        }

        index.store(tiers, xs, x);
    }

    /**
     * The cross-tier edges of a layout in array form: the nodes are numbered, each edge is the numbers of its
     * upper and lower nodes, and positions are arrays by node number. The crossing counts of the ordering, the
     * transpose steps and the nudge are done here. They used to look every position and tier up in a map by
     * node, for each of the two edges of each pair tested, and that took nearly all of the time of Richard's
     * layout for a graph of a few hundred nodes (26 seconds for 300 nodes and 600 edges). The pairs tested, the
     * arithmetic and so the counts are the same as before. Added 2026-12-8.
     */
    private static final class CrossIndex {
        private final Map<Node, Integer> ids = new HashMap<>();
        private final int[] hi;
        private final int[] lo;
        private final int[] tier;
        private final int[][] edgesAt;
        private final int[] mark;
        private int stamp = 0;
        private long allowance = Long.MAX_VALUE;

        /**
         * @param allNodes   the nodes of the graph.
         * @param tierOf     the tier of each node that is in a tier.
         * @param crossEdges the cross-tier edges, each as its upper node and its lower node.
         */
        private CrossIndex(List<Node> allNodes, Map<Node, Integer> tierOf, List<Node[]> crossEdges) {
            for (Node node : allNodes) this.ids.putIfAbsent(node, this.ids.size());

            int numNodes = this.ids.size();
            int numEdges = crossEdges.size();
            this.hi = new int[numEdges];
            this.lo = new int[numEdges];
            this.tier = new int[numNodes];
            this.mark = new int[numEdges];
            Arrays.fill(this.tier, -1);

            for (Map.Entry<Node, Integer> entry : tierOf.entrySet()) {
                Integer id = this.ids.get(entry.getKey());
                if (id != null) this.tier[id] = entry.getValue();
            }

            int[] degree = new int[numNodes];

            for (int e = 0; e < numEdges; e++) {
                this.hi[e] = this.ids.get(crossEdges.get(e)[0]);
                this.lo[e] = this.ids.get(crossEdges.get(e)[1]);
                degree[this.hi[e]]++;
                degree[this.lo[e]]++;
            }

            // The cross-tier edges at each node, in increasing order.
            this.edgesAt = new int[numNodes][];
            for (int v = 0; v < numNodes; v++) this.edgesAt[v] = new int[degree[v]];
            Arrays.fill(degree, 0);

            for (int e = 0; e < numEdges; e++) {
                this.edgesAt[this.hi[e]][degree[this.hi[e]]++] = e;
                this.edgesAt[this.lo[e]][degree[this.lo[e]]++] = e;
            }
        }

        private int id(Node node) {
            return this.ids.get(node);
        }

        private int numNodes() {
            return this.tier.length;
        }

        private int numEdges() {
            return this.hi.length;
        }

        private int hi(int edge) {
            return this.hi[edge];
        }

        private int lo(int edge) {
            return this.lo[edge];
        }

        private int tierOf(int node) {
            return this.tier[node];
        }

        private boolean hasEdges(int node) {
            return this.edgesAt[node].length > 0;
        }

        /**
         * Sets how many tests of whether two edges cross may be made from now on, by the counts for a pair of
         * nodes and for a node at a position, before {@link #spent()} is true. The count of all crossings is
         * not charged.
         */
        private void allow(long tests) {
            this.allowance = tests;
        }

        private boolean spent() {
            return this.allowance <= 0;
        }

        /**
         * The position of each node within its tier, normalized to (0, 1) so that tiers of different sizes are
         * comparable, as an array by node number.
         */
        private double[] normalizedPositions(List<List<Node>> tiers) {
            double[] pos = new double[numNodes()];

            for (List<Node> tier : tiers) {
                for (int i = 0; i < tier.size(); i++) {
                    pos[id(tier.get(i))] = (i + 0.5) / tier.size();
                }
            }

            return pos;
        }

        /**
         * The given positions of the nodes in the tiers, as an array by node number.
         */
        private double[] positions(List<List<Node>> tiers, Map<Node, Double> x) {
            double[] xs = new double[numNodes()];

            for (List<Node> tier : tiers) {
                for (Node node : tier) xs[id(node)] = x.get(node);
            }

            return xs;
        }

        /**
         * Writes the positions of the nodes in the tiers back from the array.
         */
        private void store(List<List<Node>> tiers, double[] xs, Map<Node, Double> x) {
            for (List<Node> tier : tiers) {
                for (Node node : tier) x.put(node, xs[id(node)]);
            }
        }

        /**
         * The number of the other edges, from the given one on, that the given edge crosses: straight edges in
         * (position, tier) space, edges sharing an endpoint not counted, and, if a stamp is given (not zero),
         * edges with that stamp that come before the given edge not counted either.
         */
        private int crossingsOf(int i, int from, int stamp, double[] pos) {
            int a = this.hi[i];
            int b = this.lo[i];
            double ax = pos[a];
            double ay = this.tier[a];
            double bx = pos[b];
            double by = this.tier[b];
            int count = 0;

            for (int j = from; j < this.hi.length; j++) {
                if (j == i) continue;

                // A pair of involved edges is seen from both sides; count it from one.
                if (stamp != 0 && this.mark[j] == stamp && j < i) continue;

                int c = this.hi[j];
                int d = this.lo[j];

                if (a == c || a == d || b == c || b == d) {
                    continue;
                }

                if (segmentsCross(ax, ay, bx, by, pos[c], this.tier[c], pos[d], this.tier[d])) {
                    count++;
                }
            }

            return count;
        }

        /**
         * Counts proper crossings between straight-line edges drawn in (position, tier) space. Edges sharing
         * an endpoint do not cross. O(E^2), fine at presentation scale.
         */
        private int countCrossings(double[] pos) {
            int count = 0;

            for (int i = 0; i < numEdges(); i++) {
                count += crossingsOf(i, i + 1, 0, pos);
            }

            return count;
        }

        /**
         * Counts the crossings among pairs of cross-tier edges of which at least one has u or v as an endpoint,
         * each pair once.
         */
        private int crossingsInvolving(int u, int v, double[] pos) {
            int stamp = ++this.stamp;
            for (int i : this.edgesAt[u]) this.mark[i] = stamp;
            for (int i : this.edgesAt[v]) this.mark[i] = stamp;
            this.allowance -= (long) (this.edgesAt[u].length + this.edgesAt[v].length) * numEdges();

            int count = 0;

            for (int i : this.edgesAt[u]) {
                count += crossingsOf(i, 0, stamp, pos);
            }

            for (int i : this.edgesAt[v]) {
                // An edge joining u and v is among the edges at u.
                if (this.hi[i] == u || this.lo[i] == u) continue;
                count += crossingsOf(i, 0, stamp, pos);
            }

            return count;
        }

        /**
         * The number of crossings the edges at v would have with the other cross-layer edges if v were at the
         * given x, with the other nodes where they are: straight edges in (x, tier) space, pairs sharing an
         * endpoint not counted. The positions are left as they were.
         */
        private int crossingsAt(int v, double xv, double[] x) {
            double saved = x[v];
            x[v] = xv;
            this.allowance -= (long) this.edgesAt[v].length * numEdges();
            int count = 0;

            for (int i : this.edgesAt[v]) {
                count += crossingsOf(i, 0, 0, x);
            }

            x[v] = saved;
            return count;
        }
    }

    private static boolean segmentsCross(double ax, double ay, double bx, double by,
                                         double cx, double cy, double dx, double dy) {
        double d1 = cross(cx - ax, cy - ay, bx - ax, by - ay);
        double d2 = cross(dx - ax, dy - ay, bx - ax, by - ay);
        double d3 = cross(ax - cx, ay - cy, dx - cx, dy - cy);
        double d4 = cross(bx - cx, by - cy, dx - cx, dy - cy);
        return d1 * d2 < 0 && d3 * d4 < 0;
    }

    private static double cross(double ux, double uy, double vx, double vy) {
        return ux * vy - uy * vx;
    }

    private static List<List<Node>> copyTiers(List<List<Node>> tiers) {
        List<List<Node>> copy = new ArrayList<>();
        for (List<Node> tier : tiers) copy.add(new ArrayList<>(tier));
        return copy;
    }

    /**
     * Arranges the nodes in the result graph according to their positions in
     * the source graph.
     *
     * @param resultGraph a {@link edu.cmu.tetrad.graph.Graph} object
     * @param sourceGraph a {@link edu.cmu.tetrad.graph.Graph} object
     * @return true if all the nodes were arranged, false if not.
     */
    public static boolean arrangeBySourceGraph(Graph resultGraph, Graph sourceGraph) {
        if (resultGraph == null) {
            throw new IllegalArgumentException("Graph must not be null.");
        }

        if (sourceGraph == null) {
            defaultLayoutConditional(resultGraph);
            return true;
        }

        boolean arrangedAll = true;

        // There is a source graph. Position the nodes in the
        // result graph correspondingly.
        for (Node o : resultGraph.getNodes()) {
            String name = o.getName();
            Node sourceNode = sourceGraph.getNode(name);

            if (sourceNode == null) {
                arrangedAll = false;
                continue;
            }

            o.setCenterX(sourceNode.getCenterX());
            o.setCenterY(sourceNode.getCenterY());
        }

        return arrangedAll;
    }

    /**
     * Repositions latent nodes in the given graph based on their non-latent
     * neighbors.
     *
     * @param graph the graph containing the nodes to be repositioned.
     */
    public static void repositionLatents(Graph graph) {
        repositionLatents(graph, estimatedNodeSize());
    }

    /**
     * Places each latent near its adjacent nodes without overlapping any other
     * node's box. A latent is anchored at the centroid of its measured
     * neighbors (falling back to all neighbors, then the graph center), and a
     * ring search then finds the nearest point whose box clears every
     * already-placed box by {@code NODE_GAP}. Ties are broken toward the
     * outside of the graph so the latent floats just off its cluster rather
     * than into the crowded interior. Latents with more measured neighbors are
     * placed first, and each placed latent becomes an obstacle for the rest.
     *
     * @param graph the graph containing the nodes to be repositioned.
     * @param size  supplies each node's rendered box size.
     */
    public static void repositionLatents(Graph graph, NodeSize size) {
        List<Node> latents = new ArrayList<>();
        List<Node> obstacles = new ArrayList<>();

        double gx = 0.0, gy = 0.0;
        int gc = 0;

        for (Node node : graph.getNodes()) {
            if (node.getNodeType() == NodeType.LATENT) {
                latents.add(node);
            } else {
                obstacles.add(node);
                gx += node.getCenterX();
                gy += node.getCenterY();
                gc++;
            }
        }

        if (gc > 0) {
            gx /= gc;
            gy /= gc;
        }

        latents.sort(Comparator.comparingInt((Node l) -> countMeasuredNeighbors(graph, l))
                .reversed().thenComparing(Node::getName));

        for (Node latent : latents) {
            positionLatentNode(graph, latent, obstacles, size, gx, gy);
            obstacles.add(latent);
        }
    }

    private static void positionLatentNode(Graph graph, Node latent, List<Node> obstacles,
                                           NodeSize size, double gx, double gy) {
        double ax = 0.0, ay = 0.0;
        int ac = 0;

        for (Node nb : graph.getAdjacentNodes(latent)) {
            if (nb.getNodeType() == NodeType.MEASURED) {
                ax += nb.getCenterX();
                ay += nb.getCenterY();
                ac++;
            }
        }

        if (ac == 0) {
            for (Node nb : graph.getAdjacentNodes(latent)) {
                ax += nb.getCenterX();
                ay += nb.getCenterY();
                ac++;
            }
        }

        if (ac == 0) {
            ax = gx;
            ay = gy;
            ac = 1;
        }

        ax /= ac;
        ay /= ac;

        // Sweep order starts at the outward direction; straight up if the anchor
        // is at the graph center.
        double ox = ax - gx, oy = ay - gy;
        double baseAngle = (Math.hypot(ox, oy) < 1e-6) ? -Math.PI / 2.0 : Math.atan2(oy, ox);

        double w = size.width(latent);
        double h = size.height(latent);
        double sector = 2.0 * Math.PI / LATENT_RING_SECTORS;

        for (int ring = 0; ring <= LATENT_MAX_RINGS; ring++) {
            double r = ring * LATENT_RING_STEP;
            int steps = (ring == 0) ? 1 : LATENT_RING_SECTORS;

            for (int s = 0; s < steps; s++) {
                // 0, +1, -1, +2, -2, ... sectors from the base angle.
                double offset = (s == 0) ? 0.0
                        : ((s % 2 == 1 ? 1 : -1) * ((s + 1) / 2)) * sector;
                double angle = baseAngle + offset;

                int cx = (int) Math.round(ax + r * Math.cos(angle));
                int cy = (int) Math.round(ay + r * Math.sin(angle));

                if (boxClearsAll(cx, cy, w, h, obstacles, size)) {
                    latent.setCenter(cx, cy);
                    return;
                }
            }
        }

        latent.setCenter((int) Math.round(ax), (int) Math.round(ay));
    }

    private static int countMeasuredNeighbors(Graph graph, Node node) {
        int count = 0;

        for (Node nb : graph.getAdjacentNodes(node)) {
            if (nb.getNodeType() == NodeType.MEASURED) {
                count++;
            }
        }

        return count;
    }

    /**
     * Returns true if a box of the given size centered at (x, y) is separated
     * from every obstacle's box by at least {@code NODE_GAP} on some axis.
     */
    private static boolean boxClearsAll(double x, double y, double w, double h,
                                        List<Node> obstacles, NodeSize size) {
        for (Node o : obstacles) {
            double needX = (w + size.width(o)) / 2.0 + NODE_GAP;
            double needY = (h + size.height(o)) / 2.0 + NODE_GAP;

            if (Math.abs(x - o.getCenterX()) < needX && Math.abs(y - o.getCenterY()) < needY) {
                return false;
            }
        }

        return true;
    }

    // ========================================================================
    // Kamada-Kawai layout
    // ========================================================================

    /**
     * Lays out a graph by placing springs between the nodes and letting the
     * system settle (one node at a time).
     *
     * @author josephramsey
     */
    public static final class KamadaKawaiLayout {

        /**
         * Step size for central-difference first partial derivative.
         */
        private static final double FIRST_PARTIAL_H = 1.e-4;

        /**
         * Step size for second partial derivative (finite-difference).
         */
        private static final double SECOND_PARTIAL_H = 1.e-2;

        /**
         * The graph being laid out.
         */
        private final Graph graph;

        /**
         * The list of nodes used to construct d, p, k, and l.
         */
        private List<Node> componentNodes;

        /**
         * Natural length of an edge.
         */
        private double naturalEdgeLength = 80.0;

        /**
         * Spring constant; higher for more elasticity.
         */
        private double springConstant = 0.5;

        /**
         * Node i is at (p[i][0], p[i][1]).
         */
        private double[][] p;

        /**
         * l[i][j] is the natural length of the spring between node i and
         * node j defined by L * d[i][j].
         */
        private double[][] l;

        /**
         * k[i][j] is the strength of the spring between node i and node j,
         * defined by K / (d[i][j] * d[i][j]).
         */
        private double[][] k;

        /**
         * Leftmost x coord minus 100.0 to lay out the next component.
         */
        private double leftmostX = -50.;

        /**
         * Progress listener (replaces Swing ProgressMonitor).
         */
        private LayoutProgressListener progressListener;

        /**
         * True if nodes should be initialized in random locations, false if
         * they should be initialized in their getModel locations.
         */
        private boolean randomlyInitialized;

        /**
         * The max delta at which the algorithm will stop settling.
         */
        private double stopEnergy = 1.0;

        //==============================CONSTRUCTORS===========================//

        /**
         * Constructs a new Kamada-Kawai layout for the given graph.
         *
         * @param graph the graph to be laid out.
         */
        public KamadaKawaiLayout(Graph graph) {
            if (graph == null) {
                throw new NullPointerException();
            }

            this.graph = GraphUtils.undirectedGraph(graph);
        }

        //============================PUBLIC METHODS==========================//

        /**
         * Lays out the graph.
         */
        public void doLayout() {
            seedLayoutConditional(this.graph);

            // Default to SwingProgressListener for backward compatibility.
            if (this.progressListener == null) {
                this.progressListener = new SwingProgressListener();
            }

            this.progressListener.onProgress(0, "Energy = ?");

            List<List<Node>> components = this.graph.paths().connectedComponents();

            components.sort((o1, o2) -> {
                int i1 = o1.size();
                int i2 = o2.size();
                return Integer.compare(i2, i1);
            });

            for (List<Node> component1 : components) {
                initialize(component1, isRandomlyInitialized());
                layoutComponent(component1);
            }

            this.progressListener.onProgress(100, "Done");
        }

        private boolean isRandomlyInitialized() {
            return this.randomlyInitialized;
        }

        /**
         * Sets whether the spring layout should start from a randomly
         * initialized position or from the getModel positions of the nodes.
         *
         * @param randomlyInitialized true for random start, false for current
         *                            positions.
         */
        public void setRandomlyInitialized(boolean randomlyInitialized) {
            this.randomlyInitialized = randomlyInitialized;
        }

        private double getStopEnergy() {
            return this.stopEnergy;
        }

        /**
         * Sets the max delta at which the algorithm will stop settling.
         *
         * @param stopEnergy the max delta at which the algorithm will stop.
         */
        public void setStopEnergy(double stopEnergy) {
            if (stopEnergy <= 0.0) {
                throw new IllegalArgumentException(
                        "Stop energy must be greater than zero.");
            }

            this.stopEnergy = stopEnergy;
        }

        private double getNaturalEdgeLength() {
            return this.naturalEdgeLength;
        }

        /**
         * Sets the natural length of an edge.
         *
         * @param naturalEdgeLength the natural length of an edge.
         */
        public void setNaturalEdgeLength(double naturalEdgeLength) {
            if (naturalEdgeLength < 0.0) {
                throw new IllegalArgumentException(
                        "Natural edge length should be greater than zero.");
            }

            this.naturalEdgeLength = naturalEdgeLength;
        }

        private double getSpringConstant() {
            return this.springConstant;
        }

        /**
         * Sets the spring constant; higher for more elasticity.
         *
         * @param springConstant the spring constant.
         */
        public void setSpringConstant(double springConstant) {
            if (springConstant < 0.0) {
                throw new IllegalArgumentException(
                        "Spring constant should be greater than zero.");
            }

            this.springConstant = springConstant;
        }

        /**
         * Sets the progress listener. Pass a {@link NoOpProgressListener} for
         * headless use.
         *
         * @param listener the listener to use.
         */
        public void setProgressListener(LayoutProgressListener listener) {
            this.progressListener = listener;
        }

        //============================PRIVATE METHODS=========================//

        /**
         * Initializes the layout for the given nodes.
         */
        private void initialize(List<Node> nodes, boolean randomlyInitialized) {
            setComponentNodes(Collections.unmodifiableList(nodes));

            this.p = new double[nodes.size()][2];
            int[][] d;
            this.l = new double[nodes.size()][nodes.size()];
            this.k = new double[nodes.size()][nodes.size()];

            if (randomlyInitialized) {
                for (int i = 0; i < nodes.size(); i++) {
                    this.p[i][0] = RandomUtil.getInstance().nextInt(600);
                    this.p[i][1] = RandomUtil.getInstance().nextInt(600);
                }
            } else {
                for (int i = 0; i < nodes.size(); i++) {
                    Node node = nodes.get(i);
                    this.p[i][0] = node.getCenterX();
                    this.p[i][1] = node.getCenterY();
                }
            }

            d = allPairsShortestPath();

            for (int i = 0; i < nodes.size(); i++) {
                for (int j = 0; j < nodes.size(); j++) {
                    if (i == j) {
                        continue;
                    }
                    this.l[i][j] = getNaturalEdgeLength() * d[i][j];
                }
            }

            for (int i = 0; i < nodes.size(); i++) {
                for (int j = 0; j < nodes.size(); j++) {
                    if (i == j) {
                        continue;
                    }
                    this.k[i][j] = getSpringConstant() / (d[i][j] * d[i][j]);
                }
            }
        }

        private void layoutComponent(List<Node> componentNodes) {
            setComponentNodes(componentNodes);
            optimize(getStopEnergy());
            shiftComponentToRight(componentNodes);
        }

        private void shiftComponentToRight(List<Node> componentNodes) {
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;

            for (int i = 0; i < componentNodes.size(); i++) {
                if (this.p[i][0] < minX) {
                    minX = this.p[i][0];
                }
                if (this.p[i][1] < minY) {
                    minY = this.p[i][1];
                }
            }

            this.leftmostX += 100.;

            for (int i = 0; i < componentNodes.size(); i++) {
                this.p[i][0] += this.leftmostX - minX;
                this.p[i][1] += 40.0 - minY;
            }

            for (int i = 0; i < componentNodes.size(); i++) {
                if (this.p[i][0] > this.leftmostX) {
                    this.leftmostX = this.p[i][0];
                }
            }

            for (int i = 0; i < componentNodes.size(); i++) {
                Node node = componentNodes.get(i);
                node.setCenterX((int) this.p[i][0]);
                node.setCenterY((int) this.p[i][1]);
            }
        }

        /**
         * Settles the nodes one at a time: the node with the largest energy
         * gradient is moved until its gradient is at most the cutoff, then
         * the next, until every node's gradient is at most the cutoff.
         * <p>
         * A node is moved by Newton's method where the energy is locally
         * convex in the node's position and down the gradient where it is
         * not, and a move is shortened until it lowers the energy. So the
         * energy falls with every move, and the settling cannot go round in
         * a cycle, as unguarded Newton steps can where the energy is not
         * convex. A node that cannot be moved to lower the energy is set
         * aside until some other node has moved. The number of moves is
         * capped as a last guard.
         */
        private void optimize(double deltaCutoff) {
            NumberFormat nf = NumberFormatUtil.getInstance().getNumberFormat();

            int n = getComponentNodes().size();
            double initialMaxDelta = -1.;
            boolean[] stuck = new boolean[n];
            int movesLeft = 200 * n + 1000;

            while (true) {
                if (this.progressListener.isCanceled()) {
                    return;
                }

                // The node with the largest gradient among those not set aside.
                int m = -1;
                double maxDelta = Double.NEGATIVE_INFINITY;

                for (int i = 0; i < n; i++) {
                    if (stuck[i]) {
                        continue;
                    }

                    double delta = delta(i);

                    if (delta > maxDelta) {
                        maxDelta = delta;
                        m = i;
                    }
                }

                if (m == -1 || maxDelta <= deltaCutoff) {
                    return;
                }

                if (initialMaxDelta == -1) {
                    initialMaxDelta = maxDelta;
                }

                int progress =
                        (int) (99.0 - 98.0 * maxDelta / (0.5 * initialMaxDelta));

                if (progress < 1) {
                    progress = 1;
                }

                if (progress > 99) {
                    progress = 99;
                }

                this.progressListener.onProgress(progress,
                        "Energy = " + nf.format(maxDelta));

                boolean moved = false;

                while (delta(m) > deltaCutoff) {
                    if (this.progressListener.isCanceled() || movesLeft-- <= 0) {
                        return;
                    }

                    if (!moveToLowerEnergy(m)) {
                        break;
                    }

                    moved = true;
                }

                if (moved) {
                    Arrays.fill(stuck, false);
                }

                // Still above the cutoff: it could not be moved further.
                if (delta(m) > deltaCutoff) {
                    stuck[m] = true;
                }
            }
        }

        /**
         * Moves node m once so as to lower the energy: by the Newton step if
         * the energy is convex in the node's position there, otherwise down
         * the gradient by a comparable distance; the step is halved until
         * the energy is lower than where it started.
         *
         * @return true if the node was moved; false if no step along that
         * direction lowers the energy, in which case it is left where it was.
         */
        private boolean moveToLowerEnergy(int m) {
            double gx = firstPartial(m, 0);
            double gy = firstPartial(m, 1);
            double hxx = secondPartial(m, 0, 0);
            double hxy = secondPartial(m, 0, 1);
            double hyy = secondPartial(m, 1, 1);
            double det = hxx * hyy - hxy * hxy;

            double dx;
            double dy;

            if (hxx > 0.0 && det > 1e-12) {
                dx = -(hyy * gx - hxy * gy) / det;
                dy = -(hxx * gy - hxy * gx) / det;
            } else {
                double scale = Math.max(Math.max(Math.abs(hxx), Math.abs(hyy)), 1e-6);
                dx = -gx / scale;
                dy = -gy / scale;
            }

            double x = this.p[m][0];
            double y = this.p[m][1];
            double energy = nodeEnergy(m);

            for (int halving = 0; halving < 30; halving++) {
                this.p[m][0] = x + dx;
                this.p[m][1] = y + dy;

                if (nodeEnergy(m) < energy) {
                    return true;
                }

                dx /= 2.0;
                dy /= 2.0;
            }

            this.p[m][0] = x;
            this.p[m][1] = y;
            return false;
        }

        /**
         * The energy of the springs at node m. The other springs do not
         * depend on where node m is, so differences of this are differences
         * of the total energy as node m moves.
         */
        private double nodeEnergy(int m) {
            double sum = 0.0;

            for (int j = 0; j < this.p.length; j++) {
                if (j == m) {
                    continue;
                }

                sum += 0.5 * this.k[m][j]
                        * TMath.pow(distance(m, j) - this.l[m][j], 2.0);
            }

            return sum;
        }

        private double delta(int i) {
            double partialX = firstPartial(i, 0);
            double partialY = firstPartial(i, 1);
            return TMath.sqrt(partialX * partialX + partialY * partialY);
        }

        /**
         * Central-difference first partial derivative of energy w.r.t.
         * p[i][var].
         */
        private double firstPartial(int i, int var) {
            double storedCoord = this.p[i][var];

            this.p[i][var] -= FIRST_PARTIAL_H;
            double energy1 = nodeEnergy(i);

            this.p[i][var] += 2.0 * FIRST_PARTIAL_H;
            double energy2 = nodeEnergy(i);

            this.p[i][var] = storedCoord;
            return (energy2 - energy1) / (2.0 * FIRST_PARTIAL_H);
        }

        /**
         * Finite-difference second partial derivative of energy.
         */
        private double secondPartial(int m, int i, int j) {
            double storedX = this.p[m][0];
            double storedY = this.p[m][1];

            this.p[m][i] += SECOND_PARTIAL_H;
            this.p[m][j] += SECOND_PARTIAL_H;
            double ff1 = nodeEnergy(m);

            this.p[m][j] -= 2 * SECOND_PARTIAL_H;
            double ff2 = nodeEnergy(m);

            this.p[m][i] -= 2 * SECOND_PARTIAL_H;
            this.p[m][j] += 2 * SECOND_PARTIAL_H;
            double ff3 = nodeEnergy(m);

            this.p[m][j] -= 2 * SECOND_PARTIAL_H;
            double ff4 = nodeEnergy(m);

            this.p[m][0] = storedX;
            this.p[m][1] = storedY;

            return (ff1 - ff2 - ff3 + ff4)
                    / (4.0 * SECOND_PARTIAL_H * SECOND_PARTIAL_H);
        }

        private double distance(int i, int j) {
            double x1 = this.p[i][0];
            double y1 = this.p[i][1];
            double x2 = this.p[j][0];
            double y2 = this.p[j][1];

            return TMath.sqrt(
                    (x1 - x2) * (x1 - x2) + (y1 - y2) * (y1 - y2));
        }

        /**
         * BFS-based all-pairs shortest path. O(n*(n+e)), better than
         * Floyd-Warshall O(n^3) for sparse graphs.
         */
        private int[][] allPairsShortestPath() {
            int n = getComponentNodes().size();
            int[][] dist = new int[n][n];
            int infinity = n * n;

            for (int[] row : dist) {
                Arrays.fill(row, infinity);
            }

            for (int source = 0; source < n; source++) {
                dist[source][source] = 0;
                Queue<Integer> queue = new LinkedList<>();
                queue.add(source);

                while (!queue.isEmpty()) {
                    int current = queue.poll();
                    Node currentNode = getComponentNodes().get(current);

                    for (int neighbor = 0; neighbor < n; neighbor++) {
                        if (neighbor == current) continue;
                        Node neighborNode = getComponentNodes().get(neighbor);

                        if (this.graph.getEdge(currentNode, neighborNode) != null
                                && dist[source][neighbor]
                                > dist[source][current] + 1) {
                            dist[source][neighbor] =
                                    dist[source][current] + 1;
                            queue.add(neighbor);
                        }
                    }
                }
            }

            return dist;
        }

        private List<Node> getComponentNodes() {
            return this.componentNodes;
        }

        private void setComponentNodes(List<Node> componentNodes) {
            this.componentNodes = componentNodes;
        }
    }

    // ========================================================================
    // Fruchterman-Reingold layout
    // ========================================================================

    /**
     * Lays out a graph by linearly summing repulsive force between all nodes
     * and attractive force between adjacent nodes.  Includes a linear cooling
     * schedule and early termination when the layout stabilizes.
     * <p>
     * Three departures from the textbook forces. Each node repels in
     * proportion to the square root of its degree plus one, so a leaf is
     * pushed less than a hub; each edge's pull is divided by the square root
     * of the smaller degree of its two endpoints, so edges inside densely
     * connected regions relax while an edge to a leaf keeps its full
     * strength; and both forces act on the clearance between the two nodes'
     * rendered boxes rather than on the distance between their centers, with
     * the push scaled by at least the box size, so the equilibrium the forces
     * find is one with no overlapping boxes whatever natural edge length is
     * asked for. A final pass separates any node boxes that still overlap,
     * and components are packed in rows under the largest one.
     *
     * @author josephramsey
     */
    public static final class FruchtermanReingoldLayout {

        /**
         * Average displacement per node below which the algorithm stops early.
         */
        private static final double CONVERGENCE_THRESHOLD = 0.01;

        /**
         * The graph being laid out.
         */
        private final Graph graph;

        /**
         * Array of edges for the graph.
         * The ith edge is edges[i][0] --> edges[i][1].
         */
        private int[][] edges;

        /**
         * The position of each node.
         * The position of the ith node is (pos[i][0], pos[i][1]).
         */
        private double[][] nodePosition;

        /**
         * The disposition of each node.
         * The disposition of the ith node is (disp[i][0], disp[i][1]).
         */
        private double[][] nodeDisposition;

        /**
         * Optimal distance between vertices.
         */
        private double optimalDistance = 100;

        /**
         * The natural edge length asked for, or 0 for the automatic choice from the average degree.
         */
        private double naturalEdgeLength = 0.0;

        /**
         * Sets the natural edge length: the clearance between two node boxes at which an edge's pull and its
         * endpoints' mutual push balance. Center-to-center, edges settle to roughly 100 pixels for the boxes plus two
         * to three times this value; below about 40 the box size takes over and edges shorten little further. See
         * {@link LayoutUtil#fruchtermanReingoldLayout(Graph, double)}. Zero or less means automatic: 20 + 20 times
         * the average degree of the graph, which grows with density and spreads a dense graph widely.
         *
         * @param naturalEdgeLength the length in pixels, or 0 for automatic.
         */
        public void setNaturalEdgeLength(double naturalEdgeLength) {
            this.naturalEdgeLength = naturalEdgeLength;
        }

        /**
         * Temperature.
         */
        private double temperature;

        /**
         * Initial temperature, stored so cooling can be computed relative to
         * it.
         */
        private double initialTemperature;

        /**
         * Leftmost x position to help layout components left to right.
         */
        private double leftmostX = -50.;

        /**
         * Gap in pixels kept between node boxes by the overlap pass, and the padding the clearance is measured from.
         */
        private static final double BOX_GAP = 12.0;

        /**
         * Smallest clearance the forces are evaluated at, in pixels: boxes that overlap repel as if this far apart,
         * which with the temperature clamp pushes them apart in a few iterations without a numerical blow-up.
         */
        private static final double MIN_CLEARANCE = 1.0;

        /**
         * Half the rendered width and height of each node in the current component, from the estimated node size.
         */
        private double[] halfWidth;
        private double[] halfHeight;

        /**
         * The distance the repulsion is scaled by: the natural edge length, but never less than the mean padded
         * box size of the component.
         */
        private double repulsionDistance = 100;

        /**
         * Gap in pixels between components, across and down.
         */
        private static final double COMPONENT_GAP = 100.0;

        /**
         * Top of the current row of components.
         */
        private double rowTop = 40.;

        /**
         * Bottom of the current row of components.
         */
        private double rowBottom = 40.;

        /**
         * The x position past which a component wraps to a new row; negative
         * until the first (largest) component has been placed.
         */
        private double rowLimit = -1.;

        //==============================CONSTRUCTORS===========================//

        /**
         * Constructs a new FruchtermanReingoldLayout for the given graph.
         *
         * @param graph the graph to be laid out.
         */
        public FruchtermanReingoldLayout(Graph graph) {
            if (graph == null) {
                throw new NullPointerException();
            }

            this.graph = graph;
        }

        //============================PUBLIC METHODS==========================//

        /**
         * Lays out the graph.
         */
        public void doLayout() {
            seedLayoutConditional(this.graph);

            List<List<Node>> components =
                    this.graph.paths().connectedComponents();

            components.sort((o1, o2) -> {
                int i1 = o1.size();
                int i2 = o2.size();
                return Integer.compare(i2, i1);
            });

            this.leftmostX = -50.;
            this.rowTop = 40.;
            this.rowBottom = 40.;
            this.rowLimit = -1.;

            for (List<Node> component1 : components) {
                layoutComponent(component1);
            }
        }

        private void layoutComponent(List<Node> nodes) {
            int numNodes = nodes.size();
            this.nodePosition = new double[numNodes][2];
            this.nodeDisposition = new double[numNodes][2];

            for (int i = 0; i < numNodes; i++) {
                Node node = nodes.get(i);
                nodePosition()[i][0] = node.getCenterX();
                nodePosition()[i][1] = node.getCenterY();
            }

            List<Edge> edgeList = new ArrayList<>(
                    GraphUtils.undirectedGraph(graph()).getEdges());

            edgeList.removeIf(edge -> !nodes.contains(edge.getNode1())
                    || !nodes.contains(edge.getNode2()));

            this.edges = new int[edgeList.size()][2];

            for (int i = 0; i < edgeList.size(); i++) {
                Edge edge = edgeList.get(i);
                int v = nodes.indexOf(edge.getNode1());
                int u = nodes.indexOf(edge.getNode2());
                this.edges()[i][0] = v;
                this.edges()[i][1] = u;
            }

            // Half the rendered box of each node, so the forces act on the clearance between boxes rather than
            // on the distance between centers; see clearance().
            NodeSize size = estimatedNodeSize();
            this.halfWidth = new double[numNodes];
            this.halfHeight = new double[numNodes];

            double meanBox = 0.0;

            for (int v = 0; v < numNodes; v++) {
                this.halfWidth[v] = size.width(nodes.get(v)) / 2.;
                this.halfHeight[v] = size.height(nodes.get(v)) / 2.;
                meanBox += (this.halfWidth[v] + this.halfHeight[v] + BOX_GAP) / numNodes;
            }

            // Degrees within the component, with parallel edges collapsed.
            int[] degree = new int[numNodes];

            for (int[] edge : this.edges()) {
                degree[edge[0]]++;
                degree[edge[1]]++;
            }

            // Repulsive charge sqrt(degree + 1), scaled to average one.
            double[] charge = new double[numNodes];
            double meanCharge = 0.0;

            for (int v = 0; v < numNodes; v++) {
                charge[v] = TMath.sqrt(degree[v] + 1.0);
                meanCharge += charge[v] / numNodes;
            }

            for (int v = 0; v < numNodes; v++) {
                charge[v] /= meanCharge;
            }

            // An edge's pull is divided by sqrt of its smaller end degree.
            double[] edgeSlack = new double[edgeList.size()];

            for (int j = 0; j < edgeList.size(); j++) {
                edgeSlack[j] = TMath.sqrt(Math.min(
                        degree[this.edges()[j][0]],
                        degree[this.edges()[j][1]]));
            }

            double avgDegree = 2 * this.graph.getNumEdges()
                    / (double) this.graph.getNumNodes();

            setOptimalDistance(this.naturalEdgeLength > 0 ? this.naturalEdgeLength : 20.0 + 20.0 * avgDegree);

            // The push between two boxes is scaled by at least the box size, whatever natural edge length was asked
            // for: a short natural length should shorten the edges, not let a ring of ten indicators be pulled into
            // their latent's box, where the overlap pass would have to scatter them.
            this.repulsionDistance = Math.max(getOptimalDistance(), meanBox);
            initTemperature();

            for (int iter = 0; iter < numIterations(); iter++) {

                // Calculate repulsive forces.
                for (int v = 0; v < numNodes; v++) {
                    nodeDisposition()[v][0] = 0.1;
                    nodeDisposition()[v][1] = 0.1;

                    for (int u = 0; u < numNodes; u++) {
                        double deltaX =
                                nodePosition()[u][0] - nodePosition()[v][0];
                        double deltaY =
                                nodePosition()[u][1] - nodePosition()[v][1];

                        double norm = norm(deltaX, deltaY);

                        if (u == v) {
                            continue;
                        }

                        if (norm == 0.0) {

                            // Coincident nodes: separate them in a fixed
                            // direction, opposite for the two nodes.
                            norm = 0.1;
                            deltaX = u > v ? 0.1 : -0.1;
                        }

                        double repulsiveForce =
                                fr(clearance(deltaX, deltaY, norm, u, v)) * charge[u] * charge[v];

                        nodeDisposition()[v][0] +=
                                (deltaX / norm) * repulsiveForce;
                        nodeDisposition()[v][1] +=
                                (deltaY / norm) * repulsiveForce;
                    }
                }

                // Calculate attractive forces.
                for (int j = 0; j < edgeList.size(); j++) {
                    int u = this.edges()[j][0];
                    int v = this.edges()[j][1];

                    double deltaX =
                            nodePosition()[v][0] - nodePosition()[u][0];
                    double deltaY =
                            nodePosition()[v][1] - nodePosition()[u][1];

                    double norm = norm(deltaX, deltaY);

                    if (norm == 0.0) {
                        norm = 0.1;
                    }

                    double attractiveForce = fa(clearance(deltaX, deltaY, norm, u, v)) / edgeSlack[j];
                    double attractX = (deltaX / norm) * attractiveForce;
                    double attractY = (deltaY / norm) * attractiveForce;

                    nodeDisposition()[v][0] -= attractX;
                    nodeDisposition()[v][1] -= attractY;

                    if (Double.isNaN(nodeDisposition()[v][0])
                            || Double.isNaN(nodeDisposition()[v][1])) {
                        throw new IllegalStateException(
                                "Undefined disposition.");
                    }

                    nodeDisposition()[u][0] += attractX;
                    nodeDisposition()[u][1] += attractY;

                    if (Double.isNaN(nodeDisposition()[u][0])
                            || Double.isNaN(nodeDisposition()[u][1])) {
                        throw new IllegalStateException(
                                "Undefined disposition.");
                    }
                }

                // Apply displacement clamped by temperature;
                // track total movement for early termination.
                double totalDisplacement = 0.0;

                for (int v = 0; v < numNodes; v++) {
                    double norm = norm(nodeDisposition()[v][0],
                            nodeDisposition()[v][1]);

                    double clampedX = (nodeDisposition()[v][0] / norm)
                            * TMath.min(norm, getTemperature());
                    double clampedY = (nodeDisposition()[v][1] / norm)
                            * TMath.min(norm, getTemperature());

                    nodePosition()[v][0] += clampedX;
                    nodePosition()[v][1] += clampedY;

                    totalDisplacement += norm(clampedX, clampedY);

                    if (Double.isNaN(nodePosition()[v][0])
                            || Double.isNaN(nodePosition()[v][1])) {
                        throw new IllegalStateException(
                                "Undefined position.");
                    }
                }

                cool(iter);

                // Early termination if the layout has stabilized.
                if (totalDisplacement / numNodes < CONVERGENCE_THRESHOLD) {
                    break;
                }
            }

            removeOverlaps(nodes);
            shiftComponentToRight(nodes);
        }

        /**
         * Pushes apart any two nodes whose estimated boxes, padded by
         * BOX_GAP, overlap, along whichever axis needs the smaller move.
         */
        private void removeOverlaps(List<Node> componentNodes) {
            NodeSize size = estimatedNodeSize();
            int numNodes = componentNodes.size();

            for (int pass = 0; pass < 200; pass++) {
                boolean moved = false;

                for (int i = 0; i < numNodes; i++) {
                    for (int j = i + 1; j < numNodes; j++) {
                        double w = (size.width(componentNodes.get(i))
                                + size.width(componentNodes.get(j))) / 2.
                                + BOX_GAP;
                        double h = (size.height(componentNodes.get(i))
                                + size.height(componentNodes.get(j))) / 2.
                                + BOX_GAP;
                        double deltaX =
                                nodePosition()[j][0] - nodePosition()[i][0];
                        double deltaY =
                                nodePosition()[j][1] - nodePosition()[i][1];
                        double overlapX = w - Math.abs(deltaX);
                        double overlapY = h - Math.abs(deltaY);

                        if (overlapX <= 0.0 || overlapY <= 0.0) {
                            continue;
                        }

                        moved = true;

                        if (overlapX / w < overlapY / h) {
                            double shift = (deltaX >= 0 ? 1 : -1)
                                    * overlapX / 2.;
                            nodePosition()[i][0] -= shift;
                            nodePosition()[j][0] += shift;
                        } else {
                            double shift = (deltaY >= 0 ? 1 : -1)
                                    * overlapY / 2.;
                            nodePosition()[i][1] -= shift;
                            nodePosition()[j][1] += shift;
                        }
                    }
                }

                if (!moved) {
                    break;
                }
            }
        }

        private void shiftComponentToRight(List<Node> componentNodes) {
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;

            for (int i = 0; i < componentNodes.size(); i++) {
                minX = Math.min(minX, nodePosition()[i][0]);
                minY = Math.min(minY, nodePosition()[i][1]);
                maxX = Math.max(maxX, nodePosition()[i][0]);
                maxY = Math.max(maxY, nodePosition()[i][1]);
            }

            this.leftmostX = leftmostX() + COMPONENT_GAP;

            // Components come largest first; the first sets the row width,
            // and later ones wrap to a new row rather than run past it.
            if (this.rowLimit < 0.) {
                this.rowLimit = Math.max(leftmostX() + (maxX - minX), 800.);
            } else if (leftmostX() > 50.
                    && leftmostX() + (maxX - minX) > this.rowLimit) {
                this.leftmostX = 50.;
                this.rowTop = this.rowBottom + COMPONENT_GAP;
            }

            this.rowBottom = Math.max(this.rowBottom,
                    this.rowTop + (maxY - minY));

            for (int i = 0; i < componentNodes.size(); i++) {
                nodePosition()[i][0] += leftmostX() - minX;
                nodePosition()[i][1] += this.rowTop - minY;
            }

            for (int i = 0; i < componentNodes.size(); i++) {
                if (nodePosition()[i][0] > leftmostX()) {
                    this.leftmostX = nodePosition()[i][0];
                }
            }

            for (int i = 0; i < componentNodes.size(); i++) {
                Node node = componentNodes.get(i);
                node.setCenterX((int) Math.round(nodePosition()[i][0]));
                node.setCenterY((int) Math.round(nodePosition()[i][1]));
            }
        }

        //============================PRIVATE METHODS=========================//

        /**
         * The clearance between the padded boxes of nodes u and v along the line between their centers: the
         * center distance less the part of it that lies inside the two boxes (each padded by half of BOX_GAP), and
         * at least MIN_CLEARANCE. The forces act on this rather than on the center distance, so that the natural
         * edge length is a gap between boxes and the equilibrium the forces find is one the overlap pass has no
         * reason to disturb. Without this, a natural edge length below the box size collapses the component into a
         * pile that the overlap pass then shoves apart along the axes, scattering indicators away from their
         * latents (observed with lengths of 10 to 20 pixels on a 59-node measurement model).
         */
        private double clearance(double deltaX, double deltaY, double norm, int u, int v) {
            double sx = this.halfWidth[u] + this.halfWidth[v] + BOX_GAP;
            double sy = this.halfHeight[u] + this.halfHeight[v] + BOX_GAP;
            double s = TMath.sqrt((deltaX / sx) * (deltaX / sx) + (deltaY / sy) * (deltaY / sy));

            // The padded boxes, summed, form a rectangle; s < 1 means the centers are closer than the boxes allow in
            // the elliptical approximation of it, and s = 1 means touching. The boundary lies at norm / s from either
            // center, so the clearance is what is left of the center distance beyond it.
            if (s <= 1.0) return MIN_CLEARANCE;
            return Math.max(MIN_CLEARANCE, norm * (1.0 - 1.0 / s));
        }

        private double fa(double d) {
            return (d * d) / getOptimalDistance();
        }

        private double fr(double d) {
            return -(this.repulsionDistance * this.repulsionDistance) / d;
        }

        private double norm(double x, double y) {
            return TMath.sqrt(x * x + y * y);
        }

        private Graph graph() {
            return this.graph;
        }

        private int[][] edges() {
            return this.edges;
        }

        private double[][] nodePosition() {
            return this.nodePosition;
        }

        private double[][] nodeDisposition() {
            return this.nodeDisposition;
        }

        private int numIterations() {
            return 500;
        }

        private double leftmostX() {
            return this.leftmostX;
        }

        private double getOptimalDistance() {
            return this.optimalDistance;
        }

        private void setOptimalDistance(double optimalDistance) {
            this.optimalDistance = optimalDistance;
        }

        private double getTemperature() {
            return this.temperature;
        }

        /**
         * Initializes temperature proportional to graph size.
         */
        private void initTemperature() {
            this.initialTemperature =
                    10.0 * Math.sqrt(graph().getNumNodes());
            this.temperature = this.initialTemperature;
        }

        /**
         * Linear cooling schedule: temperature decreases toward zero over
         * the total number of iterations.
         */
        private void cool(int iteration) {
            this.temperature = this.initialTemperature
                    * (1.0 - (double) iteration / numIterations());
        }
    }
}
