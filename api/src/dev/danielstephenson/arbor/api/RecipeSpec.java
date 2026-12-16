package dev.danielstephenson.arbor.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * A crafting-table recipe (A7), added with {@link Content#recipe}. Arbor writes it into a data pack of the mod's own
 * that the server enables on its own, so the plain game crafts it, shows it in the recipe book and syncs it to
 * vanilla clients.
 *
 * <p>{@code result} is a vanilla item id ({@code minecraft:bread}) or a virtual item's id
 * ({@link Content#item}): a virtual result is crafted as its stand-in with all of its components, the same stack
 * {@link ItemHandle#give} hands out. Ingredients are vanilla item ids or item tags ({@code #minecraft:planks}): the
 * game's ingredients match by item only, so a virtual item cannot be an ingredient (its stand-in would match).
 *
 * @param shaped      true for a shaped recipe ({@link #pattern} + {@link #key}), false for shapeless
 * @param result      the crafted item's id
 * @param count       how many are crafted, 1 to 99
 * @param pattern     shaped: 1 to 3 rows of 1 to 3 characters each, all rows the same width; a space is empty
 * @param key         shaped: what each pattern character stands for (all of them, see {@link #checked})
 * @param ingredients shapeless: 1 to 9 ingredients
 * @since 0.6.0
 */
public record RecipeSpec(boolean shaped, String result, int count, List<String> pattern, Map<Character, String> key,
                         List<String> ingredients) {
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern INGREDIENT = Pattern.compile("#?[a-z0-9_.-]+:[a-z0-9_./-]+");

    public RecipeSpec {
        if (result == null || !ID.matcher(result).matches()) {
            throw new IllegalArgumentException("recipe result must be an item id like minecraft:bread: " + result);
        }
        if (count < 1 || count > 99) {
            throw new IllegalArgumentException("recipe count must be 1 to 99: " + count);
        }
        pattern = List.copyOf(pattern == null ? List.of() : pattern);
        key = Map.copyOf(key == null ? Map.of() : key);
        ingredients = List.copyOf(ingredients == null ? List.of() : ingredients);
        for (String i : key.values()) {
            checkIngredient(i);
        }
        ingredients.forEach(RecipeSpec::checkIngredient);
        if (shaped) {
            checkPattern(pattern);
        } else if (ingredients.isEmpty() || ingredients.size() > 9) {
            throw new IllegalArgumentException("a shapeless recipe needs 1 to 9 ingredients: " + ingredients);
        }
    }

    /** A shaped recipe; add each pattern character with {@link #key(char, String)}. */
    public static RecipeSpec shaped(String result, int count, String... rows) {
        return new RecipeSpec(true, result, count, List.of(rows), Map.of(), List.of());
    }

    /** A shapeless recipe of the given ingredients (item ids or {@code #tags}). */
    public static RecipeSpec shapeless(String result, int count, String... ingredients) {
        return new RecipeSpec(false, result, count, List.of(), Map.of(), List.of(ingredients));
    }

    /** This shaped recipe with {@code symbol} standing for {@code ingredient} (an item id or a {@code #tag}). */
    public RecipeSpec key(char symbol, String ingredient) {
        if (!shaped) {
            throw new IllegalStateException("key() is for shaped recipes");
        }
        if (symbol == ' ') {
            throw new IllegalArgumentException("a space is an empty slot and cannot be a key");
        }
        Map<Character, String> k = new LinkedHashMap<>(key);
        k.put(symbol, ingredient);
        return new RecipeSpec(true, result, count, pattern, k, ingredients);
    }

    /** This spec, or IllegalArgumentException naming a pattern character that has no {@link #key}. */
    public RecipeSpec checked() {
        if (shaped) {
            for (String row : pattern) {
                for (char c : row.toCharArray()) {
                    if (c != ' ' && !key.containsKey(c)) {
                        throw new IllegalArgumentException("recipe pattern " + pattern + " has no key for '" + c + "'");
                    }
                }
            }
        }
        return this;
    }

    private static void checkIngredient(String ingredient) {
        if (ingredient == null || !INGREDIENT.matcher(ingredient).matches()) {
            throw new IllegalArgumentException("ingredient must be an item id or #tag like minecraft:emerald: " + ingredient);
        }
    }

    private static void checkPattern(List<String> pattern) {
        if (pattern.isEmpty() || pattern.size() > 3) {
            throw new IllegalArgumentException("a shaped recipe needs 1 to 3 pattern rows: " + pattern);
        }
        int width = pattern.get(0).length();
        for (String row : pattern) {
            if (row.isEmpty() || row.length() > 3 || row.length() != width) {
                throw new IllegalArgumentException("pattern rows must be 1 to 3 characters, all the same width: " + pattern);
            }
        }
        if (pattern.stream().allMatch(String::isBlank)) {
            throw new IllegalArgumentException("a shaped recipe pattern cannot be all empty: " + pattern);
        }
    }
}
