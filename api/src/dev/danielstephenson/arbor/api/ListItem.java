package dev.danielstephenson.arbor.api;

/**
 * One row of {@link Ui#list}: an id (unique in the list, matching {@link UiLimits#ID_PATTERN}) and the text shown.
 *
 * @since 0.7.0
 */
public record ListItem(String id, String text) {
    public ListItem {
        if (id == null || text == null) {
            throw new IllegalArgumentException("list item id and text are required");
        }
    }
}
