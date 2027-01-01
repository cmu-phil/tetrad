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

package edu.cmu.tetradapp.app;

import edu.cmu.tetrad.graph.Graph;
import edu.cmu.tetrad.util.*;
import edu.cmu.tetradapp.editor.EditorWindow;
import edu.cmu.tetradapp.model.EditorUtils;
import edu.cmu.tetradapp.model.SessionWrapper;
import edu.cmu.tetradapp.model.TetradMetadata;
import edu.cmu.tetradapp.session.Session;
import edu.cmu.tetradapp.ui.tool.SessionFileTransferHandler;
import edu.cmu.tetradapp.util.*;

import javax.swing.*;
import javax.swing.border.BevelBorder;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.io.Serial;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * Constructs a desktop for the Tetrad application.
 *
 * @author Don Crimbchin (djc2@andrew.cmu.edu)
 * @author josephramsey
 * @author Raul Salinas wsalinas@andrew.cmu.edu
 * @version $Id: $Id
 */
public final class TetradDesktop extends JPanel implements DesktopControllable,
        PropertyChangeListener {

    @Serial
    private static final long serialVersionUID = -3415072280557904460L;

    /**
     * Margin for desktop when unmaximized.
     */
    private static final int MARGIN = 0;

    /**
     * The desktop pane in which all the session editors are located.
     */
    private final JDesktopPane desktopPane;

    /**
     * Stores a list of keys for components added to the workbench.
     */
    private final List<Object> sessionNodeKeys;

    /**
     * A map from components in the desktop to the frames they're embedded in.
     */
    private final Map<SessionEditor, JInternalFrame> framesMap = new HashMap<>();

    /**
     * A map from SessionWrapper to TetradMetadata, storing metadata for sessions that have been loaded in.
     */
    private final Map<SessionWrapper, TetradMetadata> metadataMap = new HashMap<>();

    /**
     * The log display, is null when not being displayed.
     */
    private TetradLogArea logArea;

    /**
     * Constructs a new desktop.
     */
    public TetradDesktop() {
        setBackground(new Color(204, 204, 204));
        this.sessionNodeKeys = new ArrayList<>();

        // Create the desktop pane.
        this.desktopPane = new JDesktopPane();

        // Do Layout.
        setLayout(new BorderLayout());
//        this.desktopPane.setDesktopManager(new DefaultDesktopManager());
        this.desktopPane.setDesktopManager(new BoundedDesktopManager());
        this.desktopPane.setBorder(new BevelBorder(BevelBorder.LOWERED));
        this.desktopPane.addPropertyChangeListener(this);

        this.setupDesktop();
        Preferences.userRoot().putBoolean("displayLogging", false);
        TetradLogger.getInstance()
                .addTetradLoggerListener(new LoggerListener());

        // Bug in Swing for 1.7.
        // System.setProperty("java.util.Arrays.useLegacyMergeSort", "true");
        setTransferHandler(new SessionFileTransferHandler());
    }

    /**
     * Randomly picks the location of a new window, such that it fits completely on the screen.
     *
     * @param desktopPane the desktop pane that the frame is being added to.
     * @param frame       the JInternalFrame which is being added.
     * @param desiredSize the desired dimensions of the frame.
     */
    public static void setGoodBounds(JInternalFrame frame,
                                     JDesktopPane desktopPane, Dimension desiredSize) {
        RandomUtil randomUtil = RandomUtil.getInstance();
        Dimension desktopSize = desktopPane.getSize();

        Dimension d = new Dimension(desiredSize);
        int tx = desktopSize.width - d.width;
        int ty = desktopSize.height - d.height;

        if (tx < 0) {
            tx = 0;
            d.width = desktopSize.width;
        } else {
            tx = (int) (randomUtil.nextDouble() * tx);
        }

        if (ty < 0) {
            ty = 0;
            d.height = desktopSize.height;
        } else {
            ty = (int) (randomUtil.nextDouble() * ty);
        }

        frame.setBounds(tx, ty, d.width, d.height);
    }

    /**
     * <p>newSessionEditor.</p>
     */
    public void newSessionEditor() {
        String newName = getNewSessionName();
        SessionEditor editor = new SessionEditor(newName);
        addSessionEditor(editor);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Adds a component to the middle layer of the desktop--that is, the layer for session node editors. Note: The comp
     * is a SessionEditor
     */
    public void addSessionEditor(SessionEditorIndirectRef editorRef) {
        SessionEditor editor = (SessionEditor) editorRef;

        JInternalFrame frame = new TetradInternalFrame(null);

        frame.getContentPane().add(editor);
        this.framesMap.put(editor, frame);
        editor.addPropertyChangeListener(this);

        // Set the "small" size of the frame so that it has sensible
        // bounds when the users unmazimizes it.
        Dimension fullSize = this.desktopPane.getSize();
        int smallSize = TMath.min(fullSize.width - TetradDesktop.MARGIN, fullSize.height
                - TetradDesktop.MARGIN);
        Dimension size = new Dimension(smallSize, smallSize);
        TetradDesktop.setGoodBounds(frame, this.desktopPane, size);
        this.desktopPane.add(frame);

        // Set the frame to be maximized. This step must come after the frame
        // is added to the desktop. -Raul. 6/21/01
        try {
            frame.setMaximum(true);
        } catch (Exception e) {
            throw new RuntimeException("Problem setting frame to max: " + frame);
        }

        this.desktopPane.setLayer(frame, JLayeredPane.DEFAULT_LAYER);
        frame.moveToFront();
        frame.setTitle(editor.getName());
        frame.setVisible(true);

        setMainTitle(editor.getName());
    }

    /**
     * {@inheritDoc}
     * <p>
     * Adds the given component to the given layer.
     */
    public void addEditorWindow(EditorWindowIndirectRef windowRef, int layer) {
        EditorWindow window = (EditorWindow) windowRef;

        Dimension preferredSize = window.getPreferredSize();

        Component source = window.getCenteringComp();

        Point convertedPoint = SwingUtilities.convertPoint(source.getParent(),
                source.getLocation(), this);

        int x = convertedPoint.x + source.getWidth() / 2 - preferredSize.width
                / 2;
        int y = convertedPoint.y - 25 + source.getHeight() / 2
                - preferredSize.height / 2;

        final int topMargin = 35;
        final int bottomMargin = 35;
        final int leftMargin = 150;
        final int rightMargin = 25;

        if (x < leftMargin) {
            x = leftMargin;
        }
        if (y < topMargin) {
            y = topMargin;
        }

        int height = TMath.min(preferredSize.height, getHeight() - topMargin
                - bottomMargin);
        int width = TMath.min(preferredSize.width, getWidth() - leftMargin
                - rightMargin);

        if (x + width > getWidth() - rightMargin) {
            x = getWidth() - width - rightMargin;
        }

        if (y + height > getHeight() - bottomMargin) {
            y = getHeight() - height - bottomMargin;
        }

        window.setLocation(x, y);
        window.setPreferredSize(new Dimension(width, height));

        // This line sometimes hangs, so I'm putting it in a watched process,
        // so it can be stopped by the user. Not ideal.
        // Window owner = (Window) getTopLevelAncestor();
        //
        // new WatchedProcess(owner) {
        // public void watch() {
        getDesktopPane().add(window);
        window.setLayer(layer);
        window.moveToFront();

        window.setVisible(true);
    }

    /**
     * <p>closeFrontmostSession.</p>
     */
    public void closeFrontmostSession() {
        for (JInternalFrame frame : this.desktopPane.getAllFrames()) {
            if (frame instanceof EditorWindow) {
                ((EditorWindow) frame).closeDialog();
            }
        }

        JInternalFrame[] frames = this.desktopPane.getAllFramesInLayer(0);

        if (frames.length > 0) {
            frames[0].dispose();
            Map<SessionEditor, JInternalFrame> framesMap = this.framesMap;
            for (Iterator<SessionEditor> i = framesMap.keySet().iterator(); i
                    .hasNext(); ) {
                SessionEditor sessionEditor = i.next();
                JInternalFrame frame = framesMap.get(sessionEditor);
                if (frame == frames[0]) {
                    i.remove();
                    break;
                }
            }
        }
    }

    /**
     * {@inheritDoc}
     */
    public void closeSessionByName(String name) {
        for (JInternalFrame frame : this.desktopPane.getAllFrames()) {
            if (frame instanceof EditorWindow) {
                ((EditorWindow) frame).closeDialog();
            }
        }

        JInternalFrame[] frames = this.desktopPane.getAllFramesInLayer(0);

        if (frames.length > 0) {
            Map<SessionEditor, JInternalFrame> framesMap = this.framesMap;

            for (JInternalFrame frame : frames) {
                SessionEditor sessionEditor = (SessionEditor) frame.getContentPane().getComponents()[0];

                if (sessionEditor.getName().equals(name)) {
                    frame.dispose();
                    framesMap.remove(sessionEditor);
                    break;
                }
            }
//            framesMap.keySet().removeIf(sessionEditor -> sessionEditor.getName().equals(name));
        }
    }

    /**
     * <p>  closeEmptySessions.</p>
     */
    public void closeEmptySessions() {
        JInternalFrame[] frames = this.desktopPane.getAllFramesInLayer(0);

        for (JInternalFrame frame : frames) {
            Object o = frame.getContentPane().getComponents()[0];

            if (o instanceof SessionEditor sessionEditor) {
                SessionEditorWorkbench workbench = sessionEditor
                        .getSessionWorkbench();
                Graph graph = workbench.getGraph();

                if (graph.getNumNodes() == 0) {
                    frame.dispose();
                }
            }
        }
    }

    /**
     * {@inheritDoc}
     */
    public boolean existsSessionByName(String name) {
        JInternalFrame[] allFrames = this.desktopPane.getAllFramesInLayer(0);

        for (JInternalFrame allFrame : allFrames) {
            Object o = allFrame.getContentPane().getComponents()[0];

            if (o instanceof SessionEditor editor) {
                String editorName = editor.getName();
                if (editorName.equals(name)) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Session getSessionByName(String name) {
        JInternalFrame[] allFrames = this.desktopPane.getAllFramesInLayer(0);

        for (JInternalFrame allFrame : allFrames) {
            Object o = allFrame.getContentPane().getComponents()[0];

            if (o instanceof SessionEditor editor) {
                String editorName = editor.getName();
                if (editorName.equals(name)) {
                    return editor.getSessionWorkbench().getSessionWrapper()
                            .getSession();
                }
            }
        }

        return null;
    }

    /**
     * <p>getFrontmostSessionEditor.</p>
     *
     * @return a {@link edu.cmu.tetradapp.app.SessionEditor} object
     */
    public SessionEditor getFrontmostSessionEditor() {
        JInternalFrame[] allFrames = this.desktopPane.getAllFramesInLayer(0);

        if (allFrames.length == 0) {
            return null;
        }

        JInternalFrame frontmostFrame = allFrames[0];
        Object o = frontmostFrame.getContentPane().getComponents()[0];

        boolean isSessionEditor = o instanceof SessionEditor;
        return isSessionEditor ? (SessionEditor) o : null;
    }

    /**
     * {@inheritDoc}
     * <p>
     * Reacts to property change events 'editorClosing', 'closeFrame', and 'name'.
     */
    public void propertyChange(PropertyChangeEvent e) {

        // Handles the removal of editor frames from desktop
        String name = e.getPropertyName();

        if ("editorClosing".equals(name)) {

            // find NewValue in String array, and remove
            for (int n = 0; n < this.sessionNodeKeys.size(); n++) {
                if (e.getNewValue().equals((this.sessionNodeKeys.get(n)))) {
                    this.sessionNodeKeys.remove(this.sessionNodeKeys.get(n));
                }
            }
        } else if ("closeFrame".equals(e.getPropertyName())) {
            if (getFramesMap().containsKey((SessionEditor) e.getSource())) {
                JInternalFrame frame = getFramesMap().get((SessionEditor) e.getSource());
                frame.setVisible(false);
                frame.dispose();
            }
        } else if ("name".equals(e.getPropertyName())) {
            if (getFramesMap().containsKey((SessionEditor) e.getSource())) {
                JInternalFrame frame = getFramesMap().get((SessionEditor) e.getSource());
                String _name = (String) (e.getNewValue());
                frame.setTitle(_name);
                setMainTitle(_name);
            }
        }
    }

    /**
     * <p>setMainTitle.</p>
     *
     * @param name a {@link java.lang.String} object
     */
    public void setMainTitle(String name) {
        JFrame jFrame = (JFrame) SwingUtilities.getWindowAncestor(this);
        jFrame.setTitle(name + " - " + "Tetrad "
                + Version.currentViewableVersion());
    }

    /**
     * Fires an event to close the program.
     */
    public void exitProgram() {
        firePropertyChange("exitProgram", null, null);
    }

    /**
     * <p>Getter for the field <code>desktopPane</code>.</p>
     *
     * @return a {@link javax.swing.JDesktopPane} object
     */
    public JDesktopPane getDesktopPane() {
        return this.desktopPane;
    }

    /**
     * Asks the user, one session at a time, what to do with each session that has unsaved changes, then closes all
     * sessions. Unchanged sessions are closed without asking.
     * <p>
     * Nothing is closed until every changed session has an answer, so Cancel Quit leaves all sessions open (any
     * saves already made stay made, which loses nothing). Quit used to save every changed session silently, with no
     * way to decline a save or to cancel the quit.
     *
     * @return true if all sessions were closed; false if the user cancelled the quit.
     */
    public boolean closeAllSessions() {
        for (JInternalFrame frame : this.desktopPane.getAllFramesInLayer(0)) {
            Object o = frame.getContentPane().getComponents()[0];

            if (!(o instanceof SessionEditor sessionEditor)) {
                continue;
            }

            SessionWrapper sessionWrapper = sessionEditor.getSessionWorkbench().getSessionWrapper();

            if (!sessionWrapper.isSessionChanged()) {
                continue;
            }

            // The save actions work on the frontmost session, and the user should see which session is being asked
            // about.
            frame.moveToFront();

            try {
                frame.setSelected(true);
            } catch (java.beans.PropertyVetoException ignored) {
                // Selection is cosmetic here; moveToFront is what the save actions rely on.
            }

            if (!decideOnQuit(sessionEditor, sessionWrapper)) {
                return false;
            }
        }

        while (existsSession()) {
            closeFrontmostSession();
        }

        return true;
    }

    /**
     * Asks what to do with one changed session on quit and does it. A save that fails, or a Save As whose file
     * chooser is cancelled, asks again rather than treating the session as decided, so an accidental Escape in the
     * chooser cannot discard work.
     *
     * @return false if the user chose to cancel the quit.
     */
    private boolean decideOnQuit(SessionEditor sessionEditor, SessionWrapper sessionWrapper) {
        final String save = "Save";
        final String saveAs = "Save As...";
        final String dontSave = "Don't Save";
        final String cancel = "Cancel Quit";

        while (true) {
            File sessionFile = sessionWrapper.getSessionFile();
            boolean hasFile = sessionFile != null && !sessionWrapper.isNewSession() && sessionFile.exists();

            String message = hasFile
                    ? "Session \"" + sessionWrapper.getName() + "\" has unsaved changes.\n"
                      + "Its file is " + sessionFile.getAbsolutePath()
                    : "Session \"" + sessionWrapper.getName() + "\" has unsaved changes\n"
                      + "and has not been saved to a file yet.";

            Object[] options = hasFile
                    ? new Object[]{save, saveAs, dontSave, cancel}
                    : new Object[]{saveAs, dontSave, cancel};

            int index = JOptionPane.showOptionDialog(JOptionUtils.centeringComp(), message, "Quit Tetrad",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);

            // Closing the dialog with its window control counts as Cancel Quit, the choice that loses nothing.
            Object choice = index < 0 ? cancel : options[index];
            ActionEvent event = new ActionEvent(sessionEditor, ActionEvent.ACTION_PERFORMED, String.valueOf(choice));

            if (choice == dontSave) {
                return true;
            } else if (choice == cancel) {
                return false;
            } else if (choice == save) {
                // No "saved to" acknowledgment here: the prompt just named the file.
                new SaveSessionAction(false).actionPerformed(event);

                if (SaveSessionAction.saved) {
                    return true;
                }
            } else {
                new SaveSessionAsAction(false).actionPerformed(event);

                if (SaveSessionAsAction.saved) {
                    return true;
                }
            }
        }
    }

    /**
     * {@inheritDoc}
     */
    public void putMetadata(SessionWrapperIndirectRef sessionWrapperRef,
                            TetradMetadataIndirectRef metadataRef) {
        SessionWrapper sessionWrapper = (SessionWrapper) sessionWrapperRef;
        TetradMetadata metadata = (TetradMetadata) metadataRef;

        this.metadataMap.put(sessionWrapper, metadata);
    }

    /**
     * {@inheritDoc}
     */
    public TetradMetadataIndirectRef getTetradMetadata(
            SessionWrapperIndirectRef sessionWrapperRef) {
        SessionWrapper sessionWrapper = (SessionWrapper) sessionWrapperRef;

        return this.metadataMap.get(sessionWrapper);
    }

    /**
     * States whether the desktop is currently displaying log output.
     *
     * @return - true iff the desktop is display log output.
     */
    public boolean isDisplayLogging() {
        return this.logArea != null;
    }

    /**
     * Sets whether the display log output should be displayed or not. If true then a text area roughly 20% of the
     * screen size will appear on the bottom and will display any log output, otherwise just the standard tetrad
     * workbench is shown.
     *
     * @param displayLogging a boolean
     */
    public void setDisplayLogging(boolean displayLogging) {
        if (displayLogging) {
            try {
                TetradLogger.getInstance().setNextOutputStream();
            } catch (IllegalStateException e2) {
                TetradLogger.getInstance().warn(
                        "Unable to setup logging, please restart Tetrad.");
                return;
            }

            this.logArea = new TetradLogArea(this);
        } else {
            if (this.logArea != null) {
                TetradLogger.getInstance().removeOutputStream(
                        this.logArea.getOutputStream());
            }
            this.logArea = null;
        }
        setupDesktop();
        revalidate();
        repaint();

        Preferences.userRoot().putBoolean("displayLogging", displayLogging);
    }

    /**
     * @return a reasonable divider location for the log output.
     */
    private int getDivider() {
        int height;
        if (this.desktopPane.getSize().height == 0) {
            Dimension size = Toolkit.getDefaultToolkit().getScreenSize();
            height = size.height;
        } else {
            height = this.desktopPane.getSize().height;
        }
        return (int) (height * .80);
    }

    /**
     * Sets up the desktop components.
     */
    private void setupDesktop() {
        removeAll();
        if (this.logArea != null) {
            Border border = new CompoundBorder(new EmptyBorder(0, 2, 0, 2),
                    new BevelBorder(BevelBorder.LOWERED));
            this.logArea.setBorder(border);
            JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
                    this.desktopPane, this.logArea);
            splitPane.setDividerSize(5);
            splitPane.setDividerLocation(getDivider());
            add(splitPane, BorderLayout.CENTER);
        } else {
            add(this.desktopPane, BorderLayout.CENTER);
        }
        JMenuBar menuBar = new TetradMenuBar(this);
        add(menuBar, BorderLayout.NORTH);
    }

    /**
     * @return true iff there exist a session in the desktop.
     */
    private boolean existsSession() {
        JInternalFrame[] allFrames = this.desktopPane.getAllFramesInLayer(0);

        for (JInternalFrame allFrame : allFrames) {
            Object o = allFrame.getContentPane().getComponents()[0];

            if (o instanceof SessionEditor) {
                return true;
            }
        }

        return false;
    }

    /**
     * @return the next available session name in the series untitled1.tet, untitled2.tet, etc.
     */
    private String getNewSessionName() {
        String sessionSaveLocation =
                Preferences.userRoot().get("sessionSaveLocation", "");

        String defaultName = "untitled";

        File file = EditorUtils.getNewSessionName(
                defaultName, "tet",
                JOptionUtils.centeringComp(), false, "Save Session As...",
                sessionSaveLocation);

        // No file comes back when no session directory has been saved yet, as on a first run, or when the saved one
        // cannot be reached, as with an unplugged drive. Tetrad must still start.
        return file == null ? defaultName + "1.tet" : file.getName();
    }

    private Map<SessionEditor, JInternalFrame> getFramesMap() {
        return this.framesMap;
    }

    /**
     * States whether the log display should be automatically displayed, if there is no value in the user's prefs then
     * it will display a prompt asking the user whether they would like to disable automatic popups.
     */
    private boolean allowAutomaticLogPopup() {
        Boolean allowed = false;
        // ask the user whether they way the feature etc.
        if (allowed == null) {
            final String message = "<html>Whenever Tetrad's logging features are active any generated log <br>"
                    + "output will be automatically display in Tetrad's log display. Would you like Tetrad<br>"
                    + "to continue to automatically open the log display window whenever there is logging output?</html>";
            int option = JOptionPane.showConfirmDialog(this, message,
                    "Automatic Logging", JOptionPane.YES_NO_OPTION);
            if (option == JOptionPane.NO_OPTION) {
                JOptionPane
                        .showMessageDialog(this,
                                "This feature can be enabled later by going to Logging>Setup Logging.");
            }
            TetradLogger.getInstance().setAutomaticLogDisplayEnabled(
                    option == JOptionPane.YES_OPTION);
            // return true, so that opens this time, in the future the user's
            // pref will be used.
            return true;
        }

        return allowed;
    }

    // This prevents editor windows from being dragged off the top of the screen.
    private static final class BoundedDesktopManager extends DefaultDesktopManager {

        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        public void dragFrame(JComponent f, int newX, int newY) {
            super.dragFrame(f, newX, TMath.max(0, newY));
        }

        @Override
        public void setBoundsForFrame(JComponent f, int newX, int newY, int newWidth, int newHeight) {
            super.setBoundsForFrame(f, newX, TMath.max(0, newY), newWidth, newHeight);
        }
    }

    /**
     * Listener for the logger that will open the display log if not already open.
     */
    private class LoggerListener implements TetradLoggerListener {

        public void configurationActivated(TetradLoggerEvent evt) {
            TetradLoggerConfig config = evt.getTetradLoggerConfig();
            // if logging is actually turned on, then open display.
            if (TetradLogger.getInstance().isLogging() && config.active()
                    && TetradLogger.getInstance().isDisplayLogEnabled()) {
                // if the log display isn't already up, open it.
                if (!isDisplayLogging() && allowAutomaticLogPopup()) {
                    setDisplayLogging(true);
                }
            }
        }

        public void configurationDeactivated(TetradLoggerEvent evt) {
            // do nothing.
        }

    }

    // This makes editor windows never go our of bounds, which is draconian since they can sensibly
    // be dragged off to the right or to the left or down. It's dragging up that's the problem, since
    // then they cannot be dragged back into a place where the close button can be clicked.
//    private final class BoundedDesktopManager extends DefaultDesktopManager {
//
//        @Serial
//        private static final long serialVersionUID = 1L;
//
//        private static final int TOP_GUTTER = 0;
//        private static final int LEFT_GUTTER = 0;
//        private static final int RIGHT_GUTTER = 0;
//        private static final int BOTTOM_GUTTER = 0;
//
//        @Override
//        public void dragFrame(JComponent f, int newX, int newY) {
//            Rectangle bounded = getBoundedBounds(f, newX, newY, f.getWidth(), f.getHeight());
//            super.dragFrame(f, bounded.x, bounded.y);
//        }
//
//        @Override
//        public void setBoundsForFrame(JComponent f, int newX, int newY, int newWidth, int newHeight) {
//            Rectangle bounded = getBoundedBounds(f, newX, newY, newWidth, newHeight);
//            super.setBoundsForFrame(f, bounded.x, bounded.y, bounded.width, bounded.height);
//        }
//
//        private Rectangle getBoundedBounds(JComponent f, int x, int y, int width, int height) {
//            Container parent = f.getParent();
//
//            if (parent == null) {
//                return new Rectangle(x, y, width, height);
//            }
//
//            Insets insets = parent.getInsets();
//            int minX = insets.left + LEFT_GUTTER;
//            int minY = insets.top + TOP_GUTTER;
//
//            int maxX = parent.getWidth() - insets.right - RIGHT_GUTTER - width;
//            int maxY = parent.getHeight() - insets.bottom - BOTTOM_GUTTER - height;
//
//            // If the frame is larger than the desktop in a dimension, pin it to the minimum.
//            if (maxX < minX) {
//                x = minX;
//            } else {
//                x = TMath.max(minX, TMath.min(x, maxX));
//            }
//
//            if (maxY < minY) {
//                y = minY;
//            } else {
//                y = TMath.max(minY, TMath.min(y, maxY));
//            }
//
//            return new Rectangle(x, y, width, height);
//        }
//    }

}

