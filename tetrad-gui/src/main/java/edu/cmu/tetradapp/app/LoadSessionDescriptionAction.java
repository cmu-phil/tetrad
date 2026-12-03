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

import edu.cmu.tetrad.util.JOptionUtils;
import edu.cmu.tetradapp.description.SessionDescription;
import edu.cmu.tetradapp.description.SessionDescriptionParser;
import edu.cmu.tetradapp.description.SessionRebuilder;
import edu.cmu.tetradapp.util.DesktopController;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * Builds a new session from a session description, the text that "Save Session Description" writes to a file or
 * copies to the clipboard. The description is read from a file or pasted from the clipboard, as the user chooses.
 * The new session has the boxes of the described session, in their places and connected as they were, each holding
 * the settings the description gives it. It has no data: the user loads the data and runs the searches again. When
 * the session is built, the user is told what remains to be done and what in the description could not be restored.
 *
 * @author josephramsey
 * @author Claude
 * @see SessionRebuilder
 * @see SaveSessionDescriptionAction
 */
final class LoadSessionDescriptionAction extends AbstractAction {

    /**
     * Constructs the action.
     */
    public LoadSessionDescriptionAction() {
        super("Load Session Description...");
    }

    /**
     * Returns a name for the new session: the name the description gives, or one made from the description file's
     * name, or "pasted" where the description came from the clipboard, changed if need be so that no open session
     * has it.
     *
     * @param file the description file, or null where the description came from the clipboard.
     */
    private static String sessionName(SessionDescription description, File file) {
        String name = description.getHeader(SessionDescription.SESSION);

        if (name == null || name.isBlank()) {
            name = file == null ? "pasted" : file.getName();
            int dot = name.lastIndexOf('.');
            name = (dot > 0 ? name.substring(0, dot) : name) + ".tet";
        }

        String base = name.toLowerCase().endsWith(".tet") ? name.substring(0, name.length() - 4) : name;
        String candidate = base + ".tet";

        for (int i = 2; DesktopController.getInstance().existsSessionByName(candidate); i++) {
            candidate = base + "-" + i + ".tet";
        }

        return candidate;
    }

    /**
     * Returns the account shown to the user once the session is built.
     */
    private static String report(SessionRebuilder.Result result, List<String> warnings, boolean pasted) {
        StringBuilder text = new StringBuilder();
        int boxes = result.session().getNodes().size();
        text.append("Built a session with ").append(boxes).append(boxes == 1 ? " box" : " boxes")
                .append(". It has no data yet.\n");

        if (!result.toDo().isEmpty()) {
            text.append("\nTo do, from the top of the session down:\n");

            for (String line : result.toDo()) {
                text.append("  ").append(line).append('\n');
            }
        }

        if (!result.problems().isEmpty()) {
            text.append("\nCould not be restored:\n");

            for (String line : result.problems()) {
                text.append("  ").append(line).append('\n');
            }
        }

        if (!warnings.isEmpty()) {
            text.append(pasted ? "\nNot understood in the pasted description:\n"
                    : "\nNot understood in the description file:\n");

            for (String line : warnings) {
                text.append("  ").append(line).append('\n');
            }
        }

        return text.toString();
    }

    /**
     * {@inheritDoc}
     * <p>
     * Asks whether the session description is in a file or on the clipboard, reads it from there, builds a
     * session from it, and opens the session.
     */
    @Override
    public void actionPerformed(ActionEvent e) {
        FileOrClipboard.Choice choice = FileOrClipboard.askWhenLoading(JOptionUtils.centeringComp(),
                "Load Session Description", "Where is the session description?");

        if (choice == FileOrClipboard.Choice.CANCEL) {
            return;
        }

        boolean pasted = choice == FileOrClipboard.Choice.CLIPBOARD;
        File file = null;
        String text;

        if (pasted) {
            try {
                text = FileOrClipboard.paste();
            } catch (IllegalStateException exception) {
                JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                        "The clipboard could not be read. Another program may be using it; try again.");
                return;
            }

            if (text == null || text.isBlank()) {
                JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                        "The clipboard holds no text. Copy the session description and try again.");
                return;
            }
        } else {
            JFileChooser chooser = new JFileChooser();
            chooser.setCurrentDirectory(new File(Preferences.userRoot().get("sessionSaveLocation", "")));
            chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
            chooser.setDialogTitle("Load Session Description...");

            if (chooser.showOpenDialog(JOptionUtils.centeringComp()) != JFileChooser.APPROVE_OPTION) {
                return;
            }

            file = chooser.getSelectedFile();

            if (file == null) {
                return;
            }

            try {
                text = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            } catch (IOException exception) {
                JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                        "The file could not be read as text: " + file.getAbsolutePath());
                return;
            }
        }

        SessionDescriptionParser.Result parsed;

        try {
            parsed = SessionDescriptionParser.parse(text);
        } catch (IllegalArgumentException exception) {
            JOptionPane.showMessageDialog(JOptionUtils.centeringComp(), pasted
                    ? "The text on the clipboard does not hold a Tetrad session description.\nCopy the "
                      + "description, from its first line, which begins \"Tetrad session description\", to its "
                      + "last, and try again.\nText around it, as in a mail message, does no harm."
                    : exception.getMessage());
            return;
        }

        SessionRebuilder.Result result;

        try {
            result = SessionRebuilder.rebuild(parsed.description(), sessionName(parsed.description(), file));
        } catch (RuntimeException exception) {
            exception.printStackTrace(System.err);
            JOptionPane.showMessageDialog(JOptionUtils.centeringComp(),
                    "A session could not be built from this description: " + exception);
            return;
        }

        // The session is new: it has no file of its own yet, and it has not been saved.
        String name = result.session().getName();
        SessionEditor editor = new SessionEditor(name, new SessionEditorWorkbench(result.session()));
        result.session().setNewSession(true);
        result.session().setSessionChanged(true);

        DesktopController.getInstance().addSessionEditor(editor);
        DesktopController.getInstance().closeEmptySessions();

        JTextArea area = new JTextArea(report(result, parsed.warnings(), pasted));
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setCaretPosition(0);
        JScrollPane scroll = new JScrollPane(area);
        scroll.setPreferredSize(new Dimension(640, 360));

        JOptionPane.showMessageDialog(JOptionUtils.centeringComp(), scroll, "Session Built From Description",
                JOptionPane.INFORMATION_MESSAGE);
    }
}
