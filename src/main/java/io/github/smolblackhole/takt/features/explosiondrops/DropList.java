package io.github.smolblackhole.takt.features.explosiondrops;

import java.util.ArrayList;
import java.util.Iterator;

public final class DropList extends ArrayList<DropList.Entry> {
    public interface Entry {
        boolean takt$isFull();
    }

    private int firstAvailable;

    public Iterator<Entry> candidates() {
        // Collectors only grow during this explosion. The final spawn pass still starts at zero
        while (firstAvailable < size() && get(firstAvailable).takt$isFull()) {
            firstAvailable++;
        }
        return listIterator(firstAvailable);
    }
}
