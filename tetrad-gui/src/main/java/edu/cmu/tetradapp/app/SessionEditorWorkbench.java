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

package edu.cmu.tetradapp.app;

import edu.cmu.tetrad.graph.*;
import edu.cmu.tetradapp.model.EditorUtils;
import edu.cmu.tetradapp.model.SessionNodeWrapper;
import edu.cmu.tetradapp.model.SessionNotes;
import edu.cmu.tetradapp.model.SessionWrapper;
import edu.cmu.tetradapp.session.*;
import edu.cmu.tetradapp.util.NoteDialog;
import edu.cmu.tetradapp.workbench.AbstractWorkbench;
import edu.cmu.tetradapp.workbench.DisplayNode;
import edu.cmu.tetradapp.workbench.IDisplayEdge;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.rmi.MarshalledObject;
import java.util.Collections;
import java.util.List;

/**
 * Adds the functionality needed to turn an abstract workbench into a workbench usable for editing sessions.
 *
 * @author josephramsey
 * @version $Id: $Id
 */
public final class SessionEditorWorkbench extends AbstractWorkbench {

    /**
     * The string label of the next node to create.
     */
    private String nextButtonType;

    /**
     * The simulation edu.cmu.tetrad.study. This contains a reference to the session being edited.
     */
    private SimulationStudy simulationStudy;

    /**
     * Constructs a new workbench for the given SessionWrapper.
     *
     * @param sessionWrapper a {@link edu.cmu.tetradapp.model.SessionWrapper} object
     */
    public SessionEditorWorkbench(SessionWrapper sessionWrapper) {
        super(sessionWrapper);

        sessionWrapper.addPropertyChangeListener(e -> {
            String propertyName = e.getPropertyName();

            if ("name".equals(propertyName)) {
                firePropertyChange("name", e.getOldValue(),
                        e.getNewValue());
            }
        });

        this.addPropertyChangeListener(evt -> {
            if ("cloneMe".equals(evt.getPropertyName())) {
                SessionEditorNode sessionEditorNode
                        = (SessionEditorNode) evt.getNewValue();
                SessionNodeWrapper wrapper
                        = (SessionNodeWrapper) sessionEditorNode.getModelNode();
                Object result;
                try {
                    result = new MarshalledObject(wrapper).get();
                } catch (Exception e1) {
                    e1.printStackTrace();
                    throw new IllegalStateException("Could not clone.");
                }
                SessionNodeWrapper clone = (SessionNodeWrapper) result;
                List sessionElements = Collections.singletonList(clone);
                Point point = EditorUtils.getTopLeftPoint(sessionElements);
                point.translate(50, 50);

                SessionWrapper sessionWrapper1 = (SessionWrapper) getGraph();
                deselectAll();
                sessionWrapper1.pasteSubsession(sessionElements, point);

                selectNode(clone);
            }
        });

        List<Node> nodes = getGraph().getNodes();

        for (Object node1 : nodes) {
            SessionNodeWrapper node = (SessionNodeWrapper) node1;
            setRepetitionLabel(node.getSessionNode());
        }

        setRightClickPopupAllowed(false);

        // A right click on the background, with the Select and Move tool, offers the note for the session. It is
        // offered only with that tool, since with the others a press on the background means something already (a
        // new box, or an edge from the nearest box), and only for a true right click and not a Control-click, since
        // Control is the shortcut for drawing edges. This listener hears only presses on the background: boxes and
        // edges are components with mouse listeners of their own.
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (e.getSource() == SessionEditorWorkbench.this && SwingUtilities.isRightMouseButton(e)
                    && !e.isControlDown() && getWorkbenchMode() == AbstractWorkbench.SELECT_MOVE) {
                    JPopupMenu popup = new JPopupMenu();
                    JMenuItem sessionNote = new JMenuItem("Session Note...");
                    sessionNote.addActionListener(event -> editSessionNote(null));
                    popup.add(sessionNote);
                    popup.show(SessionEditorWorkbench.this, e.getX(), e.getY());
                }
            }
        });
    }

    /**
     * @return the model classes associated with the given button type.
     * @throws NullPointerException if no classes are stored for the given type.
     */
    private static Class<?>[] getModelClasses(String nextButtonType) {
        TetradApplicationConfig config = TetradApplicationConfig.getInstance();
        SessionNodeConfig nodeConfig = config.getSessionNodeConfig(nextButtonType);

        if (nodeConfig == null) {
            throw new NullPointerException("There is no configuration for: " + nextButtonType);
        }

        return nodeConfig.getModels();
    }

    /**
     * @param base the string base of the name--for example, "Graph".
     * @return the next string in the sequence--for example, "Graph1".
     */
    private static String nextUniqueName(String base, Graph graph) {

        if (base == null) {
            throw new NullPointerException("Base name must be non-null.");
        }

        int i = 0;    // Sequence 1, 2, 3, ...

        loop:
        while (true) {
            i++;
            String name = base + i;

            for (Node o : graph.getNodes()) {
                if (o.getName().equals(name)) {
                    continue loop;
                }
            }

            break;
        }

        return base + i;
    }

    /**
     * <p>getNewModelNode.</p>
     *
     * @return a SessionNodeWrapper for a new SessionNode, the type of which is determined by the next button type, and
     * the name of which is the next button type (a String) appended with the next available positive integer.
     */
    public Node getNewModelNode() {
        if (this.nextButtonType == null) {
            throw new NullPointerException(
                    "Next button type must be a " + "non-null string.");
        }

        String name = SessionEditorWorkbench.nextUniqueName(this.nextButtonType, getGraph());
        Class<?>[] modelClasses = SessionEditorWorkbench.getModelClasses(this.nextButtonType);
        SessionNode newNode
                = new SessionNode(this.nextButtonType, name, modelClasses);

        SessionNodeWrapper nodeWrapper = new SessionNodeWrapper(newNode);
        nodeWrapper.setButtonType(this.nextButtonType);

        return nodeWrapper;
    }

    /**
     * {@inheritDoc}
     */
    public DisplayNode getNewDisplayNode(Node modelNode) {
        SessionNodeWrapper wrapper = (SessionNodeWrapper) modelNode;
        SessionEditorNode displayNode = new SessionEditorNode(wrapper, getSimulationStudy());
        displayNode.adjustToModel();

        return displayNode;
    }

    /**
     * {@inheritDoc}
     */
    public Edge getNewModelEdge(Node node1, Node node2) {
        return new Edge(node1, node2, Endpoint.TAIL, Endpoint.ARROW);
    }

    /**
     * {@inheritDoc}
     */
    public IDisplayEdge getNewTrackingEdge(DisplayNode node, Point mouseLoc) {
        return new SessionEditorEdge((SessionEditorNode) node, mouseLoc);
    }

    /**
     * {@inheritDoc}
     */
    public IDisplayEdge getNewDisplayEdge(Edge modelEdge) {
        Node modelNodeA = modelEdge.getNode1();
        Node modelNodeB = modelEdge.getNode2();
        DisplayNode displayNodeA
                = (DisplayNode) (getModelNodesToDisplay().get(modelNodeA));
        DisplayNode displayNodeB
                = (DisplayNode) (getModelNodesToDisplay().get(modelNodeB));

        if ((displayNodeA == null) || (displayNodeB == null)) {
            return null;
        }

        SessionEditorNode sessionEditorNodeA = (SessionEditorNode) displayNodeA;
        SessionEditorNode sessionEditorNodeB = (SessionEditorNode) displayNodeB;

        return new SessionEditorEdge(sessionEditorNodeA, sessionEditorNodeB,
                SessionEditorEdge.UNRANDOMIZED);
    }

    /**
     * <p>Getter for the field <code>simulationStudy</code>.</p>
     *
     * @return a {@link SimulationStudy} object
     */
    public SimulationStudy getSimulationStudy() {
        if (this.simulationStudy == null) {
            Session session = ((SessionWrapper) getGraph()).getSession();
            this.simulationStudy = new SimulationStudy(session);

            this.simulationStudy.addSessionListener(new SessionAdapter() {
                public void repetitionChanged(SessionEvent event) {
                    setRepetitionLabel(event.getNode());
                }
            });
        }

        return this.simulationStudy;
    }

    /**
     * Sets the type of the next button.
     *
     * @param nextButtonType the type of the next button
     */
    public void setNextButtonType(String nextButtonType) {
        this.nextButtonType = nextButtonType;
    }

    /**
     * Pastes list of session elements into the workbench.
     *
     * @param sessionElements a {@link java.util.List} object
     * @param point           a {@link java.awt.Point} object
     */
    public void pasteSubsession(List sessionElements, Point point) {
        SessionWrapper sessionWrapper = (SessionWrapper) getGraph();
        sessionWrapper.pasteSubsession(sessionElements, point);
        deselectAll();

        for (Object sessionElement : sessionElements) {
            if (sessionElement instanceof GraphNode) {
                Node modelNode = (Node) sessionElement;
                selectNode(modelNode);
            }
        }

        selectConnectingEdges();
    }

    /**
     * <p>getSessionWrapper.</p>
     *
     * @return a {@link edu.cmu.tetradapp.model.SessionWrapper} object
     */
    public SessionWrapper getSessionWrapper() {
        return (SessionWrapper) getGraph();
    }

    /**
     * Returns the note for the session as a whole. The note of a box says what that box is for; this one says what
     * cannot be said of any one box, such as what the session is about or which data it was built for.
     *
     * @return the note, or the empty string if the session has none.
     */
    public String getSessionNote() {
        return SessionNotes.get(getSessionWrapper());
    }

    /**
     * Lets the user read and change the note for the session as a whole, in a dialog, and keeps what the user settles
     * on. A "sessionNote" property change is fired if the note changed, so that whatever shows whether the session
     * has a note can keep up.
     *
     * @param anchor the component the dialog is to appear by; if null, it is centered on this workbench's window.
     */
    public void editSessionNote(Component anchor) {
        SessionWrapper sessionWrapper = getSessionWrapper();
        Component by = anchor != null ? anchor : SwingUtilities.getWindowAncestor(this);
        String old = SessionNotes.get(sessionWrapper);

        String note = NoteDialog.show(by, "Note for session " + sessionWrapper.getName(),
                "What this session is about. The note is saved with the session and written in its description.",
                old);

        if (note == null || !SessionNotes.set(sessionWrapper, note)) {
            return;
        }

        sessionWrapper.setSessionChanged(true);
        firePropertyChange("sessionNote", old, note);
    }

    /**
     * Resets the session wrapper that this editor is editing to the given session wrapper.
     *
     * @param sessionWrapper a {@link edu.cmu.tetradapp.model.SessionWrapper} object
     */
    public void setSessionWrapper(SessionWrapper sessionWrapper) {
        this.setGraph(sessionWrapper);

        // Force simulation edu.cmu.tetrad.study to be recreated.
        this.simulationStudy = null;

        // The new session has its own note.
        firePropertyChange("sessionNote", null, getSessionNote());

        sessionWrapper.addPropertyChangeListener(e -> {
            String propertyName = e.getPropertyName();

            if ("name".equals(propertyName)) {
                firePropertyChange("name", e.getOldValue(),
                        e.getNewValue());
            }
        });
    }

    /**
     * {@inheritDoc}
     */
    public void setName(String name) {
        getSimulationStudy().getSession().setName(name);
    }

    /**
     * Adds a label to the session editor node for the given session node indicating how many times the simulation
     * edu.cmu.tetrad.study will run that node. If the number is one, the label is removed.
     */
    private void setRepetitionLabel(SessionNode sessionNode) {
        if (sessionNode == null) {
            throw new NullPointerException("Node must not be null.");
        }

        SessionNodeWrapper sessionNodeWrapper
                = getSessionNodeWrapper(sessionNode);
        int repetitions = sessionNode.getRepetition();

        if (repetitions > 1) {
            JLabel label = new JLabel("x " + repetitions);
            label.setForeground(Color.red);
            setNodeLabel(sessionNodeWrapper, label, 0, 0);
        } else {
            setNodeLabel(sessionNodeWrapper, null, 0, 0);
        }
    }

    /**
     * @return the SessionNodeWrapper for the given SessionEditorNode.
     */
    private SessionNodeWrapper getSessionNodeWrapper(SessionNode sessionNode) {
        for (Object key : getModelNodesToDisplay().keySet()) {
            if (key instanceof SessionNodeWrapper wrapper) {

                if (wrapper.getSessionNode() == sessionNode) {
                    return wrapper;
                }
            }
        }

        throw new NullPointerException("Session node wrapper not in map.");
    }
}
