package org.echoreborn.display.core.recipe;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes sense of a recipe pasted from anywhere: a website, a message, notes or
 * a chat with an assistant, in English or Spanish. Looks for the headings most
 * recipes have and falls back on what the lines themselves look like. The words
 * and amounts are kept as written.
 */
public final class RecipeText {
    private RecipeText() {}

    private static final Pattern INGREDIENTS = Pattern.compile("(the |los )?(ingredients?|ingredientes?|what you.?ll need|you will need|que necesitas|necesitas)( list| list:)?( .{0,40})?");
    private static final Pattern STEPS = Pattern.compile("(the |cooking |la )?(method|methods|directions?|instructions?|steps?|preparation|how to make( it)?|procedure|preparacion|elaboracion|pasos?|instrucciones|modo de (preparacion|hacerlo)|como (se )?hace(rlo)?|procedimiento)( .{0,30})?");
    /** Headings after which nothing belongs to the recipe any more. */
    private static final Pattern AFTER = Pattern.compile("(notes?|tips?|nutrition.*|nutritional.*|storage|to store|reviews?|comments?|comentarios?|notas?|consejos?|trucos?|informacion nutricional.*|valores nutricionales.*|conservacion|related.*|you may also like.*|tambien te puede gustar.*)");
    private static final Pattern BULLET = Pattern.compile("^\\s*(?:[-–—*•·▪◦‣▢□☐✓✔]+|\\[ ?\\])\\s+");
    private static final Pattern NUMBER = Pattern.compile("^\\s*(?:(?:step|paso)\\s*\\d{1,2}\\s*[:.)–-]?|\\d{1,2}\\s*[.)](?!\\d))\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern SERVES = Pattern.compile("\\b(?:serves|servings?|yields?|makes|raciones|porciones|comensales|personas|para)\\b[^\\d\\n]{0,15}(\\d{1,3}(?:\\s*[-–]\\s*\\d{1,3})?)|(\\d{1,3}(?:\\s*[-–]\\s*\\d{1,3})?)\\s*(?:servings?|people|persons|raciones|porciones|comensales|personas)\\b", Pattern.CASE_INSENSITIVE);
    private static final String UNITS = "g|gr|grs|gramos?|grams?|kg|kilos?|ml|cl|l|litros?|lit(?:er|re)s?|oz|ounces?|lbs?|pounds?|cups?|tazas?|tbsps?|tablespoons?|tsps?|teaspoons?|cda?s?|cdtas?|cucharad(?:as?|itas?)|cucharillas?|pinch(?:es)?|pizcas?|cloves?|dientes?|cans?|tins?|latas?|slices?|lonchas?|rebanadas?|bunch(?:es)?|manojos?|handfuls?|puñados?|sticks?|sprigs?|ramas?|hojas?|vasos?|sobres?";
    private static final Pattern AMOUNT = Pattern.compile("^(?:(?:about|unos|unas|approx\\.?)\\s+)?(?:\\d|[½¼¾⅓⅔⅛]|(?:an?|one|two|three|four|half|un|una|dos|tres|cuatro|media|medio)\\b).{0,80}$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MEASURED = Pattern.compile("^(?:\\d+(?:[.,/]\\d+)?|[½¼¾⅓⅔⅛]|\\d+\\s*[½¼¾⅓⅔⅛]|\\d+\\s*[-–]\\s*\\d+)\\s*(?:" + UNITS + ")\\b.*", Pattern.CASE_INSENSITIVE);

    /** @throws IllegalArgumentException when no ingredients or no steps can be made out */
    public static Recipe read(String raw) {
        if (raw == null || raw.length() > 24_000) throw new IllegalArgumentException("Recipe is too large");
        String text = raw.replace("\r\n", "\n").replace('\r', '\n').replace("\u200b", "").replace("\ufeff", "").trim();
        if (text.startsWith("ECHO RECIPE 1")) try { return Recipe.parse(text); } catch (IllegalArgumentException loose) { text = text.substring(13).trim(); }
        String title = "", serves = "", language = "";
        List<String> ingredients = new ArrayList<>(), steps = new ArrayList<>(), before = new ArrayList<>();
        int section = 0; // 0 before, 1 ingredients, 2 steps, 3 after
        boolean numbered = false, foundIngredients = false, foundSteps = false;
        for (String row : text.split("\n")) {
            String line = clean(row);
            if (line.isEmpty()) continue;
            String heading = heading(line);
            if (heading.length() <= 60 && !MEASURED.matcher(line).matches()) {
                if (INGREDIENTS.matcher(heading).matches() && section < 2) {
                    section = 1; foundIngredients = true;
                    if (serves.isEmpty()) serves = serves(line);
                    List<String> same = after(line);
                    if (!same.isEmpty()) ingredients.addAll(same);
                    continue;
                }
                if (STEPS.matcher(heading).matches() && line.length() <= 45 && !NUMBER.matcher(line).find()) { section = 2; foundSteps = true; continue; }
                if (section >= 1 && AFTER.matcher(heading).matches() && !steps.isEmpty()) { section = 3; continue; }
            }
            if (section == 3) continue;
            Matcher field = Pattern.compile("^(title|título|titulo|language|idioma|serves|raciones|servings)\\s*:\\s*(.+)$", Pattern.CASE_INSENSITIVE).matcher(line);
            if (section == 0 && field.matches()) {
                String k = plain(field.group(1)), v = field.group(2).trim();
                if (k.startsWith("tit")) title = v; else if (k.startsWith("lang") || k.startsWith("idi")) language = plain(v); else serves = v;
                continue;
            }
            if (section == 0) { if (serves.isEmpty()) serves = serves(line); before.add(row.trim().equals(line) ? line : row.trim()); continue; }
            if (section == 1) { String item = BULLET.matcher(line).replaceFirst("").trim(); if (!item.isEmpty() && !note(item)) ingredients.add(item); continue; }
            boolean starts = NUMBER.matcher(line).find();
            String step = BULLET.matcher(NUMBER.matcher(line).replaceFirst("")).replaceFirst("").trim();
            if (starts) numbered = true;
            if (step.isEmpty()) { if (starts) steps.add(""); continue; }
            // Some sites put the number on its own line, or wrap one step over several.
            if (!steps.isEmpty() && (steps.get(steps.size() - 1).isEmpty() || numbered && !starts)) { String last = steps.remove(steps.size() - 1); steps.add((last + " " + step).trim()); }
            else steps.add(step);
        }
        if (title.isEmpty() && !before.isEmpty() && !looksLikeItem(clean(before.get(0)))) title = title(before.get(0));
        if (!foundIngredients || !foundSteps) guess(before, ingredients, steps, foundIngredients, foundSteps, title);
        steps.removeIf(String::isEmpty);
        if (ingredients.isEmpty() || steps.isEmpty()) throw new IllegalArgumentException("No ingredients or steps");
        if (!language.startsWith("es") && !language.startsWith("en")) language = spanish(String.join(" ", ingredients) + " " + String.join(" ", steps)) ? "es" : "en";
        return Recipe.of(title, language.startsWith("es") ? "es" : "en", serves, ingredients, steps);
    }

    /** Without headings, short lines with amounts are ingredients and the sentences after them are steps. */
    private static void guess(List<String> before, List<String> ingredients, List<String> steps, boolean hasIngredients, boolean hasSteps, String title) {
        List<String> lines = new ArrayList<>(hasIngredients ? ingredients : before);
        if (hasIngredients && !hasSteps) {
            // Everything ran on under "Ingredients": the steps begin where the lines turn into sentences.
            int at = -1;
            for (int i = 1; i < lines.size() && at < 0; i++) if (!looksLikeItem(lines.get(i)) && sentence(lines.get(i))) at = i;
            if (at < 0) return;
            ingredients.subList(at, ingredients.size()).clear();
            for (String s : lines.subList(at, lines.size())) steps.add(BULLET.matcher(NUMBER.matcher(s).replaceFirst("")).replaceFirst("").trim());
            return;
        }
        List<String> items = new ArrayList<>(), rest = new ArrayList<>();
        for (String row : lines) {
            String line = clean(row), bare = BULLET.matcher(line).replaceFirst("").trim();
            if (title(row).equals(title)) continue;
            boolean stepNumber = NUMBER.matcher(line).find() && !MEASURED.matcher(line).matches();
            if (!stepNumber && rest.isEmpty() && (looksLikeItem(bare) || !bare.equals(line) && !sentence(bare))) items.add(bare);
            else if (stepNumber || sentence(bare) && !items.isEmpty() || !rest.isEmpty()) rest.add(BULLET.matcher(NUMBER.matcher(line).replaceFirst("")).replaceFirst("").trim());
        }
        if (!hasIngredients) ingredients.addAll(items);
        if (!hasSteps) steps.addAll(rest);
    }

    private static boolean looksLikeItem(String s) { return MEASURED.matcher(s).matches() || AMOUNT.matcher(s).matches() && !sentence(s) && s.split(" ").length <= 12; }
    private static boolean sentence(String s) { return s.split(" ").length >= 4 && (s.matches(".*[.!…]$") || s.length() > 70); }
    private static boolean note(String s) { return s.matches("(?i)(1x|2x|3x|us customary|metric|cook mode.*|print|imprimir|prevent your screen.*)"); }
    /** Web and chat formatting removed; a leading number or bullet is kept for the caller to judge. */
    private static String clean(String s) {
        return s.replaceAll("^\\s*#{1,6}\\s+", "").replaceAll("\\*\\*|__|`", "").replace('\u00a0', ' ').replaceAll("^\\s*\\*(?=\\S)", "").replaceAll("\\s+", " ").trim();
    }
    private static String title(String row) { return clean(row).replaceAll("(?i)^(recipe|receta)( for| de)?\\s*[:–-]\\s*", "").replaceAll("[:.]$", "").trim(); }
    private static String heading(String line) { return plain(line).replaceAll("^[^\\p{L}]+", "").replaceAll("\\([^)]*\\)", "").replaceAll("[^\\p{L}' ]+", " ").replaceAll("\\s+", " ").trim(); }
    /** "Ingredients: 2 eggs, flour, milk" on a single line. */
    private static List<String> after(String line) {
        List<String> out = new ArrayList<>();
        int colon = line.indexOf(':');
        if (colon < 0 || line.substring(colon + 1).trim().isEmpty()) return out;
        String rest = line.substring(colon + 1).trim();
        if (rest.contains(",") || AMOUNT.matcher(rest).matches()) for (String s : rest.split("\\s*[,;]\\s+")) if (!s.trim().isEmpty()) out.add(s.trim().replaceAll("\\.$", ""));
        return out;
    }
    private static String serves(String line) { Matcher m = SERVES.matcher(line); return m.find() ? (m.group(1) != null ? m.group(1) : m.group(2)).replaceAll("\\s+", "") : ""; }
    static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT); }
    static boolean spanish(String s) {
        int es = 0, en = 0;
        for (String w : plain(s).split("[^\\p{L}]+")) {
            if (" el la los las un una de del con en y hasta que se durante al por sal aceite minutos fuego anade ajo huevos ".contains(" " + w + " ")) es++;
            if (" the and of with in until to for a an into over oil salt minutes heat add garlic eggs then ".contains(" " + w + " ")) en++;
        }
        return es > en;
    }
}
