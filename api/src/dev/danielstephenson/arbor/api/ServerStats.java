package dev.danielstephenson.arbor.api;

/**
 * A snapshot of how the server is doing. {@code tps} is ticks per second over the last 20 ticks
 * (at most the server's tick rate, normally 20); {@code mspt} is the average tick time in milliseconds
 * over the game's last 100 ticks. All zero before the server has started.
 */
public record ServerStats(double tps, double mspt, int playersOnline, int playersMax, long uptimeSeconds) {}
