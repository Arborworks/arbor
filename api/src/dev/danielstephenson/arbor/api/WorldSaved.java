package dev.danielstephenson.arbor.api;

/**
 * A full world save finished (autosave, {@code /save-all} and the save while the server stops).
 * {@code shutdown} is true for the save that belongs to the server stopping.
 *
 * @since 0.3.0
 */
public record WorldSaved(boolean shutdown) {}
