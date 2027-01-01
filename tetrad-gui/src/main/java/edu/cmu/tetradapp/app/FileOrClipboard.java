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

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.IOException;
import java.util.prefs.Preferences;

/**
 * The choice between a file and the clipboard, for text that is as often sent by mail as kept: a session
 * description is saved to a file or copied to the clipboard, and loaded from a file or pasted from the clipboard.
 * This class asks which, and does the copying and the pasting.
 * <p>
 * The button that answers the Enter key is the choice made last time, for saving and for loading separately, so
 * that someone who always uses the clipboard need only press Enter.
 *
 * @author josephramsey
 * @author Claude
 */
final class FileOrClipboard {

    /**
     * The preference under which the last choice made when saving is kept.
     */
    private static final String LAST_WHEN_SAVING = "fileOrClipboard.lastWhenSaving";

    /**
     * The preference under which the last choice made when loading is kept.
     */
    private static final String LAST_WHEN_LOADING = "fileOrClipboard.lastWhenLoading";

    private FileOrClipboard() {
    }

    /**
     * Asks whether text should be saved to a file or copied to the clipboard.
     *
     * @param parent  the component the question is centered on.
     * @param title   the title of the question.
     * @param message the question.
     * @return the choice; {@link Choice#CANCEL} if the question was closed without one.
     */
    static Choice askWhenSaving(Component parent, String title, String message) {
        return ask(parent, title, message, "Save to a File...", "Copy to the Clipboard", LAST_WHEN_SAVING);
    }

    /**
     * Asks whether text should be loaded from a file or pasted from the clipboard.
     *
     * @param parent  the component the question is centered on.
     * @param title   the title of the question.
     * @param message the question.
     * @return the choice; {@link Choice#CANCEL} if the question was closed without one.
     */
    static Choice askWhenLoading(Component parent, String title, String message) {
        return ask(parent, title, message, "Load from a File...", "Paste from the Clipboard", LAST_WHEN_LOADING);
    }

    private static Choice ask(Component parent, String title, String message, String file, String clipboard,
                              String preference) {
        Preferences preferences = Preferences.userRoot();
        Object[] options = {file, clipboard, "Cancel"};
        Object usual = Choice.CLIPBOARD.name().equals(preferences.get(preference, Choice.FILE.name()))
                ? clipboard : file;

        int index = JOptionPane.showOptionDialog(parent, message, title, JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, options, usual);

        Choice choice = index == 0 ? Choice.FILE : index == 1 ? Choice.CLIPBOARD : Choice.CANCEL;

        if (choice != Choice.CANCEL) {
            preferences.put(preference, choice.name());
        }

        return choice;
    }

    /**
     * Puts text on the system clipboard.
     *
     * @param text the text.
     * @throws IllegalStateException if the clipboard cannot be used just now, or there is none.
     */
    static void copy(String text) {
        try {
            copy(text, Toolkit.getDefaultToolkit().getSystemClipboard());
        } catch (HeadlessException | SecurityException e) {
            throw new IllegalStateException("The clipboard cannot be reached.", e);
        }
    }

    /**
     * Puts text on a clipboard.
     *
     * @param text      the text.
     * @param clipboard the clipboard.
     * @throws IllegalStateException if the clipboard cannot be used just now.
     */
    static void copy(String text, Clipboard clipboard) {
        StringSelection selection = new StringSelection(text);
        clipboard.setContents(selection, selection);
    }

    /**
     * Returns the text on the system clipboard.
     *
     * @return the text, or null if the clipboard holds none.
     * @throws IllegalStateException if the clipboard cannot be used just now, or there is none.
     */
    static String paste() {
        try {
            return paste(Toolkit.getDefaultToolkit().getSystemClipboard());
        } catch (HeadlessException | SecurityException e) {
            throw new IllegalStateException("The clipboard cannot be reached.", e);
        }
    }

    /**
     * Returns the text on a clipboard.
     *
     * @param clipboard the clipboard.
     * @return the text, or null if the clipboard holds none, as when it holds a picture or is empty.
     * @throws IllegalStateException if the clipboard cannot be used just now.
     */
    static String paste(Clipboard clipboard) {
        if (!clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
            return null;
        }

        try {
            return (String) clipboard.getData(DataFlavor.stringFlavor);
        } catch (UnsupportedFlavorException | IOException e) {
            // What was there a moment ago has gone, or could not be turned into text.
            return null;
        }
    }

    /**
     * What was chosen.
     */
    enum Choice {

        /**
         * A file.
         */
        FILE,

        /**
         * The clipboard.
         */
        CLIPBOARD,

        /**
         * Neither: the question was closed, or Cancel was pressed.
         */
        CANCEL
    }
}
