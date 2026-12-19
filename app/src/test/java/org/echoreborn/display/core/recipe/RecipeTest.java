package org.echoreborn.display.core.recipe;
import org.junit.Test;
import static org.junit.Assert.*;
public class RecipeTest {
    public static final String SAMPLE="ECHO RECIPE 1\nTitle: Tortilla\nLanguage: es\nServes: 2\nIngredients:\n- 3 huevos\n- 2 patatas\nSteps:\n1. Pela las patatas.\n2. Bate los huevos.";
    @Test public void parseAndNavigate(){
        Recipe r=Recipe.parse(SAMPLE);assertEquals("es",r.language);assertEquals(2,r.ingredients.size());
        CookSession s=new CookSession();s.load(r,0);assertEquals("Pela las patatas.",s.current());assertFalse(s.previous());
        assertTrue(s.next());assertEquals("Bate los huevos.",s.current());assertFalse(s.next());
        s.load(r,99);assertEquals(1,s.index());s.restart();assertEquals(0,s.index());
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsMissingStep(){Recipe.parse(SAMPLE.replace("2. Bate","3. Bate"));}
    @Test(expected=IllegalArgumentException.class) public void rejectsInvalidLanguage(){Recipe.parse(SAMPLE.replace("Language: es","Language: xx"));}
}
