package landmarker.io;

import landmarker.model.Point2D;
import landmarker.model.Specimen;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Reading TPS files laid out the way other programs and editors write them. The fixtures in
 * src/test/resources/tps are hand-made to match those layouts byte for byte.
 */
class TpsCompatibilityTest {
    private static Path fixture(String name) throws Exception {
        return Path.of(TpsCompatibilityTest.class.getResource("/tps/" + name).toURI());
    }

    private static List<Specimen> read(String name) throws Exception {
        return new TpsReader().read(fixture(name));
    }

    /** tpsDig2 style: Windows line endings, 5 decimals, no blank line between specimens, numeric IDs. */
    @Test void tpsDigWithWindowsLineEndings() throws Exception {
        List<Specimen> l = read("tpsdig-crlf.tps");
        assertEquals(2, l.size());
        Specimen a = l.get(0);
        assertEquals(List.of(new Point2D(512, 1024.5), new Point2D(600.25, 980), new Point2D(700, 1010.125)), a.landmarks);
        assertEquals(1, a.curves.size());
        assertEquals(new Point2D(600, 985), a.curves.get(0).points.get(2));
        assertEquals("fish01.jpg", a.image);
        assertEquals("0", a.id);
        assertEquals(0.002146, a.scale, 1e-12);
        assertEquals("1", l.get(1).id);
        assertEquals(2, l.get(1).landmarks.size());
    }

    /** UTF-8 with a byte order mark (e.g. saved from Notepad), Windows line endings and accented names. */
    @Test void utf8WithByteOrderMark() throws Exception {
        TpsReader r = new TpsReader();
        List<Specimen> l = r.read(fixture("utf8-bom.tps"));
        assertEquals(1, l.size());
        assertEquals(List.of(new Point2D(1, 2)), l.get(0).landmarks);
        assertEquals("écaille.jpg", l.get(0).image);
        assertEquals("café", l.get(0).id);
        assertEquals(List.of(), r.warnings);
    }

    /** Windows-1252, as Windows programs write accented text. 0x96 is an en dash there, which Latin-1 lacks. */
    @Test void windows1252() throws Exception {
        Specimen s = read("windows-1252.tps").get(0);
        assertEquals(List.of(new Point2D(5, 6)), s.landmarks);
        assertEquals("écaille.jpg", s.image);
        assertEquals("café", s.id);
        assertEquals("Müller – left side", s.comment);
    }

    /** Hand-edited files: tabs and commas, extra spaces, lowercase tags, scientific notation, stray blank lines. */
    @Test void looseFormatting() throws Exception {
        List<Specimen> l = read("separators.tps");
        assertEquals(1, l.size());
        Specimen s = l.get(0);
        assertEquals(List.of(new Point2D(1.5, 2.5), new Point2D(3, 4), new Point2D(5, 6), new Point2D(7, 8)), s.landmarks);
        assertEquals(List.of(new Point2D(-150, 20), new Point2D(0, 0)), s.curves.get(0).points);
        assertEquals(3, s.outlines.get(0).points.size());
        assertTrue(s.outlines.get(0).closed);
        assertEquals("a.png", s.image);
        assertEquals("mixed", s.id);
    }

    /** 3D landmarks: x and y are kept, z is dropped, and opening the file warns about it once. */
    @Test void lm3DropsZ(@TempDir Path dir) throws Exception {
        List<Specimen> l = read("lm3.tps");
        assertEquals(List.of(new Point2D(1, 2), new Point2D(4, 5)), l.get(0).landmarks);
        assertEquals(List.of(new Point2D(7, 8)), l.get(1).landmarks);
        assertEquals("b", l.get(1).id);

        Path copy = dir.resolve("lm3.tps");
        Files.copy(fixture("lm3.tps"), copy);
        assertEquals(List.of("LM3 data: z coordinates dropped"), ProjectIO.load(copy, false).warnings());
    }

    /** Files that are valid UTF-8 are never decoded as Windows-1252, and vice versa. */
    @Test void decodePicksTheRightEncoding() {
        assertEquals("ID=café", TpsReader.decode("ID=café".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertEquals("ID=café", TpsReader.decode(new byte[]{'I', 'D', '=', 'c', 'a', 'f', (byte) 0xE9}));
    }
}
