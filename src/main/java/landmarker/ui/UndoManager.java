package landmarker.ui;

import landmarker.model.Specimen;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Snapshot-based undo/redo. Each step covers one or more specimens.
 * <p>
 * Every state in the history has an id, so the state that was last saved can be recognised again
 * after undoing or redoing back to it.
 */
public class UndoManager {
    private record Snap(Specimen target, Specimen snapshot) {}
    /** Snapshots to restore, and the id of the state they restore. */
    private record Entry(List<Snap> snaps, long stateId) {}
    private final Deque<Entry> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private static final int LIMIT = 200;
    private long nextId = 1, currentId = 0, savedId = 0;

    /** Call before mutating target. */
    public void save(Specimen target) { saveAll(List.of(target)); }

    /** Call before mutating several specimens as one undoable step. */
    public void saveAll(List<Specimen> targets) {
        if (targets.isEmpty()) return;
        undo.push(new Entry(snapshot(targets), currentId));
        if (undo.size() > LIMIT) undo.removeLast();
        redo.clear();
        currentId = nextId++;
    }

    public Specimen undo() { return swap(undo, redo); }
    public Specimen redo() { return swap(redo, undo); }

    /** Forget all history, e.g. when a different project is opened. The current state counts as saved. */
    public void clear() {
        undo.clear(); redo.clear();
        savedId = currentId;
    }

    /** Record the current state as the saved one. */
    public void markSaved() { savedId = currentId; }

    /** True if undo/redo has brought the specimens back to the state recorded by {@link #markSaved()}. */
    public boolean isAtSavePoint() { return currentId == savedId; }

    private static List<Snap> snapshot(List<Specimen> targets) {
        List<Snap> l = new ArrayList<>();
        for (Specimen s : targets) l.add(new Snap(s, s.copy()));
        return l;
    }

    /** Restores all specimens in the entry; returns the first one. */
    private Specimen swap(Deque<Entry> from, Deque<Entry> to) {
        if (from.isEmpty()) return null;
        Entry e = from.pop();
        to.push(new Entry(snapshot(e.snaps.stream().map(Snap::target).toList()), currentId));
        for (Snap s : e.snaps) s.target.restore(s.snapshot);
        currentId = e.stateId;
        return e.snaps.get(0).target;
    }
}
