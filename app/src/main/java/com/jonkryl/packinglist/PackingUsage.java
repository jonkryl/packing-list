package com.jonkryl.packinglist;

import android.util.Log;

import com.jonkryl.packinglist.domain.PackingModels.Template;
import com.jonkryl.packinglist.domain.PackingRepository.UsageEvent;
import io.appmetrica.analytics.AppMetrica;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Publishes a small, anonymous usage vocabulary after a successful local write. */
final class PackingUsage {
    private static final String TAG = "PackingUsage";

    static void record(UsageEvent event, Template template) {
        String name = switch (event) {
            case TRIP_CREATED -> "trip_created";
            case ITEM_ADDED -> "item_added";
            case FIRST_ITEM_PACKED -> "first_item_packed";
        };
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("template", template == null ? "unknown" : template.name().toLowerCase(Locale.ROOT));
        if (event == UsageEvent.FIRST_ITEM_PACKED) parameters.put("first_mark", true);
        if (BuildConfig.DEBUG) Log.d(TAG, name + " " + parameters);
        if (BuildConfig.APPMETRICA_API_KEY.isBlank()) return;
        try {
            AppMetrica.reportEvent(name, parameters);
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not report packing usage");
        }
    }

    private PackingUsage() {}
}
