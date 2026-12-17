package dev.danielstephenson.arbor.api;

/**
 * Two animals have bred and the baby exists, just before it is added to the world. Observe only: the
 * {@code child} is a live handle, so a mod can name it or tag it here. See {@link EntityBreedEvent} to refuse the breeding.
 *
 * @param parent the animal that did the breeding
 * @param partner the other parent
 * @param child the baby (not yet in the world, so {@code alive()} may be false until it is added)
 * @since 0.9.0
 */
public record EntityBreed(EntityHandle parent, EntityHandle partner, EntityHandle child) {}
