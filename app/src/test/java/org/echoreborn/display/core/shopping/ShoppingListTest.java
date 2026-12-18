package org.echoreborn.display.core.shopping;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class ShoppingListTest {

    @Test public void addToggleRemoveClear() {
        ShoppingList l = new ShoppingList();
        ShoppingList.Item milk = l.add("milk", 1);
        ShoppingList.Item eggs = l.add("  eggs  ", 2);
        assertEquals("Milk", milk.text);
        assertEquals("Eggs", eggs.text);
        assertNull(l.add("   ", 3));
        assertTrue(l.toggle(milk.id));
        assertEquals(1, l.remainingCount());
        assertEquals(1, l.purchasedCount());
        assertEquals(1, l.clearPurchased());
        assertEquals(1, l.all().size());
        assertTrue(l.remove(eggs.id));
        assertTrue(l.all().isEmpty());
    }

    @Test public void duplicatesAreAccentAndCaseInsensitive() {
        ShoppingList l = new ShoppingList();
        ShoppingList.Item a = l.add("Plátanos", 1);
        l.toggle(a.id);
        ShoppingList.Item b = l.add("platanos", 2);
        assertSame(a, b);
        assertFalse("re-adding moves it back to the list", a.purchased);
        assertEquals("Plátanos", a.text);
        assertEquals(1, l.all().size());
    }

    @Test public void enyeIsNotN() {
        ShoppingList l = new ShoppingList();
        l.add("Caña", 1);
        l.add("Cana", 2);
        assertEquals(2, l.all().size());
    }

    @Test public void orderedPutsToBuyFirst() {
        ShoppingList l = new ShoppingList();
        ShoppingList.Item a = l.add("a", 1);
        l.add("b", 2);
        l.toggle(a.id);
        List<ShoppingList.Item> o = l.ordered();
        assertEquals("B", o.get(0).text);
        assertEquals("A", o.get(1).text);
    }

    @Test public void persistenceRoundTrip() {
        ShoppingList l = new ShoppingList();
        l.add("Leche", 1);
        ShoppingList.Item j = l.add("Jamón \\ serrano", 2);
        l.toggle(j.id);
        ShoppingList c = ShoppingList.decode(l.encode());
        assertEquals(2, c.all().size());
        assertEquals("Jamón \\ serrano", c.byId(j.id).text);
        assertTrue(c.byId(j.id).purchased);
        assertTrue(c.add("New", 3).id > j.id);
    }

    @Test public void corruptData() {
        assertTrue(ShoppingList.decode("nope").all().isEmpty());
        assertTrue(ShoppingList.decode(null).all().isEmpty());
    }
}
