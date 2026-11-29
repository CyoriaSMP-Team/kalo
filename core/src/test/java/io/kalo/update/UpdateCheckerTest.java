package io.kalo.update;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateCheckerTest {

    private static ReleaseVersion v(String text) {
        ReleaseVersion version = ReleaseVersion.parse(text);
        assertNotNull(version, text);
        return version;
    }

    @Test
    void versionsOrderLikeSemver() {
        assertTrue(v("0.2.10").compareTo(v("0.2.9")) > 0);
        assertTrue(v("0.2.5").compareTo(v("0.2.5-prealpha.2")) > 0, "a release outranks its pre-release");
        assertTrue(v("0.2.5-prealpha.2").compareTo(v("0.2.5-prealpha.1")) > 0);
        assertTrue(v("0.2.5-prealpha.10").compareTo(v("0.2.5-prealpha.2")) > 0, "numeric, not text, order");
        assertTrue(v("0.3.0-prealpha.1").compareTo(v("0.2.9")) > 0);
        assertEquals(0, v("v0.2.4").compareTo(v("0.2.4")));
    }

    @Test
    void nonVersionTagsAreRejected() {
        assertNull(ReleaseVersion.parse("nightly"));
        assertNull(ReleaseVersion.parse("0.2"));
        assertNull(ReleaseVersion.parse(null));
        assertNull(ReleaseVersion.parse("99999999999.0.0"));
    }

    private static final String RELEASES = """
            [
              {"tag_name":"v0.2.6-prealpha.1","prerelease":true,"draft":false,"html_url":"https://x/pre1"},
              {"tag_name":"v0.2.5","prerelease":false,"draft":false,"html_url":"https://x/stable"},
              {"tag_name":"v0.3.0","prerelease":false,"draft":true,"html_url":"https://x/draft"},
              {"tag_name":"nightly","prerelease":false,"draft":false,"html_url":"https://x/nightly"},
              {"tag_name":"v0.2.4","prerelease":false,"draft":false,"html_url":"https://x/old"}
            ]
            """;

    @Test
    void stableChannelIgnoresPreReleasesAndDrafts() {
        Optional<UpdateChecker.Release> found = UpdateChecker.newest(RELEASES, v("0.2.4"), false);
        assertTrue(found.isPresent());
        assertEquals("v0.2.5", found.get().tag());
        assertEquals("https://x/stable", found.get().url());
    }

    @Test
    void preReleaseChannelSeesNewerPreRelease() {
        assertEquals("v0.2.6-prealpha.1", UpdateChecker.newest(RELEASES, v("0.2.4"), true).orElseThrow().tag());
    }

    @Test
    void nothingIsReportedWhenAlreadyCurrent() {
        assertTrue(UpdateChecker.newest(RELEASES, v("0.2.5"), false).isEmpty());
        assertTrue(UpdateChecker.newest(RELEASES, v("0.2.6-prealpha.1"), true).isEmpty());
    }

    @Test
    void aPreReleaseBuildIsOfferedItsOwnStableRelease() {
        assertEquals("v0.2.5", UpdateChecker.newest(RELEASES, v("0.2.5-prealpha.2"), false).orElseThrow().tag());
    }

    @Test
    void garbageFromTheServerIsAnErrorNotAnUpdate() {
        assertThrows(IllegalArgumentException.class, () -> UpdateChecker.newest("{\"message\":\"rate limited\"}", v("0.2.4"), false));
    }
}
