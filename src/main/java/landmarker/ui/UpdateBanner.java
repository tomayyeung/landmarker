package landmarker.ui;

import landmarker.update.UpdateChecker;

import javax.swing.*;
import java.awt.*;
import java.net.URI;

/** A strip across the top of the window, hidden until a newer release is found. */
class UpdateBanner extends JPanel {
    private final JLabel message = new JLabel();
    private URI page;

    UpdateBanner() {
        super(new BorderLayout(8, 0));
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(0xC9D7E8)),
                BorderFactory.createEmptyBorder(4, 8, 4, 4)));
        setBackground(new Color(0xE8F1FB));
        message.setForeground(new Color(0x1F3A5F));

        JButton download = new JButton("Download");
        download.setToolTipText("Open the release page in your browser");
        download.addActionListener(e -> openPage());
        JButton dismiss = new JButton("Dismiss");
        dismiss.setToolTipText("Hide this notice until the next launch");
        dismiss.addActionListener(e -> setVisible(false));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        buttons.setOpaque(false);
        buttons.add(download);
        buttons.add(dismiss);
        add(message, BorderLayout.CENTER);
        add(buttons, BorderLayout.EAST);
        setVisible(false);
    }

    /** Checks GitHub in the background and shows the banner if a newer release is out. */
    void checkForUpdates() {
        String current = UpdateChecker.currentVersion();
        UpdateChecker.checkAsync(current).thenAccept(found -> found.ifPresent(r ->
                SwingUtilities.invokeLater(() -> show(r, current))));
    }

    private void show(UpdateChecker.Release release, String current) {
        page = release.page();
        message.setText("Landmarker " + release.version() + " is available. You have " + current + ".");
        setVisible(true);
        revalidate();
    }

    private void openPage() {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(page);
                return;
            }
        } catch (Exception ignored) { /* fall through to showing the link */ }
        JTextField link = new JTextField(page.toString());
        link.setEditable(false);
        JOptionPane.showMessageDialog(this, new Object[]{"Download the new version from:", link},
                "Update Available", JOptionPane.INFORMATION_MESSAGE);
    }
}
