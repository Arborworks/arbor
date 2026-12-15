package dev.danielstephenson.arbor.api;

/**
 * A player is breaking a virtual block. Return normally and Arbor removes the stand-in and the record and drops the
 * spec's item (instead of the stand-in's vanilla drop); {@link #cancel()} keeps the block and the record.
 *
 * @since 0.8.0
 */
public interface VirtualBlockBreak extends CancellableBlockEvent {
    VirtualBlock block();

    VirtualBlockRecord record();
}
