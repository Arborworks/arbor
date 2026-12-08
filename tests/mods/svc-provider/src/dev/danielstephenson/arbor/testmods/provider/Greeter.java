package dev.danielstephenson.arbor.testmods.provider;

/** The service type: defined in the provider's jar, used by the consumer's. */
public interface Greeter {
    String greet(String who);
}
