package org.echoreborn.display.core.shopping;

import org.echoreborn.display.core.util.Codec;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Local household shopping list. Item names are stored exactly as entered
 * (English or Spanish); duplicates are detected accent- and case-insensitively.
 * Sync with a shared backend is a later phase and will sit behind an adapter.
 */
public final class ShoppingList {

    public static final class Item {
        public final int id;
        public String text;
        public boolean purchased;
        public long addedAt;

        Item(int id, String text, long addedAt) {
            this.id = id;
            this.text = text;
            this.addedAt = addedAt;
        }
    }

    public static final int MAX_ITEMS = 200;

    private final List<Item> items = new ArrayList<>();
    private int nextId = 1;

    public List<Item> all() {
        return Collections.unmodifiableList(items);
    }

    /** To-buy items first (oldest first), then purchased items. */
    public List<Item> ordered() {
        List<Item> out = new ArrayList<>(items.size());
        for (Item i : items) if (!i.purchased) out.add(i);
        for (Item i : items) if (i.purchased) out.add(i);
        return out;
    }

    public int remainingCount() {
        int n = 0;
        for (Item i : items) if (!i.purchased) n++;
        return n;
    }

    public int purchasedCount() {
        return items.size() - remainingCount();
    }

    /**
     * Adds an item. If it already exists, it is moved back to "to buy" instead
     * of duplicated. Returns the item, or null for blank input.
     */
    public Item add(String text, long now) {
        String clean = clean(text);
        if (clean.isEmpty()) return null;
        Item existing = find(clean);
        if (existing != null) {
            existing.purchased = false;
            return existing;
        }
        if (items.size() >= MAX_ITEMS) removeOldestPurchased();
        Item item = new Item(nextId++, clean, now);
        items.add(item);
        return item;
    }

    private void removeOldestPurchased() {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).purchased) { items.remove(i); return; }
        }
    }

    public Item find(String text) {
        String key = key(text);
        for (Item i : items) if (key(i.text).equals(key)) return i;
        return null;
    }

    public Item byId(int id) {
        for (Item i : items) if (i.id == id) return i;
        return null;
    }

    public boolean toggle(int id) {
        Item i = byId(id);
        if (i == null) return false;
        i.purchased = !i.purchased;
        return true;
    }

    public boolean remove(int id) {
        for (int k = 0; k < items.size(); k++) {
            if (items.get(k).id == id) { items.remove(k); return true; }
        }
        return false;
    }

    public int clearPurchased() {
        int before = items.size();
        items.removeIf(i -> i.purchased);
        return before - items.size();
    }

    static String clean(String text) {
        String t = text == null ? "" : text.trim().replaceAll("\\s+", " ");
        if (t.length() > 48) t = t.substring(0, 48).trim();
        if (t.isEmpty()) return t;
        return t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1);
    }

    /** Case- and accent-insensitive comparison key ("Plátanos" == "platanos"). */
    static String key(String text) {
        String n = Normalizer.normalize(clean(text).toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        // Keep ñ distinct from n: strip combining marks except the tilde on n.
        StringBuilder b = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c == '\u0303' && i > 0 && n.charAt(i - 1) == 'n') { b.append(c); continue; }
            if (Character.getType(c) == Character.NON_SPACING_MARK) continue;
            b.append(c);
        }
        return b.toString();
    }

    public String encode() {
        StringBuilder b = new StringBuilder("v1\t").append(nextId);
        for (Item i : items) {
            b.append('\n').append(Codec.join(i.id, i.text, i.purchased ? 1 : 0, i.addedAt));
        }
        return b.toString();
    }

    public static ShoppingList decode(String data) {
        ShoppingList list = new ShoppingList();
        if (data == null || data.isEmpty()) return list;
        String[] lines = data.split("\n", -1);
        if (!lines[0].startsWith("v1\t")) return list;
        int maxId = 0;
        for (int k = 1; k < lines.length; k++) {
            List<String> f = Codec.fields(lines[k]);
            if (f.size() < 4) continue;
            int id = Codec.parseInt(f.get(0), -1);
            if (id < 0 || list.byId(id) != null || f.get(1).isEmpty()) continue;
            Item i = new Item(id, f.get(1), Codec.parseLong(f.get(3), 0));
            i.purchased = "1".equals(f.get(2));
            list.items.add(i);
            maxId = Math.max(maxId, id);
        }
        list.nextId = Math.max(Codec.parseInt(lines[0].substring(3), 1), maxId + 1);
        return list;
    }
}
