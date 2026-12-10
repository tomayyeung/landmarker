package landmarker.ui;

import landmarker.geom.Measure;
import landmarker.io.ImageInfo;
import landmarker.io.TpsReader;
import landmarker.io.TpsWriter;
import landmarker.model.Point2D;
import landmarker.model.Specimen;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

public class MainFrame extends JFrame {
    final UndoManager undo = new UndoManager();
    private final DefaultListModel<Specimen> specimens = new DefaultListModel<>();
    private final JList<Specimen> specimenList = new JList<>(specimens);
    private final ImageCanvas canvas = new ImageCanvas(this);
    private final JLabel statusBar = new JLabel(" ");
    private final JLabel cursorLabel = new JLabel(" ");
    private final JTextField idField = new JTextField(), commentField = new JTextField();
    private final JLabel scaleLabel = new JLabel("-");
    private final JButton applyScaleBtn = new JButton("Apply scale to all specimens");
    private final JButton clearScaleBtn = new JButton("Clear scale");
    private final JButton prevBtn = new JButton("◀ Previous"), nextBtn = new JButton("Next ▶");
    /** Tools panel: each group is shown only when it applies to the current mode or specimen. */
    private final JPanel toolsPanel = new JPanel() {
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    private JPanel drawingTools, selectionTools, curveTools;
    private JButton finishBtn, removePointBtn, cancelDrawBtn;
    private JButton selectAllBtn, duplicateBtn, deleteBtn, flipHBtn, flipVBtn;
    private JButton convertCurveBtn, convertAllBtn;
    private final JTextArea infoArea = new JTextArea(6, 20);
    private final DefaultListModel<String> lmModel = new DefaultListModel<>();
    private final JList<String> lmList = new JList<>(lmModel);
    private final JCheckBoxMenuItem flipY = new JCheckBoxMenuItem("Flip Y on save/load (TPS origin bottom-left)", true);

    /** Absolute image file per specimen; image height cache. */
    private final Map<Specimen, File> imageFiles = new IdentityHashMap<>();
    private final Map<Specimen, BufferedImage> images = new IdentityHashMap<>();
    private File tpsFile;
    private String units = "mm";
    /** Unsaved changes that the undo history doesn't cover (ID/comment edits, specimens added/removed, scale applied to all). */
    private boolean unsavedOther;
    private boolean updatingFields, updatingLmList;

    public MainFrame() {
        super("Landmarker");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { if (confirmDiscard()) System.exit(0); }
        });
        setJMenuBar(buildMenu());
        add(buildToolbar(), BorderLayout.NORTH);

        specimenList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        specimenList.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showSelected(); });
        JPanel left = new JPanel(new BorderLayout(0, 4));
        left.setPreferredSize(new Dimension(180, 0));
        left.setBorder(BorderFactory.createTitledBorder("Specimens"));
        left.add(new JScrollPane(specimenList), BorderLayout.CENTER);
        JPanel nav = new JPanel(new GridLayout(1, 2, 4, 0));
        String mod = shortcutPrefix();
        prevBtn.setToolTipText("Previous specimen (" + mod + "[)");
        nextBtn.setToolTipText("Next specimen (" + mod + "])");
        prevBtn.addActionListener(e -> step(-1));
        nextBtn.addActionListener(e -> step(1));
        nav.add(prevBtn); nav.add(nextBtn);
        left.add(nav, BorderLayout.SOUTH);
        specimens.addListDataListener(new ListDataListener() {
            public void intervalAdded(ListDataEvent e) { refreshNav(); }
            public void intervalRemoved(ListDataEvent e) { refreshNav(); }
            public void contentsChanged(ListDataEvent e) { refreshNav(); }
        });

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left,
                new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, canvas, buildInfoPanel()));
        ((JSplitPane) split.getRightComponent()).setResizeWeight(1);
        add(split, BorderLayout.CENTER);

        JPanel status = new JPanel(new BorderLayout());
        status.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        status.add(statusBar, BorderLayout.CENTER);
        status.add(cursorLabel, BorderLayout.EAST);
        add(status, BorderLayout.SOUTH);

        canvas.addComponentListener(new ComponentAdapter() {
            private boolean first = true;
            @Override public void componentResized(ComponentEvent e) { if (first) { first = false; canvas.fit(); } }
        });
        setSize(1300, 850);
        setLocationRelativeTo(null);
        status(Mode.LANDMARK.hint);
    }

    // ---------- UI construction ----------

    private JMenuBar buildMenu() {
        int mod = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        JMenuBar mb = new JMenuBar();
        JMenu file = new JMenu("File");
        file.add(item("Open Images…", KeyStroke.getKeyStroke(KeyEvent.VK_O, mod), e -> openImages()));
        file.add(item("Open TPS…", KeyStroke.getKeyStroke(KeyEvent.VK_O, mod | InputEvent.SHIFT_DOWN_MASK), e -> openTps()));
        file.addSeparator();
        file.add(item("Save TPS", KeyStroke.getKeyStroke(KeyEvent.VK_S, mod), e -> save(false)));
        file.add(item("Save TPS As…", KeyStroke.getKeyStroke(KeyEvent.VK_S, mod | InputEvent.SHIFT_DOWN_MASK), e -> save(true)));
        file.addSeparator();
        file.add(item("Remove Specimen", null, e -> removeSpecimen()));
        file.add(flipY);
        mb.add(file);

        JMenu edit = new JMenu("Edit");
        edit.add(item("Undo", KeyStroke.getKeyStroke(KeyEvent.VK_Z, mod), e -> doUndo(false)));
        edit.add(item("Redo", KeyStroke.getKeyStroke(KeyEvent.VK_Z, mod | InputEvent.SHIFT_DOWN_MASK), e -> doUndo(true)));
        edit.addSeparator();
        edit.add(item("Select All Landmarks", KeyStroke.getKeyStroke(KeyEvent.VK_A, mod), e -> canvas.selectAllLandmarks()));
        edit.add(item("Delete Selected", null, e -> canvas.deleteSelected()));
        edit.add(item("Duplicate Selected Landmarks", KeyStroke.getKeyStroke(KeyEvent.VK_D, mod), e -> canvas.duplicateSelected()));
        // Shift+H / Shift+V are handled by the canvas: as menu accelerators they would also fire while typing in text fields
        edit.add(item("Flip Selected Landmarks Horizontally (Shift+H)", null, e -> canvas.flipSelected(true)));
        edit.add(item("Flip Selected Landmarks Vertically (Shift+V)", null, e -> canvas.flipSelected(false)));
        edit.addSeparator();
        edit.add(item("Convert Selected Curve to Landmarks", KeyStroke.getKeyStroke(KeyEvent.VK_L, mod), e -> canvas.convertSelectedCurve()));
        edit.add(item("Convert All Curves to Landmarks (This Specimen)", null, e -> canvas.convertAllCurves()));
        edit.add(item("Convert All Curves to Landmarks (All Specimens)…", null, e -> convertAllSpecimens()));
        edit.addSeparator();
        edit.add(item("Clear Scale", null, e -> clearScale()));
        edit.add(item("Apply Scale to All Specimens", null, e -> applyScaleToAll()));
        mb.add(edit);

        JMenu view = new JMenu("View");
        view.add(item("Fit to Window", KeyStroke.getKeyStroke(KeyEvent.VK_F, mod), e -> canvas.fit()));
        view.add(item("Previous Specimen", KeyStroke.getKeyStroke(KeyEvent.VK_OPEN_BRACKET, mod), e -> step(-1)));
        view.add(item("Next Specimen", KeyStroke.getKeyStroke(KeyEvent.VK_CLOSE_BRACKET, mod), e -> step(1)));
        mb.add(view);
        return mb;
    }

    private JMenuItem item(String name, KeyStroke ks, ActionListener l) {
        JMenuItem it = new JMenuItem(name);
        if (ks != null) it.setAccelerator(ks);
        it.addActionListener(l);
        return it;
    }

    private JToolBar buildToolbar() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        ButtonGroup grp = new ButtonGroup();
        for (Mode m : Mode.values()) {
            JToggleButton b = new JToggleButton(m.label);
            b.setToolTipText(m.hint);
            b.setFocusable(false);
            b.addActionListener(e -> { canvas.setMode(m); status(m.hint); canvas.requestFocusInWindow(); });
            if (m == Mode.LANDMARK) b.setSelected(true);
            grp.add(b); tb.add(b);
        }
        tb.addSeparator();
        tb.add(new JLabel("  Pan: right-drag or ⌥-drag · Zoom: wheel · F: fit  "));
        return tb;
    }

    private JComponent buildInfoPanel() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        JPanel meta = new JPanel(new GridBagLayout()) {
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        meta.setBorder(BorderFactory.createTitledBorder("Specimen"));
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(2, 2, 2, 2);
        c.gridy = 0; c.gridx = 0; meta.add(new JLabel("ID"), c);
        c.gridx = 1; c.weightx = 1; meta.add(idField, c);
        c.gridy = 1; c.gridx = 0; c.weightx = 0; meta.add(new JLabel("Comment"), c);
        c.gridx = 1; c.weightx = 1; meta.add(commentField, c);
        c.gridy = 2; c.gridx = 0; c.weightx = 0; meta.add(new JLabel("Scale"), c);
        c.gridx = 1; meta.add(scaleLabel, c);
        c.gridy = 3; c.gridx = 1;
        applyScaleBtn.setToolTipText("Copy this specimen's scale to every specimen in the project");
        applyScaleBtn.addActionListener(e -> applyScaleToAll());
        meta.add(applyScaleBtn, c);
        c.gridy = 4;
        clearScaleBtn.setToolTipText("Remove this specimen's scale");
        clearScaleBtn.addActionListener(e -> clearScale());
        meta.add(clearScaleBtn, c);
        bind(idField, (s, v) -> { s.id = v.isBlank() ? null : v; specimenList.repaint(); });
        bind(commentField, (s, v) -> s.comment = v.isBlank() ? null : v);
        p.add(buildToolsPanel());
        p.add(meta);

        JPanel lm = new JPanel(new BorderLayout());
        lm.setBorder(BorderFactory.createTitledBorder("Landmarks"));
        lmList.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        lmList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !updatingLmList && lmList.getSelectedIndex() >= 0) {
                canvas.selectLandmarks(Arrays.stream(lmList.getSelectedIndices()).boxed().toList());
                canvas.clearCurveSelection();
                refreshMeasurements();
                refreshTools();
                canvas.repaint();
            }
        });
        lm.add(new JScrollPane(lmList), BorderLayout.CENTER);
        JPanel btns = new JPanel(new GridLayout(1, 3, 2, 2));
        JButton up = new JButton("▲"), down = new JButton("▼"), del = new JButton("Delete");
        up.setToolTipText("Move landmark earlier (renumber)");
        down.setToolTipText("Move landmark later (renumber)");
        up.addActionListener(e -> moveLandmark(-1));
        down.addActionListener(e -> moveLandmark(1));
        del.addActionListener(e -> { canvas.clearCurveSelection(); canvas.deleteSelected(); });
        btns.add(up); btns.add(down); btns.add(del);
        lm.add(btns, BorderLayout.SOUTH);
        lm.setPreferredSize(new Dimension(260, 320));
        p.add(lm);

        infoArea.setEditable(false);
        infoArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane info = new JScrollPane(infoArea);
        info.setBorder(BorderFactory.createTitledBorder("Measurements"));
        p.add(info);
        p.setPreferredSize(new Dimension(280, 0));
        return p;
    }

    private JComponent buildToolsPanel() {
        String mod = shortcutPrefix();
        finishBtn = toolButton("Finish", "Generate semi-landmarks from the points placed (Enter)", canvas::finish);
        removePointBtn = toolButton("Remove last point", "Remove the last point placed (Delete/Backspace)", canvas::removeLastPoint);
        cancelDrawBtn = toolButton("Cancel", "Discard the points placed (Esc)", canvas::clearPending);
        drawingTools = toolGroup("Drawing", row(finishBtn), row(removePointBtn, cancelDrawBtn));

        selectAllBtn = toolButton("Select all", "Select every landmark (" + mod + "A)", canvas::selectAllLandmarks);
        duplicateBtn = toolButton("Duplicate", "Copy the selected landmarks, slightly offset (" + mod + "D)", canvas::duplicateSelected);
        deleteBtn = toolButton("Delete", "Delete the selection (Delete/Backspace)", canvas::deleteSelected);
        flipHBtn = toolButton("Flip horizontal", "Mirror the selected landmarks left to right (Shift+H)", () -> canvas.flipSelected(true));
        flipVBtn = toolButton("Flip vertical", "Mirror the selected landmarks top to bottom (Shift+V)", () -> canvas.flipSelected(false));
        selectionTools = toolGroup("Selection", row(selectAllBtn), row(duplicateBtn, deleteBtn), row(flipHBtn, flipVBtn));

        convertCurveBtn = toolButton("Convert selected to landmarks",
                "Turn the selected curve or outline into regular landmarks (" + mod + "L)", canvas::convertSelectedCurve);
        convertAllBtn = toolButton("Convert all to landmarks",
                "Turn every curve and outline on this specimen into regular landmarks", canvas::convertAllCurves);
        curveTools = toolGroup("Curves", row(convertCurveBtn), row(convertAllBtn));

        toolsPanel.setLayout(new BoxLayout(toolsPanel, BoxLayout.Y_AXIS));
        toolsPanel.setAlignmentX(Component.CENTER_ALIGNMENT);  // match the other panels, or BoxLayout misplaces it
        toolsPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Tools"), BorderFactory.createEmptyBorder(0, 4, 4, 4)));
        toolsPanel.add(drawingTools);
        toolsPanel.add(selectionTools);
        toolsPanel.add(curveTools);
        refreshTools();
        return toolsPanel;
    }

    /** A tool button that doesn't take keyboard focus away from the image. */
    private JButton toolButton(String label, String tip, Runnable action) {
        JButton b = new JButton(label);
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.addActionListener(e -> { action.run(); canvas.requestFocusInWindow(); });
        return b;
    }

    private static JPanel row(JComponent... buttons) {
        JPanel r = new JPanel(new GridLayout(1, buttons.length, 4, 0));
        for (JComponent b : buttons) r.add(b);
        r.setAlignmentX(Component.LEFT_ALIGNMENT);
        return r;
    }

    private static JPanel toolGroup(String title, JPanel... rows) {
        JPanel g = new JPanel();
        g.setLayout(new BoxLayout(g, BoxLayout.Y_AXIS));
        g.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel label = new JLabel(title);
        label.setFont(label.getFont().deriveFont(Font.BOLD, label.getFont().getSize2D() - 1));
        label.setBorder(BorderFactory.createEmptyBorder(4, 0, 2, 0));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        g.add(label);
        for (JPanel r : rows) { g.add(r); g.add(Box.createVerticalStrut(2)); }
        return g;
    }

    /** "⌘" on macOS, "Ctrl+" elsewhere, for shortcut hints in tooltips. */
    private static String shortcutPrefix() {
        return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() == InputEvent.META_DOWN_MASK ? "⌘" : "Ctrl+";
    }

    /** Show the tool groups that apply to the current mode and specimen, and enable the buttons that can act. */
    void refreshTools() {
        if (drawingTools == null) return;  // panel not built yet
        Specimen s = current();
        Mode m = canvas.mode;
        int nSel = canvas.selectedLandmarks.size();
        boolean hasCurves = s != null && !(s.curves.isEmpty() && s.outlines.isEmpty());

        drawingTools.setVisible(s != null && (m == Mode.CURVE || m == Mode.OUTLINE || m == Mode.TRACE));
        int placed = canvas.pendingCount();
        finishBtn.setEnabled(placed >= (m == Mode.OUTLINE ? 3 : 2));
        removePointBtn.setEnabled(placed > 0);
        cancelDrawBtn.setEnabled(placed > 0);

        selectionTools.setVisible(s != null && (m == Mode.SELECT || m == Mode.LANDMARK));
        selectAllBtn.setEnabled(s != null && !s.landmarks.isEmpty());
        duplicateBtn.setEnabled(nSel > 0);
        deleteBtn.setEnabled(nSel > 0 || canvas.selectedCurve != null);
        flipHBtn.setEnabled(nSel >= 2);
        flipVBtn.setEnabled(nSel >= 2);

        curveTools.setVisible(hasCurves);
        convertCurveBtn.setEnabled(canvas.selectedCurve != null);
        convertAllBtn.setEnabled(hasCurves);

        boolean any = drawingTools.isVisible() || selectionTools.isVisible() || curveTools.isVisible();
        if (toolsPanel.isVisible() != any) toolsPanel.setVisible(any);
        toolsPanel.revalidate();
    }

    private void refreshNav() {
        int i = specimenList.getSelectedIndex();
        prevBtn.setEnabled(i > 0);
        nextBtn.setEnabled(i >= 0 && i < specimens.size() - 1);
    }

    private interface Setter { void set(Specimen s, String v); }

    private void bind(JTextField f, Setter setter) {
        f.getDocument().addDocumentListener(new DocumentListener() {
            void upd() { Specimen s = current(); if (s != null && !updatingFields) { setter.set(s, f.getText()); unsavedOther = true; } }
            public void insertUpdate(DocumentEvent e) { upd(); }
            public void removeUpdate(DocumentEvent e) { upd(); }
            public void changedUpdate(DocumentEvent e) { upd(); }
        });
    }

    // ---------- State ----------

    Specimen current() { return specimenList.getSelectedValue(); }

    void status(String s) { statusBar.setText(s); }

    void showCursor(Point2D p) {
        cursorLabel.setText(p == null ? " " : String.format(Locale.ROOT, "x %.1f  y %.1f px", p.x(), p.y()));
    }

    /** Called after any change to the current specimen's geometry. */
    /**
     * Refresh the panels and canvas after any change to the current specimen or the selection.
     * Unsaved geometry changes are tracked by the undo history, so this doesn't mark the file unsaved.
     */
    void changed() { refreshInfo(); canvas.repaint(); }

    private boolean hasUnsavedChanges() { return unsavedOther || !undo.isAtSavePoint(); }

    private void markSaved() { unsavedOther = false; undo.markSaved(); }

    private void refreshInfo() {
        Specimen s = current();
        updatingFields = true;
        idField.setText(s == null || s.id == null ? "" : s.id);
        commentField.setText(s == null || s.comment == null ? "" : s.comment);
        updatingFields = false;
        applyScaleBtn.setEnabled(s != null && s.scale != null && specimens.size() > 1);
        clearScaleBtn.setEnabled(s != null && s.scale != null);
        refreshNav();
        scaleLabel.setText(s == null || s.scale == null ? "not set (pixels)" :
                String.format(Locale.ROOT, "%.6g %s/px", s.scale, units));

        updatingLmList = true;
        lmModel.clear();
        if (s != null) for (int i = 0; i < s.landmarks.size(); i++) {
            Point2D p = s.landmarks.get(i);
            lmModel.addElement(String.format(Locale.ROOT, "%3d  %8.1f %8.1f", i + 1, p.x(), p.y()));
        }
        lmList.setSelectedIndices(canvas.selectedLandmarks.stream()
                .filter(i -> i < lmModel.size()).mapToInt(Integer::intValue).toArray());
        updatingLmList = false;
        refreshMeasurements();
        refreshTools();
    }

    private void refreshMeasurements() {
        Specimen s = current();
        StringBuilder sb = new StringBuilder();
        if (s != null) {
            sb.append("Landmarks: ").append(s.landmarks.size()).append('\n');
            sb.append("Curves: ").append(s.curves.size()).append("   Outlines: ").append(s.outlines.size()).append('\n');
            if (s.landmarks.size() >= 2)
                sb.append("LM path length: ").append(formatLength(Measure.polylineLength(s.landmarks))).append('\n');
            if (s.landmarks.size() >= 3) {
                sb.append("LM polygon perimeter: ").append(formatLength(Measure.perimeter(s.landmarks))).append('\n');
                sb.append("LM polygon area: ").append(formatArea(Measure.area(s.landmarks))).append('\n');
            }
            String selInfo = canvas.selectionInfo();
            if (selInfo != null) sb.append("\nSelected ").append(selInfo);
        }
        infoArea.setText(sb.toString());
    }

    String formatLength(double px) {
        Specimen s = current();
        if (s == null || s.scale == null) return String.format(Locale.ROOT, "%.2f px", px);
        return String.format(Locale.ROOT, "%.3f %s (%.1f px)", Measure.scaleLength(px, s.scale), units, px);
    }

    String formatArea(double px2) {
        Specimen s = current();
        if (s == null || s.scale == null) return String.format(Locale.ROOT, "%.1f px²", px2);
        return String.format(Locale.ROOT, "%.3f %s²", Measure.scaleArea(px2, s.scale), units);
    }

    void askScale(double px) {
        Specimen s = current();
        if (s == null || px <= 0) return;
        JTextField len = new JTextField(8), unit = new JTextField(units, 5);
        JPanel p = new JPanel(new GridLayout(0, 2, 4, 4));
        p.add(new JLabel(String.format(Locale.ROOT, "Pixel distance: %.2f", px))); p.add(new JLabel());
        p.add(new JLabel("Real length:")); p.add(len);
        p.add(new JLabel("Units:")); p.add(unit);
        if (JOptionPane.showConfirmDialog(this, p, "Set Scale", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try {
            double real = Double.parseDouble(len.getText().trim());
            if (real <= 0) throw new NumberFormatException();
            undo.save(s);
            s.scale = real / px;
            if (!unit.getText().isBlank()) units = unit.getText().trim();
            status(String.format(Locale.ROOT, "Scale set: %.6g %s per pixel", s.scale, units));
            changed();
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Enter a positive number.");
        }
    }

    private void clearScale() {
        Specimen s = current();
        if (s == null || s.scale == null) { status("This specimen has no scale"); return; }
        undo.save(s);
        s.scale = null;
        changed();
        status("Scale cleared");
    }

    private void applyScaleToAll() {
        Specimen s = current();
        if (s == null || s.scale == null) { status("Current specimen has no scale"); return; }
        int others = 0;
        for (int i = 0; i < specimens.size(); i++) {
            Double sc = specimens.get(i).scale;
            if (specimens.get(i) != s && sc != null && !sc.equals(s.scale)) others++;
        }
        String msg = String.format(Locale.ROOT, "Set scale %.6g %s/px on all %d specimens?", s.scale, units, specimens.size())
                + (others > 0 ? "\n" + others + " specimen(s) already have a different scale and will be overwritten." : "");
        if (JOptionPane.showConfirmDialog(this, msg, "Apply Scale", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        for (int i = 0; i < specimens.size(); i++) specimens.get(i).scale = s.scale;
        unsavedOther = true;
        status("Scale applied to all " + specimens.size() + " specimens (not undoable)");
    }

    private void convertAllSpecimens() {
        List<Specimen> targets = new ArrayList<>();
        int nCurves = 0, total = 0;
        for (int i = 0; i < specimens.size(); i++) {
            Specimen s = specimens.get(i);
            if (s.curves.isEmpty() && s.outlines.isEmpty()) continue;
            targets.add(s);
            nCurves += s.curves.size() + s.outlines.size();
            for (var c : s.curves) total += c.points.size();
            for (var c : s.outlines) total += c.points.size();
        }
        if (targets.isEmpty()) { status("No curves or outlines to convert"); return; }
        String msg = "Convert " + nCurves + " curve(s)/outline(s) in " + targets.size()
                + " specimen(s) to landmarks?\nThe curves will be removed.";
        if (JOptionPane.showConfirmDialog(this, msg, "Convert Curves", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        undo.saveAll(targets);
        int added = 0;
        for (Specimen s : targets) added += s.allCurvesToLandmarks();
        canvas.clearCurveSelection();
        changed();
        status("Converted " + nCurves + " curve(s)/outline(s) in " + targets.size() + " specimen(s) to " + added
                + " landmark(s)" + (total > added ? " (" + (total - added) + " duplicate(s) skipped)" : ""));
    }

    private void moveLandmark(int dir) {
        Specimen s = current();
        if (canvas.selectedLandmarks.size() > 1) { status("Select a single landmark to renumber"); return; }
        int i = lmList.getSelectedIndex(), j = i + dir;
        if (s == null || i < 0 || j < 0 || j >= s.landmarks.size()) return;
        undo.save(s);
        Collections.swap(s.landmarks, i, j);
        canvas.selectLandmark(j);
        changed();
    }

    private void doUndo(boolean redo) {
        Specimen s = redo ? undo.redo() : undo.undo();
        if (s == null) { status("Nothing to " + (redo ? "redo" : "undo")); return; }
        if (s != current()) specimenList.setSelectedValue(s, true);
        canvas.clearCurveSelection();
        canvas.clampLandmarkSelection();
        changed();
    }

    private void step(int d) {
        int i = specimenList.getSelectedIndex() + d;
        if (i >= 0 && i < specimens.size()) specimenList.setSelectedIndex(i);
    }

    private void showSelected() {
        Specimen s = current();
        canvas.setSpecimen(s, s == null ? null : loadImage(s));
        refreshInfo();
        setTitle("Landmarker" + (tpsFile != null ? " — " + tpsFile.getName() : "") + (s != null ? " — " + s : ""));
    }

    private BufferedImage loadImage(Specimen s) {
        if (images.containsKey(s)) return images.get(s);
        File f = imageFiles.get(s);
        BufferedImage img = null;
        if (f != null && f.isFile()) {
            try { img = ImageCanvas.toFastImage(ImageIO.read(f)); } catch (IOException ex) { status("Could not read image: " + ex.getMessage()); }
        }
        images.put(s, img);
        return img;
    }

    /**
     * Height in pixels of s's image, or -1 if it can't be read. Reads only the file's header (unless the
     * image is already loaded), so flipping Y on open/save doesn't decode every image in the project.
     */
    private int imageHeight(Specimen s) {
        BufferedImage loaded = images.get(s);
        return loaded != null ? loaded.getHeight() : ImageInfo.height(imageFiles.get(s));
    }

    private void removeSpecimen() {
        Specimen s = current();
        if (s == null) return;
        if (JOptionPane.showConfirmDialog(this, "Remove " + s + " from the project?", "Remove",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        specimens.removeElement(s);
        imageFiles.remove(s); images.remove(s);
        unsavedOther = true;
        if (!specimens.isEmpty()) specimenList.setSelectedIndex(0);
    }

    // ---------- Files ----------

    /** Folder file choosers open in; remembered across sessions. */
    private File lastDir = loadWorkingDir();
    private static final Preferences PREFS = Preferences.userNodeForPackage(MainFrame.class);
    private static final String PREF_WORKING_DIR = "workingDir";

    private static File loadWorkingDir() {
        String saved = PREFS.get(PREF_WORKING_DIR, null);
        if (saved != null && new File(saved).isDirectory()) return new File(saved);
        return new File(System.getProperty("user.home"));
    }

    private void setWorkingDir(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        lastDir = dir;
        PREFS.put(PREF_WORKING_DIR, dir.getAbsolutePath());
        try { PREFS.flush(); } catch (BackingStoreException ignored) { /* best effort: just not remembered next launch */ }
    }

    private void openImages() {
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setMultiSelectionEnabled(true);
        fc.setFileFilter(new FileNameExtensionFilter("Images", ImageIO.getReaderFileSuffixes()));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        setWorkingDir(fc.getCurrentDirectory());
        int first = specimens.size();
        for (File f : fc.getSelectedFiles()) {
            Specimen s = new Specimen();
            s.image = f.getName();
            String name = f.getName();
            int dot = name.lastIndexOf('.');
            s.id = dot > 0 ? name.substring(0, dot) : name;
            imageFiles.put(s, f.getAbsoluteFile());
            specimens.addElement(s);
        }
        if (specimens.size() > first) { unsavedOther = true; specimenList.setSelectedIndex(first); }
    }

    private void openTps() {
        if (!confirmDiscard()) return;
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setFileFilter(new FileNameExtensionFilter("TPS files", "tps", "TPS", "txt"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        setWorkingDir(fc.getCurrentDirectory());
        File f = fc.getSelectedFile();
        try {
            TpsReader r = new TpsReader();
            List<Specimen> list = r.read(f.toPath());
            specimens.clear(); imageFiles.clear(); images.clear();
            undo.clear();
            List<String> warnings = new ArrayList<>(new LinkedHashSet<>(r.warnings));
            File dir = f.getAbsoluteFile().getParentFile();
            for (Specimen s : list) {
                if (s.image != null) {
                    File img = new File(s.image);
                    if (!img.isAbsolute()) img = new File(dir, s.image);
                    if (!img.isFile()) img = new File(dir, new File(s.image).getName());
                    imageFiles.put(s, img);
                }
                if (flipY.isSelected()) {
                    int h = imageHeight(s);
                    if (h >= 0) TpsReader.flipY(s, h);
                    else warnings.add("Image missing for " + s + "; Y not flipped");
                }
                specimens.addElement(s);
            }
            tpsFile = f; markSaved();
            if (!specimens.isEmpty()) specimenList.setSelectedIndex(0);
            status("Loaded " + list.size() + " specimens from " + f.getName());
            if (!warnings.isEmpty()) JOptionPane.showMessageDialog(this, String.join("\n", warnings), "Warnings", JOptionPane.WARNING_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Failed to read TPS: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private boolean save(boolean as) {
        if (specimens.isEmpty()) { status("Nothing to save"); return false; }
        File f = tpsFile;
        if (as || f == null) {
            JFileChooser fc = new JFileChooser(lastDir);
            fc.setFileFilter(new FileNameExtensionFilter("TPS files", "tps"));
            File dir0 = tpsFile != null ? tpsFile.getParentFile() : lastDir;
            Specimen cur = current();
            String base = cur != null ? cur.toString().replaceAll("[\\\\/:*?\"<>|]", "_") : "landmarks";
            if (base.toLowerCase(Locale.ROOT).endsWith(".tps")) base = base.substring(0, base.length() - 4);
            fc.setSelectedFile(new File(dir0, base + ".tps"));
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return false;
            f = fc.getSelectedFile();
            if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".tps")) f = new File(f.getPath() + ".tps");
            if (f.exists() && JOptionPane.showConfirmDialog(this, f.getName() + " exists. Overwrite?", "Save",
                    JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return false;
            setWorkingDir(f.getAbsoluteFile().getParentFile());
        }
        Path dir = f.getAbsoluteFile().getParentFile().toPath();
        List<Specimen> out = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (int i = 0; i < specimens.size(); i++) {
            Specimen src = specimens.get(i), s = src.copy();
            File img = imageFiles.get(src);
            if (img != null) {
                Path ip = img.toPath().toAbsolutePath();
                s.image = ip.startsWith(dir) ? dir.relativize(ip).toString() : ip.toString();
            }
            if (flipY.isSelected()) {
                int h = imageHeight(src);
                if (h >= 0) TpsReader.flipY(s, h);
                else warnings.add("Image missing for " + src + "; Y not flipped");
            }
            out.add(s);
        }
        try {
            TpsWriter.write(f.toPath(), out);
            tpsFile = f; markSaved();
            status("Saved " + out.size() + " specimens to " + f.getName());
            if (!warnings.isEmpty()) JOptionPane.showMessageDialog(this, String.join("\n", warnings), "Warnings", JOptionPane.WARNING_MESSAGE);
            return true;
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Failed to save: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private boolean confirmDiscard() {
        if (!hasUnsavedChanges()) return true;
        int r = JOptionPane.showConfirmDialog(this, "Save changes first?", "Unsaved changes", JOptionPane.YES_NO_CANCEL_OPTION);
        if (r == JOptionPane.YES_OPTION) return save(false);
        return r == JOptionPane.NO_OPTION;
    }
}
