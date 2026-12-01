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

package edu.cmu.tetradapp.editor;

import edu.cmu.tetradapp.session.ModificationRegistery;
import edu.cmu.tetradapp.util.EditorWindowIndirectRef;
import edu.cmu.tetradapp.model.SessionNotes;
import edu.cmu.tetradapp.util.FinalizingEditor;
import edu.cmu.tetradapp.util.NoteHolder;
import edu.cmu.tetradapp.util.NoteMark;
import edu.cmu.tetrad.util.TMath;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

/**
 * Launches a dialog to display an editor component.
 *
 * @author Gregory Li, Joseph Ramsey
 * @version $Id: $Id
 */
public class EditorWindow extends JInternalFrame
        implements EditorWindowIndirectRef, Comparable {

    /**
     * The name of the main button; normally "Save."
     */
    private final String buttonName;
    /**
     * The bounds of the source component.
     */
    private final Component centeringComp;

    /**
     * The editor component.
     */
    private JComponent editor;
    /**
     * Set to true if the dialog was canceled.
     */
    private boolean canceled;
    /**
     * The button the user clicks to dismiss the dialog.
     */
    private JButton okButton;

    /**
     * The row of buttons at the bottom of the window.
     */
    private Box buttonRow;

    /**
     * What the window's Note button reads and writes the note of (for a session box's editor, the box), or null if
     * the window has no Note button.
     */
    private transient NoteHolder noteHolder;

    /**
     * The Note button, or null if the window has none.
     */
    private JButton noteButton;

    /**
     * Space at the right of the button row as wide as the Note button at its left, so that the Note button does not
     * push the other buttons off center.
     */
    private Component noteBalance;

    /**
     * Pops a new editor window up from a dialog.
     *
     * @param editor        a {@link javax.swing.JComponent} object
     * @param title         a {@link java.lang.String} object
     * @param buttonName    a {@link java.lang.String} object
     * @param cancellable   a boolean
     * @param centeringComp a {@link java.awt.Component} object
     */
    public EditorWindow(JComponent editor, String title, String buttonName,
                        boolean cancellable, Component centeringComp) {
        super(title, true, true, true, false);

        if (editor == null) {
            throw new NullPointerException("Editor must not be null.");
        }

        this.buttonName = buttonName;
        doSetup(editor, cancellable);

        this.centeringComp = centeringComp;

//        setClosable(false);
    }

    /**
     * Compares this EditorWindow object with the specified object for order. Returns a negative integer, zero, or a
     * positive integer as this object is less than, equal to, or greater than the specified object.
     *
     * @param o the object to be compared.
     * @return a negative integer, zero, or a positive integer as this object is less than, equal to, or greater than
     * the specified object.
     */
    @Override
    public int compareTo(@NotNull Object o) {
        EditorWindow to = (EditorWindow) o;
        return ((EditorWindow) o).getName().compareTo(to.getName());

    }

    /**
     * Constructs the dialog.
     */
    private void doSetup(JComponent editor, boolean cancellable) {
        this.editor = editor;
        this.okButton = null;

        if (this.buttonName != null) {
            this.okButton = new JButton(this.buttonName);
        }

        JButton cancelButton = new JButton("Cancel");

        if (this.okButton != null) {
            this.okButton.setPreferredSize(new Dimension(100, 50));
            this.okButton.addActionListener(new OkListener());
        }

        cancelButton.setPreferredSize(new Dimension(100, 50));
        cancelButton.addActionListener(new CancelListener());

        Box b0 = Box.createVerticalBox();
        Box b = Box.createHorizontalBox();

        b.add(Box.createHorizontalGlue());
        if (this.okButton != null) {
            b.add(this.okButton);
        }
        b.add(Box.createHorizontalStrut(5));

        if (cancellable) {
            b.add(cancelButton);
        }

        b.add(Box.createHorizontalGlue());

        b0.add(editor);
        b0.add(b);
        this.buttonRow = b;

        Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();

        int width = TMath.min(b0.getPreferredSize().width + 50, screenSize.width);
        int height = TMath.min(b0.getPreferredSize().height + 50, screenSize.height - 100);

        if (!(editor instanceof DoNotScroll) && (b0.getPreferredSize().width > width || b0.getPreferredSize().height > height)) {
            JScrollPane scroll = new JScrollPane(b0);
            scroll.setPreferredSize(new Dimension(width, height));
            getContentPane().add(scroll);
        } else {
            getContentPane().add(b0);
        }

        // Set the ok button so that pressing enter activates it.
        // jdramsey 5/5/02
        JRootPane root = SwingUtilities.getRootPane(this);
        if (root != null) {
            root.setDefaultButton(this.okButton);
        }

        pack();
    }

    /**
     * Gives the window a Note button, at the left of its row of buttons, that opens the note of the given holder. The
     * editor window of every session box is given one, for the note saying what the box is for, so that the note is
     * at hand in the same place whatever kind of box it is. The note is kept when its own dialog is finished with; it
     * is not part of what this window's own buttons keep or cancel.
     *
     * @param noteHolder what the note is about; if null, nothing is done.
     */
    public void setNoteHolder(NoteHolder noteHolder) {
        if (noteHolder == null || this.noteButton != null || this.buttonRow == null) {
            return;
        }

        this.noteHolder = noteHolder;
        this.noteButton = new JButton();
        this.noteButton.setIconTextGap(6);
        this.noteButton.addActionListener(e -> {

            // The holder refreshes this button if it knows this window; refreshing here as well covers one that
            // does not.
            this.noteHolder.editNote(EditorWindow.this);
            refreshNote();
        });

        this.buttonRow.add(Box.createHorizontalStrut(10), 0);
        this.buttonRow.add(this.noteButton, 1);
        refreshNote();
    }

    /**
     * Brings the Note button, if the window has one, up to date with the note: its mark and its tool tip. Called when
     * the note has been changed.
     */
    public void refreshNote() {
        if (this.noteButton == null) {
            return;
        }

        String note = this.noteHolder.getNote();
        boolean hasNote = note != null && !note.isBlank();

        this.noteButton.setText(hasNote ? "Note..." : "Add Note...");
        this.noteButton.setIcon(hasNote ? new NoteMark() : null);
        this.noteButton.setToolTipText(hasNote ? SessionNotes.toToolTip(note)
                : "Says what this box is for. The note is kept with the box and saved with the session.");

        if (this.noteBalance != null) {
            this.buttonRow.remove(this.noteBalance);
        }

        this.noteBalance = Box.createHorizontalStrut(10 + this.noteButton.getPreferredSize().width);
        this.buttonRow.add(this.noteBalance);
        this.buttonRow.revalidate();
        this.buttonRow.repaint();
    }

    /**
     * Closes the dialog.
     */
    public void closeDialog() {
        setVisible(false);
        ModificationRegistery.unregisterEditor(getEditor());
        doDefaultCloseAction();
    }

    /**
     * <p>isCanceled.</p>
     *
     * @return a boolean
     */
    public boolean isCanceled() {
        return this.canceled;
    }

    private JComponent getEditor() {
        return this.editor;
    }

    /**
     * <p>Getter for the field <code>centeringComp</code>.</p>
     *
     * @return a {@link java.awt.Component} object
     */
    public Component getCenteringComp() {
        return this.centeringComp;
    }

    /**
     * Adds the action listener to the OK button if it's not null.
     *
     * @param l a {@link java.awt.event.ActionListener} object
     */
    public void addActionListener(ActionListener l) {
        if (this.okButton != null) {
            this.okButton.addActionListener(l);
        }
    }

    private class OkListener implements ActionListener {

        public void actionPerformed(ActionEvent e) {
            if (EditorWindow.this.editor instanceof FinalizingEditor) {
                boolean ok = ((FinalizingEditor) EditorWindow.this.editor).finalizeEditor();
                if (ok) {
                    closeDialog();
                }
            } else {
                closeDialog();
            }
        }
    }

    private class CancelListener implements ActionListener {

        public void actionPerformed(ActionEvent e) {
            EditorWindow.this.canceled = true;
            closeDialog();
        }
    }
}

