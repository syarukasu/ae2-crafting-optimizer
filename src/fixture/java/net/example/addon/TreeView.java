package net.example.addon;

/** What an add-on hangs on AE2's plan summaries where AE2 makes them, as AE2 Crafting Tree does. */
public interface TreeView {
    /** The crafts it was given with the summary; it writes them into AE2's packet, and fails without them. */
    long addon$crafts();
}
