package com.jonkryl.packinglist;

import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.jonkryl.packinglist.domain.PackingModels.Template;
import com.jonkryl.packinglist.domain.PackingRepository;
import com.jonkryl.packinglist.domain.SQLitePersistence;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PackingUsageJourneyTest {
    @Test public void qualityAssuranceEventsFollowDatabaseWritesAndTheFirstMarkSurvivesReopening() {
        Context context = ApplicationProvider.getApplicationContext();
        String database = "packing_usage_qa.db";
        context.deleteDatabase(database);
        try {
            long tripId;
            long itemId;
            try (SQLitePersistence databaseHandle = new SQLitePersistence(context, database)) {
                PackingRepository trips = new PackingRepository(databaseHandle, PackingUsage::record);
                tripId = trips.createTrip("Test trip", "", "", Template.WEEKEND, true);
                itemId = trips.addItem(tripId, "Test item", 1, null, null);
                assertTrue(trips.undo(trips.setPacked(tripId, itemId, true)));
                assertTrue(trips.getTrip(tripId).everPacked);
            }
            try (SQLitePersistence databaseHandle = new SQLitePersistence(context, database)) {
                PackingRepository trips = new PackingRepository(databaseHandle, PackingUsage::record);
                assertEquals(Template.WEEKEND, trips.getTrip(tripId).sourceTemplate);
                assertTrue(trips.getTrip(tripId).everPacked);
                trips.setPacked(tripId, itemId, true);
                assertTrue(trips.getTrip(tripId).items.stream().anyMatch(item -> item.id == itemId && item.packed));
            }
        } finally {
            context.deleteDatabase(database);
        }
    }
}
