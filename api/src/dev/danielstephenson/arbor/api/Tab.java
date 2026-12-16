package dev.danielstephenson.arbor.api;

/**
 * One tab of {@link Ui#tabs}: an id (unique on the screen, like every widget id), the title on the tab button, and
 * the content shown while the tab is selected.
 *
 * @since 0.7.0
 */
public record Tab(String id, String title, Node content) {
    public Tab {
        if (id == null || title == null || content == null) {
            throw new IllegalArgumentException("tab id, title and content are required");
        }
    }
}
