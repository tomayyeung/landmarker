package landmarker;

import landmarker.geom.Measure;
import landmarker.geom.Resample;
import landmarker.io.ImageInfo;
import landmarker.io.TpsReader;
import landmarker.io.TpsWriter;
import landmarker.model.Curve;
import landmarker.model.Point2D;
import landmarker.model.Specimen;
import landmarker.ui.ImageCanvas;
import landmarker.ui.UndoManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Transparency;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.WritableRaster;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Hashtable;
import java.util.List;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.*;

class CoreTest {
    static final String SAMPLE = """
            LM=3
            102.5 245.0
            150.2 310.8
            210.0 298.4
            CURVES=2
            POINTS=5
            105.0 248.2
            112.4 256.9
            121.0 268.3
            134.5 285.1
            148.0 308.4
            POINTS=4
            208.1 295.0
            199.4 276.2
            191.0 250.5
            185.6 220.1
            IMAGE=specimen_001.jpg
            ID=SPEC001
            SCALE=0.0152
            """;

    @Test void tpsRoundTrip() throws Exception {
        List<Specimen> a = new TpsReader().parse(SAMPLE.lines().toList());
        assertEquals(1, a.size());
        Specimen s = a.get(0);
        assertEquals(3, s.landmarks.size());
        assertEquals(2, s.curves.size());
        assertEquals(5, s.curves.get(0).points.size());
        assertEquals(4, s.curves.get(1).points.size());
        assertEquals("SPEC001", s.id);
        assertEquals(0.0152, s.scale, 1e-12);
        assertEquals(new Point2D(185.6, 220.1), s.curves.get(1).points.get(3));

        String out = TpsWriter.format(a);
        List<Specimen> b = new TpsReader().parse(out.lines().toList());
        assertEquals(TpsWriter.format(b), out);
        assertTrue(out.contains("SCALE=0.0152\n"));
    }

    @Test void multipleSpecimensAndOutlines() throws Exception {
        String txt = "LM=1\n1 2\nOUTLINES=1\nPOINTS=3\n0 0\n1 0\n0 1\nID=A\nCOMMENT=hello\n\nlm=0\nid=B\n";
        List<Specimen> l = new TpsReader().parse(txt.lines().toList());
        assertEquals(2, l.size());
        assertEquals(1, l.get(0).outlines.size());
        assertTrue(l.get(0).outlines.get(0).closed);
        assertEquals("hello", l.get(0).comment);
        assertEquals("B", l.get(1).id);
    }

    @Test void measurements() {
        List<Point2D> sq = List.of(new Point2D(0, 0), new Point2D(1, 0), new Point2D(1, 1), new Point2D(0, 1));
        assertEquals(1.0, Measure.area(sq), 1e-12);
        assertEquals(4.0, Measure.perimeter(sq), 1e-12);
        assertEquals(3.0, Measure.polylineLength(sq), 1e-12);
        assertEquals(8.0, Measure.scaleLength(4, 2.0), 1e-12);
        assertEquals(4.0, Measure.scaleArea(1, 2.0), 1e-12);
    }

    @Test void resampleEvenSpacing() {
        List<Point2D> line = List.of(new Point2D(0, 0), new Point2D(3, 0), new Point2D(10, 0));
        List<Point2D> r = Resample.byArcLength(line, 11, false);
        assertEquals(11, r.size());
        for (int i = 0; i < 11; i++) assertEquals(i, r.get(i).x(), 1e-9);

        List<Point2D> sq = List.of(new Point2D(0, 0), new Point2D(10, 0), new Point2D(10, 10), new Point2D(0, 10));
        List<Point2D> c = Resample.smoothResample(sq, 20, true);
        assertEquals(20, c.size());
        double mean = Measure.perimeter(c) / 20;
        for (int i = 0; i < 20; i++)
            assertEquals(mean, c.get(i).dist(c.get((i + 1) % 20)), mean * 0.1);
    }

    @Test void curveToLandmarksSkipsDuplicatesAndRemovesCurve() {
        Specimen s = new Specimen();
        s.landmarks.addAll(List.of(new Point2D(0, 0), new Point2D(10, 0), new Point2D(20, 0)));
        Curve c = new Curve(List.of(new Point2D(0, 0), new Point2D(1, 1), new Point2D(2, 2), new Point2D(10, 0.0001)), false);
        s.curves.add(c);
        int added = s.curveToLandmarks(c);
        assertEquals(2, added);
        assertEquals(List.of(new Point2D(0, 0), new Point2D(10, 0), new Point2D(20, 0), new Point2D(1, 1), new Point2D(2, 2)),
                s.landmarks);
        assertTrue(s.curves.isEmpty());
    }

    @Test void allCurvesToLandmarksCurvesThenOutlines() {
        Specimen s = new Specimen();
        s.outlines.add(new Curve(List.of(new Point2D(5, 5), new Point2D(6, 5), new Point2D(5, 6)), true));
        s.curves.add(new Curve(List.of(new Point2D(1, 1), new Point2D(2, 2)), false));
        assertEquals(5, s.allCurvesToLandmarks());
        assertTrue(s.curves.isEmpty());
        assertTrue(s.outlines.isEmpty());
        assertEquals(new Point2D(1, 1), s.landmarks.get(0));
        assertEquals(new Point2D(5, 5), s.landmarks.get(2));
    }

    @Test void undoSaveAllRestoresAllSpecimensInOneStep() {
        Specimen a = new Specimen(), b = new Specimen();
        a.curves.add(new Curve(List.of(new Point2D(1, 1), new Point2D(2, 2)), false));
        b.outlines.add(new Curve(List.of(new Point2D(0, 0), new Point2D(1, 0), new Point2D(0, 1)), true));
        UndoManager u = new UndoManager();
        u.saveAll(List.of(a, b));
        a.allCurvesToLandmarks(); b.allCurvesToLandmarks();
        assertSame(a, u.undo());
        assertEquals(1, a.curves.size()); assertEquals(0, a.landmarks.size());
        assertEquals(1, b.outlines.size()); assertEquals(0, b.landmarks.size());
        assertNull(u.undo());
        u.redo();
        assertEquals(2, a.landmarks.size()); assertTrue(a.curves.isEmpty());
        assertEquals(3, b.landmarks.size()); assertTrue(b.outlines.isEmpty());
    }

    @Test void flipIsSelfInverse() {
        Specimen s = new Specimen();
        s.landmarks.add(new Point2D(5, 30));
        TpsReader.flipY(s, 100);
        assertEquals(70, s.landmarks.get(0).y(), 1e-12);
        TpsReader.flipY(s, 100);
        assertEquals(30, s.landmarks.get(0).y(), 1e-12);
    }

    private static Specimen fourLandmarks() {
        Specimen s = new Specimen();
        s.landmarks.addAll(List.of(new Point2D(0, 0), new Point2D(10, 2), new Point2D(4, 8), new Point2D(50, 50)));
        return s;
    }

    @Test void duplicateAppendsOffsetCopiesInIndexOrder() {
        Specimen s = fourLandmarks();
        List<Integer> added = s.duplicateLandmarks(List.of(2, 0), 5, 5);
        assertEquals(List.of(4, 5), added);
        assertEquals(6, s.landmarks.size());
        assertEquals(new Point2D(5, 5), s.landmarks.get(4));
        assertEquals(new Point2D(9, 13), s.landmarks.get(5));
        assertEquals(new Point2D(0, 0), s.landmarks.get(0)); // originals untouched
    }

    @Test void flipMirrorsAcrossBoundingBoxCentre() {
        Specimen s = fourLandmarks();
        s.flipLandmarks(List.of(0, 1, 2), true);   // x range 0..10
        assertEquals(new Point2D(10, 0), s.landmarks.get(0));
        assertEquals(new Point2D(0, 2), s.landmarks.get(1));
        assertEquals(new Point2D(6, 8), s.landmarks.get(2));
        assertEquals(new Point2D(50, 50), s.landmarks.get(3));
        s.flipLandmarks(List.of(0, 1, 2), false);  // y range 0..8
        assertEquals(new Point2D(10, 8), s.landmarks.get(0));
        assertEquals(new Point2D(0, 6), s.landmarks.get(1));
        assertEquals(new Point2D(6, 0), s.landmarks.get(2));
    }

    @Test void removeLandmarksRenumbersTheRest() {
        Specimen s = fourLandmarks();
        s.removeLandmarks(List.of(0, 2));
        assertEquals(List.of(new Point2D(10, 2), new Point2D(50, 50)), s.landmarks);
    }

    @Test void undoTracksSavePoint() {
        Specimen s = new Specimen();
        UndoManager u = new UndoManager();
        assertTrue(u.isAtSavePoint());

        u.save(s); s.landmarks.add(new Point2D(1, 1));
        assertFalse(u.isAtSavePoint());
        u.undo();
        assertTrue(u.isAtSavePoint());           // back to the original state
        u.redo();
        assertFalse(u.isAtSavePoint());

        u.markSaved();                            // saved with one landmark
        u.save(s); s.landmarks.add(new Point2D(2, 2));
        assertFalse(u.isAtSavePoint());
        u.undo();
        assertTrue(u.isAtSavePoint());
        u.undo();
        assertFalse(u.isAtSavePoint());           // before the save point
        u.redo();
        assertTrue(u.isAtSavePoint());

        u.undo();                                 // edit from before the save point discards the redo branch...
        u.save(s); s.landmarks.add(new Point2D(3, 3));
        assertFalse(u.isAtSavePoint());
        u.undo();
        assertFalse(u.isAtSavePoint());           // ...so the saved state can't be reached again
    }

    @Test void clearForgetsHistoryAndCountsAsSaved() {
        Specimen s = new Specimen();
        UndoManager u = new UndoManager();
        u.save(s); s.landmarks.add(new Point2D(1, 1));
        u.save(s); s.landmarks.add(new Point2D(2, 2));
        u.undo();
        u.clear();
        assertTrue(u.isAtSavePoint());
        assertNull(u.undo());
        assertNull(u.redo());
        assertEquals(1, s.landmarks.size());
    }

    /** A TYPE_CUSTOM image like ImageIO returns for an uncompressed RGB (or RGBA) TIFF. */
    private static BufferedImage customImage(int bands) {
        ComponentColorModel cm = new ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_sRGB), bands == 4,
                false, bands == 4 ? Transparency.TRANSLUCENT : Transparency.OPAQUE, DataBuffer.TYPE_BYTE);
        WritableRaster r = cm.createCompatibleWritableRaster(3, 2);
        r.setPixel(1, 1, bands == 4 ? new int[]{10, 20, 30, 0} : new int[]{10, 20, 30});
        BufferedImage img = new BufferedImage(cm, r, false, new Hashtable<>());
        assertEquals(BufferedImage.TYPE_CUSTOM, img.getType());
        return img;
    }

    @Test void fastImageConvertsCustomTypes() {
        BufferedImage rgb = ImageCanvas.toFastImage(customImage(3));
        assertEquals(BufferedImage.TYPE_3BYTE_BGR, rgb.getType());
        assertEquals(3, rgb.getWidth());
        assertEquals(2, rgb.getHeight());
        assertEquals(0xFF0A141E, rgb.getRGB(1, 1));

        BufferedImage rgba = ImageCanvas.toFastImage(customImage(4));
        assertEquals(BufferedImage.TYPE_INT_ARGB_PRE, rgba.getType());
        assertEquals(0, rgba.getRGB(1, 1) >>> 24, "transparent pixel stays transparent");

        BufferedImage ok = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        assertSame(ok, ImageCanvas.toFastImage(ok));
        assertNull(ImageCanvas.toFastImage(null));
    }

    @Test void imageHeightFromHeader(@TempDir Path dir) throws Exception {
        for (String fmt : List.of("png", "tiff")) {
            File f = dir.resolve("img." + fmt).toFile();
            assertTrue(ImageIO.write(new BufferedImage(7, 5, BufferedImage.TYPE_3BYTE_BGR), fmt, f), fmt);
            assertEquals(5, ImageInfo.height(f), fmt);
        }
        File notImage = dir.resolve("notes.txt").toFile();
        Files.writeString(notImage.toPath(), "not an image");
        assertEquals(-1, ImageInfo.height(notImage));
        assertEquals(-1, ImageInfo.height(dir.resolve("missing.png").toFile()));
        assertEquals(-1, ImageInfo.height(null));
    }
}
