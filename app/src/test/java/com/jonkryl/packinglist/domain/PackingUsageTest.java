package com.jonkryl.packinglist.domain;

import static com.jonkryl.packinglist.domain.PackingModels.Template;
import static com.jonkryl.packinglist.domain.PackingRepository.UsageEvent;
import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class PackingUsageTest {
    @Test public void successfulActionsEmitOnlyAfterPersistenceAndMarkOnlyOnce() {
        TestStore storage = new TestStore();
        List<UsageEvent> events = new ArrayList<>();
        PackingRepository.Usage usage = (event, template) -> {
            assertEquals(Template.WEEKEND, template);
            PackingModels.Trip saved = storage.state.trips.get(0);
            assertEquals(Template.WEEKEND, saved.sourceTemplate);
            if (event == UsageEvent.ITEM_ADDED) {
                assertTrue(saved.items.stream().anyMatch(item -> item.name.equals("Spare keys")));
            }
            if (event == UsageEvent.FIRST_ITEM_PACKED) assertTrue(saved.everPacked);
            events.add(event);
        };
        PackingRepository repository = new PackingRepository(storage, usage);
        long tripId = repository.createTrip("Weekend away", "", "", Template.WEEKEND, true);
        long itemId = repository.addItem(tripId, "Spare keys", 1, null, null);
        PackingRepository.UndoToken undo = repository.setPacked(tripId, itemId, true);
        assertTrue(repository.undo(undo));

        PackingRepository reopened = new PackingRepository(storage, usage);
        assertTrue(reopened.getTrip(tripId).everPacked);
        reopened.setPacked(tripId, itemId, true);
        reopened.setPacked(tripId, itemId, true);
        assertEquals(List.of(UsageEvent.TRIP_CREATED, UsageEvent.ITEM_ADDED, UsageEvent.FIRST_ITEM_PACKED), events);
    }

    @Test public void aFailedSaveDoesNotReportOrConsumeTheFirstMark() {
        TestStore storage = new TestStore();
        List<UsageEvent> events = new ArrayList<>();
        PackingRepository repository = new PackingRepository(storage, (event, template) -> events.add(event));
        long tripId = repository.createTrip("Trip", "", "", Template.EMPTY, true);
        long itemId = repository.addItem(tripId, "Shoes", 1, null, null);
        storage.rejectWrites = true;
        assertThrows(IllegalStateException.class, () -> repository.setPacked(tripId, itemId, true));
        assertFalse(repository.getTrip(tripId).everPacked);
        assertFalse(repository.getTrip(tripId).items.get(0).packed);
        assertEquals(2, events.size());

        storage.rejectWrites = false;
        repository.setPacked(tripId, itemId, true);
        assertEquals(UsageEvent.FIRST_ITEM_PACKED, events.get(2));
    }

    private static final class TestStore implements PackingRepository.Persistence {
        PackingModels.State state = PackingModels.State.empty();
        boolean rejectWrites;

        @Override public PackingModels.State read() { return state; }
        @Override public void write(PackingModels.State state) {
            if (rejectWrites) throw new IllegalStateException("Storage is unavailable");
            this.state = state;
        }
    }
}
