package landmarker.io;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.File;
import java.io.IOException;
import java.util.Iterator;

/** Image facts that can be read from a file's header without decoding its pixels. */
public final class ImageInfo {
    private ImageInfo() {}

    /** Height in pixels of the first image in {@code f}, or -1 if the file is missing or can't be read. */
    public static int height(File f) {
        if (f == null || !f.isFile()) return -1;
        try (ImageInputStream in = ImageIO.createImageInputStream(f)) {
            if (in == null) return -1;
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) return -1;
            ImageReader r = readers.next();
            try {
                r.setInput(in, true, true);
                return r.getHeight(0);
            } finally {
                r.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }
}
