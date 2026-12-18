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
import edu.cmu.tetradapp.model.SessionNodeWrapper;
import edu.cmu.tetradapp.session.SessionNode;
import edu.cmu.tetradapp.util.DesktopController;
import edu.cmu.tetradapp.util.SessionEditorIndirectRef;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Sets parameters in common for the boxes selected in the frontmost session: lists the parameters of the selected
 * Search and Simulation boxes, and sets the values typed for them in every selected box they apply in. A box that
 * was changed and holds results is named afterwards, since its results were made with the old values and it has to
 * be run again.
 *
 * @author josephramsey
 * @author Claude
 * @see SelectedBoxParameters
 * @see ParametersForSelectedDialog
 */
final class ParametersForSelectedAction extends AbstractAction {

    private static final String TITLE = "Parameters for Selected";

    /**
     * Constructs the action.
     */
    public ParametersForSelectedAction() {
        super("Parameters for Selected...");
    }

    /**
     * {@inheritDoc}
     * <p>
     * Opens the dialog for the boxes selected in the frontmost session, and sets the values given in it.
     */
    @Override
    public void actionPerformed(ActionEvent e) {
        SessionEditorIndirectRef sessionEditorRef = DesktopController.getInstance().getFrontmostSessionEditor();
        Component parent = JOptionUtils.centeringComp();

        if (!(sessionEditorRef instanceof SessionEditor sessionEditor)) {
            JOptionPane.showMessageDialog(parent, "There is no session open.");
            return;
        }

        List<SessionNode> nodes = new ArrayList<>();

        for (Object component : sessionEditor.getSelectedModelComponents()) {
            if (component instanceof SessionNodeWrapper wrapper) {
                nodes.add(wrapper.getSessionNode());
            }
        }

        // The selection comes in no particular order.
        nodes.sort(Comparator.comparing(SessionNode::getDisplayName, String.CASE_INSENSITIVE_ORDER));

        if (nodes.isEmpty()) {
            JOptionPane.showMessageDialog(parent, "Select the Search and Simulation boxes whose parameters you "
                                                  + "want to set first.", TITLE, JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        SelectedBoxParameters gathered = SelectedBoxParameters.of(nodes);

        if (gathered.getRows().isEmpty()) {
            StringBuilder message = new StringBuilder("None of the selected boxes has parameters that can be set "
                                                      + "here. This covers Search boxes with an algorithm chosen, "
                                                      + "and Simulation boxes.\n");

            for (String line : gathered.skippedLines()) {
                message.append("\n").append(line);
            }

            showText(parent, message.toString());
            return;
        }

        Map<String, Object> values = ParametersForSelectedDialog.show(parent, gathered);

        if (values == null || values.isEmpty()) {
            return;
        }

        SelectedBoxParameters.Outcome outcome = gathered.apply(values);

        if (!outcome.changes().isEmpty()) {
            sessionEditor.getSessionWorkbench().getSessionWrapper().setSessionChanged(true);
        }

        showText(parent, outcome.message());
    }

    /**
     * Shows a message of several lines, in a scroll pane so that a long one stays on the screen.
     */
    private static void showText(Component parent, String text) {
        JTextArea area = new JTextArea(text.stripTrailing());
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setFont(UIManager.getFont("Label.font"));
        area.setColumns(60);
        area.setRows(Math.min(24, Math.max(3, (int) text.lines().count() + 1)));

        JScrollPane scroll = new JScrollPane(area);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        JOptionPane.showMessageDialog(parent, scroll, TITLE, JOptionPane.INFORMATION_MESSAGE);
    }
}
