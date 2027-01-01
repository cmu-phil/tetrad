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

package edu.cmu.tetradapp.workbench;

import edu.cmu.tetrad.data.Knowledge;
import edu.cmu.tetrad.graph.*;
import edu.cmu.tetrad.util.*;
import edu.cmu.tetradapp.editor.FindVariableAction;
import edu.cmu.tetradapp.editor.GraphFileMenu;
import edu.cmu.tetradapp.editor.GraphPropertiesAction;
import edu.cmu.tetradapp.editor.PathsAction;
import edu.cmu.tetradapp.editor.UnderliningsAction;
import edu.cmu.tetradapp.model.SessionWrapper;
import edu.cmu.tetradapp.util.EdgeGloss;
import edu.cmu.tetradapp.util.LayoutEditable;

import javax.swing.*;
import java.awt.*;
import java.awt.Point;
import java.awt.event.*;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * The functionality of the workbench which is shared between the workbench workbench and the session (and any other
 * workbenches which want to use this functionality).
 *
 * @author Aaron Powell
 * @author josephramsey
 * @author Willie Wheeler
 * @version $Id: $Id
 * @see DisplayNode
 * @see DisplayEdge
 */
public abstract class AbstractWorkbench extends JComponent implements WorkbenchModel, LayoutEditable {

    /**
     * The mode in which the user is permitted to select workbench items or move nodes.
     */
    public static final int SELECT_MOVE = 0;

    // ===================PUBLIC STATIC FINAL FIELDS=====================//
    /**
     * The mode in which the user is permitted to select workbench items or move nodes.
     */
    public static final int ADD_NODE = 1;
    /**
     * The mode in which the user is permitted to select workbench items or move nodes.
     */
    public static final int ADD_EDGE = 2;
    @Serial
    private static final long serialVersionUID = 6718395673225983249L;

    // =========================PRIVATE FIELDS=============================//
    /**
     * Indicates whether multiple node selection is allowed.
     */
    private final boolean allowMultipleSelection = true;
    /**
     * ` Handler for ComponentEvents.
     */
    private final ComponentHandler compHandler = new ComponentHandler(this);
    /**
     * Handler for MouseEvents.
     */
    private final MouseHandler mouseHandler = new MouseHandler(this);
    /**
     * Handler MouseMotionEvents.
     */
    private final MouseMotionHandler mouseMotionHandler = new MouseMotionHandler(this);
    /**
     * Handler for PropertyChangeEvents.
     */
    private final PropertyChangeHandler propChangeHandler = new PropertyChangeHandler(this);
    /**
     * This variable represents a stack of Graph objects.
     */
    private final LinkedList<Graph> graphStack = new LinkedList<>();
    /**
     * A stack that holds Graph objects used for redo operations. This stack is implemented using a LinkedList data
     * structure. Graph objects can be pushed onto and popped from this stack. This stack is thread-safe.
     */
    private final LinkedList<Graph> redoStack = new LinkedList<>();
    /**
     * The most layouts kept for {@link #undoLayout()}.
     */
    private static final int MAX_LAYOUT_HISTORY = 100;
    /**
     * The layouts to go back to with {@link #undoLayout()}, most recent last; each maps node names to the centers
     * of their display nodes. Null until first needed, as it is not serialized.
     */
    private transient LinkedList<Map<String, Point>> layoutUndoStack;
    /**
     * The layouts to return to with {@link #redoLayout()}, most recent last.
     */
    private transient LinkedList<Map<String, Point>> layoutRedoStack;
    /**
     * The layout when the mouse went down on a node, kept until the mouse is released, so that a drag is undone
     * as one step.
     */
    private transient Map<String, Point> layoutBeforeDrag;
    /**
     * The workbenches, this one included, that keep the same layout (see {@link #shareLayout(List)}), or null if
     * this workbench is laid out on its own.
     */
    private transient List<AbstractWorkbench> layoutGroup;
    /**
     * True while this workbench is taking the layout of another workbench of its group, so that it does not hand
     * the layout on in turn.
     */
    private transient boolean followingLayout;
    /**
     * The workbench which this workbench displays.
     */
    private Graph graph;
    /**
     * The map from model edges to display elements.
     */
    private Map<Edge, Object> modelEdgesToDisplay;
    /**
     * The map from model nodes to display elements.
     */
    private Map<Node, Object> modelNodesToDisplay;
    /**
     * The map from display elements to model elements.
     */
    private Map<Object, Object> displayToModel;
    /**
     * The map from edges to edge labels.
     */
    private Map<Object, Object> displayToLabels;
    /**
     * The getModel mode of the workbench.
     */
    private int workbenchMode = AbstractWorkbench.SELECT_MOVE;
    /**
     * When edges are being constructed, one edge is anchored to a node and the other edge tracks mouse dragged events;
     * this is the edge that does this. This edge should be null unless an edge is actually being tracked.
     */
    private IDisplayEdge trackedEdge;
    /**
     * For dragging nodes, a click point is needed; this is that click point.
     */
    private Point clickPoint;
    /**
     * For dragging nodes, the set of selected nodes at the start of dragging is needed, since the selected nodes need
     * to be moved in sync during the drag.
     */
    private List<DisplayNode> dragNodes;
    /**
     * True if the mouse has moved a node, or the selected nodes as a group, since the current drag started, so
     * that releasing the mouse snaps to the grid only after an actual drag and a plain click moves nothing.
     */
    private boolean dragGroupMoved;
    /**
     * The spacing of the grid that dropped nodes snap to, in pixels.
     */
    private static final int GRID_SIZE = 20;
    /**
     * For selecting multiple nodes using a rubberband, a rubberband is needed; this is it.
     */
    private Rubberband rubberband;
    /**
     * Indicates whether user editing is permitted.
     */
    private boolean allowDoubleClickActions = true;
    /**
     * Indicates whether nodes may be moved by the user.
     */
    private boolean allowNodeDragging = true;
    /**
     * Indicates whether user editing is permitted.
     */
    private boolean allowNodeEdgeSelection = true;
    /**
     * Indicates whether edge reorientations are permitted.
     */
    private boolean allowEdgeReorientations = true;
    /**
     * Maximum x value (for dragging).
     */
    private int maxX = 10000;
    /**
     * Maximum y value (for dragging).
     */
    private int maxY = 10000;
    /**
     * True iff node/edge adding/removing errors should be reported to the user.
     */
    private boolean nodeEdgeErrorsReported;
    /**
     * True iff layout is permitted using a right click popup.
     */
    private boolean rightClickPopupAllowed;
    /**
     * A key dispatcher to allow pressing the control key to control whether edges will be drawn in the workbench.
     */
    private KeyEventDispatcher controlDispatcher;
    /**
     * The current displayed mouseover equation label. Null if none is displayed. Used for removing the label.
     */
    private Point currentMouseLocation;
    /**
     * Returns the current displayed mouseover equation label. Returns null if none is displayed. Used for removing the
     * label.
     */
    private boolean enableEditing = true;
    /**
     * Whether to do pag edge specialization markup.
     */
    private boolean pagEdgeSpecializationMarked = false;
    /**
     * The smallest zoom factor the workbench allows.
     */
    public static final double MIN_ZOOM = 0.25;
    /**
     * The largest zoom factor the workbench allows.
     */
    public static final double MAX_ZOOM = 4.0;
    /**
     * The zoom factor of the display: display coordinates and node fonts are the model's, times this. The model
     * nodes always keep unzoomed coordinates, so saved sessions are unaffected by zooming. Transient, so a
     * deserialized workbench reads as 0 and {@link #getZoom()} normalizes that to 1; zoom is per-session and is
     * never saved.
     */
    private transient double zoom = 1.0;
    /**
     * True while {@link #setZoom(double)} is repositioning the display nodes, so that the repositioning is not
     * written back to the model nodes (whose coordinates are not changing).
     */
    private transient boolean rezooming;
    /**
     * The knowledge.
     */
    private Knowledge knowledge = new Knowledge();

    // ==============================CONSTRUCTOR============================//

    /**
     * Constructs a new workbench.
     *
     * @param graph The graph that this workbench will display.
     */
    protected AbstractWorkbench(Graph graph) {
        setGraph(graph);
        addMouseListener(this.mouseHandler);
        addMouseMotionListener(this.mouseMotionHandler);
//        super.setBackground(getWorkbenchBackground());
//        setBackground(getWorkbenchBackground());
        setOpaque(false);
        setFocusable(true);

        addMouseListener(new MouseAdapter() {
            public void mouseEntered(MouseEvent e) {
                // Not while the search field is being typed in: the keys would then go to the workbench, where
                // Backspace deletes the selected nodes. A click on the workbench takes the focus as usual.
                Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();

                if (owner instanceof JComponent component
                    && component.getClientProperty(WorkbenchSearchBar.FIELD_KEY) != null) {
                    return;
                }

                grabFocus();
            }

            public void mousePressed(MouseEvent e) {
                grabFocus();
            }
        });
        setEnabled(this.enableEditing);

        // Zoom with the menu shortcut key (Ctrl, or Command on a Mac) held while the mouse wheel turns, about the
        // mouse position. A plain wheel turn is handed to the parent, since a component with a wheel listener
        // otherwise swallows the wheel events its scroll pane needs for scrolling.
        addMouseWheelListener(e -> {
            int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();

            if ((e.getModifiersEx() & menuMask) == menuMask) {
                zoomAbout(getZoom() * Math.pow(1.1, -e.getPreciseWheelRotation()), e.getPoint());
                e.consume();
            } else if (getParent() != null) {
                getParent().dispatchEvent(SwingUtilities.convertMouseEvent(this, e, getParent()));
            }
        });

        boolean unpositioned = false;
        for (Node node : graph.getNodes()) {
            if (node.getCenterX() == -1 || node.getCenterY() == -1) {
                unpositioned = true;
                break;
            }
        }

        // A graph that arrives with positions (e.g., from a saved session, or a search result shown before) is
        // left as it is. One that arrives without them is laid out by the default layout with the display nodes'
        // real label sizes; the display nodes were created by setGraph above. The default layout used to be run
        // twice for such a graph, first with estimated sizes and then with the real ones. Richard's layout and
        // the causal order layout work from the graph alone, so their first run was thrown away by the second,
        // and for a large graph it took as long; it is now run only for the other default layouts, which start
        // from, or can read, the positions the nodes have. Changed 2026-12-8.
        if (unpositioned) {
            if (!LayoutUtil.defaultLayoutIgnoresPositions()) {
                LayoutUtil.defaultLayoutConditional(graph);
            }

            widenDefaultLayout();
        }
    }

    /**
     * Widens the default layout for the display nodes' label sizes and positions the display nodes at the model
     * nodes' centers.
     */
    private void widenDefaultLayout() {
        // Re-run the default layout (the one checked in the Layout menu; Richard's unless the user chose another)
        // with the display nodes' real box sizes; the default layout above only had the lib's name-length estimate.
        LayoutUtil.defaultLayout(this.graph, LayoutUtils.displayNodeSizes(this));

        for (Node node : this.graph.getNodes()) {
            DisplayNode d = (DisplayNode) getModelNodesToDisplay().get(node);
            if (d == null) continue;
            Dimension dim = d.getSize();
            if (dim.width <= 0 || dim.height <= 0) dim = d.getPreferredSize();
            d.setLocation(zoomed(node.getCenterX()) - dim.width / 2, zoomed(node.getCenterY()) - dim.height / 2);
        }

        fitCanvasToNodes();
    }

    /**
     * The zoom factor of the display; 1 means unzoomed.
     *
     * @return the zoom factor; always positive.
     */
    public final double getZoom() {
        double z = this.zoom;
        return z > 0 ? z : 1.0;
    }

    /**
     * Zooms the display to the given factor, clamped to [{@link #MIN_ZOOM}, {@link #MAX_ZOOM}]: the display nodes
     * are resized for the scaled font and repositioned at the model centers times the factor, and the edges follow the nodes. The
     * model nodes keep their unzoomed coordinates throughout, so saving while zoomed saves the unzoomed layout.
     *
     * @param zoom the new zoom factor; a nonpositive value is read as 1.
     */
    public final void setZoom(double zoom) {
        if (!(zoom > 0)) zoom = 1.0;
        zoom = Math.max(AbstractWorkbench.MIN_ZOOM, Math.min(AbstractWorkbench.MAX_ZOOM, zoom));

        if (Math.abs(zoom - getZoom()) < 1e-6 || this.graph == null) {
            return;
        }

        this.zoom = zoom;
        this.rezooming = true;

        try {
            for (Node modelNode : this.graph.getNodes()) {
                if (getModelNodesToDisplay().get(modelNode) instanceof DisplayNode displayNode) {
                    placeDisplayNode(modelNode, displayNode);
                }
            }
        } finally {
            this.rezooming = false;
        }

        fitCanvasToNodes();
        firePropertyChange("zoom", null, zoom);
    }

    /**
     * Zooms the display to the given factor, keeping the given point (in current display coordinates) under
     * itself: when the workbench sits in a scroll pane, the viewport is moved so that the model point that was at
     * the anchor stays at the anchor. This is what the mouse wheel calls, with the mouse position as the anchor.
     *
     * @param newZoom the new zoom factor.
     * @param anchor  the display point to hold still.
     */
    public final void zoomAbout(double newZoom, Point anchor) {
        double oldZoom = getZoom();
        setZoom(newZoom);
        double z = getZoom();

        if (z == oldZoom || anchor == null || !(getParent() instanceof JViewport viewport)) {
            return;
        }

        double scale = z / oldZoom;
        Point view = viewport.getViewPosition();
        Dimension extent = viewport.getExtentSize();

        int nx = (int) Math.round(anchor.x * scale) - (anchor.x - view.x);
        int ny = (int) Math.round(anchor.y * scale) - (anchor.y - view.y);
        nx = Math.max(0, Math.min(nx, Math.max(0, getWidth() - extent.width)));
        ny = Math.max(0, Math.min(ny, Math.max(0, getHeight() - extent.height)));

        viewport.setViewPosition(new Point(nx, ny));
    }

    /**
     * Zooms to the given factor about the center of the visible area; this is what the keyboard shortcuts call.
     */
    private void zoomAboutViewportCenter(double newZoom) {
        Rectangle visible = getVisibleRect();
        zoomAbout(newZoom, new Point(visible.x + visible.width / 2, visible.y + visible.height / 2));
    }

    /**
     * The given model coordinate in display coordinates under the current zoom.
     */
    private int zoomed(int v) {
        double z = getZoom();
        return z == 1.0 ? v : (int) Math.round(v * z);
    }

    /**
     * The given display coordinate in model coordinates under the current zoom.
     */
    private int unzoomed(int v) {
        double z = getZoom();
        return z == 1.0 ? v : (int) Math.round(v / z);
    }

    /**
     * Sizes the given display node for the current zoom and places it at its model node's center times the zoom.
     * The model node's coordinates are left exactly as they were.
     */
    private void placeDisplayNode(Node modelNode, DisplayNode displayNode) {
        int centerX = modelNode.getCenterX();
        int centerY = modelNode.getCenterY();

        displayNode.setScale(getZoom());

        Dimension dim = displayNode.getPreferredSize();
        displayNode.setSize(dim);
        displayNode.setLocation(zoomed(centerX) - dim.width / 2, zoomed(centerY) - dim.height / 2);

        // setLocation wrote the model center back from the rounded display center; restore it exactly.
        modelNode.setCenter(centerX, centerY);
    }

    private static Color uiColor(String key, Color fallback) {
        Color c = UIManager.getColor(key);
        return c != null ? c : fallback;
    }

//    private static Color getWorkbenchBackground() {
//        return uiColor("Panel.background", Color.WHITE);
//    }

    // ============================PUBLIC METHODS==========================//

    /**
     * Calculates the offset in pixels of a given edge - this could use a little tweaking still.
     *
     * @param i the index of the given edge
     * @param n the number of edges
     */
    private static double calcEdgeOffset(int i, int n, boolean away_from) {
        double offset = (double) 35 * (2.0 * (double) i + 1.0 - (double) n) / 2.0 / (double) n;

        double direction = away_from ? 1.0 : -1.0;
        return direction * offset;
    }

    /**
     * Calculates the distance between two points.
     *
     * @param p1 the 'from' point.
     * @param p2 the 'to' point.
     * @return the distance between p1 and p2.
     */
    private static double distance(Point p1, Point p2) {
        double d = (p1.x - p2.x) * (p1.x - p2.x);
        d += (p1.y - p2.y) * (p1.y - p2.y);
        d = TMath.sqrt(d);
        return d;
    }

    /**
     * Deletes all selected nodes in the workbench plus any edges that have had one of their nodes deleted in the
     * process.
     */
    public final void deleteSelectedObjects() {
        Component[] components = getComponents();
        List<DisplayNode> graphNodes = new ArrayList<>();
        List<IDisplayEdge> graphEdges = new ArrayList<>();

        for (Component comp : components) {
            if (comp instanceof DisplayNode node) {
                if (!isDeleteVariablesAllowed()) {
                    continue;
                }

                if (node.isSelected()) {
                    graphNodes.add(node);
                }
            } else if (comp instanceof IDisplayEdge edge) {

                if (edge.isSelected()) {
                    graphEdges.add(edge);
                }
            }
        }

        for (DisplayNode graphNode : graphNodes) {
            removeNode(graphNode);
            modelNodesToDisplay.remove(graphNode.getModelNode());
        }

        for (IDisplayEdge displayEdge : graphEdges) {
            try {
                removeEdge(displayEdge);
                resetEdgeOffsets(displayEdge);
                modelEdgesToDisplay.remove(displayEdge.getModelEdge());
            } catch (Exception e) {
                if (isNodeEdgeErrorsReported()) {
                    JOptionPane.showMessageDialog(JOptionUtils.centeringComp(), e.getMessage());
                }
            }
        }
    }

    /**
     * Deselects all edges and nodes in the workbench.
     */
    public final void deselectAll() {
        Component[] components = getComponents();

        for (Component comp : components) {
            if (comp instanceof IDisplayEdge) {
                ((IDisplayEdge) comp).setSelected(false);
            } else if (comp instanceof DisplayNode) {
                ((DisplayNode) comp).setSelected(false);
            }
        }

        revalidate();
        repaint();

        firePropertyChange("BackgroundClicked", null, null);
    }

    /**
     * Returns the workbench mode. One of SELECT_MOVE, ADD_NODE, ADD_EDGE.
     *
     * @return the workbench mode. One of SELECT_MOVE, ADD_NODE, ADD_EDGE.
     */
    public final int getWorkbenchMode() {
        return this.workbenchMode;
    }

    /**
     * Sets the mode of the workbench to the indicated new mode. (Ignores unrecognized modes.)
     *
     * @param workbenchMode One of SELECT_MOVE, ADD_NODE, ADD_EDGE.
     */
    public final void setWorkbenchMode(int workbenchMode) {
        if (workbenchMode == AbstractWorkbench.SELECT_MOVE) {
            if (this.workbenchMode != AbstractWorkbench.SELECT_MOVE) {
                this.workbenchMode = AbstractWorkbench.SELECT_MOVE;
                setCursor(new Cursor(Cursor.DEFAULT_CURSOR));
//                deselectAll();
            } else {
                setCursor(new Cursor(Cursor.HAND_CURSOR));
            }
        } else if (workbenchMode == AbstractWorkbench.ADD_NODE) {
            if (this.workbenchMode != AbstractWorkbench.ADD_NODE) {
                this.workbenchMode = AbstractWorkbench.ADD_NODE;
                deselectAll();
            }
        } else if (workbenchMode == AbstractWorkbench.ADD_EDGE) {
            if (this.workbenchMode != AbstractWorkbench.ADD_EDGE) {
                this.workbenchMode = AbstractWorkbench.ADD_EDGE;
                deselectAll();
            }
        } else {
            throw new IllegalArgumentException("Must be SELECT_MOVE, " + "ADD_NODE, or ADD_EDGE.");
        }
    }

    /**
     * <p>Getter for the field <code>graph</code>.</p>
     *
     * @return the Graph this workbench displays.
     */
    public final Graph getGraph() {
        return this.graph;
    }

    /**
     * Sets the display workbench graph to the <code>graph</code> and then notifies listeners of the change. (Called
     * when the workbench is first constructed as well as whenever the workbench model is changed.)
     *
     * @param graph Ibid.
     */
    public void setGraph(Graph graph) {
        if (!(graph instanceof SessionWrapper)) {
            graph = graph.copy();
        }

        setGraphWithoutNotify(graph);

        // if this workbench is sitting inside of a scrollpane,
        // let the scrollpane know how big it is.
        scrollRectToVisible(getVisibleRect());
        registerKeys();
        firePropertyChange("graph", null, graph);
        firePropertyChange("modelChanged", null, null);
    }

    /**
     * Undoes graph changes by restoring graphs from the undo stack, pushing each onto the redo stack, until the graph
     * differs from the current one or the stack is empty. Does nothing if there is no graph or it is a SemGraph.
     */
    public void undo() {
        if (graph == null) {
            return;
        }

        if (graph instanceof SemGraph) {
            return;
        }

        Graph oldGraph = new EdgeListGraph(graph);

        do {
            if (graphStack.isEmpty()) {
                break;
            }

            Graph graph = graphStack.removeLast();

            if (pagEdgeSpecializationMarked) {
                GraphUtils.addEdgeSpecializationMarkup(new EdgeListGraph(graph));
            }

            setGraph(graph);
            redoStack.add(graph);
        } while (graph.equals(oldGraph));
    }

    /**
     * Redoes graph changes by restoring graphs from the redo stack until the graph differs from the current one or the
     * stack is empty. Does nothing if there is no graph or it is a SemGraph.
     */
    public void redo() {
        if (graph == null) {
            return;
        }

        if (graph instanceof SemGraph) {
            return;
        }

        Graph oldGraph = new EdgeListGraph(graph);

        do {
            if (redoStack.isEmpty()) {
                break;
            }

            Graph graph = redoStack.removeLast();

            if (pagEdgeSpecializationMarked) {
                GraphUtils.addEdgeSpecializationMarkup(new EdgeListGraph(graph));
            }

            setGraph(graph);
        } while (graph.equals(oldGraph));
    }

    /**
     * @return the current layout: the centers of the display nodes, by node name. Read from the display nodes rather
     * than the model nodes because the layouts in the Layout menu move the model nodes first and the display nodes
     * afterwards, through {@link #layoutByGraph(Graph)}, so that at that point only the display nodes still have
     * the layout being replaced.
     */
    private Map<String, Point> layoutSnapshot() {
        Map<String, Point> snapshot = new HashMap<>();

        for (Node modelNode : this.graph.getNodes()) {
            if (getModelNodesToDisplay().get(modelNode) instanceof DisplayNode displayNode) {
                Dimension dim = displayNode.getSize();
                if (dim.width <= 0 || dim.height <= 0) dim = displayNode.getPreferredSize();
                snapshot.put(modelNode.getName(), new Point(unzoomed(displayNode.getX() + dim.width / 2),
                        unzoomed(displayNode.getY() + dim.height / 2)));
            }
        }

        return snapshot;
    }

    /**
     * Makes the given layout, which was the layout before some change, available to {@link #undoLayout()}, if the
     * layout is now different from it. A new change discards the layouts available to {@link #redoLayout()}.
     */
    private boolean recordLayoutChange(Map<String, Point> before) {
        if (before == null || before.equals(layoutSnapshot())) {
            return false;
        }

        if (this.layoutUndoStack == null) this.layoutUndoStack = new LinkedList<>();
        this.layoutUndoStack.addLast(before);
        if (this.layoutUndoStack.size() > MAX_LAYOUT_HISTORY) this.layoutUndoStack.removeFirst();
        if (this.layoutRedoStack != null) this.layoutRedoStack.clear();
        return true;
    }

    /**
     * Makes the given workbenches keep the same layout from now on: when the nodes of one of them are laid out,
     * dragged, or put back by a layout undo or redo, the nodes of the others with the same names take the same
     * positions. This is for an editor that shows several graphs over the same variables side by side, such as
     * the results of one search, so that a layout chosen for the graph in view applies to all of them. The graphs
     * are not made alike at this point, only at the next change.
     *
     * @param workbenches the workbenches; a list of fewer than two does nothing.
     */
    public static void shareLayout(List<? extends AbstractWorkbench> workbenches) {
        List<AbstractWorkbench> group = workbenches.size() < 2 ? null : new ArrayList<>(workbenches);

        for (AbstractWorkbench workbench : workbenches) {
            workbench.layoutGroup = group;
        }
    }

    /**
     * Gives the layout of this workbench to the other workbenches of its group, if it has one.
     */
    private void layoutFollowers() {
        if (this.layoutGroup == null || this.followingLayout || this.graph == null) {
            return;
        }

        for (AbstractWorkbench other : this.layoutGroup) {
            if (other == this || other.graph == null) {
                continue;
            }

            other.followingLayout = true;

            try {
                other.layoutByGraph(this.graph);
            } finally {
                other.followingLayout = false;
            }
        }
    }

    /**
     * Puts the display nodes, and the model nodes with them, exactly where the given layout has them. Nodes the
     * layout does not mention (added since it was recorded) stay where they are. Unlike
     * {@link #layoutByGraph(Graph)}, overlapping nodes are not moved apart, since the point is to get back the
     * layout that was there.
     */
    private void restoreLayout(Map<String, Point> layout) {
        for (Node modelNode : this.graph.getNodes()) {
            Point center = layout.get(modelNode.getName());

            if (center == null || !(getModelNodesToDisplay().get(modelNode) instanceof DisplayNode displayNode)) {
                continue;
            }

            Dimension dim = displayNode.getSize();
            if (dim.width <= 0 || dim.height <= 0) dim = displayNode.getPreferredSize();
            displayNode.setLocation(zoomed(center.x) - dim.width / 2, zoomed(center.y) - dim.height / 2);
            modelNode.setCenter(center.x, center.y);
        }

        fitCanvasToNodes();
    }

    /**
     * Goes back to the layout before the last change to the positions of the nodes, whether that was a layout from
     * the Layout menu, a pasted or inherited layout, or nodes being dragged. Edges and nodes are not changed; this
     * is separate from {@link #undo()}, which undoes changes to the graph.
     *
     * @return True if there was a layout to go back to.
     */
    public boolean undoLayout() {
        if (this.graph == null || this.layoutUndoStack == null || this.layoutUndoStack.isEmpty()) {
            return false;
        }

        if (this.layoutRedoStack == null) this.layoutRedoStack = new LinkedList<>();
        this.layoutRedoStack.addLast(layoutSnapshot());
        restoreLayout(this.layoutUndoStack.removeLast());
        layoutFollowers();
        return true;
    }

    /**
     * Returns to the layout that the last {@link #undoLayout()} went back from.
     *
     * @return True if there was a layout to return to.
     */
    public boolean redoLayout() {
        if (this.graph == null || this.layoutRedoStack == null || this.layoutRedoStack.isEmpty()) {
            return false;
        }

        if (this.layoutUndoStack == null) this.layoutUndoStack = new LinkedList<>();
        this.layoutUndoStack.addLast(layoutSnapshot());
        restoreLayout(this.layoutRedoStack.removeLast());
        layoutFollowers();
        return true;
    }

    /**
     * Restores the first graph on the undo stack, removing the later ones. Does nothing if the stack holds only one
     * graph.
     */
    public void setToOriginal() {
        if (graphStack.size() == 1) {
            return;
        }

        Graph graph = graphStack.getFirst();
        for (int i = 1; i < new LinkedList<>(graphStack).size(); i++) {
            graphStack.remove(graphStack.get(i));
        }
        setGraph(graph);
    }

    /**
     * Returns the currently selected nodes as a list.
     *
     * @return the currently selected nodes as a list.
     */
    public final List<DisplayNode> getSelectedNodes() {
        List<DisplayNode> selectedNodes = new ArrayList<>();
        Component[] components = getComponents();

        for (Component comp : components) {
            if ((comp instanceof DisplayNode) && ((DisplayNode) comp).isSelected()) {
                selectedNodes.add((DisplayNode) comp);
            }
        }

        return selectedNodes;
    }

    /**
     * Returns the current selected node, if exactly one is selected; otherwise, return null.
     *
     * @return the current selected node, if exactly one is selected; otherwise, return null.
     */
    public final DisplayNode getSelectedNode() {
        List<DisplayNode> selectedNodes = getSelectedNodes();

        if (selectedNodes.size() == 1) {
            return selectedNodes.getFirst();
        } else {
            return null;
        }
    }

    /**
     * <p>getSelectedComponents.</p>
     *
     * @return the currently selected nodes as a vector.
     */
    public final List<Component> getSelectedComponents() {
        List<Component> selectedComponents = new ArrayList<>();
        Component[] components = getComponents();

        for (Component comp : components) {
            if (comp instanceof DisplayNode && ((DisplayNode) comp).isSelected()) {
                selectedComponents.add(comp);
            } else if (comp instanceof IDisplayEdge && ((IDisplayEdge) comp).isSelected()) {
                selectedComponents.add(comp);
            }
        }

        return selectedComponents;
    }

    /**
     * <p>getModelEdge.</p>
     *
     * @param displayEdge Ibid.
     * @return the model edge for the given display edge.
     */
    public final Edge getModelEdge(IDisplayEdge displayEdge) {
        return (Edge) getDisplayToModel().get(displayEdge);
    }

    private boolean isAllowMultipleNodeSelection() {
        return this.allowMultipleSelection;
    }

    /**
     * Returns true iff nodes and edges may be added/removed by the user or node/edge properties edited.
     *
     * @return Ibid.
     */
    private boolean isAllowDoubleClickActions() {
        return this.allowDoubleClickActions;
    }

    /**
     * Sets whether adding or removing of nodes or edges will be allowed, or node/edge properties edited.
     *
     * @param allowDoubleClickActions Ibid.
     */
    public final void setAllowDoubleClickActions(boolean allowDoubleClickActions) {
        if (isAllowDoubleClickActions() && !allowDoubleClickActions) {
            // unregisterKeys();
            this.allowDoubleClickActions = false;
        } else if (!isAllowDoubleClickActions() && allowDoubleClickActions) {
            // registerKeys();
            this.allowDoubleClickActions = true;
        }
    }

    /**
     * Returns true iff nodes may be dragged to new locations by the user.
     *
     * @return Ibid.
     */
    private boolean isAllowNodeDragging() {
        return this.allowNodeDragging;
    }

    /**
     * Sets whether nodes may be dragged by the user to new locations.
     *
     * @param allowNodeDragging Ibid.
     */
    public void setAllowNodeDragging(boolean allowNodeDragging) {
        this.allowNodeDragging = allowNodeDragging;
    }

    /**
     * Returns true iff nodes and edges may be selected by the user.
     *
     * @return Ibid.
     */
    private boolean isAllowNodeEdgeSelection() {
        return this.allowNodeEdgeSelection;
    }

    /**
     * Sets whether nodes and edges may be selected by the user.
     *
     * @param allowNodeEdgeSelection Ibid.
     */
    public void setAllowNodeEdgeSelection(boolean allowNodeEdgeSelection) {
        this.allowNodeEdgeSelection = allowNodeEdgeSelection;
    }

    /**
     * Returns true iff edge reorientations are permitted.
     *
     * @return Ibid.
     */
    private boolean isAllowEdgeReorientation() {
        return this.allowEdgeReorientations;
    }

    /**
     * Returns true iff multiple nodes may be selected by the user using a rubberband.
     *
     * @return Ibid.
     */
    public boolean isAllowMultipleSelection() {
        return this.allowMultipleSelection;
    }

    /**
     * Sets whether edge reorientations are permitted.
     *
     * @param allowEdgeReorientations Ibid.
     */
    public final void setAllowEdgeReorientations(boolean allowEdgeReorientations) {
        this.allowEdgeReorientations = allowEdgeReorientations;
    }

//    /**
//     * <p>Getter for the field <code>samplingGraph</code>.</p>
//     *
//     * @return a {@link edu.cmu.tetrad.graph.Graph} object
//     */
//    public final Graph getSamplingGraph() {
//        return samplingGraph;
//    }

//    /**
//     * <p>Setter for the field <code>samplingGraph</code>.</p>
//     *
//     * @param graph a {@link edu.cmu.tetrad.graph.Graph} object
//     */
//    public final void setSamplingGraph(Graph graph) {
//        samplingGraph = graph;
//    }

    /**
     * Sets the label for an edge to a particular JComponent. The label will be displayed halfway along the edge
     * slightly off to the side.
     *
     * @param modelEdge the edge for the label.
     * @param label     the label for the component.
     */
    public final void setEdgeLabel(Edge modelEdge, JComponent label) {
        if (modelEdge == null) {
            throw new NullPointerException("Attempt to set a label on a " + "null model edge: " + null);
        } else if (!getModelEdgesToDisplay().containsKey(modelEdge)) {
            throw new IllegalArgumentException("Attempt to set a label on " + "a model edge that's not " + "in the editor: " + modelEdge);
        }

        // retrieve display edge from map, or create one if not
        // there...
        DisplayEdge displayEdge = (DisplayEdge) getModelEdgesToDisplay().get(modelEdge);

        GraphEdgeLabel oldLabel = getEdgeLabel(displayEdge);

        if (oldLabel != null) {
            remove(oldLabel);
        }

        if (label != null) {
            GraphEdgeLabel edgeLabel = new GraphEdgeLabel(displayEdge, label);
            edgeLabel.setSize(edgeLabel.getPreferredSize());
            add(edgeLabel, 0);
            setEdgeLabel(displayEdge, edgeLabel);
        }

        revalidate();
        repaint();
    }

    /**
     * Node tooltip to show the node attributes.
     *
     * @param modelNode   a {@link edu.cmu.tetrad.graph.Node} object
     * @param toolTipText a {@link java.lang.String} object
     */
    public final void setNodeToolTip(Node modelNode, String toolTipText) {
        if (modelNode == null) {
            throw new NullPointerException("Attempt to set a label on a " + "null model node: " + null);
        } else if (!getModelNodesToDisplay().containsKey(modelNode)) {
            throw new IllegalArgumentException("Attempt to set a label on " + "a model node that's not " + "in the editor: " + modelNode);
        }

        DisplayNode displayNode = (DisplayNode) getModelNodesToDisplay().get(modelNode);

        displayNode.setToolTipText(toolTipText);
    }

    /**
     * Edge tooltip to show the edge type and probabilities - Added by Zhou
     *
     * @param modelEdge   a {@link edu.cmu.tetrad.graph.Edge} object
     * @param toolTipText a {@link java.lang.String} object
     */
    public final void setEdgeToolTip(Edge modelEdge, String toolTipText) {
        if (modelEdge == null) {
            throw new NullPointerException("Attempt to set a label on a " + "null model edge: " + null);
        } else if (!getModelEdgesToDisplay().containsKey(modelEdge)) {
            throw new IllegalArgumentException("Attempt to set a label on " + "a model edge that's not " + "in the editor: " + modelEdge);
        }

        DisplayEdge displayEdge = (DisplayEdge) getModelEdgesToDisplay().get(modelEdge);

        displayEdge.setToolTipText(toolTipText);
        revalidate();
    }

    /**
     * Sets the label for a node to a particular JComponent. The label will be displayed slightly off to the right of
     * the node.
     *
     * @param label     Ibid.
     * @param modelNode a {@link edu.cmu.tetrad.graph.Node} object
     * @param x         a int
     * @param y         a int
     */
    public final void setNodeLabel(Node modelNode, JComponent label, int x, int y) {
        if (modelNode == null) {
            throw new NullPointerException("Attempt to set a label on a " + "null model node.");
        } else if (!getModelNodesToDisplay().containsKey(modelNode)) {
            return;
        }

        // retrieve display node from map, or create one if not
        // there...
        DisplayNode displayNode = (DisplayNode) getModelNodesToDisplay().get(modelNode);
        GraphNodeLabel oldLabel = getNodeLabel(displayNode);

        if (oldLabel != null) {
            remove(oldLabel);
        }

        if (label != null) {
            GraphNodeLabel nodeLabel = new GraphNodeLabel(displayNode, label, x, y);
            nodeLabel.setSize(nodeLabel.getPreferredSize());
            add(nodeLabel, 0);
            setNodeLabel(displayNode, nodeLabel);
        }

        revalidate();
        repaint();
    }

    /**
     * Sets the stoke width for an edge.
     *
     * @param edge  The edge in question.
     * @param width The stroke width. By detault this is 1.0f. 5.0f is pretty thick.
     */
    public final void setStrokeWidth(Edge edge, float width) {
        IDisplayEdge displayEdge = (IDisplayEdge) getModelEdgesToDisplay().get(edge);
        displayEdge.setStrokeWidth(width);
    }

    private void setEdgeLabel(IDisplayEdge displayEdge, GraphEdgeLabel edgeLabel) {
        getDisplayToLabels().put(displayEdge, edgeLabel);
    }

    private GraphEdgeLabel getEdgeLabel(IDisplayEdge displayEdge) {
        return (GraphEdgeLabel) getDisplayToLabels().get(displayEdge);
    }

    private void setNodeLabel(DisplayNode displayNode, GraphNodeLabel nodeLabel) {
        getDisplayToLabels().put(displayNode, nodeLabel);
    }

    private GraphNodeLabel getNodeLabel(DisplayNode displayNode) {
        return (GraphNodeLabel) getDisplayToLabels().get(displayNode);
    }

    /**
     * Removes the label from an edge.
     *
     * @param edge the edge from which a label is to be removed.
     */
    private void removeEdgeLabel(Edge edge) {
        IDisplayEdge displayEdge = (IDisplayEdge) getModelEdgesToDisplay().get(edge);
        GraphEdgeLabel edgeLabel = getEdgeLabel(displayEdge);

        if (edgeLabel == null) {
            return;
        }

        remove(edgeLabel);
        getDisplayToLabels().remove(displayEdge);
    }

    /**
     * <p>Getter for the field <code>modelEdgesToDisplay</code>.</p>
     *
     * @return a {@link java.util.Map} object
     */
    public final Map<Edge, Object> getModelEdgesToDisplay() {
        return this.modelEdgesToDisplay;
    }

    /**
     * <p>Getter for the field <code>modelNodesToDisplay</code>.</p>
     *
     * @return a {@link java.util.Map} object
     */
    public final Map<Node, Object> getModelNodesToDisplay() {
        return this.modelNodesToDisplay;
    }

    private Map<Object, Object> getDisplayToModel() {
        return this.displayToModel;
    }

    /**
     * {@inheritDoc}
     * <p>
     * When the workbench comes to be shown in a scroll pane, gives the scroll pane the bar for selecting variables
     * by name (see {@link WorkbenchSearchBar}). This is done just afterwards, not here, since the scroll pane is
     * itself in the middle of being shown.
     */
    @Override
    public void addNotify() {
        super.addNotify();
        SwingUtilities.invokeLater(() -> WorkbenchSearchBar.install(this));
    }

    /**
     * Whether the search bar may select nodes here: selection must be allowed, and of more than one node.
     */
    final boolean isSearchSelectable() {
        return isAllowNodeEdgeSelection() && isAllowMultipleNodeSelection();
    }

    /**
     * Selects or deselects one node for the search bar, leaving the rest of the selection as it is.
     */
    final void setNodeSelectedBySearch(Node modelNode, boolean selected) {
        if (getModelNodesToDisplay().get(modelNode) instanceof DisplayNode displayNode) {
            displayNode.setSelected(selected);
        }
    }

    /**
     * Tells selection listeners that the search bar has changed the selection, and repaints.
     */
    final void fireSearchSelection() {
        if (isSearchSelectable()) fireNodeSelection();
        repaint();
    }

    /**
     * Selects the editor node corresponding to the given model node.
     *
     * @param modelNode a {@link edu.cmu.tetrad.graph.Node} object
     */
    public final void selectNode(Node modelNode) {
        if (!isAllowNodeEdgeSelection()) {
            return;
        }

        DisplayNode graphNode = (DisplayNode) getModelNodesToDisplay().get(modelNode);

        if (graphNode != null) {
            graphNode.setSelected(true);
        }
    }

    /**
     * Selects the editor edge corresponding to the given model edge.
     *
     * @param modelEdge a {@link edu.cmu.tetrad.graph.Edge} object
     */
    public final void selectEdge(Edge modelEdge) {
        IDisplayEdge graphEdge = (IDisplayEdge) getModelEdgesToDisplay().get(modelEdge);
        graphEdge.setSelected(true);
    }

    /**
     * Selects all and only those edges that are connecting selected nodes. Should be called after every time the node
     * selection is changed.
     */
    public final void selectConnectingEdges() {
        if (!isAllowNodeEdgeSelection()) {
            return;
        }

        Component[] components = getComponents();

        for (Component comp : components) {
            if (comp instanceof IDisplayEdge graphEdge) {
                DisplayNode node1 = graphEdge.getComp1();
                DisplayNode node2 = graphEdge.getComp2();

                if (node2 != null) {
                    boolean selected = node1.isSelected() && node2.isSelected();
                    graphEdge.setSelected(selected);
                }
            }
        }
    }

    /**
     * Selects all and only those edges that are connecting selected nodes. Should be called after every time the node
     * selection is changed.
     */
    private void selectConnectingEdges(List<DisplayNode> displayNodes) {
        if (!isAllowNodeEdgeSelection()) {
            return;
        }

        Component[] components = getComponents();

        for (Component comp : components) {
            if (comp instanceof IDisplayEdge graphEdge) {
                DisplayNode node1 = graphEdge.getComp1();
                DisplayNode node2 = graphEdge.getComp2();

                if (node1 instanceof GraphNodeError) {
                    continue;
                }

                if (node2 instanceof GraphNodeError) {
                    continue;
                }

                if (node2 != null) {
                    boolean selected = displayNodes.contains(node1) && displayNodes.contains(node2);
                    graphEdge.setSelected(selected);
                }
            }
        }
    }

    public void paintComponent(Graphics g) {
//        Color background = getWorkbenchBackground();
//        g.setColor(background);
//        g.fillRect(0, 0, getWidth(), getHeight());
        super.paintComponent(g);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Turns on antialiasing before painting, so every node and edge painted beneath inherits it. Individual
     * components also set the hints themselves, since they can be painted outside the workbench (for example
     * when exporting an image).
     */
    @Override
    public void paint(Graphics g) {
        if (g instanceof Graphics2D g2) {
            WorkbenchStyle.applyHints(g2);
        }

        // Before any edge is painted, bring the choice of which edges bend, and how, up to date with the nodes as
        // they now stand. Done here rather than when an edge asks, so that it is done once per painting and is not
        // missed when the region being painted happens to contain no edge.
        refreshRouting();
        super.paint(g);
    }

    /**
     * The apexes of the edges, as last chosen together by {@link #refreshRouting()}; null until first needed.
     */
    private transient Map<DisplayEdge, Double> routedApexes;

    /**
     * A digest of the node bounds and edges that {@link #routedApexes} was chosen for.
     */
    private transient long routingSignature;

    /**
     * True if this workbench has too many edges for any of them to be drawn curved; see
     * {@link BezierRouter#MAX_CURVED_EDGES}.
     */
    private transient boolean straightOnly;

    /**
     * The apex chosen for the given edge when the bows of all the edges of this workbench are chosen together (see
     * {@link BezierRouter}): zero for an edge that is to be drawn straight, which is every edge that does not have
     * to bend around a node. The choice is brought up to date each time the workbench is painted.
     *
     * @param edge an edge of this workbench.
     * @return its signed apex, or null if the edge is not one of the edges routed (it is not anchored at both ends,
     * or it was added since the workbench was last painted).
     */
    Double routedApex(DisplayEdge edge) {
        if (this.routedApexes == null) {
            refreshRouting();
        }

        return this.straightOnly ? Double.valueOf(0.0) : this.routedApexes.get(edge);
    }

    /**
     * @return true if edges of this workbench may be drawn curved, so that moving one node can change the shape of
     * edges that are not attached to it.
     */
    boolean isCurvedEdges() {
        return !this.straightOnly;
    }

    /**
     * Chooses the bows of the edges anew if a node has moved or changed size, or an edge has been added, removed,
     * or given a different offset, since they were last chosen; this is checked rather than tracked by events, so
     * that no change can be missed. When the choice is made anew the whole workbench is repainted, since edges
     * other than the one that changed may have changed shape.
     */
    private void refreshRouting() {
        Component[] components = getComponents();
        long signature = 17;
        int numEdges = 0;

        for (Component component : components) {
            if (component instanceof DisplayNode) {
                Rectangle b = component.getBounds();
                signature = 31 * signature + b.x;
                signature = 31 * signature + b.y;
                signature = 31 * signature + b.width;
                signature = 31 * signature + b.height;
            } else if (component instanceof DisplayEdge e && AbstractWorkbench.isRouted(e)) {
                signature = 31 * signature + System.identityHashCode(e);
                signature = 31 * signature + System.identityHashCode(e.getNode1());
                signature = 31 * signature + System.identityHashCode(e.getNode2());
                signature = 31 * signature + Double.hashCode(e.getOffset());
                numEdges++;
            }
        }

        if (this.routedApexes != null && signature == this.routingSignature) {
            return;
        }

        Map<DisplayEdge, Double> byEdge = new IdentityHashMap<>();
        boolean straightOnly = numEdges > BezierRouter.MAX_CURVED_EDGES;

        if (!straightOnly) {
            List<Rectangle> nodes = new ArrayList<>();
            Map<Component, Integer> indices = new IdentityHashMap<>();
            List<DisplayEdge> routed = new ArrayList<>();

            for (Component component : components) {
                if (component instanceof DisplayNode) {
                    indices.put(component, nodes.size());
                    nodes.add(component.getBounds());
                } else if (component instanceof DisplayEdge e && AbstractWorkbench.isRouted(e)) {
                    routed.add(e);
                }
            }

            // An edge to a node that is not a component of this workbench is left to choose its own side.
            routed.removeIf(e -> !indices.containsKey(e.getNode1()) || !indices.containsKey(e.getNode2()));

            int[][] edges = new int[routed.size()][];
            double[] offsets = new double[routed.size()];

            for (int i = 0; i < routed.size(); i++) {
                edges[i] = new int[]{indices.get(routed.get(i).getNode1()), indices.get(routed.get(i).getNode2())};
                offsets[i] = routed.get(i).getOffset();
            }

            double[] apexes = BezierRouter.route(nodes.toArray(new Rectangle[0]), edges, offsets);

            for (int i = 0; i < routed.size(); i++) {
                byEdge.put(routed.get(i), apexes[i]);
            }
        }

        boolean first = this.routedApexes == null;
        this.routedApexes = byEdge;
        this.routingSignature = signature;
        this.straightOnly = straightOnly;

        // An edge that has just straightened or bent needs different bounds. Give it them now, before any edge is
        // painted, and not while it is being painted; see DisplayEdge.checkCurveBounds.
        for (Component component : components) {
            if (component instanceof DisplayEdge e) {
                e.syncCurveBounds();
            }
        }

        if (!first) {
            repaint();
        }
    }

    private static boolean isRouted(DisplayEdge edge) {
        return edge.getMode() != DisplayEdge.HALF_ANCHORED && edge.getNode1() != null && edge.getNode2() != null;
    }

    /**
     * Scrolls the workbench image so that the given node is in view, then selects that node.
     *
     * @param modelNode the model node to show.
     */
    public final void scrollWorkbenchToNode(Node modelNode) {
        Object o = getModelNodesToDisplay().get(modelNode);
        DisplayNode displayNode = (DisplayNode) o;

        if (displayNode != null) {
            Rectangle bounds = displayNode.getBounds();
            scrollRectToVisible(bounds);
            deselectAll();

            if (isAllowNodeEdgeSelection()) {
                displayNode.setSelected(true);
            }
        }
    }

    /**
     * Scrolls the workbench so that the given node is centered in the visible area (as nearly as the workbench's
     * bounds allow), deselects everything, and selects that node. Unlike {@link #scrollWorkbenchToNode(Node)},
     * which scrolls only as far as needed to bring the node into view and so tends to leave it at an edge, this
     * puts the node where the eye lands, which is what a find-variable control wants on a graph too large for its
     * scroll pane. Added 2026-9-12.
     *
     * @param modelNode the model node to show.
     * @return true if the node has a display node in this workbench and was shown.
     */
    public final boolean centerWorkbenchOnNode(Node modelNode) {
        Object o = getModelNodesToDisplay().get(modelNode);

        if (!(o instanceof DisplayNode displayNode)) {
            return false;
        }

        Rectangle bounds = displayNode.getBounds();
        Rectangle visible = getVisibleRect();

        if (visible.width > 0 && visible.height > 0) {
            int x = bounds.x + bounds.width / 2 - visible.width / 2;
            int y = bounds.y + bounds.height / 2 - visible.height / 2;
            x = Math.max(0, Math.min(x, getWidth() - visible.width));
            y = Math.max(0, Math.min(y, getHeight() - visible.height));
            scrollRectToVisible(new Rectangle(x, y, visible.width, visible.height));
        } else {
            scrollRectToVisible(bounds);
        }

        deselectAll();

        if (isAllowNodeEdgeSelection()) {
            displayNode.setSelected(true);
        }

        repaint();
        return true;
    }

    /**
     * <p>getBackground.</p>
     *
     * @return a {@link java.awt.Color} object
     */
    public Color getBackground() {
        return super.getBackground();
    }

    /**
     * Layouts the graph nodes using the given layout graph.
     *
     * @param layoutGraph the graph used for layouting the nodes. Must not be null.
     */
    public void layoutByGraph(Graph layoutGraph) {
        Map<String, Point> before = layoutSnapshot();

        LayoutUtil.arrangeBySourceGraph(this.graph, layoutGraph);

        for (Node modelNode : this.graph.getNodes()) {
            DisplayNode displayNode = (DisplayNode) getModelNodesToDisplay().get(modelNode);

            if (displayNode == null) {
                continue;
            }

            Dimension dim = displayNode.getPreferredSize();

            int centerX = modelNode.getCenterX();
            int centerY = modelNode.getCenterY();

            displayNode.setSize(dim);
            displayNode.setLocation(zoomed(centerX) - dim.width / 2, zoomed(centerY) - dim.height / 2);
        }

        separateNodes();
        fitCanvasToNodes();
        recordLayoutChange(before);
        layoutFollowers();

        // setGraphWithoutNotify(graph);
    }

    /**
     * Keeps display nodes from overlapping after a layout, preserving the layout's structure. Layouts that place
     * nodes on rows or columns (knowledge tiers, lag rows, layered drawings, causal order, the square) are
     * respaced within those rows and columns, so a tier stays a tier and a lag stays a row; layouts with no such
     * structure (Fruchterman-Reingold, Kamada-Kawai) get the pairwise push-apart of {@link #resolveNodeOverlaps()}.
     * A layout with no overlapping boxes is left exactly as it was: the circle layout is sized from the display
     * nodes' boxes and arrives overlap-free, and the row/column respacing would otherwise read its many
     * coincident coordinates (mirror pairs at the same y, top and bottom at the same x) as a grid and pull nodes
     * off the circle.
     */
    private void separateNodes() {
        if (!hasOverlaps()) {
            return;
        }

        if (!spreadStructuredLayout()) {
            resolveNodeOverlaps();
        }
    }

    /**
     * @return True if some pair of display node boxes, each padded by {@link #NODE_OVERLAP_MARGIN}, overlap.
     */
    private boolean hasOverlaps() {
        List<DisplayNode> nodes = new ArrayList<>();

        for (Node modelNode : this.graph.getNodes()) {
            DisplayNode displayNode = (DisplayNode) getModelNodesToDisplay().get(modelNode);
            if (displayNode != null) nodes.add(displayNode);
        }

        int n = nodes.size();
        double[] cx = new double[n], cy = new double[n], w = new double[n], h = new double[n];

        for (int i = 0; i < n; i++) {
            DisplayNode d = nodes.get(i);
            Dimension dim = d.getSize();
            if (dim.width <= 0 || dim.height <= 0) dim = d.getPreferredSize();
            cx[i] = d.getX() + dim.width / 2.0;
            cy[i] = d.getY() + dim.height / 2.0;
            w[i] = dim.width + NODE_OVERLAP_MARGIN;
            h[i] = dim.height + NODE_OVERLAP_MARGIN;
        }

        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (Math.abs(cx[i] - cx[j]) < (w[i] + w[j]) / 2.0
                        && Math.abs(cy[i] - cy[j]) < (h[i] + h[j]) / 2.0) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * Respaces a layout whose nodes lie on rows (nodes sharing a center y) or columns (sharing a center x) so that
     * no two boxes overlap, without moving any node off its row or column. A grid (rows and columns both present,
     * as in tiers and lag graphs) is respaced by whole columns, each just far enough from the previous for their
     * widest nodes to clear, and by whole rows likewise for their tallest, so alignment across rows and columns is
     * kept; existing gaps that already suffice are preserved. Rows alone are spread within each row and then
     * pushed apart; columns alone likewise.
     *
     * @return True if row or column structure was found (whether or not anything had to move); false for a layout
     * in which no two nodes share a coordinate.
     */
    public boolean spreadStructuredLayout() {
        List<DisplayNode> nodes = new ArrayList<>();
        List<Node> model = new ArrayList<>();

        for (Node modelNode : this.graph.getNodes()) {
            DisplayNode displayNode = (DisplayNode) getModelNodesToDisplay().get(modelNode);
            if (displayNode == null) continue;
            nodes.add(displayNode);
            model.add(modelNode);
        }

        int n = nodes.size();
        if (n < 2) return false;

        int[] cx = new int[n];
        int[] cy = new int[n];
        int[] w = new int[n];
        int[] h = new int[n];

        for (int i = 0; i < n; i++) {
            Dimension dim = nodes.get(i).getSize();
            if (dim.width <= 0 || dim.height <= 0) dim = nodes.get(i).getPreferredSize();
            cx[i] = model.get(i).getCenterX();
            cy[i] = model.get(i).getCenterY();
            w[i] = unzoomed(dim.width);
            h[i] = unzoomed(dim.height);
        }

        Map<Integer, List<Integer>> rows = new TreeMap<>();
        Map<Integer, List<Integer>> cols = new TreeMap<>();
        for (int i = 0; i < n; i++) {
            rows.computeIfAbsent(cy[i], k -> new ArrayList<>()).add(i);
            cols.computeIfAbsent(cx[i], k -> new ArrayList<>()).add(i);
        }

        boolean hasRows = rows.values().stream().anyMatch(g -> g.size() > 1);
        boolean hasCols = cols.values().stream().anyMatch(g -> g.size() > 1);
        if (!hasRows && !hasCols) return false;

        int margin = NODE_OVERLAP_MARGIN;
        boolean moved = false;

        // A grid (rows and columns both present, as in tiers and lag graphs) is respaced by whole columns and
        // whole rows, so that alignment across rows and columns is kept. Rows alone are spread within each row;
        // columns alone within each column.
        boolean grid = hasRows && hasCols;

        if (hasRows && !grid) {
            // Within each row: push right as needed, carrying the accumulated shift.
            for (List<Integer> row : rows.values()) {
                row.sort(Comparator.comparingInt(i -> cx[i]));
                int shift = 0;
                for (int k = 1; k < row.size(); k++) {
                    int prev = row.get(k - 1);
                    int cur = row.get(k);
                    int carried = cx[cur] + shift;
                    int needed = cx[prev] + (w[prev] + w[cur]) / 2 + margin;
                    int newX = Math.max(carried, needed);
                    shift = newX - cx[cur];
                    if (newX != cx[cur]) moved = true;
                    cx[cur] = newX;
                }
            }
        }

        if (hasRows) {
            // Between rows: push down as needed.
            int shift = 0;
            int prevY = Integer.MIN_VALUE;
            int prevH = 0;
            for (Map.Entry<Integer, List<Integer>> e : rows.entrySet()) {
                int y = e.getKey();
                List<Integer> row = e.getValue();
                int rowH = 0;
                for (int i : row) rowH = Math.max(rowH, h[i]);
                int newY = y + shift;
                if (prevY != Integer.MIN_VALUE) {
                    newY = Math.max(newY, prevY + (prevH + rowH) / 2 + margin);
                }
                shift = newY - y;
                if (newY != y) {
                    moved = true;
                    for (int i : row) cy[i] = newY;
                }
                prevY = newY;
                prevH = rowH;
            }
        }

        if (hasCols && !grid) {
            // Within each column: push down as needed.
            for (List<Integer> col : cols.values()) {
                col.sort(Comparator.comparingInt(i -> cy[i]));
                int shift = 0;
                for (int k = 1; k < col.size(); k++) {
                    int prev = col.get(k - 1);
                    int cur = col.get(k);
                    int carried = cy[cur] + shift;
                    int needed = cy[prev] + (h[prev] + h[cur]) / 2 + margin;
                    int newY = Math.max(carried, needed);
                    shift = newY - cy[cur];
                    if (newY != cy[cur]) moved = true;
                    cy[cur] = newY;
                }
            }
        }

        if (hasCols) {
            // Between columns: push right as needed, by the columns' widest nodes.
            {
                int shift = 0;
                int prevX = Integer.MIN_VALUE;
                int prevW = 0;
                for (Map.Entry<Integer, List<Integer>> e : cols.entrySet()) {
                    int x = e.getKey();
                    List<Integer> col = e.getValue();
                    int colW = 0;
                    for (int i : col) colW = Math.max(colW, w[i]);
                    int newX = x + shift;
                    if (prevX != Integer.MIN_VALUE) {
                        newX = Math.max(newX, prevX + (prevW + colW) / 2 + margin);
                    }
                    shift = newX - x;
                    if (newX != x) {
                        moved = true;
                        for (int i : col) cx[i] = newX;
                    }
                    prevX = newX;
                    prevW = colW;
                }
            }
        }

        if (!moved) return true;

        for (int i = 0; i < n; i++) {
            DisplayNode d = nodes.get(i);
            Dimension dim = d.getSize();
            if (dim.width <= 0 || dim.height <= 0) dim = d.getPreferredSize();
            d.setLocation(zoomed(cx[i]) - dim.width / 2, zoomed(cy[i]) - dim.height / 2);
            model.get(i).setCenter(cx[i], cy[i]);
        }

        fitCanvasToNodes();
        return true;
    }

    /**
     * The space kept between the top and left of the workbench and any curved edge, in pixels: room for the line's
     * width and its endpoint decorations, and a little more.
     */
    private static final int CURVE_VIEW_MARGIN = 14;

    /**
     * The box around every curved edge in the workbench, found by stepping along each curve as it is routed for
     * the nodes' current positions; or null if no edge curves. The box is computed from the node positions as they
     * are now, not from the edge components' bounds: a component's bounds catch up with a move of its nodes only
     * when the queued component-moved events run, so right after a layout they still describe the old drawing.
     */
    private Rectangle routedCurveBounds() {
        refreshRouting();

        if (this.straightOnly || this.routedApexes == null) {
            return null;
        }

        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        boolean any = false;

        for (Map.Entry<DisplayEdge, Double> entry : this.routedApexes.entrySet()) {
            double apex = entry.getValue();
            DisplayEdge edge = entry.getKey();

            if (apex == 0.0 || edge.getNode1() == null || edge.getNode2() == null) {
                continue;
            }

            Rectangle r1 = edge.getNode1().getBounds();
            Rectangle r2 = edge.getNode2().getBounds();
            double x1 = r1.getCenterX(), y1 = r1.getCenterY(), x2 = r2.getCenterX(), y2 = r2.getCenterY();
            double len = Math.hypot(x2 - x1, y2 - y1);

            if (len < 1e-6) {
                continue;
            }

            // The curve's control point is displaced twice the apex from the chord's midpoint, toward the chord's
            // left normal; see BezierRouter. Its extreme points are found by stepping along it.
            double cx = (x1 + x2) / 2.0 - (y2 - y1) / len * 2.0 * apex;
            double cy = (y1 + y2) / 2.0 + (x2 - x1) / len * 2.0 * apex;

            for (int i = 1; i < 16; i++) {
                double t = i / 16.0, u = 1.0 - t;
                double px = u * u * x1 + 2.0 * u * t * cx + t * t * x2;
                double py = u * u * y1 + 2.0 * u * t * cy + t * t * y2;
                minX = Math.min(minX, px);
                minY = Math.min(minY, py);
                maxX = Math.max(maxX, px);
                maxY = Math.max(maxY, py);
            }

            any = true;
        }

        if (!any) {
            return null;
        }

        return new Rectangle((int) Math.floor(minX), (int) Math.floor(minY),
                (int) Math.ceil(maxX - minX), (int) Math.ceil(maxY - minY));
    }

    /**
     * Moves every display node down and to the right by the same amount, if need be, so that no curved edge runs
     * off the top or the left of the workbench. A layout puts the nodes inside the workbench, but an edge that has
     * to bend around a node bows outside the box of its two endpoints, and for nodes near the top or left that can
     * put part of the curve at negative coordinates, where it cannot be scrolled to. (To the right and below,
     * {@link #adjustPreferredSize()} grows the workbench to hold its curves, so nothing is needed there.) Moving
     * all the nodes together changes no curve, since which edges bend and how depends only on where the nodes are
     * relative to one another.
     *
     * @return True if the nodes were moved.
     */
    private boolean shiftCurvesIntoView() {
        Rectangle curves = routedCurveBounds();

        if (curves == null) {
            return false;
        }

        int dx = curves.x < CURVE_VIEW_MARGIN ? CURVE_VIEW_MARGIN - curves.x : 0;
        int dy = curves.y < CURVE_VIEW_MARGIN ? CURVE_VIEW_MARGIN - curves.y : 0;

        if (dx == 0 && dy == 0) {
            return false;
        }

        // Moving a display node moves its model node with it (see ComponentHandler), so the layout as saved
        // moves too.
        for (Component component : getComponents()) {
            if (component instanceof DisplayNode) {
                component.setLocation(component.getX() + dx, component.getY() + dy);
            }
        }

        return true;
    }

    /**
     * Grows the workbench's preferred size (and scrollable maximum) to hold every display node and edge, first
     * moving the nodes, if need be, so that no curved edge runs off the top or left; and repaints.
     */
    private void fitCanvasToNodes() {
        shiftCurvesIntoView();
        adjustPreferredSize();
        if (getPreferredSize().getWidth() > getMaxX()) setMaxX((int) getPreferredSize().getWidth());
        if (getPreferredSize().getHeight() > getMaxY()) setMaxY((int) getPreferredSize().getHeight());
        revalidate();
        repaint();
    }

    /**
     * The gap kept between the boxes of any two display nodes by {@link #resolveNodeOverlaps()}, in pixels.
     */
    public static final int NODE_OVERLAP_MARGIN = 10;

    /**
     * Moves display nodes apart until no two of their boxes (padded by {@link #NODE_OVERLAP_MARGIN}) overlap, and
     * writes the resulting centers back to the model nodes so the layout persists. This is the fallback for
     * layouts with no row or column structure to preserve (Fruchterman-Reingold, Kamada-Kawai), whose centers are
     * placed without regard to how wide a node's label makes it; structured layouts use
     * {@link #spreadStructuredLayout()} instead. Overlapping pairs are separated along the
     * axis of smaller overlap, each node moving half the distance, repeatedly until no overlap remains (or a fixed
     * iteration budget is spent); the result is then shifted so that no node leaves the workbench's top-left. A
     * layout with no overlaps is left exactly as it was.
     *
     * @return True if any node was moved.
     */
    public boolean resolveNodeOverlaps() {
        List<DisplayNode> nodes = new ArrayList<>();
        List<Node> model = new ArrayList<>();

        for (Node modelNode : this.graph.getNodes()) {
            DisplayNode displayNode = (DisplayNode) getModelNodesToDisplay().get(modelNode);
            if (displayNode == null) continue;
            nodes.add(displayNode);
            model.add(modelNode);
        }

        int n = nodes.size();
        if (n < 2) return false;

        double[] cx = new double[n];
        double[] cy = new double[n];
        double[] w = new double[n];
        double[] h = new double[n];

        for (int i = 0; i < n; i++) {
            DisplayNode d = nodes.get(i);
            Dimension dim = d.getSize();
            if (dim.width <= 0 || dim.height <= 0) dim = d.getPreferredSize();
            cx[i] = d.getX() + dim.width / 2.0;
            cy[i] = d.getY() + dim.height / 2.0;
            w[i] = dim.width + NODE_OVERLAP_MARGIN;
            h[i] = dim.height + NODE_OVERLAP_MARGIN;
        }

        boolean moved = false;

        for (int iter = 0; iter < 500; iter++) {
            boolean any = false;

            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    double dx = cx[j] - cx[i];
                    double dy = cy[j] - cy[i];
                    double overlapX = (w[i] + w[j]) / 2.0 - Math.abs(dx);
                    double overlapY = (h[i] + h[j]) / 2.0 - Math.abs(dy);

                    if (overlapX <= 0 || overlapY <= 0) continue;
                    any = true;

                    // Coincident centers: separate along a deterministic direction.
                    if (dx == 0 && dy == 0) {
                        dx = ((i + j) % 2 == 0) ? 1 : -1;
                        dy = 0.5;
                    }

                    // Move apart along the axis needing the smaller shift; the push is split between the two.
                    if (overlapX < overlapY) {
                        double sign = dx >= 0 ? 1 : -1;
                        cx[i] -= sign * overlapX / 2.0;
                        cx[j] += sign * overlapX / 2.0;
                    } else {
                        double sign = dy >= 0 ? 1 : -1;
                        cy[i] -= sign * overlapY / 2.0;
                        cy[j] += sign * overlapY / 2.0;
                    }
                }
            }

            if (!any) break;
            moved = true;
        }

        if (!moved) return false;

        // Keep everything on the canvas: nothing may extend past the top-left margin.
        double minLeft = Double.POSITIVE_INFINITY;
        double minTop = Double.POSITIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            minLeft = Math.min(minLeft, cx[i] - w[i] / 2.0);
            minTop = Math.min(minTop, cy[i] - h[i] / 2.0);
        }
        double shiftX = minLeft < NODE_OVERLAP_MARGIN ? NODE_OVERLAP_MARGIN - minLeft : 0;
        double shiftY = minTop < NODE_OVERLAP_MARGIN ? NODE_OVERLAP_MARGIN - minTop : 0;

        for (int i = 0; i < n; i++) {
            DisplayNode d = nodes.get(i);
            Dimension dim = d.getSize();
            if (dim.width <= 0 || dim.height <= 0) dim = d.getPreferredSize();
            int centerX = (int) Math.round(cx[i] + shiftX);
            int centerY = (int) Math.round(cy[i] + shiftY);
            d.setLocation(centerX - dim.width / 2, centerY - dim.height / 2);
            model.get(i).setCenter(unzoomed(centerX), unzoomed(centerY));
        }

        fitCanvasToNodes();
        return true;
    }

    /**
     * <p>Getter for the field <code>knowledge</code>.</p>
     *
     * @return a {@link edu.cmu.tetrad.data.Knowledge} object
     */
    public Knowledge getKnowledge() {
        return this.knowledge;
    }

    /**
     * <p>Setter for the field <code>knowledge</code>.</p>
     *
     * @param knowledge a {@link edu.cmu.tetrad.data.Knowledge} object
     */
    public void setKnowledge(Knowledge knowledge) {
        this.knowledge = knowledge;
    }

    /**
     * <p>getSourceGraph.</p>
     *
     * @return a {@link edu.cmu.tetrad.graph.Graph} object
     */
    public Graph getSourceGraph() {
        return getGraph();
    }

    /**
     * Not implemented for the workbench.
     */
    public void layoutByKnowledge() {

        if (getKnowledge() != null) {
            LayoutUtil.layoutByKnowledgeTiers(this.graph, getKnowledge());
        } else {
            LayoutUtil.layoutByKnowledgeIndices(this.graph);
        }

        revalidate();
        repaint();
    }

    /**
     * <p>getVisibleRect.</p>
     *
     * @return a {@link java.awt.Rectangle} object
     */
    public Rectangle getVisibleRect() {
//        List<Node> nodes = this.graph.getNodes();
//
//        if (nodes.isEmpty()) {
//            return new Rectangle();
//        }
//
//        DisplayNode displayNode = (DisplayNode) getModelNodesToDisplay().get(nodes.getFirst());
//        Rectangle rect = displayNode.getBounds();
//
//        for (int i = 1; i < nodes.size(); i++) {
//            displayNode = (DisplayNode) getModelNodesToDisplay().get(nodes.get(i));
//            rect = rect.union(displayNode.getBounds());
//        }
//
//        rect = rect.union(super.getVisibleRect());
//
//        return rect;

        return super.getVisibleRect();
    }

    /**
     * <p>scrollNodesToVisible.</p>
     *
     * @param nodes a {@link java.util.List} object
     */
    public void scrollNodesToVisible(List<Node> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return;
        }

        DisplayNode displayNode = (DisplayNode) getModelNodesToDisplay().get(nodes.getFirst());
        Rectangle rect = displayNode.getBounds();

        for (int i = 1; i < nodes.size(); i++) {
            displayNode = (DisplayNode) getModelNodesToDisplay().get(nodes.get(i));
            rect = rect.union(displayNode.getBounds());
        }

        adjustPreferredSize();
        scrollRectToVisible(rect);
    }

    /**
     * <p>getComponent.</p>
     *
     * @param edge a {@link edu.cmu.tetrad.graph.Edge} object
     * @return a {@link java.awt.Component} object
     */
    public Component getComponent(Edge edge) {
        return (DisplayEdge) this.modelEdgesToDisplay.get(edge);
    }

    /**
     * <p>getComponent.</p>
     *
     * @param node a {@link edu.cmu.tetrad.graph.Node} object
     * @return a {@link java.awt.Component} object
     */
    public Component getComponent(Node node) {
        return (DisplayNode) this.modelNodesToDisplay.get(node);
    }

    /**
     * <p>getNewModelNode.</p>
     *
     * @return a {@link edu.cmu.tetrad.graph.Node} object
     */
    public abstract Node getNewModelNode();

    /**
     * Returns a new DisplayNode object for the given modelNode.
     *
     * @param modelNode a Node object representing the model node
     * @return a DisplayNode object for the given modelNode
     */
    public abstract DisplayNode getNewDisplayNode(Node modelNode);

    /**
     * Retrieves a new display edge based on the given model edge.
     *
     * @param modelEdge the model edge to create a new display edge from
     * @return a new {@link IDisplayEdge} object
     */
    public abstract IDisplayEdge getNewDisplayEdge(Edge modelEdge);

    /**
     * Retrieves a new model edge between two nodes.
     *
     * @param node1 The first {@link Node} object in the edge.
     * @param node2 The second {@link Node} object in the edge.
     * @return A new model edge between the two nodes.
     */
    public abstract Edge getNewModelEdge(Node node1, Node node2);

    // ============================PRIVATE METHODS=========================//

    /**
     * Returns a new tracking edge for the given display node and mouse location.
     *
     * @param displayNode The display node to create the tracking edge for. Must not be null.
     * @param mouseLoc    The location of the mouse pointer. Must not be null.
     * @return The new tracking edge for the given display node and mouse location.
     */
    public abstract IDisplayEdge getNewTrackingEdge(DisplayNode displayNode, Point mouseLoc);

    /**
     * Sets the display workbench model to the indicated model. (Called when the workbench is first constructed as well
     * as whenever the workbench model is changed.)
     */
    protected void setGraphWithoutNotify(Graph graph) {
        if (graph == null) {
            throw new IllegalArgumentException("Graph model cannot be null.");
        }

        if (!graph.equals(getGraph())) {
            this.graphStack.addLast(new EdgeListGraph(graph));
        }

        this.graph = graph;

        // The PAG edge specialization markups were computed here on a copy of the graph that was then dropped; a
        // copy has edge objects of its own, so nothing was marked by it, and for a large PAG it took as long as
        // the marking that counts, in markPagEdgeSpecializations. Removed 2026-12-8.

        this.modelEdgesToDisplay = new HashMap<>();
        this.modelNodesToDisplay = new HashMap<>();
        this.displayToModel = new HashMap<>();
        this.displayToLabels = new HashMap<>();

        removeAll();
        graph.addPropertyChangeListener(this.propChangeHandler);

        // extract the current contents from the model...
        List<Node> nodes = graph.getNodes();
        for (Node node : nodes) {
            if (!getModelNodesToDisplay().containsKey(node)) {
                addNode(node);
            }
        }

        Set<Edge> edges = graph.getEdges();
        for (Edge edge : edges) {
            if (!getModelEdgesToDisplay().containsKey(edge)) {
                addEdge(edge);
            }
        }

        adjustPreferredSize();

        if (getPreferredSize().getWidth() > getMaxX()) {
            setMaxX((int) getPreferredSize().getWidth());
        }

        if (getPreferredSize().getHeight() > getMaxY()) {
            setMaxY((int) getPreferredSize().getHeight());
        }

        revalidate();
        repaint();
    }

    private void addLast(Graph graph) {
        if (graph instanceof SessionWrapper) {
            return;
        }

        this.graphStack.addLast(new EdgeListGraph(graph));
    }

    /**
     * @return the maximum x value (for dragging).
     */
    private int getMaxX() {
        return this.maxX;
    }

    /**
     * Sets the maximum x value (for dragging).
     *
     * @param maxX the maximum x value (Must be greater than or equal to 100).
     */
    private void setMaxX(int maxX) {
        if (maxX < 100) {
            throw new IllegalArgumentException();
        }

        this.maxX = maxX;
    }

    /**
     * Adjusts the bounds of the workbench to included the point (0, 0) and the union of the bounds rectangles of all of
     * the components in the workbench. This allows for scrollbars to automatically reflect the position of a component
     * which is being dragged.
     */
    private void adjustPreferredSize() {
        Component[] components = getComponents();

        // The canvas is never smaller than the scroll window it sits in (so a small layout still fills the
        // viewport and nothing looks clipped), nor than a 400 x 400 fallback when there is no viewport yet.
        Rectangle r = new Rectangle(0, 0, 400, 400);
        if (getParent() instanceof JViewport viewport) {
            Dimension extent = viewport.getExtentSize();
            if (extent.width > 0 && extent.height > 0) {
                r = new Rectangle(0, 0, extent.width, extent.height);
            }
        }

        for (Component component1 : components) {
            r = r.union(component1.getBounds());
        }

        // A curved edge bows outside the box of its two nodes, and an edge component's own box catches up with a
        // move of its nodes only when the queued component-moved events run — so right after a layout the union
        // above can stop short of where the curves now reach, below and to the right. Size the canvas from the
        // curves themselves, as they are routed for the nodes' current positions.
        Rectangle curves = routedCurveBounds();

        if (curves != null) {
            curves.grow(CURVE_VIEW_MARGIN, CURVE_VIEW_MARGIN);
            r = r.union(curves);
        }

        // Apparently both of these are required to get the scrollbars to reset.
        // I'm
        // guessing the scrollbars pay attention to preferred size but the
        // setSize() e
        // call throws an event. jdramsey 1/24/2014
        setPreferredSize(new Dimension(r.width, r.height));
        setSize(new Dimension(r.width, r.height));
    }

    /**
     * Adds a session node to the workbench centered at the specified location; the type of node added is determined by
     * the mode of the workbench.
     *
     * @param loc the location of the center of the session node.
     */
    private void addNode(Point loc) throws IllegalArgumentException {
        Node modelNode = getNewModelNode();

        if (modelNode.getNodeType() == NodeType.MEASURED && !isAddMeasuredVarsAllowed()) {
            throw new IllegalArgumentException("Attempt to add measured variable " + "when this has been disallowed.");
        }

        // Add the model node to the display workbench model. The click point is a display point.
        modelNode.setCenterX(unzoomed(loc.x));
        modelNode.setCenterY(unzoomed(loc.y));
        getGraph().addNode(modelNode);
        firePropertyChange("modelChanged", null, null);

    }

    /**
     * Adds the given model node to the model and adds a corresponding display node to the display.
     *
     * @param modelNode the model node.
     */
    private void addNode(Node modelNode) {
        if (getModelNodesToDisplay().containsKey(modelNode)) {
            return;
        }

        if (modelNode.getNodeType() == NodeType.MEASURED && !isAddMeasuredVarsAllowed()) {
            throw new IllegalArgumentException("Attempt to add measured variable " + "when this has been disallowed.");
        }

        // Pick a location for the node:
        // (1) If the node has a location in the workbench info object, use
        // that.
        // (2) If not, then if the node is an error term, pick a location
        // that's down and to the right of its associated term.
        // (3) If it's an error term that doesn't have an associated node,
        // don't add it.
        // (4) Otherwise, pick a random location.

        // Construct a display node for the model node.
        DisplayNode displayNode = getNewDisplayNode(modelNode);

        // Link the display node to the model node.
        getModelNodesToDisplay().put(modelNode, displayNode);
        getDisplayToModel().put(displayNode, modelNode);

        // Set the bounds of the display node.
        placeDisplayNode(modelNode, displayNode);

        // add the display node
        add(displayNode, 0);

        snapNodeToGrid(displayNode);

        // Add listeners.
        displayNode.addComponentListener(this.compHandler);
        displayNode.addMouseListener(this.mouseHandler);
        displayNode.addMouseMotionListener(this.mouseMotionHandler);
        displayNode.addPropertyChangeListener(this.propChangeHandler);

        adjustForNewModelNodes();

        repaint();
        validate();

        firePropertyChange("nodeAdded", null, displayNode);
        firePropertyChange("allNodesAdded", null, null);
    }

    private void adjustForNewModelNodes() {
        this.graph.getNodes().forEach(node -> {
            if (this.modelNodesToDisplay.get(node) == null) {

                // Construct a display node for the model node.
                DisplayNode displayNode = getNewDisplayNode(node);

                // Link the display node to the model node.
                this.modelNodesToDisplay.put(node, displayNode);
                this.displayToModel.put(displayNode, node);

                // Set the bounds of the display node.
                placeDisplayNode(node, displayNode);

                // add the display node
                add(displayNode, 0);

                // Add listeners.
                displayNode.addComponentListener(this.compHandler);
                displayNode.addMouseListener(this.mouseHandler);
                displayNode.addMouseMotionListener(this.mouseMotionHandler);
                displayNode.addPropertyChangeListener(this.propChangeHandler);

                // Fire notification event. jdramsey 12/11/01
                firePropertyChange("nodeAdded", null, displayNode);
            }
        });

        Map<DisplayNode, Node> trashMap = new HashMap<>();
        this.displayToModel.forEach((k, v) -> {
            if (k instanceof DisplayNode displayNode && v instanceof Node node) {

                if (!this.graph.containsNode(node)) {
                    trashMap.put(displayNode, node);
                }
            }
        });

        trashMap.forEach((k, v) -> {
            this.displayToModel.remove(k);
            this.modelNodesToDisplay.remove(v);
            firePropertyChange("nodeRemoved", null, k);
        });

        this.graph.getNodes().forEach(node -> {
            DisplayNode displayNode = (DisplayNode) this.modelNodesToDisplay.get(node);

            // Set the bounds of the display node.
            placeDisplayNode(node, displayNode);
        });
    }

    /**
     * Adds the specified edge to the model and updates the display to match.
     *
     * @param modelEdge the mode edge.
     */
    private void addEdge(Edge modelEdge) {
        if (modelEdge == null) {
            return;
        }

        if (modelEdge.isNull()) {
            return;
        }

        if (modelEdge.getNode1() == modelEdge.getNode2()) {
            return;
        }

        if (getModelEdgesToDisplay().containsKey(modelEdge)) {
            return;
        }

        // construct a display edge for the model edge
        Node modelNodeA = modelEdge.getNode1();
        Node modelNodeB = modelEdge.getNode2();

        DisplayNode displayNodeA = displayNode(modelNodeA);
        DisplayNode displayNodeB = displayNode(modelNodeB);

        if ((displayNodeA == null) || (displayNodeB == null)) {
            return;
        }

        IDisplayEdge displayEdge = getNewDisplayEdge(modelEdge);
        if (displayEdge == null) {
            return;
        }

        if (modelEdge.isHighlighted()) {
            displayEdge.setHighlighted(true);
        }

        // Honor a special line color set on the model edge; null leaves the workbench default.
        if (modelEdge.getLineColor() != null) {
            displayEdge.setLineColor(modelEdge.getLineColor());
        }

        if (pagEdgeSpecializationMarked) {

            // Mark the edge as a specialization if it is one. For directed edges only; the method setting these
            // properties only sets them for directed edges.
            if (modelEdge.getProperties().contains(Edge.Property.pl)) {
                displayEdge.setSolid(false);
            } else if (modelEdge.getProperties().contains(Edge.Property.nl)) {
                displayEdge.setSolid(true);
            }

            if (modelEdge.getProperties().contains(Edge.Property.pd)) {
                displayEdge.setThick(false);
            } else if (modelEdge.getProperties().contains(Edge.Property.dd)) {
                displayEdge.setThick(true);
            }
        }

        // Link the display edge to the model edge.
        getModelEdgesToDisplay().put(modelEdge, displayEdge);
        getDisplayToModel().put(displayEdge, modelEdge);

        // Add the display edge to the workbench. (Add it to the "back".)
        add((Component) displayEdge, -1);

        // Add listeners.
        ((Component) displayEdge).addComponentListener(this.compHandler);
        ((Component) displayEdge).addMouseListener(this.mouseHandler);
        ((Component) displayEdge).addMouseMotionListener(this.mouseMotionHandler);
        ((Component) displayEdge).addPropertyChangeListener(this.propChangeHandler);

        // Reset offsets (for multiple edges between node pairs).
        resetEdgeOffsets(displayEdge);

        // Fire notification. jdramsey 12/11/01
        firePropertyChange("edgeAdded", null, displayEdge);
    }

    /**
     * Scans through all edges between two nodes, resets those edge's offset values. Note that these offsets are stored
     * in the edges themselves so this does not have to be recomputed all the time
     */
    private void resetEdgeOffsets(IDisplayEdge graphEdge) {
        try {
            DisplayNode displayNode1 = graphEdge.getNode1();
            DisplayNode displayNode2 = graphEdge.getNode2();

            Node node1 = displayNode1.getModelNode();
            Node node2 = displayNode2.getModelNode();

            Graph graph = getGraph();

            List<Edge> edges = graph.getEdges(node1, node2);

            for (int i = 0; i < edges.size(); i++) {
                // This used to take edges.iterator().next() each time through, i.e. always the first edge, so only
                // one edge of a multi-edge pair ever received an offset and the rest sat at zero, nearly on top of
                // it. Index by i so each edge gets its own slot.
                Edge edge = edges.get(i);
                Node _node1 = edge.getNode1();
                boolean awayFrom = (_node1 == node1);

                IDisplayEdge displayEdge = (IDisplayEdge) getModelEdgesToDisplay().get(edge);

                if (displayEdge != null) {
                    displayEdge.setOffset(AbstractWorkbench.calcEdgeOffset(i, edges.size(), awayFrom));
                }
            }
        } catch (UnsupportedOperationException e) {
            // This happens for the session workbench. The getEdges() method
            // is not implemented for it. Not sure if we'll ever need it to
            // be implemented. jdramsey 4/14/2004
        }
    }

    private DisplayNode displayNode(Node modelNodeA) {
        Object o = getModelNodesToDisplay().get(modelNodeA);

        if (o == null) {
            reconstiteMaps();
            o = getModelNodesToDisplay().get(modelNodeA);
        }

        return (DisplayNode) o;
    }

    /**
     * Finds the nearest node to a given point. More specifically, finds the node whose center point is nearest to the
     * given point. (If more than one such node exists, the one with lowest z-order is returned.)
     *
     * @param p the point for which the nearest node is requested.
     * @return the nearest node to point p.
     */
    private DisplayNode findNearestNode(Point p) {
        Component[] components = getComponents();
        double distance, leastDistance = Double.POSITIVE_INFINITY;
        int index = -1;

        for (int i = 0; i < components.length; i++) {
            if (components[i] instanceof DisplayNode node) {

                distance = AbstractWorkbench.distance(p, node.getCenterPoint());

                if (distance < leastDistance) {
                    leastDistance = distance;
                    index = i;
                }
            }
        }

        if (index != -1) {
            return (DisplayNode) (components[index]);
        } else {
            return null;
        }
    }

    /**
     * Finishes drawing a rubberband.
     *
     * @see #startRubberband
     */
    private void finishRubberband() {
        if (this.rubberband != null) {
            remove(this.rubberband);
            this.rubberband = null;
            repaint();
        }
    }

    /**
     * Finishes the drawing of a new edge.
     *
     * @see #startEdge
     */
    private void finishEdge() {
        if (getTrackedEdge() == null) {
            return;
        }

        // Retrieve the two display components this edge should connect.
        DisplayNode comp1 = getTrackedEdge().getComp1();
        Point p = getTrackedEdge().getTrackPoint();
        DisplayNode comp2 = findNearestNode(p);

        // Edges to self are not supported.
        if (comp1 != comp2) {

            // Construct the model edge
            try {
                Node node1 = (Node) (getDisplayToModel().get(comp1));
                Node node2 = (Node) (getDisplayToModel().get(comp2));
                Edge modelEdge = getNewModelEdge(node1, node2);

                // Add model edge to model; this will result in an event fired
                // back from the model to add a display edge, so we can remove
                // the tracked edge and forget about it.
                this.graph.addEdge(modelEdge);
                setGraph(this.graph);
                firePropertyChange("modelChanged", null, null);
            } catch (Exception e) {
                e.printStackTrace();

                if (isNodeEdgeErrorsReported()) {
                    JOptionPane.showMessageDialog(JOptionUtils.centeringComp(), e.getMessage());
                }
            }
        }

        remove((Component) getTrackedEdge());
        repaint();

        // reset the tracked edge to null to wait for the next attempt
        // at adding an edge.
        this.trackedEdge = null;
    }

    /**
     * Fires a property change event, property name = "selectedNodes", with the new node selection as its new value (a
     * List).
     */
    private void fireNodeSelection() {
        Component[] components = getComponents();
        List<Node> selection = new LinkedList<>();

        for (Component component : components) {
            if (component instanceof DisplayNode displayNode) {

                if (displayNode.isSelected()) {
                    Node modelNode = (Node) (getDisplayToModel().get(displayNode));

                    selection.add(modelNode);
                }
            }
        }

        if (isAllowMultipleNodeSelection()) {
            firePropertyChange("selectedNodes", null, selection);
        } else {
            if (selection.size() == 1) {
                firePropertyChange("selectedNode", null, selection.getFirst());
            } else {
                throw new IllegalStateException(
                        "Multiple or null selection detected " + "when single selection mode is set.");
            }
        }
    }

    /**
     * Registers the remove and backspace keys to remove selected objects.
     */
    protected void registerKeys() {
        getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "DELETE");
        getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "DELETE");

        Action deleteAction = new AbstractAction() {
            public void actionPerformed(ActionEvent e) {
                AbstractWorkbench workbench = (AbstractWorkbench) e.getSource();

                // Now that nodes can be selected on read-only displays (see MouseHandler.mouseClicked), the delete
                // keys must not delete from them.
                if (!workbench.isEnableEditing()) {
                    return;
                }

                List<Component> components = workbench.getSelectedComponents();
                int numNodes = 0, numEdges = 0;

                for (Component c : components) {
                    if (c instanceof DisplayNode) {
                        numNodes++;
                    } else if (c instanceof DisplayEdge) {
                        numEdges++;
                    }
                }

                StringBuilder buf = new StringBuilder();

                if (isDeleteVariablesAllowed()) {
                    buf.append("Number of nodes selected = ");
                    buf.append(numNodes);
                }

                buf.append("\nNumber of edges selected = ");
                buf.append(numEdges);
                buf.append("\n\nDelete selected items?");

                int ret = JOptionPane.showConfirmDialog(workbench, buf.toString());

                if (ret != JOptionPane.YES_OPTION) {
                    return;
                }

                deleteSelectedObjects();
            }
        };

        getActionMap().put("DELETE", deleteAction);

        // Zoom shortcuts: the menu shortcut key (Ctrl, or Command on a Mac) with plus, minus, and zero. Bound for
        // when the workbench has focus, which it takes when the mouse enters it, so with several workbenches in
        // one window the one under the mouse zooms.
        int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        InputMap focused = getInputMap(JComponent.WHEN_FOCUSED);
        focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, menuMask), "ZOOM_IN");
        focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_PLUS, menuMask), "ZOOM_IN");
        focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_ADD, menuMask), "ZOOM_IN");
        focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, menuMask), "ZOOM_OUT");
        focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, menuMask), "ZOOM_OUT");
        focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_0, menuMask), "ZOOM_RESET");
        focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_NUMPAD0, menuMask), "ZOOM_RESET");

        getActionMap().put("ZOOM_IN", new AbstractAction() {
            public void actionPerformed(ActionEvent e) {
                zoomAboutViewportCenter(getZoom() * 1.25);
            }
        });

        getActionMap().put("ZOOM_OUT", new AbstractAction() {
            public void actionPerformed(ActionEvent e) {
                zoomAboutViewportCenter(getZoom() / 1.25);
            }
        });

        getActionMap().put("ZOOM_RESET", new AbstractAction() {
            public void actionPerformed(ActionEvent e) {
                zoomAboutViewportCenter(1.0);
            }
        });

//        if (this.controlDispatcher == null) {
//            this.controlDispatcher = this::respondToControlKey;
//        }

        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(this.controlDispatcher);
    }

//    private boolean respondToControlKey(KeyEvent e) {
//        if (hasFocus()) {
//            int keyCode = e.getKeyCode();
//            int id = e.getID();
//
//            if (keyCode == KeyEvent.VK_ALT) {
//                if (id == KeyEvent.KEY_PRESSED) {
//                    this.workbenchMode = AbstractWorkbench.ADD_EDGE;
//                    setCursor(new Cursor(Cursor.CROSSHAIR_CURSOR));
//                } else if (id == KeyEvent.KEY_RELEASED) {
//                    finishEdge();
//                    this.workbenchMode = AbstractWorkbench.SELECT_MOVE;
//                    setCursor(new Cursor(Cursor.DEFAULT_CURSOR));
//                }
//            }
//        }
//
//        return false;
//    }

    AbstractWorkbench getWorkbench() {
        return this;
    }

    /**
     * In response to a request from the model, removes the display node corresponding to the given model node from the
     * display. Assumes that the model node was removed from the model and that this request is coming from the
     * propertyChange() method. DO NOT CALL THIS METHOD DIRECTLY; RATHER, REMOVE THE MODEL NODE DIRECTLY FROM THE MODEL
     * AND LET THE ENSUING EVENTS FROM MODEL TO DISPLAY REMOVE THE NODE FROM THE DISPLAY. OTHERWISE, THE DISPLAY AND
     * MODEL WILL GET OUT OF SYNC!
     *
     * @param modelNode the model node to be removed.
     */
    private void removeNode(Node modelNode) {
        if (modelNode == null) {
            throw new NullPointerException("Attempt to remove a null model node.");
        }

        DisplayNode displayNode = (DisplayNode) (getModelNodesToDisplay().get(modelNode));

        if (displayNode == null) {
            getModelNodesToDisplay().remove(modelNode);
        } else {
            setNodeLabel(modelNode, null, 0, 0);
            remove(displayNode);
            getDisplayToModel().remove(displayNode);
            getModelNodesToDisplay().remove(modelNode);
            displayNode.removePropertyChangeListener(this.propChangeHandler);
            repaint();

            // Fire notification.
            firePropertyChange("nodeRemoved", displayNode, null);
        }
    }

    /**
     * Removes the given display node from the workbench by requesting that the model remove the corresponding model
     * node.
     *
     * @param displayNode the display node.
     */
    private void removeNode(DisplayNode displayNode) {
        if (displayNode == null) {
            return;
        }

        Node modelNode = (Node) (getDisplayToModel().get(displayNode));

        if (modelNode == null) {
            return;
        }

        // Error nodes cannot be removed explicitly; they must be removed by
        // removing the nodes they are attached to.
        if (!(modelNode.getNodeType() == NodeType.ERROR)) {
            getGraph().removeNode(modelNode);
        }

        adjustForNewModelNodes();

        firePropertyChange("modelChanged", null, null);
    }

    /**
     * In response to a request from the model, removes the display edge corresponding to the given model edge from the
     * display. Assumes that the model edge was removed from the model and that this request is coming from the
     * propertyChange() method. DO NOT CALL THIS METHOD DIRECTLY; RATHER, REMOVE THE MODEL EDGE FROM THE MODEL AND LET
     * THE ENSUING EVENTS (FROM MODEL TO DISPLAY) REMOVE THE EDGE FROM THE DISPLAY. OTHERWISE, THE DISPLAY AND MODEL
     * WILL GET OUT OF SYNC.
     */
    private void removeEdge(Edge modelEdge) {
        if (modelEdge == null) {
            return;
        }

        IDisplayEdge displayEdge = (IDisplayEdge) (getModelEdgesToDisplay().get(modelEdge));

        if (displayEdge == null) {
            getModelEdgesToDisplay().remove(modelEdge);
        } else {
            removeEdgeLabel(modelEdge);
            remove((Component) displayEdge);
            getDisplayToModel().remove(displayEdge);
            getModelEdgesToDisplay().remove(modelEdge);

            ((Component) displayEdge).removePropertyChangeListener(this.propChangeHandler);
            repaint();
            firePropertyChange("edgeRemoved", displayEdge, null);
        }
    }

    /**
     * Removes the given display edge from the workbench by requesting that the model remove the corresponding model
     * edge.
     */
    private void removeEdge(IDisplayEdge displayEdge) {
        if (displayEdge == null) {
            return;
        }

        Edge modelEdge = (Edge) (getDisplayToModel().get(displayEdge));

        try {
            getGraph().removeEdge(modelEdge);
            firePropertyChange("modelChanged", null, null);
        } catch (Exception e) {
            if (isNodeEdgeErrorsReported()) {
                JOptionPane.showMessageDialog(JOptionUtils.centeringComp(), e.getMessage());
            }
        }
    }

    /**
     * Selects all of the nodes inside the rubberband and all edges connecting selected nodes.
     *
     * @param rubberband The rubberband shape appearing in the GUI.
     * @param edgesOnly  Whether the shift key is down.
     */
    private void selectAllInRubberband(Rubberband rubberband, boolean edgesOnly) {
        if (!isAllowNodeEdgeSelection()) {
            return;
        }

        if (!edgesOnly) {
            deselectAll();
        }

        Shape rubberShape = rubberband.getShape();
        Point rubberLoc = rubberband.getLocation();
        Component[] components = getComponents();
        List<DisplayNode> selectedNodes = new ArrayList<>();

        for (Component comp : components) {
            if (comp instanceof DisplayNode graphNode) {
                Rectangle bounds = comp.getBounds();
                bounds.translate(-rubberLoc.x, -rubberLoc.y);

                if (rubberShape.intersects(bounds)) {
                    selectedNodes.add(graphNode);
                }
            }
        }

        if (edgesOnly) {
            selectConnectingEdges(selectedNodes);
        } else {
            for (DisplayNode graphNode : selectedNodes) {
                graphNode.setSelected(true);
            }

            selectConnectingEdges();
        }
    }

    /**
     * @return the maximum y value (for dragging).
     */
    private int getMaxY() {
        return this.maxY;
    }

    /**
     * Sets the maximum x value (for dragging).
     *
     * @param maxY the maximum Y value (Must be greater than or equal to 100).
     */
    private void setMaxY(int maxY) {
        if (maxY < 100) {
            throw new IllegalArgumentException();
        }

        this.maxY = maxY;
    }

    /**
     * Starts a tracked edge by anchoring it to one node and specifying the initial mouse track point.
     *
     * @param node     the initial anchored node.
     * @param mouseLoc the initial tracking mouse location.
     */
    private void startEdge(DisplayNode node, Point mouseLoc) {
        if (getTrackedEdge() != null) {
            remove((Component) getTrackedEdge());
            this.trackedEdge = null;
            repaint();
        }

        this.trackedEdge = getNewTrackingEdge(node, mouseLoc);
        add((Component) getTrackedEdge(), -1);
        deselectAll();
    }

    /**
     * Starts dragging a node.
     *
     * @param p the click point for the drag.
     */
    private void startNodeDrag(Point p) {
        if (!this.allowNodeDragging) {
            return;
        }

        this.clickPoint = p;
        this.dragNodes = getSelectedNodes();
        this.dragGroupMoved = false;
        this.layoutBeforeDrag = layoutSnapshot();
    }

    /**
     * Starts drawing a rubberband to allow selection of multiple nodes.
     *
     * @param p the point where the rubberband begins.
     * @see #finishRubberband
     */
    private void startRubberband(Point p) {
        if (this.rubberband != null) {
            remove(this.rubberband);
            this.rubberband = null;
            repaint();
        }

        if (isAllowNodeEdgeSelection() && isAllowMultipleNodeSelection()) {
            this.rubberband = new Rubberband(p);
            add(this.rubberband, 0);
            this.rubberband.repaint();
        }
    }

    private void snapNodeToGrid(DisplayNode node) {
        final int gridSize = GRID_SIZE;

        int x = node.getCenterPoint().x;
        int y = node.getCenterPoint().y;

        x = gridSize * ((x + gridSize / 2) / gridSize);
        y = gridSize * ((y + gridSize / 2) / gridSize);

        node.setLocation(x - node.getSize().width / 2, y - node.getSize().height / 2);
    }

    /**
     * Snaps a dragged group of nodes to the grid as a rigid body: the whole group is translated by the offset
     * that puts the center of the anchor (the node the mouse was on) on a grid point, so the nodes keep their
     * positions relative to one another. Snapping each node separately would instead distort any layout whose
     * nodes are not already on the grid, such as a circle. If the translation would push a node off the top or
     * left of the workbench, the group is moved back by whole grid steps.
     *
     * @param anchor the node that was dragged; a member of the drag group.
     */
    private void snapDragGroupToGrid(DisplayNode anchor) {
        List<DisplayNode> dragNodes = this.dragNodes;

        if (dragNodes == null || dragNodes.isEmpty()) {
            return;
        }

        Point center = anchor.getCenterPoint();

        int deltaX = GRID_SIZE * ((center.x + GRID_SIZE / 2) / GRID_SIZE) - center.x;
        int deltaY = GRID_SIZE * ((center.y + GRID_SIZE / 2) / GRID_SIZE) - center.y;

        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;

        for (DisplayNode _node : dragNodes) {
            minX = TMath.min(minX, _node.getLocation().x + deltaX);
            minY = TMath.min(minY, _node.getLocation().y + deltaY);
        }

        while (minX < 0) {
            minX += GRID_SIZE;
            deltaX += GRID_SIZE;
        }

        while (minY < 0) {
            minY += GRID_SIZE;
            deltaY += GRID_SIZE;
        }

        if (deltaX == 0 && deltaY == 0) {
            return;
        }

        for (DisplayNode _node : dragNodes) {
            _node.setLocation(_node.getLocation().x + deltaX, _node.getLocation().y + deltaY);
        }
    }

    private void handleMouseClicked(MouseEvent e) {
        Object source = e.getSource();

        if (!isAllowNodeEdgeSelection()) {
            return;
        }

        if (source instanceof DisplayNode) {
            nodeClicked(source, e);
        } else if (source instanceof IDisplayEdge) {
            edgeClicked(source, e);
        } else {

            // This shouldn't be here, but I can't get it to work higher up.
            if (isEnableEditing() && e.isAltDown() && e.isControlDown() && e.isMetaDown()) {
                if (Preferences.userRoot().getBoolean("experimental", false)) {
                    JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                            "Setting to published interface on next restart.");
                    Preferences.userRoot().putBoolean("experimental", false);
                } else {
                    JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                            "Setting to experimental interface on next restart.");
                    Preferences.userRoot().putBoolean("experimental", true);
                }
            }

            // A right click (or control-click) on the background is what opens the popup with the Layout menu
            // (see handleMousePressed), and the click event arrives after the popup has been launched. Clearing
            // the selection here meant every layout chosen from that popup started from an empty selection, so
            // "Distance From Selected" had nothing to work with and a selection made to track variables through a
            // relayout was lost before the layout ran. The layouts themselves preserve selection; only this click
            // discarded it. Added 2026-9-12.
            if (isRightClickPopupAllowed() && (SwingUtilities.isRightMouseButton(e) || e.isControlDown())) {
                return;
            }

            deselectAll();
        }
    }

    private void edgeClicked(Object source, MouseEvent e) {
        IDisplayEdge graphEdge = (IDisplayEdge) (source);

        if (e.getClickCount() == 2) {
            if (isEnableEditing()) {
                deselectAll();
                graphEdge.launchAssociatedEditor();
                firePropertyChange("edgeLaunch", graphEdge, graphEdge);
            }
        } else {
            if (isAllowEdgeReorientation() && isEnableEditing()) {
                reorientEdge(source, e);
            }

            if (graphEdge.isSelected()) {
                graphEdge.setSelected(false);
            } else if (e.isShiftDown()) {
                graphEdge.setSelected(true);
            } else {
                deselectAll();
                graphEdge.setSelected(true);
            }
        }
    }

    private void nodeClicked(Object source, MouseEvent e) {
        DisplayNode node = (DisplayNode) source;

        if (e.getClickCount() == 2) {
            if (isAllowDoubleClickActions() && isEnableEditing()) {
                doDoubleClickAction(node);
            }
        } else {
            if (node.isSelected()) {
                node.setSelected(false);
            } else {
                if (!e.isShiftDown()) {
                    deselectAll();
                }

                node.setSelected(true);
            }
            selectConnectingEdges();
            fireNodeSelection();
        }
    }

    private void reorientEdge(Object source, MouseEvent e) {
        IDisplayEdge graphEdge = (IDisplayEdge) (source);
        Point point = e.getPoint();
        PointPair connectedPoints = graphEdge.getConnectedPoints();
        Point pointA = connectedPoints.getFrom();
        Point pointB = connectedPoints.getTo();
        double length = AbstractWorkbench.distance(pointA, pointB);
        double endpointRadius = TMath.min(20.0, length / 3.0);

        if (e.isShiftDown()) {
            if (AbstractWorkbench.distance(point, pointA) < endpointRadius) {
                toggleEndpoint(graphEdge, 1);
                fireModelChanged();
            } else if (AbstractWorkbench.distance(point, pointB) < endpointRadius) {
                toggleEndpoint(graphEdge, 2);
                firePropertyChange("modelChanged", null, null);
            }
        } else {
            if (AbstractWorkbench.distance(point, pointA) < endpointRadius) {
                directEdge(graphEdge, 1);
                firePropertyChange("modelChanged", null, null);
            } else if (AbstractWorkbench.distance(point, pointB) < endpointRadius) {
                directEdge(graphEdge, 2);
                firePropertyChange("modelChanged", null, null);
            }
        }
    }

    private void fireModelChanged() {
        firePropertyChange("modelChanged", null, null);
    }

    private void handleMousePressed(MouseEvent e) {
        grabFocus();

        Object source = e.getSource();
        Point loc = e.getPoint();

        if (isRightClickPopupAllowed() && source == this && (SwingUtilities.isRightMouseButton(e) || e.isControlDown())) {
            launchPopup(e);
            return;
        }

        switch (this.workbenchMode) {
            case AbstractWorkbench.SELECT_MOVE:
                if (source == this) {
                    startRubberband(loc);
                } else if (source instanceof DisplayNode) {
                    startNodeDrag(loc);
                }
                break;

            case AbstractWorkbench.ADD_NODE:
                if (source instanceof DisplayNode) {

                    // A node may be dragged in this mode too (see handleMouseDragged), so its drag has to be
                    // started here. It was not, and the drag then ran on the click point and the drag group left
                    // over from the last drag in SELECT_MOVE: the first mouse movement threw the node by the
                    // difference between the two click points, and could carry the old group along with it.
                    startNodeDrag(loc);
                } else if (source == this && isAllowDoubleClickActions()) {
                    addNode(loc);
                }

                break;

            case AbstractWorkbench.ADD_EDGE:

                if (source instanceof IDisplayEdge) {
                    return;
                }

                if (source instanceof DisplayNode) {
                    Point o = ((Component) (source)).getLocation();
                    loc.translate(o.x, o.y);
                }

                DisplayNode nearestNode = findNearestNode(loc);

                if (nearestNode != null) {
                    startEdge(nearestNode, loc);
                }

                break;
        }
    }

    private void launchPopup(MouseEvent e) {
        JPopupMenu popup = new JPopupMenu();
        popup.add(new LayoutMenu(this, false));
        if (this instanceof GraphWorkbench) {
            popup.add(new EnsembleMenu((GraphWorkbench) this));
        }

        popup.addSeparator();

        if (this instanceof GraphWorkbench) {
            popup.add(new GraphFileMenu((GraphWorkbench) this));
        }

        popup.add(createGraphMenu());

        popup.show(this, e.getX(), e.getY());
    }

    private void handleMouseReleased(MouseEvent e) {
        Object source = e.getSource();
        int mode = this.workbenchMode;

        // A node dragged in ADD_NODE mode (see handleMousePressed) is dropped the way it is in SELECT_MOVE.
        if (mode == AbstractWorkbench.ADD_NODE && source instanceof DisplayNode) {
            mode = AbstractWorkbench.SELECT_MOVE;
        }

        switch (mode) {
            case AbstractWorkbench.SELECT_MOVE:
                if (source == this) {
                    finishRubberband();
                } else if (source instanceof DisplayNode) {
                    List<DisplayNode> dragNodes = this.dragNodes;

                    // The dragged node moved alone unless it was one of the selected nodes; see dragNodes(). This
                    // was previously tested as dragNodes.isEmpty(), so an unselected node dragged while other
                    // nodes were selected was not snapped.
                    if (dragNodes != null && !dragNodes.contains(source)) {
                        snapSingleNodeFromNegative(source);

                        // Only after an actual drag, as for a group below, so that a plain click on a node that
                        // is off the grid (a pasted or cloned node, say) does not move it.
                        if (this.dragGroupMoved) {
                            snapNodeToGrid((DisplayNode) source);
                            this.dragGroupMoved = false;
                        }

                        scrollRectToVisible(((DisplayNode) source).getBounds());
                    } else if (dragNodes != null) {
                        snapDragGroupFromNegative();

                        // Only after an actual drag, so that a plain click on a selected node does not shift
                        // the selection.
                        if (this.dragGroupMoved) {
                            snapDragGroupToGrid((DisplayNode) source);
                            this.dragGroupMoved = false;
                        }

                        Rectangle rect = dragNodes.getFirst().getBounds();

                        for (int i = 1; i < dragNodes.size(); i++) {
                            rect = rect.union(dragNodes.get(i).getBounds());
                        }

                        // scrollRectToVisible(rect);
                    }

                    // The drag may have made an edge bend off the top or left of the workbench, where it could not
                    // be scrolled to; if so, bring everything back into view.
                    if (shiftCurvesIntoView()) {
                        adjustPreferredSize();
                    }

                    // After the snapping above, so that undoing a drag puts the nodes back where they were
                    // before it; a click that moved nothing records nothing.
                    if (recordLayoutChange(this.layoutBeforeDrag)) {
                        layoutFollowers();
                    }

                    this.layoutBeforeDrag = null;

                    // The drag is over. Nothing of it is kept, so that mouse movement can only ever move nodes
                    // between a press that started a drag and its release; see dragNodes().
                    this.dragNodes = null;
                    this.clickPoint = null;
                }
                break;

            case AbstractWorkbench.ADD_EDGE:

                finishEdge();
                break;
        }
    }

    private void handleMouseDragged(MouseEvent e) {
//        setMouseDragging();

        Object source = e.getSource();
        Point newPoint = e.getPoint();

        switch (this.workbenchMode) {
            case AbstractWorkbench.SELECT_MOVE:
                dragNodes(source, newPoint, e.isShiftDown());
                break;

            case AbstractWorkbench.ADD_NODE:
                if (source instanceof DisplayNode && getSelectedComponents().isEmpty()) {
                    dragNodes(source, newPoint, e.isShiftDown());
                }

                break;

            case AbstractWorkbench.ADD_EDGE:

                dragNewEdge(source, newPoint);
                break;
        }
    }

    private void handleMouseEntered(MouseEvent e) {
        Object source = e.getSource();

        if (source instanceof DisplayEdge) {
            IDisplayEdge displayEdge = (DisplayEdge) source;
            Edge edge = displayEdge.getModelEdge();

            // Bootstrapping Distribution
            List<EdgeTypeProbability> edgeProb = new ArrayList<>();
            String endpoint1 = null;
            String endpoint2 = null;

            if (edge != null) {
                edgeProb = edge.getEdgeTypeProbabilities();

                endpoint1 = switch (edge.getEndpoint1()) {
                    case TAIL -> "-";
                    case ARROW -> "<";
                    case CIRCLE -> "o";
                    case STAR -> "*";
                    case NULL -> "Null";
                };

                endpoint2 = switch (edge.getEndpoint2()) {
                    case TAIL -> "-";
                    case ARROW -> ">";
                    case CIRCLE -> "o";
                    case STAR -> "*";
                    case NULL -> "Null";
                };
            }

            if (edge != null && this.graph.containsEdge(edge)) {
                if (edgeProb.isEmpty()) {
                    StringBuilder _properties = new StringBuilder();
                    if (edge.getProperties() != null && !edge.getProperties().isEmpty()) {
                        for (Edge.Property property : edge.getProperties()) {
                            _properties.append(" ").append(property.toString());
                        }
                    }

                    String text = "<html>Graph Edge: " + edge.getNode1().getName()
                            + " " + endpoint1 + "-" + endpoint2 + " "
                            + edge.getNode2().getName()
                            + _properties
                            + annotationHtml(edge)
                            + glossHtml(edge)
                            + "</html>";

                    setEdgeToolTip(edge, text);
                } else {
                    StringBuilder _properties = new StringBuilder();
                    if (edge.getProperties() != null && !edge.getProperties().isEmpty()) {
                        for (Edge.Property property : edge.getProperties()) {
                            _properties.append(" ").append(property.toString());
                        }
                    }

                    if (_properties.isEmpty()) {
                        _properties.append(" ");
                    }

                    StringBuilder text = new StringBuilder("<html>Summary Edge: " + edge.getNode1().getName()
                            + " " + endpoint1 + "-" + endpoint2 + " "
                            + edge.getNode2().getName()
                            + _properties
                            + "<br>");
                    String n1 = edge.getNode1().getName();
                    String n2 = edge.getNode2().getName();
                    List<String> nodes = new ArrayList<>();
                    nodes.add(n1);
                    nodes.add(n2);
                    nodes.sort(NaturalSort.naturalComparator());
                    for (EdgeTypeProbability edgeTypeProb : edgeProb) {
                        String type = switch (edgeTypeProb.getEdgeType()) {
                            case nil -> "no edge";
                            case ta -> nodes.getFirst() + " --&gt; " + nodes.get(1);
                            case at -> nodes.getFirst() + " &lt;-- " + nodes.get(1);
                            case ca -> nodes.getFirst() + " o-&gt; " + nodes.get(1);
                            case ac -> nodes.getFirst() + " &lt;-o " + nodes.get(1);
                            case cc -> nodes.getFirst() + " o-o " + nodes.get(1);
                            case aa -> nodes.getFirst() + " &lt;-&gt; " + nodes.get(1);
                            case tt -> nodes.getFirst() + " --- " + nodes.get(1);
                        };

                        if (edgeTypeProb.getProbability() > 0d) {
                            StringBuilder properties = new StringBuilder();

                            if (edgeTypeProb.getProperties() != null && !edgeTypeProb.getProperties().isEmpty()) {
                                for (Edge.Property property : edgeTypeProb.getProperties()) {
                                    properties.append(" ").append(property.toString());
                                }
                            }

                            text.append(type).append(properties).append(": frequency = ").append(String.format("%.4f", edgeTypeProb.getProbability()));
                            text.append("<br>");
                        }
                    }

                    text.append(annotationHtml(edge));
                    text.append(glossHtml(edge));
                    text.append("</html>");

                    setEdgeToolTip(edge, text.toString());
                }
            }
        } else if (source instanceof DisplayNode displayNode) {
            Node node = displayNode.getModelNode();
            if (this.graph.containsNode(node)) {
                Map<String, Object> attributes = node.getAllAttributes();
                if (!attributes.isEmpty()) {
                    StringBuilder attribute = new StringBuilder();
                    for (String key : attributes.keySet()) {
                        Object value = attributes.get(key);
                        attribute.append(key).append(": ").append(value).append("<br>");
                    }

                    String text = "<html>Node: " + node.getName() + "<br>" + attribute;
                    setNodeToolTip(node, text);
                }
            }
        }
    }

    /**
     * Returns the edge's annotation (see {@link Edge#setAnnotation}) as an HTML fragment for the tooltip, or the empty
     * string if there is none.
     */
    private static String annotationHtml(Edge edge) {
        String a = edge.getAnnotation();
        if (a == null || a.isEmpty()) return "";
        a = a.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<br><div style='width:320px;margin-top:4px'>" + a + "</div>";
    }

    /**
     * Returns the plain-language reading of the edge's endpoint marks as an HTML fragment for the tooltip, wrapped to a
     * readable width, or the empty string if there is no standard reading. Added 2026-8-24.
     */
    private static String glossHtml(Edge edge) {
        String gloss = EdgeGloss.describe(edge);
        if (gloss.isEmpty()) return "";
        gloss = gloss.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<br><div style='width:320px;margin-top:4px;color:gray'>" + gloss + "</div>";
    }

    // SInce we use tooltip to show edge type and probablitites,
    // we no longer need this call. - Commented out by Zhou
    private void snapSingleNodeFromNegative(Object source) {
        DisplayNode node = (DisplayNode) source;

        int x = node.getLocation().x;
        int y = node.getLocation().y;

        x = TMath.max(x, 0);
        y = TMath.max(y, 0);

        node.setLocation(x, y);
    }

    private void snapDragGroupFromNegative() {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;

        List<DisplayNode> dragNodes = this.dragNodes;

        if (dragNodes == null) {
            return;
        }

        for (DisplayNode _node : dragNodes) {
            int x = _node.getLocation().x;
            int y = _node.getLocation().y;

            minX = TMath.min(minX, x);
            minY = TMath.min(minY, y);
        }

        minX = TMath.min(minX, 0);
        minY = TMath.min(minY, 0);

        for (DisplayNode _node : dragNodes) {
            int x = _node.getLocation().x;
            int y = _node.getLocation().y;

            _node.setLocation(x - minX, y - minY);
        }
    }

    private void dragNewEdge(Object source, Point newPoint) {
        if (source instanceof DisplayNode) {
            Point point = ((Component) source).getLocation();
            newPoint.translate(point.x, point.y);
        }

        if (getTrackedEdge() != null) {
            getTrackedEdge().updateTrackPoint(newPoint);
        }
    }

    private void dragNodes(Object source, Point newPoint, boolean edgesOnly) {
        if (!isAllowNodeDragging()) {
            return;
        }

        if (source instanceof DisplayNode) {
            List<DisplayNode> dragNodes = this.dragNodes;

            if (dragNodes == null) {
                return;
            }

            if (!dragNodes.contains(source)) {
                moveSingleNode(source, newPoint);
            } else {
                moveSelectedNodes(source, newPoint);
            }
        } else if (this.rubberband != null) {
            this.rubberband.updateTrackPoint(newPoint);
            selectAllInRubberband(this.rubberband, edgesOnly);
        }
    }

    /**
     * Move a single, unselected node.
     */
    private void moveSingleNode(Object source, Point newPoint) {
        DisplayNode node = (DisplayNode) source;
        int deltaX = newPoint.x - this.clickPoint.x;
        int deltaY = newPoint.y - this.clickPoint.y;

        int newX = node.getLocation().x + deltaX;
        int newY = node.getLocation().y + deltaY;

        node.setLocation(newX, newY);
        this.dragGroupMoved = true;
    }

    /**
     * Move a group of selected nodes together.
     */
    private void moveSelectedNodes(Object source, Point newPoint) {
        if (!this.dragNodes.contains(source)) {
            return;
        }

        int deltaX = newPoint.x - this.clickPoint.x;
        int deltaY = newPoint.y - this.clickPoint.y;

        for (DisplayNode _node : this.dragNodes) {
            int newX = _node.getLocation().x + deltaX;
            int newY = _node.getLocation().y + deltaY;

            _node.setLocation(newX, newY);
        }

        this.dragGroupMoved = true;
    }

    /**
     * Toggles endpoint A in the following sense: if it's a "o" make it a "-"; if it's a "-", make it a ">"; if it's a
     * ">", make it a "-".
     *
     * @param endpoint 1 for endpoint 1, 2 for endpoint 2.
     */
    private void directEdge(IDisplayEdge graphEdge, int endpoint) {
        Edge edge = graphEdge.getModelEdge();

        if (edge == null) {
            throw new IllegalStateException("Graph edge without model edge: " + graphEdge);
        }

        Edge newEdge;

        if (endpoint == 1) {
            newEdge = Edges.directedEdge(edge.getNode2(), edge.getNode1());
        } else if (endpoint == 2) {
            newEdge = Edges.directedEdge(edge.getNode1(), edge.getNode2());
        } else {
            throw new IllegalArgumentException("Endpoint number should be 1 or 2.");
        }

        getGraph().removeEdge(edge);

        try {
            boolean added = getGraph().addEdge(newEdge);

            if (!added) {
                getGraph().addEdge(edge);
                JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                        "Reorienting that edge would violate graph constraints.");
            }
        } catch (IllegalArgumentException e) {
            getGraph().addEdge(edge);

            if (pagEdgeSpecializationMarked) {
                GraphUtils.addEdgeSpecializationMarkup(new EdgeListGraph(graph));
            }

            JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                    "Reorienting that edge would violate graph constraints.");
        }

        revalidate();
        repaint();
    }

    private void toggleEndpoint(IDisplayEdge graphEdge, int endpointNumber) {
        Edge edge = graphEdge.getModelEdge();
        Edge newEdge;

        if (endpointNumber == 1) {
            Endpoint endpoint = edge.getEndpoint1();
            Endpoint nextEndpoint;

            if (endpoint == Endpoint.TAIL) {
                nextEndpoint = Endpoint.CIRCLE;
            } else if (endpoint == Endpoint.ARROW) {
                nextEndpoint = Endpoint.TAIL;
            } else {
                nextEndpoint = Endpoint.ARROW;
            }

            newEdge = new Edge(edge.getNode1(), edge.getNode2(), nextEndpoint, edge.getEndpoint2());
        } else if (endpointNumber == 2) {
            Endpoint endpoint = edge.getEndpoint2();
            Endpoint nextEndpoint;

            if (endpoint == Endpoint.TAIL) {
                nextEndpoint = Endpoint.CIRCLE;
            } else if (endpoint == Endpoint.ARROW) {
                nextEndpoint = Endpoint.TAIL;
            } else {
                nextEndpoint = Endpoint.ARROW;
            }

            newEdge = new Edge(edge.getNode1(), edge.getNode2(), edge.getEndpoint1(), nextEndpoint);
        } else {
            throw new IllegalArgumentException("Endpoint number should be 1 or 2.");
        }

        getGraph().removeEdge(edge);

        try {
            boolean added = getGraph().addEdge(newEdge);
            if (!added) {
                getGraph().addEdge(edge);

                if (pagEdgeSpecializationMarked) {
                    GraphUtils.addEdgeSpecializationMarkup(new EdgeListGraph(graph));
                }

                return;
            }
        } catch (IllegalArgumentException e) {
            getGraph().addEdge(edge);
            return;
        }

        if (pagEdgeSpecializationMarked) {
            GraphUtils.addEdgeSpecializationMarkup(new EdgeListGraph(graph));
        }

        revalidate();
        repaint();
    }

    /**
     * Checks whether adding measured variables is allowed.
     *
     * @return true if adding measured variables is allowed, false otherwise.
     */
    private boolean isAddMeasuredVarsAllowed() {
        return true;
    }

    /**
     * Returns a boolean value indicating whether editing existing measured variables is allowed.
     *
     * @return <code>true</code> if editing existing measured variables is allowed, <code>false</code> otherwise.
     */
    boolean isEditExistingMeasuredVarsAllowed() {
        return true;
    }

    /**
     * Checks if deleting variables is allowed.
     *
     * @return {@code true} if deleting variables is allowed, {@code false} otherwise
     */
    private boolean isDeleteVariablesAllowed() {
        return true;
    }

    /**
     * Checks if editing is enabled.
     *
     * @return true if editing is enabled, false otherwise.
     */
    public boolean isEnableEditing() {
        return this.enableEditing;
    }

    /**
     * Enables or disables editing for the software.
     *
     * @param enableEditing true to enable editing, false to disable editing
     */
    public void setEnableEditing(boolean enableEditing) {
        this.enableEditing = enableEditing;
        setEnabled(enableEditing);
    }

    /**
     * Checks if pagEdgeSpecializationMarked is true or false.
     *
     * @return True if pagEdgeSpecializationsMarked is true, false otherwise.
     */
    public boolean isPagEdgeSpecializationMarked() {
        return this.pagEdgeSpecializationMarked;
    }

    /**
     * Marks the pag edge specializations based on the given flag. If the flag is set to true, the method applies
     * special coloring to the page edges. If the flag is set to false, all special markings on page edges are removed.
     *
     * @param pagEdgeSpecializationsMarked a boolean value indicating whether to mark the page edge specializations or
     *                                     not
     */
    public void markPagEdgeSpecializations(boolean pagEdgeSpecializationsMarked) {
        this.pagEdgeSpecializationMarked = pagEdgeSpecializationsMarked;
        if (pagEdgeSpecializationsMarked) {
            GraphUtils.addEdgeSpecializationMarkup(graph);
        } else {
            for (Edge edge : graph.getEdges()) {
                edge.getProperties().clear();
            }
        }
        setGraph(graph);
        revalidate();
        repaint();
    }

    private void doDoubleClickAction(DisplayNode node) {
//        deselectAll();
        node.doDoubleClickAction(getGraph());
    }

    private Map<Object, Object> getDisplayToLabels() {
        return this.displayToLabels;
    }

    //
    // Event handler classes
    //

    /**
     * This is necessary sometimes when the hashcodes of certain objects change (e.g. a node changes its name.)
     */
    private void reconstiteMaps() {
        this.modelEdgesToDisplay = new HashMap<>(getModelEdgesToDisplay());
        this.modelNodesToDisplay = new HashMap<>(getModelNodesToDisplay());
        this.displayToModel = new HashMap<>(this.displayToModel);
        this.displayToLabels = new HashMap<>(this.displayToLabels);
    }

    private IDisplayEdge getTrackedEdge() {
        return this.trackedEdge;
    }

    private boolean isNodeEdgeErrorsReported() {
        return this.nodeEdgeErrorsReported;
    }

    /**
     * <p>Setter for the field <code>nodeEdgeErrorsReported</code>.</p>
     */
    protected void setNodeEdgeErrorsReported() {
        this.nodeEdgeErrorsReported = true;
    }

    private boolean isRightClickPopupAllowed() {
        return this.rightClickPopupAllowed;
    }

    /**
     * <p>Setter for the field <code>rightClickPopupAllowed</code>.</p>
     *
     * @param rightClickPopupAllowed a boolean
     */
    protected void setRightClickPopupAllowed(boolean rightClickPopupAllowed) {
        this.rightClickPopupAllowed = rightClickPopupAllowed;
    }

    /**
     * Writes the object to the specified ObjectOutputStream.
     *
     * @param out The ObjectOutputStream to write the object to.
     * @throws IOException If an I/O error occurs.
     */
    @Serial
    private void writeObject(ObjectOutputStream out) throws IOException {
        try {
            out.defaultWriteObject();
        } catch (IOException e) {
            TetradLogger.getInstance().log("Failed to serialize object: " + getClass().getCanonicalName()
                    + ", " + e.getMessage());
            throw e;
        }
    }

    /**
     * Reads the object from the specified ObjectInputStream. This method is used during deserialization to restore the
     * state of the object.
     *
     * @param in The ObjectInputStream to read the object from.
     * @throws IOException            If an I/O error occurs.
     * @throws ClassNotFoundException If the class of the serialized object cannot be found.
     */
    @Serial
    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        try {
            in.defaultReadObject();
        } catch (IOException e) {
            TetradLogger.getInstance().log("Failed to deserialize object: " + getClass().getCanonicalName()
                    + ", " + e.getMessage());
            throw e;
        }
    }

    /**
     * The Graph menu of this workbench's right-click popup, for a window that shows the same items in its own menu
     * bar.
     *
     * @return the menu.
     */
    public JMenu createGraphMenu() {
        JMenu graph = new JMenu("Graph");

        JMenuItem graphProperties = new JMenuItem(new GraphPropertiesAction(((GraphWorkbench) this)));
        JMenuItem pathsAction = new JMenuItem(new PathsAction((GraphWorkbench) this, new Parameters()));
        graphProperties.setAccelerator(
                KeyStroke.getKeyStroke(KeyEvent.VK_G, InputEvent.ALT_DOWN_MASK));
        pathsAction.setAccelerator(
                KeyStroke.getKeyStroke(KeyEvent.VK_T, InputEvent.ALT_DOWN_MASK));

        graph.add(graphProperties);
        graph.add(pathsAction);
        graph.add(new UnderliningsAction(((GraphWorkbench) this)));
        graph.add(new FindVariableAction((GraphWorkbench) this));
        graph.addSeparator();

        graph.add(edu.cmu.tetradapp.util.GraphUtils.getHighlightMenu(((GraphWorkbench) this)));
        graph.add(edu.cmu.tetradapp.util.GraphUtils.getCheckGraphMenu(((GraphWorkbench) this)));
        edu.cmu.tetradapp.util.GraphUtils.addGraphManipItems(graph, ((GraphWorkbench) this));
        graph.addSeparator();
        graph.add(edu.cmu.tetradapp.util.GraphUtils.addPagEdgeSpecializationsItems(((GraphWorkbench) this)));

        return graph;
    }

    /**
     * This inner class is a simple wrapper for JComponents which are to serve as edge labels in the workbench. Its sole
     * function is to make sure the wrapped JComponents stay in the right place in the workbench--that is, halfway along
     * their respective edge, slightly off to the side.
     *
     * @author josephramsey
     */
    private static final class GraphEdgeLabel extends JComponent implements PropertyChangeListener {

        /**
         * The edge that this label should attach to.
         */
        private final IDisplayEdge edge;

        /**
         * The JComponent that serves as the label.
         */
        private final JComponent label;

        /**
         * The distance from the midpoint of the edge to the center of the component along the normal to the edge.
         */
        private double normalDistance;

        /**
         * Constructs a new label wrapper for the given JComponent and edge.
         *
         * @param edge  the edge with which the label is associated.
         * @param label the JComponent which serves as the label.
         */
        public GraphEdgeLabel(IDisplayEdge edge, JComponent label) {
            this.label = label;
            this.label.setBackground(getBackground());
            this.label.setForeground(getForeground());

            this.edge = edge;
            setLayout(new BorderLayout());
            add(label, BorderLayout.CENTER);
            updateLocation(edge.getPointPair());
            ((Component) edge).addPropertyChangeListener(this);
        }

        /**
         * Listens to "newPointPair" property changes which are emitted by the display edge whenever a new point pair is
         * calculated.
         *
         * @param e the property change event.
         */
        public void propertyChange(PropertyChangeEvent e) {
            if ((e.getSource() == this.edge) && e.getPropertyName().equals("newPointPair")) {
                updateLocation((PointPair) e.getNewValue());
            }
        }

        /**
         * Updates the location of the label so that it lies halfway between the two points of the point pair, slightly
         * off to the right (if you go from the "from" point to the "to" point).
         *
         * @param pp the point pair to track.
         */
        void updateLocation(PointPair pp) {
            if (pp != null) {
                moveCenterOutAlongNormal(pp);
                // attachCornerToMidpoint(pp, label);
            }
        }

        private void moveCenterOutAlongNormal(PointPair pp) {
            // calculate the cross outerProduct of a unit vector from
            // pp.from in the direction of pp.to with a unit vector
            // perpendicular down into the workbench. this will be a
            // unit vector normal to the vector from pp.from to pp.to.
            double dx = pp.getFrom().x - pp.getTo().x;
            double dy = pp.getFrom().y - pp.getTo().y;
            double dist = AbstractWorkbench.distance(pp.getFrom(), pp.getTo());
            double normalx = -dy / dist;
            double normaly = dx / dist;

            // Move the center of the label out from the midpoint in
            // the direction of this normal a distance of half the
            // diagonal of the label. (Note--a better "distance"
            // algorithm needs to be invented for this; a very wide
            // but short label gets put way too far from the edge at
            // some angles. jdramsey 10/25/01.)
            Point midPt = new Point((pp.getFrom().x + pp.getTo().x) / 2, (pp.getFrom().y + pp.getTo().y) / 2);
            Point edgeLoc = ((Component) this.edge).getLocation();
            int setx = edgeLoc.x + midPt.x;

            // Putting the labels directly on the line. (If this works,
            // need to modifiy the API to give the user some choice
            // in the matter.)
            setx += (int) (getNormalDistance() * normalx) / 2;
            setx -= getLabel().getWidth() / 2;

            int sety = edgeLoc.y + midPt.y;

            sety += (int) (getNormalDistance() * normaly) / 2;
            sety -= getLabel().getHeight() / 2;

            setLocation(setx, sety);
        }

        public double getNormalDistance() {
            return this.normalDistance;
        }

        public JComponent getLabel() {
            return this.label;
        }
    }

    /**
     * This inner class is a simple wrapper for JComponents which are to serve as node labels in the workbench. Its sole
     * function is to make sure the wrapped JComponents stay in the right place in the workbench--that is, slightly off
     * to the right of the display node.
     *
     * @author josephramsey
     */
    private static final class GraphNodeLabel extends JComponent {

        /**
         * The JComponent that serves as the label.
         */
        private final JComponent label;

        /**
         * The x location of the label relative to the center of the node.
         */
        private final int xOffset;

        /**
         * The y location of the label relative to the center of the node.
         */
        private final int yOffset;

        /**
         * Constructs a new label wrapper for the given JComponent and node.
         *
         * @param node  the node with which the label is associated.
         * @param label the JComponent which serves as the label.
         */
        public GraphNodeLabel(DisplayNode node, JComponent label, int xOffset, int yOffset) {

            this.label = label;
            this.label.setBackground(getBackground());
            this.label.setForeground(getForeground());

            Rectangle rectangle = node.getBounds();

            this.xOffset = (int) rectangle.getWidth() / 2 + xOffset;
            this.yOffset = (int) rectangle.getHeight() / 2 + yOffset;

            setLayout(new BorderLayout());
            add(label, BorderLayout.CENTER);
            updateLocation(node);
            node.addComponentListener(new ComponentAdapter() {
                public void componentMoved(ComponentEvent e) {
                    updateLocation(e.getComponent());
                }
            });
        }

        void updateLocation(Component component) {
            int x = component.getX() + component.getWidth() / 2 + this.xOffset;
            int y = component.getY() + component.getHeight() / 2 + this.yOffset;
            setLocation(x, y);
        }

        public JComponent getLabel() {
            return this.label;
        }
    }

    /**
     * Handles <code>ComponentEvent</code>s. We use an inner class instead of the workbench itself since we don't want
     * to expose the handler methods on the workbench's public API.
     */
    private static final class ComponentHandler extends ComponentAdapter {

        private final AbstractWorkbench workbench;

        public ComponentHandler(AbstractWorkbench workbench) {
            this.workbench = workbench;
        }

        /**
         * Adjusts scrollbars to automatically reflect the position of a component which is being dragged.
         */
        @Override
        public void componentMoved(ComponentEvent e) {
            Component source = (Component) e.getSource();
            Rectangle bounds = source.getBounds();

            if (source instanceof DisplayNode) {
                Node modelNode = (Node) (this.workbench.getDisplayToModel().get(source));

                // Adding a null pointer check
                if (modelNode == null) {
                    return;
                }

                if (this.workbench.rezooming) {
                    return;
                }

                int centerX = bounds.x + bounds.width / 2;
                int centerY = bounds.y + bounds.height / 2;

                modelNode.setCenterX(this.workbench.unzoomed(centerX));
                modelNode.setCenterY(this.workbench.unzoomed(centerY));

                this.workbench.adjustPreferredSize();

                // Whether an edge bends, and how, depends on every node near its chord, not only on the two endpoint
                // nodes it listens to, so moving any node can change edges that receive no event of their own. Left
                // alone, such an edge is repainted only inside the moving node's dirty region, which mixes
                // fragments of the old and new shape on screen and can freeze a stale bow once the mover leaves
                // the corridor. Repainting the whole workbench marks every edge's full bounds dirty; Swing
                // coalesces these during a drag, so it is one full redraw per event batch. A workbench with too
                // many edges for any to be curved keeps the old, cheaper behavior, since a straight edge's
                // geometry depends only on the two nodes it already listens to.
                if (this.workbench.isCurvedEdges()) {
                    this.workbench.repaint();
                }

                // This causes wierdness when nodes are dragged off to the
                // right. Replacing with a scroll to rect on mouseup.
                // jdramsey 4/29/2005
                // workbench.scrollRectToVisible(bounds);
            }
        }
    }

    private static final class MouseMotionHandler extends MouseMotionAdapter {

        private final AbstractWorkbench workbench;

        public MouseMotionHandler(AbstractWorkbench workbench) {
            this.workbench = workbench;
        }

        @Override
        public void mouseMoved(MouseEvent e) {
            this.workbench.currentMouseLocation = e.getPoint();
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            this.workbench.handleMouseDragged(e);
        }
    }

    /**
     * Handles mouse events and mouse motion events.
     */
    private final class MouseHandler extends MouseAdapter {

        private final AbstractWorkbench workbench;

        public MouseHandler(AbstractWorkbench workbench) {
            this.workbench = workbench;
        }

        @Override
        public void mouseClicked(MouseEvent e) {
            // Selection clicks are allowed even when editing is disabled, so that read-only displays (e.g., the
            // Bayes and SEM editors) can let the user click a node in the graph to choose it for viewing. All
            // structural actions inside handleMouseClicked (double-click editors, edge reorientation) are
            // separately gated on isEnableEditing().
            if (AbstractWorkbench.this.isEnableEditing() || AbstractWorkbench.this.isAllowNodeEdgeSelection()) {
                this.workbench.handleMouseClicked(e);
            }
        }

        @Override
        public void mousePressed(MouseEvent e) {
            this.workbench.handleMousePressed(e);
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            // Released events finalize rubberband selection and snap dragged nodes, both of which are allowed on
            // read-only displays; structural finishEdge only runs in ADD_EDGE mode, which read-only displays
            // never enter.
            if (AbstractWorkbench.this.isEnableEditing() || AbstractWorkbench.this.isAllowNodeEdgeSelection()) {
                this.workbench.handleMouseReleased(e);
            }
        }

        @Override
        public void mouseEntered(MouseEvent e) {
            if (AbstractWorkbench.this.isEnableEditing()) {
                this.workbench.handleMouseEntered(e);
            }
        }

        @Override
        public void mouseExited(MouseEvent e) {
            // Commented out by Zhou
            //workbench.handleMouseExited(e);
        }
    }

    /**
     * Handles <code>PropertyChangeEvent</code>s.
     */
    private final class PropertyChangeHandler implements PropertyChangeListener {

        private final AbstractWorkbench workbench;

        public PropertyChangeHandler(AbstractWorkbench workbench) {
            this.workbench = workbench;
        }

        public void propertyChange(PropertyChangeEvent e) {
            String propName = e.getPropertyName();
            Object oldValue = e.getOldValue();
            Object newValue = e.getNewValue();

            if ("nodeAdded".equals(propName)) {
                this.workbench.addNode((Node) newValue);
                addLast(workbench.getGraph());
                redoStack.clear();
            } else if ("nodeRemoved".equals(propName)) {
                this.workbench.removeNode((Node) oldValue);
                addLast(workbench.getGraph());
                redoStack.clear();
            } else if ("edgeAdded".equals(propName)) {
                this.workbench.addEdge((Edge) newValue);
                addLast(workbench.getGraph());
                redoStack.clear();
            } else if ("edgeRemoved".equals(propName)) {
                this.workbench.removeEdge((Edge) oldValue);
                addLast(workbench.getGraph());
                redoStack.clear();
            } else if ("edgeLaunch".equals(propName)) {
                System.out.println("Attempt to launch edge.");
            } else if ("deleteNode".equals(propName)) {
                addLast(workbench.getGraph());

                Object node = e.getSource();

                if (node instanceof DisplayNode) {
                    node = this.workbench.displayToModel.get(node);
                }

                if (node instanceof GraphNode) {
                    this.workbench.deselectAll();
                    this.workbench.selectNode((GraphNode) node);
                    this.workbench.deleteSelectedObjects();
                }

                addLast(workbench.getGraph());
                redoStack.clear();
            } else if ("cloneMe".equals(propName)) {
                AbstractWorkbench.this.firePropertyChange("cloneMe", e.getOldValue(), e.getNewValue());
            }
        }
    }
}

