package landmarker.io;

import landmarker.model.Specimen;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToIntFunction;

/**
 * Opening and saving a project: a TPS file plus the image file each specimen belongs to.
 * <p>
 * In memory, coordinates are image pixels (origin top-left). With {@code flipY}, they are converted to and
 * from the TPS convention (origin bottom-left) using each image's height; a specimen whose image can't be
 * read is left unflipped, with a warning.
 */
public final class ProjectIO {
    private ProjectIO() {}

    /** An opened project. {@code imageFiles} maps each specimen with an {@code IMAGE=} line to its absolute image file. */
    public record Loaded(List<Specimen> specimens, Map<Specimen, File> imageFiles, List<String> warnings) {}

    /** Open a TPS file. Image heights are read from file headers only, so no image is decoded. */
    public static Loaded load(Path tps, boolean flipY) throws IOException {
        TpsReader r = new TpsReader();
        List<Specimen> list = r.read(tps);
        List<String> warnings = new ArrayList<>(new LinkedHashSet<>(r.warnings));
        Map<Specimen, File> imageFiles = new IdentityHashMap<>();
        File dir = tps.toAbsolutePath().getParent().toFile();
        for (Specimen s : list) {
            if (s.image != null) imageFiles.put(s, resolveImage(s.image, dir));
            if (flipY) {
                int h = ImageInfo.height(imageFiles.get(s));
                if (h >= 0) TpsReader.flipY(s, h);
                else warnings.add("Image missing for " + s + "; Y not flipped");
            }
        }
        return new Loaded(list, imageFiles, warnings);
    }

    /**
     * The file an {@code IMAGE=} path refers to: absolute, or relative to the TPS file's folder. If that file
     * doesn't exist, a file with the same name in the TPS file's folder is used instead (for a project whose
     * images were moved next to it). If neither exists, the original path is kept, so saving doesn't change it.
     */
    static File resolveImage(String image, File dir) {
        File f = new File(image);
        if (!f.isAbsolute()) f = new File(dir, image);
        if (f.isFile()) return f;
        File byName = new File(dir, new File(image).getName());
        return byName.isFile() ? byName : f;
    }

    /** Save, reading image heights from file headers. @return warnings for the user */
    public static List<String> save(Path tps, List<Specimen> specimens, Map<Specimen, File> imageFiles, boolean flipY)
            throws IOException {
        return save(tps, specimens, imageFiles, flipY, s -> ImageInfo.height(imageFiles.get(s)));
    }

    /**
     * Write the specimens to a TPS file, leaving the specimens themselves unchanged. {@code IMAGE=} paths are
     * written as {@link #imagePath} gives them.
     * @param imageHeight height in pixels of a specimen's image, or -1 if it can't be read
     * @return warnings for the user
     */
    public static List<String> save(Path tps, List<Specimen> specimens, Map<Specimen, File> imageFiles, boolean flipY,
                                    ToIntFunction<Specimen> imageHeight) throws IOException {
        Path dir = tps.toAbsolutePath().getParent();
        List<Specimen> out = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (Specimen src : specimens) {
            Specimen s = src.copy();
            File img = imageFiles.get(src);
            if (img != null) s.image = imagePath(dir, img);
            if (flipY) {
                int h = imageHeight.applyAsInt(src);
                if (h >= 0) TpsReader.flipY(s, h);
                else warnings.add("Image missing for " + src + "; Y not flipped");
            }
            out.add(s);
        }
        TpsWriter.write(tps, out);
        return warnings;
    }

    /**
     * The {@code IMAGE=} path for {@code img} in a TPS file saved in {@code dir}: relative to {@code dir}, going up
     * with {@code ..} if needed, so the project still opens after its folder is moved or shared. Separators are
     * {@code /}, which work on every OS. An image on a different drive than {@code dir} (another Windows drive
     * letter, or a separately mounted disk such as a USB drive) gets its absolute path instead.
     */
    static String imagePath(Path dir, File img) {
        Path d = dir.toAbsolutePath().normalize(), i = img.toPath().toAbsolutePath().normalize();
        if (!Objects.equals(d.getRoot(), i.getRoot()) || !sameFileStore(d, i)) return i.toString();
        return d.relativize(i).toString().replace(File.separatorChar, '/');
    }

    /** False only if both paths exist and are on different file systems. A missing image counts as the same one. */
    private static boolean sameFileStore(Path a, Path b) {
        try {
            return Files.getFileStore(a).equals(Files.getFileStore(b));
        } catch (IOException e) {
            return true;
        }
    }
}
