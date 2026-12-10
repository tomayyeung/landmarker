package landmarker.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URI;

/** Opening web pages from the app. */
final class Links {
    private Links() {}

    /** Opens {@code uri} in the browser, or shows it for copying where the app can't launch one. */
    static void open(Component parent, URI uri) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(uri);
                return;
            }
        } catch (Exception ignored) { /* fall through to showing the link */ }
        JTextField link = new JTextField(uri.toString());
        link.setEditable(false);
        JOptionPane.showMessageDialog(parent, new Object[]{"Open this address in your browser:", link},
                "Open Link", JOptionPane.INFORMATION_MESSAGE);
    }

    /** A label that looks like a web link and opens {@code uri} when clicked. */
    static JLabel label(String text, URI uri) {
        JLabel l = new JLabel("<html><a href=\"\">" + text + "</a></html>");
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.setToolTipText(uri.toString());
        l.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { open(l, uri); }
        });
        return l;
    }
}
