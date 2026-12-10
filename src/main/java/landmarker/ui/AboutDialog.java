package landmarker.ui;

import landmarker.AppInfo;

import javax.swing.*;
import java.awt.*;

/** The About box: version, and where to find the user guide. */
final class AboutDialog {
    private AboutDialog() {}

    static void show(Component parent) {
        JOptionPane.showMessageDialog(parent, content(), "About " + AppInfo.NAME, JOptionPane.PLAIN_MESSAGE);
    }

    static JComponent content() {
        JLabel name = new JLabel(AppInfo.NAME);
        name.setFont(name.getFont().deriveFont(Font.BOLD, name.getFont().getSize2D() + 6));

        String v = AppInfo.version();
        String version = v == null ? "Development build"
                : AppInfo.isDevelopmentBuild() ? "Version " + v + " (development build)"
                : "Version " + v;

        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.add(name);
        p.add(Box.createVerticalStrut(2));
        p.add(new JLabel(version));
        p.add(Box.createVerticalStrut(12));
        p.add(new JLabel("Digitize 2D landmarks and semi-landmarks on specimen images, saved as TPS files."));
        p.add(Box.createVerticalStrut(12));
        p.add(new JLabel("Instructions and file format details are in the README on GitHub:"));
        p.add(Links.label(AppInfo.REPO_URL.getHost() + AppInfo.REPO_URL.getPath(), AppInfo.REPO_URL));
        return p;
    }
}
