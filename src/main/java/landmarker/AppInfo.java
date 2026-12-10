package landmarker;

import java.net.URI;

/** Facts about this build of the app: its name, where it lives, and its version. */
public final class AppInfo {
    public static final String NAME = "Landmarker";
    /** GitHub "owner/name" of the repository; its README is the user guide. */
    public static final String REPO = "tomayyeung/landmarker";
    public static final URI REPO_URL = URI.create("https://github.com/" + REPO);

    private AppInfo() {}

    /**
     * The version stamped into the jar manifest ({@code 1.2.0} for a release, {@code 1.0-SNAPSHOT} for a
     * local {@code mvn package}), or null when running from compiled classes, as in an IDE.
     */
    public static String version() {
        return AppInfo.class.getPackage().getImplementationVersion();
    }

    /** True for builds that didn't come from a release tag. */
    public static boolean isDevelopmentBuild() {
        String v = version();
        return v == null || v.endsWith("-SNAPSHOT");
    }
}
