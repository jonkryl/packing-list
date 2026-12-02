package com.jonkryl.packinglist.domain;

import java.util.List;
import org.junit.Test;

import static com.jonkryl.packinglist.domain.PackingModels.*;
import static org.junit.Assert.*;

public final class PackingGroupViewTest {
    @Test public void groupCountsUseItemsNotNamesAndSurviveFilters() {
        PackingRepository repository = repository();
        long tripId = repository.createTrip("Weekend", "", "", Template.EMPTY, true);
        long first = repository.addPerson(tripId, "A");
        long second = repository.addPerson(tripId, "B");
        long caseId = repository.addBag(tripId, "Case");
        long emptyId = repository.addBag(tripId, "Empty bag");
        long packed = repository.addItem(tripId, "Bottle", 1, first, caseId);
        long remaining = repository.addItem(tripId, "Bottle", 7, second, caseId);
        repository.setPacked(tripId, packed, true);

        List<PackingGroupView.Summary> full = summaries(repository, tripId, false, "");
        assertEquals(2, full.size());
        assertEquals(Long.valueOf(caseId), full.get(0).group().ownerId);
        assertEquals(2, full.get(0).total());
        assertEquals(1, full.get(0).packed());
        assertEquals(1, full.get(0).remaining());
        assertEquals(Long.valueOf(emptyId), full.get(1).group().ownerId);
        assertFalse(full.get(1).complete());
        assertTrue(full.get(1).group().items.isEmpty());

        List<PackingGroupView.Summary> filtered = summaries(repository, tripId, true, "bottle");
        assertEquals(1, filtered.size());
        assertEquals(2, filtered.get(0).total());
        assertEquals(1, filtered.get(0).remaining());
        assertEquals(remaining, filtered.get(0).group().items.get(0).id);
    }

    @Test public void undoReopensACompletedGroup() {
        PackingRepository repository = repository();
        long tripId = repository.createTrip("Weekend", "", "", Template.EMPTY, true);
        long bag = repository.addBag(tripId, "Case");
        long item = repository.addItem(tripId, "Keys", 1, null, bag);
        PackingRepository.UndoToken mark = repository.setPacked(tripId, item, true);
        assertTrue(summaries(repository, tripId, false, "").get(0).complete());
        assertTrue(summaries(repository, tripId, true, "").isEmpty());

        assertTrue(repository.undo(mark));
        PackingGroupView.Summary restored = summaries(repository, tripId, true, "").get(0);
        assertFalse(restored.complete());
        assertEquals(1, restored.remaining());
        assertEquals(item, restored.group().items.get(0).id);
    }

    private static List<PackingGroupView.Summary> summaries(PackingRepository repository, long tripId,
                                                           boolean remaining, String query) {
        return PackingGroupView.summarize(repository.getTrip(tripId), remaining, Grouping.BAG, true, query);
    }

    private static PackingRepository repository() {
        return new PackingRepository(new PackingRepository.Persistence() {
            private State value;
            @Override public State read() { return value; }
            @Override public void write(State state) { value = state; }
        });
    }
}
