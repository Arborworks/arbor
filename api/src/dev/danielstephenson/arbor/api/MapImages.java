package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * Pictures on the game's own filled maps, for vanilla clients. A picture is 128 x 128 pixels. Each one lives in a real,
 * locked map of the world: the game saves it in {@code data/minecraft/maps/<id>.dat} like any other map, so the picture stays in
 * the world, and the map stays a normal map, when the mod is removed. Players hold it, hang it in item frames and
 * copy it at a cartography table exactly as with any map; every copy shares the id, so one id shows one picture
 * however many copies exist, and {@link MapImage#setPixels} changes all of them at once (the game sends the changed
 * part to every player who holds or sees the map).
 *
 * <p>Arbor never reuses an id and never writes into a map it did not make: {@link #create} always takes a fresh id
 * from the game's own counter, and {@link #get} answers only for maps this mod made as picture maps (a mark in the map's
 * own data that no ordinary map carries). The mod keeps the ids it was given; ids are not listed. Pixels are
 * mapped to the game's 61-colour map palette (see {@link MapImage#setPixels}), so a photograph is only approximated.
 *
 * <p>Limits: at most {@link #MAX_NEW_PER_RUN} new picture maps per mod per server run (an id is permanent: a map file of
 * about 16 kB stays in the world), 128 x 128 pixels exactly, names of at most {@link MapImage#MAX_NAME} characters and at
 * most {@link MapImage#MAX_LORE_LINES} lore lines of {@link MapImage#MAX_LORE} characters. Call every method on the
 * server thread: from another thread it throws IllegalStateException.
 *
 * @since 0.9.0
 */
public interface MapImages {
    /** Width and height of a picture, in pixels. */
    int SIZE = 128;

    /** The most new pictures one mod may allocate in one server run; {@link #create} throws IllegalStateException beyond it. */
    int MAX_NEW_PER_RUN = 256;

    /**
     * Allocates a new map id and draws the picture on it. {@code argb} holds exactly {@code SIZE * SIZE} pixels, row by
     * row from the top left, as {@code 0xAARRGGBB}; a pixel with alpha below 128 stays transparent (the map shows the
     * item's background there). Throws IllegalArgumentException for a null array or a wrong length; IllegalStateException
     * before the server has started, off the server thread, or past {@link #MAX_NEW_PER_RUN}.
     */
    MapImage create(int[] argb);

    /**
     * The picture map with this id, if it exists and this mod made it as a picture map. Empty for an id of an ordinary
     * map (a player's map is never returned), for an id another mod made, and for an unknown id.
     */
    Optional<MapImage> get(int mapId);
}
