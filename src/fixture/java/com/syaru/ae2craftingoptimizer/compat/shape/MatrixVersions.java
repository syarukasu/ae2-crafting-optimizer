package com.syaru.ae2craftingoptimizer.compat.shape;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Which matrix an ExtendedAE release has, by its version: what the structural checks are held against, no gate of ACO's. */
public final class MatrixVersions {
    private static final Pattern VERSION =
            Pattern.compile("^(?:1\\.20(?:\\.1)?-)?[vV]?(\\d{1,6})\\.(\\d{1,6})\\.(\\d{1,6})(?:[-+.].*)?$");

    private MatrixVersions() {
    }

    /** Whether the release caches its recipes (from 1.4.17); an unreadable version does not. */
    public static boolean cached(String version) {
        Matcher parts = VERSION.matcher(version);
        if (!parts.matches()) {
            return false;
        }
        int major = Integer.parseInt(parts.group(1));
        int minor = Integer.parseInt(parts.group(2));
        int patch = Integer.parseInt(parts.group(3));
        return major > 1 || major == 1 && (minor > 4 || minor == 4 && patch >= 17);
    }
}
