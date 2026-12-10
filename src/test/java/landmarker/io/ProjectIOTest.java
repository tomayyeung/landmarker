package landmarker.io;

import landmarker.model.Point2D;
import landmarker.model.Specimen;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Opening and saving projects against real TPS and image files on disk. */
class ProjectIOTest {
    @TempDir Path dir;

    private static void png(Path p, int w, int h) throws Exception {
        Files.createDirectories(p.getParent());
        assertTrue(ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_3BYTE_BGR), "png", p.toFile()));
    }

    /** proj/a.png (200x100) and proj/imgs/b.png (50x80), and a TPS file for them in TpsWriter's exact format. */
    private Path project() throws Exception {
        Path proj = dir.resolve("proj");
        png(proj.resolve("a.png"), 200, 100);
        png(proj.resolve("imgs/b.png"), 50, 80);
        Path tps = proj.resolve("project.tps");
        Files.writeString(tps, """
                LM=2
                10.000 90.000
                20.500 30.250
                CURVES=1
                POINTS=2
                1.000 2.000
                3.000 4.000
                OUTLINES=1
                POINTS=3
                5.000 5.000
                6.000 5.000
                5.000 6.000
                IMAGE=a.png
                ID=A
                SCALE=0.0152
                COMMENT=left side

                LM=1
                7.000 8.000
                IMAGE=imgs/b.png
                ID=B

                """);
        return tps;
    }

    private static List<String> save(Path tps, ProjectIO.Loaded p, boolean flipY) throws Exception {
        return ProjectIO.save(tps, p.specimens(), p.imageFiles(), flipY);
    }

    @Test void openThenSaveIsByteIdentical() throws Exception {
        Path tps = project();
        for (boolean flip : new boolean[]{true, false}) {
            ProjectIO.Loaded p = ProjectIO.load(tps, flip);
            assertEquals(List.of(), p.warnings());
            Path copy = tps.resolveSibling("copy.tps");
            assertEquals(List.of(), save(copy, p, flip));
            assertEquals(Files.readString(tps), Files.readString(copy), "flipY=" + flip);
        }
    }

    @Test void flipConvertsBetweenTpsAndImageCoordinates() throws Exception {
        Path tps = project();
        ProjectIO.Loaded p = ProjectIO.load(tps, true);
        Specimen a = p.specimens().get(0), b = p.specimens().get(1);
        // TPS y is measured up from the bottom of the image; in memory y is measured down from the top
        assertEquals(List.of(new Point2D(10, 10), new Point2D(20.5, 69.75)), a.landmarks);
        assertEquals(new Point2D(1, 98), a.curves.get(0).points.get(0));
        assertEquals(new Point2D(5, 95), a.outlines.get(0).points.get(0));
        assertEquals(List.of(new Point2D(7, 72)), b.landmarks);  // b.png is 80 px tall

        save(tps.resolveSibling("copy.tps"), p, true);
        assertEquals(List.of(new Point2D(10, 10), new Point2D(20.5, 69.75)), a.landmarks, "saving leaves the project unchanged");
        assertEquals(new Point2D(1, 98), a.curves.get(0).points.get(0));
    }

    @Test void findsImagesByRelativeAbsoluteAndFallbackPath() throws Exception {
        Path proj = dir.resolve("proj");
        png(proj.resolve("imgs/b.png"), 10, 10);
        png(proj.resolve("moved.png"), 10, 10);
        Path elsewhere = dir.resolve("elsewhere/c.png");
        png(elsewhere, 10, 10);
        Path tps = proj.resolve("project.tps");
        Files.writeString(tps, "LM=0\nIMAGE=imgs/b.png\nID=rel\n"
                + "LM=0\nIMAGE=" + elsewhere.toAbsolutePath() + "\nID=abs\n"
                + "LM=0\nIMAGE=old/place/moved.png\nID=moved\n");

        ProjectIO.Loaded p = ProjectIO.load(tps, true);
        assertEquals(List.of(), p.warnings());
        Map<Specimen, File> files = p.imageFiles();
        assertEquals(proj.resolve("imgs/b.png").toFile(), files.get(p.specimens().get(0)));
        assertEquals(elsewhere.toAbsolutePath().toFile(), files.get(p.specimens().get(1)));
        assertEquals(proj.resolve("moved.png").toFile(), files.get(p.specimens().get(2)), "found next to the TPS file");
    }

    @Test void missingImageWarnsAndKeepsCoordinatesAndPath() throws Exception {
        Path proj = dir.resolve("proj");
        Files.createDirectories(proj);
        Path tps = proj.resolve("project.tps");
        String text = "LM=1\n10.000 90.000\nIMAGE=imgs/gone.png\nID=A\n\n"
                + "LM=1\n1.000 2.000\nIMAGE=../other/gone.png\nID=B\n\n";
        Files.writeString(tps, text);

        ProjectIO.Loaded p = ProjectIO.load(tps, true);
        assertEquals(List.of("Image missing for A; Y not flipped", "Image missing for B; Y not flipped"), p.warnings());
        assertEquals(List.of(new Point2D(10, 90)), p.specimens().get(0).landmarks);

        // e.g. a project opened on a computer without its images: saving it must not lose where they were
        Path copy = proj.resolve("copy.tps");
        assertEquals(p.warnings(), save(copy, p, true));
        assertEquals(text, Files.readString(copy));
    }

    private static Path normalized(File f) { return f.toPath().toAbsolutePath().normalize(); }

    @Test void saveWritesImagePathsRelativeToTheTpsFolder() throws Exception {
        Path proj = dir.resolve("proj");
        png(proj.resolve("a.png"), 10, 10);
        png(proj.resolve("imgs/b.png"), 10, 10);
        // specimens as File > Open Images creates them
        Specimen a = new Specimen(), b = new Specimen();
        a.image = "a.png"; a.id = "A";
        b.image = "b.png"; b.id = "B";
        Map<Specimen, File> files = new IdentityHashMap<>();
        files.put(a, proj.resolve("a.png").toAbsolutePath().toFile());
        files.put(b, proj.resolve("imgs/b.png").toAbsolutePath().toFile());

        Map<Path, List<String>> expected = Map.of(
                proj.resolve("x.tps"), List.of("a.png", "imgs/b.png"),
                dir.resolve("x.tps"), List.of("proj/a.png", "proj/imgs/b.png"),
                proj.resolve("out/x.tps"), List.of("../a.png", "../imgs/b.png"),
                dir.resolve("tps/x.tps"), List.of("../proj/a.png", "../proj/imgs/b.png"));
        Files.createDirectories(proj.resolve("out"));
        Files.createDirectories(dir.resolve("tps"));
        for (var e : expected.entrySet()) {
            Path tps = e.getKey();
            ProjectIO.save(tps, List.of(a, b), files, false);
            List<String> written = Files.readAllLines(tps).stream()
                    .filter(l -> l.startsWith("IMAGE=")).map(l -> l.substring(6)).toList();
            assertEquals(e.getValue(), written, tps.toString());

            ProjectIO.Loaded p = ProjectIO.load(tps, false);
            assertEquals(normalized(files.get(a)), normalized(p.imageFiles().get(p.specimens().get(0))), "reopened " + tps);
            assertEquals(normalized(files.get(b)), normalized(p.imageFiles().get(p.specimens().get(1))), "reopened " + tps);
        }
        assertEquals("a.png", a.image, "saving leaves the project unchanged");
    }

    /** A project whose images are in a sibling folder keeps a clean relative path through Save As. */
    @Test void saveAsKeepsUpwardPathsRelative() throws Exception {
        png(dir.resolve("imgs/a.png"), 10, 10);
        Path tps = dir.resolve("proj/p.tps");
        Files.createDirectories(dir.resolve("proj/sub"));
        Files.writeString(tps, "LM=0\nIMAGE=../imgs/a.png\nID=A\n\n");
        ProjectIO.Loaded p = ProjectIO.load(tps, false);
        Path as = dir.resolve("proj/sub/as.tps");
        save(as, p, false);
        assertEquals("LM=0\nIMAGE=../../imgs/a.png\nID=A\n\n", Files.readString(as));
    }

    @Test void imagePathIsNormalized() {
        assertEquals("../imgs/a.png", ProjectIO.imagePath(dir.resolve("proj"), dir.resolve("proj/../imgs/./a.png").toFile()));
        assertEquals("a.png", ProjectIO.imagePath(dir.resolve("proj/sub/.."), dir.resolve("proj/a.png").toFile()));
    }

    /** No relative path leads from one Windows drive to another. */
    @Test @EnabledOnOs(OS.WINDOWS) void imageOnAnotherDriveIsAbsolute() {
        assertEquals("D:\\imgs\\a.png", ProjectIO.imagePath(Path.of("C:\\proj"), new File("D:\\imgs\\a.png")));
    }

    /** Opening a project must not decode every image (slow for big TIFFs): only each image's header is read. */
    @Test void openReadsOnlyImageHeaders() throws Exception {
        Path img = dir.resolve("big.png");
        png(img, 40, 30);
        // keep the signature and IHDR chunk, which hold the size, and drop the pixel data
        Files.write(img, Arrays.copyOf(Files.readAllBytes(img), 33));
        assertThrows(Exception.class, () -> ImageIO.read(img.toFile()), "the image can't be decoded");

        Path tps = dir.resolve("p.tps");
        Files.writeString(tps, "LM=1\n4 25\nIMAGE=big.png\n");
        ProjectIO.Loaded p = ProjectIO.load(tps, true);
        assertEquals(List.of(), p.warnings());
        assertEquals(List.of(new Point2D(4, 5)), p.specimens().get(0).landmarks);
    }
}
