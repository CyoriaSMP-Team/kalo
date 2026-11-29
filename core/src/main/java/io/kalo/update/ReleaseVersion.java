package io.kalo.update;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A Kalo version such as {@code 0.2.5} or {@code 0.2.5-prealpha.2}, ordered the way semantic
 * versioning orders them: a release is newer than any pre-release of the same number, and
 * pre-release identifiers compare numerically where both are numbers ({@code prealpha.10} is newer
 * than {@code prealpha.2}). Build metadata ({@code +...}) is ignored.
 */
public record ReleaseVersion(int major, int minor, int patch, @NotNull List<String> preRelease)
        implements Comparable<ReleaseVersion> {

    private static final Pattern FORMAT =
            Pattern.compile("^v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-([0-9A-Za-z.-]+))?(?:\\+.*)?$");

    /** @return the parsed version, or {@code null} if the text is not a version tag */
    public static @Nullable ReleaseVersion parse(@Nullable String text) {
        if (text == null) {
            return null;
        }
        Matcher matcher = FORMAT.matcher(text.trim());
        if (!matcher.matches()) {
            return null;
        }
        try {
            List<String> pre = new ArrayList<>();
            if (matcher.group(4) != null) {
                for (String part : matcher.group(4).split("\\.")) {
                    if (part.isEmpty()) {
                        return null;
                    }
                    pre.add(part);
                }
            }
            return new ReleaseVersion(Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)), List.copyOf(pre));
        } catch (NumberFormatException overflow) {
            return null;
        }
    }

    public boolean isPreRelease() {
        return !preRelease.isEmpty();
    }

    @Override
    public int compareTo(@NotNull ReleaseVersion other) {
        int result = Integer.compare(major, other.major);
        if (result == 0) result = Integer.compare(minor, other.minor);
        if (result == 0) result = Integer.compare(patch, other.patch);
        if (result != 0) {
            return result;
        }
        if (preRelease.isEmpty() || other.preRelease.isEmpty()) {
            // No pre-release identifier outranks having one.
            return Boolean.compare(preRelease.isEmpty(), other.preRelease.isEmpty());
        }
        int shared = Math.min(preRelease.size(), other.preRelease.size());
        for (int i = 0; i < shared; i++) {
            result = compareIdentifier(preRelease.get(i), other.preRelease.get(i));
            if (result != 0) {
                return result;
            }
        }
        return Integer.compare(preRelease.size(), other.preRelease.size());
    }

    private static int compareIdentifier(String left, String right) {
        boolean leftNumeric = left.chars().allMatch(Character::isDigit);
        boolean rightNumeric = right.chars().allMatch(Character::isDigit);
        if (leftNumeric && rightNumeric) {
            // Compare by length first so very long digit runs cannot overflow.
            String a = left.replaceFirst("^0+(?=.)", "");
            String b = right.replaceFirst("^0+(?=.)", "");
            int byLength = Integer.compare(a.length(), b.length());
            return byLength != 0 ? byLength : a.compareTo(b);
        }
        if (leftNumeric != rightNumeric) {
            // A numeric identifier ranks below an alphanumeric one.
            return leftNumeric ? -1 : 1;
        }
        return left.compareTo(right);
    }

    @Override
    public @NotNull String toString() {
        String base = major + "." + minor + "." + patch;
        return preRelease.isEmpty() ? base : base + "-" + String.join(".", preRelease);
    }
}
