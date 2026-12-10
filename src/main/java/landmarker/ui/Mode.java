package landmarker.ui;

public enum Mode {
    SELECT("Select", "Click a landmark, semi-landmark or curve; Shift-click or drag a box on empty space to select several landmarks; drag a landmark or inside the box to move; ⌘D duplicates, Shift+H/V flips; Delete removes (Shift+Delete removes whole curve); ⌘L converts selected curve to landmarks"),
    LANDMARK("Landmark", "Click to add, drag to move, Delete removes selected"),
    SCALE("Scale", "Click two points of known distance (snaps to existing landmarks)"),
    MEASURE("Measure", "Click two points to measure (snaps to existing landmarks)"),
    CURVE("Curve", "Click control points, Enter to finish (Esc cancels)"),
    OUTLINE("Outline", "Click control points around a closed shape, Enter to finish"),
    TRACE("Trace LMs", "Click existing landmarks in order, Enter to generate curve/outline");

    public final String label, hint;
    Mode(String label, String hint) { this.label = label; this.hint = hint; }
}
