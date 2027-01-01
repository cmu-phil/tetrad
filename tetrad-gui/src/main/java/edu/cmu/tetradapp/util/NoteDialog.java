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

package edu.cmu.tetradapp.util;

import edu.cmu.tetradapp.model.SessionNotes;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;

/**
 * The dialog in which a note is read and written: the note of a session box, or the note of a session. It is made to
 * be quick, so that notes get written. It opens with the cursor in the text, at the end of what is there. Done keeps
 * the text, as does Enter with the Control key (or, on a Mac, the Command key) held down; Cancel, the Escape key and
 * closing the window all leave the note as it was. Tab leaves the text for the buttons, since a note has no use for
 * tab characters.
 *
 * @author josephramsey
 * @author Claude
 * @see SessionNotes
 */
public final class NoteDialog {

    /**
     * An anchor narrower than this is taken to be a session box or a button, and the dialog is put beside it so that
     * it stays in view; the dialog is centered on a wider anchor, such as an editor window.
     */
    private static final int SMALL_ANCHOR = 320;

    private NoteDialog() {
    }

    /**
     * Shows the dialog and waits for the user to finish with it.
     *
     * @param anchor the component the dialog is to appear by; may be null.
     * @param title  the title of the dialog, saying what the note is about.
     * @param hint   a line shown above the text, saying what such a note is for; may be null.
     * @param note   the note as it stands.
     * @return the note the user settled on, which is the empty string if the user removed the note, or null if the
     * user canceled.
     */
    public static String show(Component anchor, String title, String hint, String note) {
        Window owner = anchor instanceof Window window ? window
                : anchor == null ? null : SwingUtilities.getWindowAncestor(anchor);

        JDialog dialog = new JDialog(owner, title, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        String current = SessionNotes.normalize(note);
        String[] result = {null};

        JTextArea text = new JTextArea(current, 7, 38);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setCaretPosition(current.length());

        Font font = UIManager.getFont("Label.font");

        if (font != null) {
            text.setFont(font);
        }

        // Tab and Shift-Tab move between the text and the buttons instead of typing a tab.
        text.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        text.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);

        Action done = new AbstractAction("Done") {
            @Override
            public void actionPerformed(ActionEvent e) {
                result[0] = SessionNotes.normalize(text.getText());
                dialog.dispose();
            }
        };

        Action cancel = new AbstractAction("Cancel") {
            @Override
            public void actionPerformed(ActionEvent e) {
                dialog.dispose();
            }
        };

        Action remove = new AbstractAction("Remove Note") {
            @Override
            public void actionPerformed(ActionEvent e) {
                result[0] = "";
                dialog.dispose();
            }
        };

        remove.setEnabled(!current.isEmpty());

        JButton doneButton = new JButton(done);
        JButton cancelButton = new JButton(cancel);
        JButton removeButton = new JButton(remove);
        removeButton.setToolTipText("Removes the note. An empty note is removed as well.");

        int menuKey = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        String finish = (menuKey == KeyEvent.META_DOWN_MASK ? "Command" : "Control") + "-Enter";
        doneButton.setToolTipText("Keeps the note (" + finish + ").");

        Box buttons = Box.createHorizontalBox();
        buttons.add(removeButton);
        buttons.add(Box.createHorizontalStrut(24));
        buttons.add(Box.createHorizontalGlue());
        buttons.add(doneButton);
        buttons.add(Box.createHorizontalStrut(6));
        buttons.add(cancelButton);

        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        if (hint != null && !hint.isBlank()) {
            JLabel hintLabel = new JLabel(hint);
            Color foreground = UIManager.getColor("Label.disabledForeground");

            if (foreground != null) {
                hintLabel.setForeground(foreground);
            }

            panel.add(hintLabel, BorderLayout.NORTH);
        }

        panel.add(new JScrollPane(text, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER), BorderLayout.CENTER);
        panel.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(panel);

        // Escape cancels; Enter with Control or the menu key held down keeps the note. Plain Enter in the text starts
        // a new line, so the note may run to several lines.
        JRootPane root = dialog.getRootPane();
        InputMap keys = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancelNote");
        keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK), "keepNote");
        keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, menuKey), "keepNote");
        root.getActionMap().put("cancelNote", cancel);
        root.getActionMap().put("keepNote", done);

        InputMap textKeys = text.getInputMap(JComponent.WHEN_FOCUSED);
        textKeys.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK), "keepNote");
        textKeys.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, menuKey), "keepNote");
        text.getActionMap().put("keepNote", done);

        dialog.pack();
        place(dialog, anchor);
        text.requestFocusInWindow();
        dialog.setVisible(true);

        return result[0];
    }

    /**
     * Puts the dialog beside a small anchor, on whichever side has room, or over the middle of a large one, and in
     * either case wholly on the screen.
     */
    private static void place(JDialog dialog, Component anchor) {
        if (anchor == null || !anchor.isShowing()) {
            dialog.setLocationRelativeTo(anchor);
            return;
        }

        if (anchor.getWidth() >= SMALL_ANCHOR) {
            dialog.setLocationRelativeTo(anchor);
            return;
        }

        GraphicsConfiguration configuration = anchor.getGraphicsConfiguration();
        Rectangle screen = configuration != null ? configuration.getBounds()
                : new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());

        if (configuration != null) {
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
            screen = new Rectangle(screen.x + insets.left, screen.y + insets.top,
                    screen.width - insets.left - insets.right, screen.height - insets.top - insets.bottom);
        }

        Point at = anchor.getLocationOnScreen();
        int gap = 10;
        int x = at.x + anchor.getWidth() + gap;

        if (x + dialog.getWidth() > screen.x + screen.width) {
            x = at.x - gap - dialog.getWidth();
        }

        int y = at.y;

        x = Math.max(screen.x, Math.min(x, screen.x + screen.width - dialog.getWidth()));
        y = Math.max(screen.y, Math.min(y, screen.y + screen.height - dialog.getHeight()));
        dialog.setLocation(x, y);
    }
}
