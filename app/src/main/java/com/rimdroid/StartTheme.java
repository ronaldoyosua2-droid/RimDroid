package com.rimdroid;

import android.app.Activity;
import android.os.Build;

/** Puts the chosen theme in place of AppTheme.Start, the one Android's own opening screen uses. */
final class StartTheme {
    private StartTheme() {}

    /** Call first in onCreate. Returns whether the space theme is on. */
    static boolean apply(Activity activity) {
        boolean space = LauncherPreferences.requireSingleton().isSpaceTheme();
        activity.setTheme(space ? R.style.AppTheme_Space : R.style.AppTheme);
        // Android remembers this for the next start, so the light and dark themes open in their own colour.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            activity.getSplashScreen().setSplashScreenTheme(space ? R.style.AppTheme_Start : R.style.AppTheme);
        return space;
    }
}
