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

package edu.cmu.tetradapp;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import edu.cmu.tetrad.util.JOptionUtils;
import edu.cmu.tetrad.util.TetradLogger;
import edu.cmu.tetrad.util.Version;
import edu.cmu.tetradapp.app.TetradDesktop;
import edu.cmu.tetradapp.util.DesktopController;
import edu.cmu.tetradapp.util.DialogScreenGuard;
import edu.cmu.tetradapp.util.ImageUtils;
import edu.cmu.tetradapp.util.SplashScreen;
import org.jetbrains.annotations.NotNull;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.io.Serial;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.prefs.Preferences;

/**
 * The Tetrad class represents the main class of the Tetrad application.
 */
public final class Tetrad implements PropertyChangeListener {

    /**
     * The experimental option
     */
    private static final String EXP_OPT = "--experimental";
    /**
     * Whether to enable experimental features
     */
    public static boolean enableExperimental;
    /**
     * The variable frame represents the main JFrame of the application. It is a static field of the Tetrad class.
     */
    public static JFrame frame;
    /**
     * The main application title.
     */
    private final String mainTitle = "Tetrad " + Version.currentViewableVersion();
    /**
     * The desktop placed into the launch frame.
     */
    private TetradDesktop desktop;

    //==============================CONSTRUCTORS===========================//

    /**
     * Constructs a new Tetrad instance.
     */
    public Tetrad() {
    }

    //==============================PUBLIC METHODS=========================//

    /**
     * <pre>java -jar jarname.jar</pre>
     * <p>
     * where "jarname.jar" is a jar containing all the classes of Tetrad IV, properly compiled, along with all the
     * auxiliary jar contents and all the images which Tetrad IV uses, all in their proper relative directories.&gt; 0
     *
     * @param argv --skip-latest argument will skip checking for the latest version.
     */
    public static void main(String[] argv) {
        if (argv != null && argv.length > 0) {
            Tetrad.enableExperimental = Tetrad.EXP_OPT.equals(argv[0]);
        }

        // Avoid updates to swing code that causes comparison-method-violates-its-general-contract warnings
        System.setProperty("java.util.Arrays.useLegacyMergeSort", "true");

        // On macOS, the native application menu is named after this property; without it, when Tetrad is
        // launched from a jar rather than from an app bundle, the menu is named after the main class. Must
        // be set before any AWT class is initialized. Ignored on other platforms.
        System.setProperty("apple.awt.application.name", "Tetrad");

        Tetrad.setLookAndFeel();

        // This is needed to get numbers to be parsed and rendered uniformly, especially in the interface.
        Locale.setDefault(Locale.US);

        // The layout given to graphs that arrive without positions, as last chosen in a Layout menu.
        edu.cmu.tetradapp.workbench.LayoutUtils.applyStoredDefaultLayout();

        // Check if we should skip checking for the latest version
        SplashScreen.show("Loading Tetrad...", 1000);
        EventQueue.invokeLater(() -> new Tetrad().launchFrame());

        Tetrad.enableExperimental = Preferences.userRoot().getBoolean("enableExperimental", false);
    }


    /**
     * Sets the look and feel for the application based on the operating system. If the operating system is Windows XP,
     * it sets the system look and feel. Throws an exception if encountering any errors while setting the look and
     * feel.
     */
    private static void setLookAndFeel() {
        try {
//            String os = System.getProperties().getProperty("os.name");
//            if (os.equals("Windows XP")) {
//                UIManager.setLookAndFeel(
//                        UIManager.getSystemLookAndFeelClassName());
//            }

            if (Preferences.userRoot().getBoolean("darkMode", false)) {
                FlatDarkLaf.setup();
            } else {
                FlatLightLaf.setup();
            }

            // Scale the Look and Feel's fonts to the size stored in Settings.
            ThemeUtils.applyStoredFontScale();
        } catch (Exception e) {
            TetradLogger.getInstance().log("Couldn't set look and feel.");
        }
    }

    /**
     * Executes the necessary actions when a property is changed.
     *
     * @param e A PropertyChangeEvent object describing the event source and the property that has changed.
     */
    @Override
    public void propertyChange(PropertyChangeEvent e) {
        if ("exitProgram".equals(e.getPropertyName())) {
            exitApplication();
        }
    }

    /**
     * Launches the frame. (This is left as a separate method in case we ever want to launch it as an applet.)
     */
    private void launchFrame() {
        System.setProperty("java.util.Arrays.useLegacyMergeSort", "true");

        // Added 2026-8-24: parameter and edge tooltips now carry a paragraph of explanation, which Swing's default
        // 4-second dismiss delay does not allow time to read. Show them a little sooner and keep them up longer.
        ToolTipManager.sharedInstance().setInitialDelay(400);
        ToolTipManager.sharedInstance().setDismissDelay(60_000);

        // Set up the desktop.
        this.desktop = new TetradDesktop();
        getDesktop().addPropertyChangeListener(this);
        JOptionUtils.setCenteringComp(getDesktop());
        DesktopController.setReference(getDesktop());

        /*
         This sets up the frame. Note the order in which the next few steps
         happen. First, the frame is given a preferred size, so that if
         someone unmaximizes it, it doesn't shrivel up to the top left
         corner. Next, the content pane is set. Next, it is packed. Finally,
         it is maximized. For some reason, most of the details of this
         order are important. Jdramsey 12/14/02
        */
        frame = new JFrame(this.mainTitle) {

            @Serial
            private static final long serialVersionUID = -9077349253115802418L;

            @Override
            public Dimension getPreferredSize() {
                int preferredWindowWidth = Preferences.userRoot().getInt("preferredWindowWidth", 0);
                int preferredWindowHeight = Preferences.userRoot().getInt("preferredWindowHeight", 0);

                if (preferredWindowWidth > 0 && preferredWindowHeight > 0) {
                    return new Dimension(preferredWindowWidth, preferredWindowHeight);
                } else {
                    GraphicsDevice graphicsDevice = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
                    double width = graphicsDevice.getDisplayMode().getWidth();
                    double height = graphicsDevice.getDisplayMode().getHeight();

                    Dimension dimension;

                    // On a super-small screen, make the window a bit bigger.
                    if (height <= 900) {
                        dimension = new Dimension((int) (width * 0.9), (int) (height * 0.8));
                    } else {
                        dimension = new Dimension((int) (width * 0.65), (int) (height * 0.75));
                    }

                    Preferences.userRoot().putInt("preferredWindowWidth", dimension.width);
                    Preferences.userRoot().putInt("preferredWindowHeight", dimension.height);

                    return dimension;
                }
            }

            @NotNull
            public Point getLocation() {
                int preferredWindowX = Preferences.userRoot().getInt("preferredWindowX", 0);
                int preferredWindowY = Preferences.userRoot().getInt("preferredWindowY", 0);

                if (preferredWindowX > 0 && preferredWindowY > 0) {
                    return new Point(preferredWindowX, preferredWindowY);
                } else {
                    Dimension preferredSize = getPreferredSize();
                    Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();

                    int x = (screenSize.width - preferredSize.width) / 2;
                    int y = (screenSize.height - preferredSize.height) / 2;

                    return new Point(x, y);
                }
            }
        };

        // Fixing a bug caused by switch to Oracle Java (at least for Mac), although I must say the following
        // code is what should have worked to begin with. Bug was that sessions would appear only in the lower
        // left-hand corner of the screen.
        frame.setPreferredSize(frame.getPreferredSize());
        frame.setLocation(frame.getLocation());

        getFrame().setContentPane(getDesktop());
        getFrame().pack();

        // With more than one monitor, keep dialogs on the monitor the Tetrad window is on.
        DialogScreenGuard.install(getFrame());

        // Multi-resolution application icon; the windowing system picks the best
        // size for title bars, task bars, Alt-Tab switchers, and the like.
        List<Image> icons = new ArrayList<>();
        for (int size : new int[]{16, 32, 128, 512}) {
            icons.add(ImageUtils.getImage(this, "tyler" + size + ".png"));
        }
        getFrame().setIconImages(icons);

        // On macOS, frame icons are ignored; the Dock icon must be set through the
        // Taskbar API, or the generic Java icon is shown. The light-mode icon is
        // used regardless of look and feel, since the Dock background is the
        // user's desktop, not the application theme.
        if (Taskbar.isTaskbarSupported()) {
            Taskbar taskbar = Taskbar.getTaskbar();
            if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) {
                try {
                    URL dockIconUrl = Tetrad.class.getResource("/docs/images/tyler512.png");
                    if (dockIconUrl != null) {
                        taskbar.setIconImage(ImageIO.read(dockIconUrl));
                    }
                } catch (IOException | UnsupportedOperationException | SecurityException e) {
                    // Not fatal; the default icon is kept.
                }
            }
        }

        // Add an initial session editor to the desktop. Must be done
        // from here, not in the constructor of TetradDesktop.
        getDesktop().newSessionEditor();
        getFrame().setVisible(true);
        getFrame().setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

        getFrame().addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                // exitApplication disposes the frame itself when the quit goes ahead; on Cancel Quit the window
                // stays.
                exitApplication();
            }
        });

        getFrame().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                Preferences.userRoot().putInt("preferredWindowWidth", getFrame().getWidth());
                Preferences.userRoot().putInt("preferredWindowHeight", getFrame().getHeight());
                super.componentResized(e);
            }

            @Override
            public void componentMoved(ComponentEvent e) {
                Preferences.userRoot().putInt("preferredWindowX", getFrame().getX());
                Preferences.userRoot().putInt("preferredWindowY", getFrame().getY());
                super.componentMoved(e);
            }
        });

        SplashScreen.hide();

        if (Desktop.isDesktopSupported()) {
            Desktop desktop = Desktop.getDesktop();

            try {
                desktop.setQuitHandler((e2, response) -> {
                    if (exitApplication()) {
                        response.performQuit();
                    } else {
                        response.cancelQuit();
                    }
                });
            } catch (Exception e) {
                TetradLogger.getInstance().warn("Could not set quit handler on this platform..");
            }
        }
    }

    // Exits the application gracefully, after asking about each session with unsaved changes. Returns false, leaving
    // everything open, if the user cancels the quit.
    private boolean exitApplication() {
        if (!getDesktop().closeAllSessions()) {
            return false;
        }

        getFrame().setVisible(false);
        getFrame().dispose();
        TetradLogger.getInstance().removeNextOutputStream();

        try {
            System.exit(0);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        return true;
    }

    private JFrame getFrame() {
        return frame;
    }

    private TetradDesktop getDesktop() {
        return this.desktop;
    }

}

