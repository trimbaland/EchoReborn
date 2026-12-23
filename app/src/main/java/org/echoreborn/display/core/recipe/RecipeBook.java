package org.echoreborn.display.core.recipe;

import org.echoreborn.display.core.util.Codec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Recipes that have been on the display, the latest first, so that a favourite never needs sending twice. */
public final class RecipeBook {
    public static final int MAX = 24;
    private final List<Recipe> recipes = new ArrayList<>();

    public List<Recipe> all() { return Collections.unmodifiableList(recipes); }
    /** Moves it to the front; one with the same title is replaced. */
    public void add(Recipe r) {
        recipes.removeIf(x -> same(x, r)); recipes.add(0, r);
        while (recipes.size() > MAX) recipes.remove(recipes.size() - 1);
    }
    public boolean remove(Recipe r) { return recipes.removeIf(x -> same(x, r)); }
    private static boolean same(Recipe a, Recipe b) { return RecipeText.plain(a.title).equals(RecipeText.plain(b.title)); }
    /** By spoken name: every word asked for must be in the title. */
    public Recipe find(String name) {
        String[] words = RecipeText.plain(name).replaceAll("[^\\p{L}\\d]+", " ").trim().split(" ");
        if (words[0].isEmpty()) return null;
        for (Recipe r : recipes) {
            String title = " " + RecipeText.plain(r.title).replaceAll("[^\\p{L}\\d]+", " ") + " ";
            boolean all = true;
            for (String w : words) if (!title.contains(" " + w)) all = false;
            if (all) return r;
        }
        return null;
    }
    public String encode() {
        StringBuilder b = new StringBuilder("v1");
        for (Recipe r : recipes) b.append('\n').append(Codec.escape(r.source));
        return b.toString();
    }
    public static RecipeBook decode(String saved) {
        RecipeBook book = new RecipeBook();
        String[] lines = saved == null ? new String[0] : saved.split("\n");
        for (int i = 1; i < lines.length && lines[0].equals("v1") && book.recipes.size() < MAX; i++)
            try { book.recipes.add(Recipe.parse(Codec.fields(lines[i]).get(0))); } catch (RuntimeException damaged) { /* the others are still good */ }
        return book;
    }
}
