package org.echoreborn.display.core.recipe;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class RecipeTextTest {
    @Test public void aWebsiteWithHeadings() {
        Recipe r = RecipeText.read("Lemon drizzle cake\n★★★★★ 4.8 from 212 votes\nPrep: 15 mins   Cook: 45 mins\nServes 8-10\n\nIngredients\n\nFor the cake\n225g unsalted butter, softened\n225g caster sugar\n4 eggs\nfinely grated zest 1 lemon\n\nMethod\nSTEP 1\nHeat the oven to 180C/160C fan. Beat together the butter and sugar until pale and creamy.\nSTEP 2\nAdd the eggs, one at a time, mixing slowly through.\nBake for 45-50 mins until a skewer comes out clean.\n\nNutrition: per serving\nkcal 399\nfat 21g\n");
        assertEquals("Lemon drizzle cake", r.title);
        assertEquals("8-10", r.serves);
        assertEquals("en", r.language);
        assertEquals(Arrays.asList("For the cake", "225g unsalted butter, softened", "225g caster sugar", "4 eggs", "finely grated zest 1 lemon"), r.ingredients);
        assertEquals(2, r.steps.size());
        assertTrue(r.steps.get(0).startsWith("Heat the oven"));
        assertTrue(r.steps.get(1).endsWith("comes out clean."));
        assertFalse(r.source.contains("kcal"));
    }
    @Test public void spanishWithNumberedSteps() {
        Recipe r = RecipeText.read("Tortilla de patatas\nPara 4 personas\nINGREDIENTES:\n• 6 huevos\n• 1 kg de patatas\n• 1 cebolla (opcional)\n• Aceite de oliva y sal\nElaboración:\n1. Pela y corta las patatas en láminas finas.\n2. Fríelas a fuego medio durante 20 minutos.\n3. Bate los huevos, mézclalo todo y cuaja la tortilla 3 minutos por cada lado.\nConsejos\nDéjala reposar.");
        assertEquals("Tortilla de patatas", r.title);
        assertEquals("4", r.serves);
        assertEquals("es", r.language);
        assertEquals(4, r.ingredients.size());
        assertEquals("1 cebolla (opcional)", r.ingredients.get(2));
        assertEquals(3, r.steps.size());
        assertEquals("Fríelas a fuego medio durante 20 minutos.", r.steps.get(1));
    }
    @Test public void aChatReplyWithMarkdown() {
        Recipe r = RecipeText.read("# Garlic Prawns 🍤\n\n**Serves:** 2\n\n## Ingredients\n- **300 g** raw prawns\n* 4 cloves garlic, sliced\n- 1/2 tsp chilli flakes\n\n## Instructions\n1. **Warm the oil** in a pan.\n2. Add the garlic for 1 minute.\n\n   Do not let it brown.\n3. Add the prawns.\n\n## Tips\n- Serve with bread.");
        assertEquals("Garlic Prawns 🍤", r.title);
        assertEquals("2", r.serves);
        assertEquals(Arrays.asList("300 g raw prawns", "4 cloves garlic, sliced", "1/2 tsp chilli flakes"), r.ingredients);
        assertEquals(Arrays.asList("Warm the oil in a pan.", "Add the garlic for 1 minute. Do not let it brown.", "Add the prawns."), r.steps);
    }
    @Test public void noHeadingsAtAll() {
        Recipe r = RecipeText.read("Mum's pancakes\n2 eggs\n300ml milk\n100 g plain flour\na pinch of salt\nWhisk everything together until smooth.\nRest for half an hour, then fry in a little butter.");
        assertEquals("Mum's pancakes", r.title);
        assertEquals(4, r.ingredients.size());
        assertEquals(2, r.steps.size());
    }
    @Test public void ingredientsRunningIntoTheSteps() {
        Recipe r = RecipeText.read("Hummus\nIngredients: 1 can chickpeas, 2 tbsp tahini, 1 lemon, salt.\nBlend everything until it is completely smooth.\nLoosen with a little cold water and serve.");
        assertEquals(Arrays.asList("1 can chickpeas", "2 tbsp tahini", "1 lemon", "salt"), r.ingredients);
        assertEquals(2, r.steps.size());
    }
    @Test public void theOldFormatStillWorks() {
        String s = "ECHO RECIPE 1\nTitle: Lemon pasta\nLanguage: en\nServes: 3\nIngredients:\n- 250 g pasta\nSteps:\n1. Boil.";
        assertEquals(s, RecipeText.read(s).source);
        // Slightly wrong, as people paste it: still understood.
        Recipe r = RecipeText.read("ECHO RECIPE 1\nTitle: Lemon pasta\nLanguage: en\nIngredients:\n250 g pasta\nSteps:\nBoil the pasta.");
        assertEquals("Lemon pasta", r.title);
        assertEquals("250 g pasta", r.ingredients.get(0));
    }
    @Test public void whatIsNotARecipeIsRefused() {
        for (String s : new String[]{"", "hello", "https://www.bbcgoodfood.com/recipes/lemon-drizzle-cake", "Ingredients\n2 eggs", "Method\nBoil it for ten minutes.", "buy milk\ncall mum", null})
            try { RecipeText.read(s); fail("accepted " + s); } catch (IllegalArgumentException expected) { }
    }
    @Test public void longStepsAreDividedAndEverythingSurvivesSaving() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 60; i++) b.append("Stir the pot slowly number ").append(i).append(". ");
        Recipe r = Recipe.of("  Stew\n", "en", "", Collections.singletonList("1 pot"), Collections.singletonList(b.toString()));
        assertTrue(r.steps.size() > 3);
        for (String s : r.steps) assertTrue(s.length() <= 500);
        assertEquals(b.toString().trim(), String.join(" ", r.steps));
        assertEquals(r.source, Recipe.parse(r.source).source);
    }
    @Test public void savedRecipesKeepTheirOrder() {
        RecipeBook book = new RecipeBook();
        for (int i = 0; i < 30; i++) book.add(Recipe.of("Dish " + i, "en", "2", Collections.singletonList("x\ty"), Collections.singletonList("Cook \\n it")));
        assertEquals(RecipeBook.MAX, book.all().size());
        book.add(Recipe.of("dish 10", "en", "9", Collections.singletonList("x"), Collections.singletonList("Cook")));
        assertEquals(RecipeBook.MAX, book.all().size());
        RecipeBook again = RecipeBook.decode(book.encode() + "\nrubbish");
        assertEquals("9", again.all().get(0).serves);
        assertEquals(RecipeBook.MAX, again.all().size());
        assertEquals("dish 10", again.find("Dish 10").title);
        assertNull(again.find("soup"));
        assertNull(again.find(" ?"));
        assertEquals(0, RecipeBook.decode("nonsense").all().size());
    }
    private static void times(String step, Integer... want) { assertEquals(step, Arrays.asList(want), StepTimes.find(step)); }
    @Test public void timesInSteps() {
        times("Bake for 45-50 mins until golden.", 2700);
        times("Simmer for 1 hour and 15 minutes, then rest 10 minutes.", 4500, 600);
        times("Cook for 1½ hours.", 5400);
        times("Rest for half an hour.", 1800);
        times("Fríelas a fuego medio durante 20 minutos.", 1200);
        times("Déjalo una hora y media en la nevera.", 5400);
        times("Hornea de 10 a 12 min y deja reposar media hora", 600, 1800);
        times("Fry for 90 seconds, or a minute more", 90, 60);
        times("Heat to 180C/160C fan. Add 2 eggs and 300 ml milk.", new Integer[0]);
        times("Add a splash of milk and a handful of mint", new Integer[0]);
        times("Whisk for 10 seconds", new Integer[0]);
        times("Microwave 2m, stir, 2m", 120);
        times("Cut into 2 cm pieces; use 500 g of mince", new Integer[0]);
        times("Marinate for 24 hours", new Integer[0]);
        assertEquals("1 h 15 min", StepTimes.label(4500));
        assertEquals("1:30 min", StepTimes.label(90));
        assertEquals("20 min", StepTimes.label(1200));
        assertEquals("45 s", StepTimes.label(45));
    }
}
