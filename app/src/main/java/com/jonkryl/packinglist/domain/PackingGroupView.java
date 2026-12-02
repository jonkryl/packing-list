package com.jonkryl.packinglist.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.jonkryl.packinglist.domain.PackingModels.*;

/** Counts all positions in a group while retaining the current filter and order for its rows. */
public final class PackingGroupView {
    public record Summary(ItemGroup group, int packed, int total) {
        public int remaining() { return total - packed; }
        public boolean complete() { return total > 0 && packed == total; }
    }

    public static List<Summary> summarize(Trip trip, boolean remainingOnly, Grouping grouping,
                                         boolean english, String query) {
        Map<Long, Integer> total = new HashMap<>();
        Map<Long, Integer> packed = new HashMap<>();
        for (Item item : trip.items) {
            Long owner = switch (grouping) {
                case BAG -> item.bagId;
                case PERSON -> item.personId;
                case NONE -> null;
            };
            total.merge(owner, 1, Integer::sum);
            if (item.packed) packed.merge(owner, 1, Integer::sum);
        }

        Map<Long, ItemGroup> displayed = new LinkedHashMap<>();
        if (!remainingOnly && (query == null || query.trim().isEmpty())) {
            if (grouping == Grouping.BAG) {
                for (Bag bag : trip.bags) displayed.put(bag.id, new ItemGroup(bag.name, bag.id, Collections.emptyList()));
            } else if (grouping == Grouping.PERSON) {
                for (Person person : trip.people) {
                    displayed.put(person.id, new ItemGroup(person.name, person.id, Collections.emptyList()));
                }
            }
        }
        for (ItemGroup group : PackingLogic.groups(trip, remainingOnly, grouping, english, query)) {
            displayed.put(group.ownerId, group);
        }

        List<Summary> result = new ArrayList<>();
        for (ItemGroup group : displayed.values()) {
            result.add(new Summary(group, packed.getOrDefault(group.ownerId, 0), total.getOrDefault(group.ownerId, 0)));
        }
        return result;
    }

    private PackingGroupView() {}
}
