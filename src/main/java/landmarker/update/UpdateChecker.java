package landmarker.update;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asks GitHub for the latest published release and compares it with the running version.
 * Every failure (offline, rate-limited, unexpected reply) means "no update" rather than an error.
 */
public final class UpdateChecker {
    private static final String REPO = "tomayyeung/landmarker";
    private static final URI LATEST_API = URI.create("https://api.github.com/repos/" + REPO + "/releases/latest");
    private static final String RELEASE_PAGE = "https://github.com/" + REPO + "/releases/tag/";
    private static final Pattern TAG_NAME = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"\\\\]+)\"");

    /** A release newer than the running app. */
    public record Release(String version, URI page) {}

    private UpdateChecker() {}

    /**
     * The running app's version, from the jar manifest that release builds stamp, or null for
     * development builds (run from an IDE or a local {@code -SNAPSHOT} jar), which skip the check.
     */
    public static String currentVersion() {
        String v = UpdateChecker.class.getPackage().getImplementationVersion();
        return v == null || v.endsWith("-SNAPSHOT") ? null : v;
    }

    /** Looks up the latest release in the background; completes empty unless it's newer than {@code current}. */
    public static CompletableFuture<Optional<Release>> checkAsync(String current) {
        if (current == null) return CompletableFuture.completedFuture(Optional.empty());
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        HttpRequest req = HttpRequest.newBuilder(LATEST_API)
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Landmarker/" + current)
                .GET().build();
        return client.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenApply(r -> r.statusCode() == 200 ? newerRelease(r.body(), current) : Optional.<Release>empty())
                .exceptionally(e -> Optional.empty());
    }

    /** The release described by a GitHub "latest release" reply, if it's newer than {@code current}. */
    static Optional<Release> newerRelease(String json, String current) {
        Matcher m = TAG_NAME.matcher(json);
        if (!m.find()) return Optional.empty();
        String tag = m.group(1);
        String latest = stripV(tag);
        if (!isNewer(latest, current)) return Optional.empty();
        return Optional.of(new Release(latest, URI.create(RELEASE_PAGE + tag)));
    }

    /** True if {@code candidate} is a later version than {@code current}; false if either can't be read. */
    public static boolean isNewer(String candidate, String current) {
        try {
            return compare(stripV(candidate), stripV(current)) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Compares versions like {@code 1.2}, {@code 1.2.0} and {@code 1.2.0-beta.2}, semver-style:
     * missing numbers count as 0, and a pre-release sorts before the release it leads up to.
     */
    static int compare(String a, String b) {
        String[] pa = a.split("-", 2), pb = b.split("-", 2);
        String[] na = pa[0].split("\\."), nb = pb[0].split("\\.");
        for (int i = 0; i < Math.max(na.length, nb.length); i++) {
            int c = Integer.compare(i < na.length ? Integer.parseInt(na[i]) : 0, i < nb.length ? Integer.parseInt(nb[i]) : 0);
            if (c != 0) return c;
        }
        String preA = pa.length > 1 ? pa[1] : null, preB = pb.length > 1 ? pb[1] : null;
        if (preA == null || preB == null) return preA == null ? (preB == null ? 0 : 1) : -1;
        String[] ia = preA.split("\\."), ib = preB.split("\\.");
        for (int i = 0; i < Math.min(ia.length, ib.length); i++) {
            int c = compareIdentifier(ia[i], ib[i]);
            if (c != 0) return c;
        }
        return Integer.compare(ia.length, ib.length);
    }

    /** Pre-release parts: numbers compare numerically and sort before words, which compare as text. */
    private static int compareIdentifier(String a, String b) {
        boolean numA = a.matches("\\d+"), numB = b.matches("\\d+");
        if (numA && numB) return Long.compare(Long.parseLong(a), Long.parseLong(b));
        if (numA != numB) return numA ? -1 : 1;
        return a.compareTo(b);
    }

    private static String stripV(String v) {
        return v.startsWith("v") || v.startsWith("V") ? v.substring(1) : v;
    }
}
