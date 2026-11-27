package com.jonkryl.packinglist;

import android.app.Activity;
import android.content.SharedPreferences;
import com.google.android.play.core.review.ReviewManager;
import com.google.android.play.core.review.ReviewManagerFactory;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

final class PlayReviewPrompt {
    private static final String FIRST_OPEN = "first_open";
    private static final String LAST_REQUEST = "last_request";
    private static final long MIN_USAGE_AGE_MS = TimeUnit.DAYS.toMillis(1);
    private static final long REQUEST_INTERVAL_MS = TimeUnit.DAYS.toMillis(90);

    private final Activity activity;
    private final SharedPreferences preferences;

    PlayReviewPrompt(Activity activity) {
        this.activity = activity;
        preferences = activity.getSharedPreferences("play_review", Activity.MODE_PRIVATE);
        if (!preferences.contains(FIRST_OPEN)) {
            preferences.edit().putLong(FIRST_OPEN, System.currentTimeMillis()).apply();
        }
    }

    boolean maybeLaunch(BooleanSupplier atSafeMoment) {
        if (BuildConfig.DEBUG || !canPresent() || !atSafeMoment.getAsBoolean()) return false;

        long now = System.currentTimeMillis();
        long lastRequest = preferences.getLong(LAST_REQUEST, 0L);
        if (now - preferences.getLong(FIRST_OPEN, now) < MIN_USAGE_AGE_MS
                || (lastRequest > 0 && now - lastRequest < REQUEST_INTERVAL_MS)) return false;

        try {
            ReviewManager manager = ReviewManagerFactory.create(activity);
            manager.requestReviewFlow().addOnCompleteListener(request -> {
                if (!request.isSuccessful() || !canPresent() || !atSafeMoment.getAsBoolean()) return;
                try {
                    manager.launchReviewFlow(activity, request.getResult());
                } catch (RuntimeException ignored) {
                    // The trip list remains available if Play cannot open the review card.
                }
            });
            preferences.edit().putLong(LAST_REQUEST, now).apply();
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private boolean canPresent() {
        return !activity.isDestroyed() && !activity.isFinishing() && activity.hasWindowFocus();
    }
}
