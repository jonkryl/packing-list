package com.jonkryl.packinglist.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import java.util.UUID;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ImportantItemSQLiteTest {
    @Test public void migratesV1AndReopensImportanceWithoutLosingExistingItems() {
        Context context = ApplicationProvider.getApplicationContext();
        String databaseName = "packing-v1-" + UUID.randomUUID() + ".db";
        try {
            createV1Database(context, databaseName);
            try (SQLitePersistence persistence = new SQLitePersistence(context, databaseName)) {
                PackingRepository repository = new PackingRepository(persistence);
                PackingModels.Trip existing = repository.getTrip(1);
                assertEquals(2, existing.items.size());
                assertEquals("Legacy trip", existing.title);
                assertTrue(existing.everPacked);
                assertNull(existing.sourceTemplate);
                PackingModels.Item saved = existing.items.get(0);
                assertEquals(4, saved.id);
                assertEquals(7, saved.quantity);
                assertEquals(Long.valueOf(2L), saved.personId);
                assertEquals(Long.valueOf(3L), saved.bagId);
                assertTrue(saved.packed);
                assertFalse(saved.important);
                assertFalse(existing.items.get(1).important);
                repository.updateItem(1, 5, "Bottle", 1, null, 3L, true);
                assertEquals(6, repository.addItem(1, "Map", 1, null, null));
            }
            try (SQLitePersistence persistence = new SQLitePersistence(context, databaseName)) {
                PackingModels.Trip restored = new PackingRepository(persistence).getTrip(1);
                assertEquals(3, restored.items.size());
                assertTrue(restored.everPacked);
                assertTrue(restored.items.get(0).packed);
                assertFalse(restored.items.get(0).important);
                assertFalse(restored.items.get(1).packed);
                assertTrue(restored.items.get(1).important);
                assertFalse(restored.items.get(2).important);
            }
        } finally {
            context.deleteDatabase(databaseName);
        }
    }

    private void createV1Database(Context context, String databaseName) {
        try (SQLiteDatabase db = context.openOrCreateDatabase(databaseName, Context.MODE_PRIVATE, null)) {
            db.execSQL("CREATE TABLE metadata (key TEXT PRIMARY KEY, value INTEGER NOT NULL)");
            db.execSQL("INSERT INTO metadata(key,value) VALUES ('next_id',6)");
            db.execSQL("CREATE TABLE trips (id INTEGER PRIMARY KEY, title TEXT NOT NULL, "
                    + "start_date TEXT NOT NULL, end_date TEXT NOT NULL, trip_order INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE people (id INTEGER PRIMARY KEY, trip_id INTEGER NOT NULL, "
                    + "name TEXT NOT NULL, list_order INTEGER NOT NULL, UNIQUE(id,trip_id), "
                    + "FOREIGN KEY(trip_id) REFERENCES trips(id) ON DELETE CASCADE)");
            db.execSQL("CREATE TABLE bags (id INTEGER PRIMARY KEY, trip_id INTEGER NOT NULL, "
                    + "name TEXT NOT NULL, list_order INTEGER NOT NULL, UNIQUE(id,trip_id), "
                    + "FOREIGN KEY(trip_id) REFERENCES trips(id) ON DELETE CASCADE)");
            db.execSQL("CREATE TABLE items (id INTEGER PRIMARY KEY, trip_id INTEGER NOT NULL, "
                    + "name TEXT NOT NULL, quantity INTEGER NOT NULL CHECK(quantity BETWEEN 1 AND 9999), "
                    + "person_id INTEGER, bag_id INTEGER, packed INTEGER NOT NULL CHECK(packed IN (0,1)), "
                    + "item_order INTEGER NOT NULL, FOREIGN KEY(trip_id) REFERENCES trips(id) ON DELETE CASCADE, "
                    + "FOREIGN KEY(person_id,trip_id) REFERENCES people(id,trip_id), "
                    + "FOREIGN KEY(bag_id,trip_id) REFERENCES bags(id,trip_id))");
            db.execSQL("CREATE INDEX items_trip_order ON items(trip_id,item_order,id)");
            db.execSQL("CREATE INDEX people_trip_order ON people(trip_id,list_order,id)");
            db.execSQL("CREATE INDEX bags_trip_order ON bags(trip_id,list_order,id)");
            db.execSQL("INSERT INTO trips VALUES (1,'Legacy trip','','',0)");
            db.execSQL("INSERT INTO people VALUES (2,1,'Alex',0)");
            db.execSQL("INSERT INTO bags VALUES (3,1,'Backpack',0)");
            db.execSQL("INSERT INTO items VALUES (4,1,'Bottle',7,2,3,1,1)");
            db.execSQL("INSERT INTO items VALUES (5,1,'Bottle',1,NULL,3,0,2)");
            db.setVersion(1);
        }
    }
}
