package landmarker.update;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;

class UpdateCheckerTest {
    @Test
    void comparesReleaseNumbers() {
        assertTrue(UpdateChecker.isNewer("1.2.0", "1.1.0"));
        assertTrue(UpdateChecker.isNewer("v1.10.0", "1.9.3"));
        assertTrue(UpdateChecker.isNewer("2.0", "1.99.99"));
        assertFalse(UpdateChecker.isNewer("1.1.0", "1.1.0"));
        assertFalse(UpdateChecker.isNewer("1.1", "1.1.0"));
        assertFalse(UpdateChecker.isNewer("1.0.0", "1.1.0"));
    }

    @Test
    void preReleasesSortBeforeTheirRelease() {
        assertTrue(UpdateChecker.isNewer("1.2.0", "1.2.0-beta"));
        assertFalse(UpdateChecker.isNewer("1.2.0-beta", "1.2.0"));
        assertTrue(UpdateChecker.isNewer("1.2.0-beta", "1.1.0"));
        assertTrue(UpdateChecker.isNewer("1.2.0-beta.2", "1.2.0-beta.1"));
        assertTrue(UpdateChecker.isNewer("1.2.0-beta.10", "1.2.0-beta.9"));
        assertTrue(UpdateChecker.isNewer("1.2.0-rc", "1.2.0-beta"));
        assertTrue(UpdateChecker.isNewer("1.2.0-beta.1", "1.2.0-beta"));
    }

    @Test
    void unreadableVersionsNeverCountAsNewer() {
        assertFalse(UpdateChecker.isNewer("nightly", "1.0.0"));
        assertFalse(UpdateChecker.isNewer("2.0.0", "dev"));
        assertFalse(UpdateChecker.isNewer("", "1.0.0"));
    }

    @Test
    void readsTagFromGitHubReply() {
        String json = """
                {"url":"https://api.github.com/repos/tomayyeung/landmarker/releases/1",
                 "html_url":"https://github.com/tomayyeung/landmarker/releases/tag/v1.2.0",
                 "tag_name": "v1.2.0", "name":"Landmarker v1.2.0", "prerelease":false,
                 "author":{"html_url":"https://github.com/someone"}}
                """;
        UpdateChecker.Release r = UpdateChecker.newerRelease(json, "1.1.0").orElseThrow();
        assertEquals("1.2.0", r.version());
        assertEquals(URI.create("https://github.com/tomayyeung/landmarker/releases/tag/v1.2.0"), r.page());

        assertTrue(UpdateChecker.newerRelease(json, "1.2.0").isEmpty());
        assertTrue(UpdateChecker.newerRelease("{\"message\":\"Not Found\"}", "1.1.0").isEmpty());
    }

    @Test
    void developmentBuildsSkipTheCheck() {
        // Tests run from compiled classes, not a stamped jar, so there's no version to compare.
        assertNull(UpdateChecker.currentVersion());
        assertTrue(UpdateChecker.checkAsync(null).join().isEmpty());
    }
}
