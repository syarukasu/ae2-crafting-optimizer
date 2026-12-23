package net.example.addon;

import java.util.ArrayList;
import java.util.List;

/** What the add-on's hooks saw, in order. */
public final class Seen {
    public static final List<String> CALLS = new ArrayList<>();

    private Seen() {
    }
}
