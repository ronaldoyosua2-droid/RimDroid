package com.rimdroid;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Updates of RimDroid Clone itself, from the fork's {@code apk} branch: {@code latest.json} there names
 * the newest APK. The app downloads it, checks it and hands it to Android, which asks before it installs
 * and accepts only an APK signed with the same key. Kept apart from LauncherActivity so that new versions
 * of the original RimDroid stay easy to merge.
 */
public final class AppUpdate {
    static final String BASE = "https://raw.githubusercontent.com/ronaldoyosua2-droid/RimDroid/apk/";
    private static final String PREFS = "clone_update", KEY_LATEST = "latest", KEY_CHECKED = "checked_at", KEY_SHOWN = "shown";
    private static final long CHECK_EVERY_MS = 60 * 60 * 1000L;

    /** What latest.json says. */
    static final class Info {
        final int versionCode;
        final String versionName, apk, sha256, notes, notesIn;
        final long size;

        Info(String json) throws IOException {
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                versionCode = o.get("versionCode").getAsInt();
                versionName = o.get("versionName").getAsString();
                apk = o.get("apk").getAsString();
                size = o.get("size").getAsLong();
                sha256 = o.get("sha256").getAsString().toLowerCase(Locale.ROOT);
                notes = o.has("notes") ? o.get("notes").getAsString() : "";
                notesIn = o.has("notes_in") ? o.get("notes_in").getAsString() : notes;
            } catch (RuntimeException e) {
                throw new IOException("unreadable update file");
            }
            // A plain file name only: the APK always comes from the same place as this file.
            if (!apk.matches("[A-Za-z0-9._-]+\\.apk") || !sha256.matches("[0-9a-f]{64}") || size <= 0)
                throw new IOException("unreadable update file");
        }
    }

    interface Progress { void at(long done, long total); }

    @Nullable private static File waitingForPermission;

    private AppUpdate() {}

    // ---- checking ----

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The newer version the last check found; null when this one is the newest known. */
    @Nullable private static Info known(Context c) {
        String json = prefs(c).getString(KEY_LATEST, null);
        if (json == null) return null;
        try {
            Info i = new Info(json);
            return i.versionCode > BuildConfig.VERSION_CODE ? i : null;
        } catch (IOException e) {
            return null;
        }
    }

    public static boolean available(Context c) { return known(c) != null; }

    /** On launcher start: at most one quiet check an hour; {@code done} runs on the main thread after it. */
    public static void checkOnStart(Activity a, Runnable done) {
        if (!available(a)) deleteAll(dir(a));   // the APK this version came from
        offer(a);
        SharedPreferences p = prefs(a);
        long now = System.currentTimeMillis(), last = p.getLong(KEY_CHECKED, 0);
        if (now >= last && now - last < CHECK_EVERY_MS) return;
        p.edit().putLong(KEY_CHECKED, now).apply();
        check(a, error -> {
            if (error != null) return;
            done.run();
            offer(a);
        });
    }

    interface Checked { void done(@Nullable String error); }

    private static void check(Context c, Checked then) {
        Context app = c.getApplicationContext();
        Handler ui = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String error = null;
            try {
                String json = fetch(BASE + "latest.json");
                new Info(json);   // stored only when it reads
                prefs(app).edit().putString(KEY_LATEST, json).apply();
            } catch (Exception e) {
                error = message(e);
            }
            String result = error;
            ui.post(() -> then.done(result));
        }, "rd-update-check").start();
    }

    /** The window for a new version: by itself once a day at most, until it is installed. */
    private static void offer(Activity a) {
        Info i = known(a);
        if (i == null || gone(a)) return;
        String mark = i.versionCode + " " + new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
        if (mark.equals(prefs(a).getString(KEY_SHOWN, ""))) return;
        prefs(a).edit().putString(KEY_SHOWN, mark).apply();
        showOffer(a, i);
    }

    private static void showOffer(Activity a, Info i) {
        boolean indonesian = a.getResources().getConfiguration().getLocales().get(0).getLanguage().matches("in|id");
        String notes = indonesian ? i.notesIn : i.notes;
        String text = a.getString(R.string.clone_update_message, BuildConfig.VERSION_NAME, mb(i.size));
        new MaterialAlertDialogBuilder(a)
                .setTitle(a.getString(R.string.clone_update_title, i.versionName))
                .setMessage(notes.isEmpty() ? text : notes + "\n\n" + text)
                .setPositiveButton(R.string.clone_update_go, (d, w) -> start(a, i))
                .setNegativeButton(R.string.update_later, null)
                .show();
    }

    /** The version window behind the GitHub icon: checks now. */
    public static void showVersion(Activity a, Runnable done) {
        Toast.makeText(a, R.string.clone_update_checking, Toast.LENGTH_SHORT).show();
        check(a, error -> {
            if (gone(a)) return;
            done.run();
            Info i = known(a);
            if (error == null && i != null) { showOffer(a, i); return; }
            new MaterialAlertDialogBuilder(a)
                    .setTitle(a.getString(R.string.clone_update_installed, BuildConfig.VERSION_NAME))
                    .setMessage(error == null ? a.getString(R.string.clone_update_current)
                            : a.getString(R.string.clone_update_check_failed, error))
                    .setNeutralButton(R.string.release_notes_open, (d, w) ->
                            com.rimdroid.fragments.LauncherFragment.showReleaseNotes(a))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        });
    }

    // ---- downloading ----

    private static void start(Activity a, Info i) {
        File apk = new File(dir(a), i.apk);
        AtomicBoolean cancelled = new AtomicBoolean();
        AlertDialog dialog = new MaterialAlertDialogBuilder(a)
                .setTitle(a.getString(R.string.clone_update_title, i.versionName))
                .setMessage(a.getString(R.string.clone_update_downloading, 0, mb(0), mb(i.size)))
                .setNegativeButton(android.R.string.cancel, (d, w) -> cancelled.set(true))
                .setCancelable(false)
                .show();
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Handler ui = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String error = null;
            try {
                download(BASE + i.apk, apk, i.size, i.sha256, cancelled, (done, total) -> ui.post(() -> {
                    if (dialog.isShowing()) dialog.setMessage(a.getString(R.string.clone_update_downloading,
                            (int) (done * 100 / total), mb(done), mb(total)));
                }));
            } catch (Exception e) {
                error = message(e);
            }
            String result = error;
            ui.post(() -> {
                if (gone(a)) return;
                dialog.dismiss();
                if (cancelled.get()) return;
                if (result == null) { install(a, apk); return; }
                new MaterialAlertDialogBuilder(a)
                        .setMessage(a.getString(R.string.clone_update_failed, result))
                        .setPositiveButton(R.string.clone_update_retry, (d, w) -> start(a, i))
                        .setNegativeButton(R.string.update_later, null)
                        .show();
            });
        }, "rd-update-download").start();
    }

    /** Into {@code out}, which exists only once the whole file is there and is the expected one. */
    static void download(String url, File out, long size, String sha256, AtomicBoolean cancelled, Progress progress)
            throws Exception {
        if (out.length() == size && sha256.equals(sha256(out))) return;   // from an earlier try
        File folder = out.getParentFile();
        deleteAll(folder);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("no room for the download");
        File part = new File(folder, out.getName() + ".part");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        long done = 0, shown = 0;
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream(); FileOutputStream os = new FileOutputStream(part)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) != -1) {
                if (cancelled.get()) throw new IOException("cancelled");
                os.write(buf, 0, n);
                md.update(buf, 0, n);
                done += n;
                if (done > size) break;
                if (done - shown >= size / 200) { shown = done; progress.at(done, size); }
            }
        } finally {
            c.disconnect();
            if (done != size) deleteAll(folder);
        }
        if (done != size) throw new IOException("the download was cut off");
        if (!hex(md.digest()).equals(sha256)) { deleteAll(folder); throw new IOException("the file is damaged"); }
        if (!part.renameTo(out)) throw new IOException("cannot save the file");
    }

    // ---- installing ----

    private static void install(Activity a, File apk) {
        // Installing closes every process of the app, the running game too.
        if (InstanceShortcuts.isGameRunning(a)) {
            new MaterialAlertDialogBuilder(a).setMessage(R.string.clone_update_game_running)
                    .setPositiveButton(R.string.clone_update_go, (d, w) -> install(a, apk))
                    .setNegativeButton(R.string.update_later, null).show();
            return;
        }
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            new MaterialAlertDialogBuilder(a).setMessage(R.string.clone_update_permission)
                    .setPositiveButton(R.string.clone_update_open_settings, (d, w) -> {
                        waitingForPermission = apk;
                        open(a, new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + a.getPackageName())));
                    })
                    .setNegativeButton(R.string.update_later, null).show();
            return;
        }
        Uri uri = FileProvider.getUriForFile(a, a.getPackageName() + ".fileprovider", apk);
        open(a, new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    /** Back from the permission screen: goes on where it stopped. */
    public static void onResume(Activity a) {
        File apk = waitingForPermission;
        waitingForPermission = null;
        if (apk != null && apk.isFile() && a.getPackageManager().canRequestPackageInstalls()) install(a, apk);
    }

    private static void open(Activity a, Intent i) {
        try { a.startActivity(i); }
        catch (Exception e) {
            Toast.makeText(a, a.getString(R.string.clone_update_failed, message(e)), Toast.LENGTH_LONG).show();
        }
    }

    // ---- helpers ----

    private static File dir(Context c) { return new File(c.getCacheDir(), "app_update"); }

    private static boolean gone(Activity a) { return a.isFinishing() || a.isDestroyed(); }

    private static int mb(long bytes) { return (int) Math.round(bytes / 1e6); }

    private static String message(Exception e) {
        if (e instanceof java.net.UnknownHostException) return "no internet";
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        int code = c.getResponseCode();
        if (code != 200) { c.disconnect(); throw new IOException("GitHub returned " + code); }
        return c;
    }

    static String fetch(String url) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1 && out.size() < 1 << 18) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
        }
        return hex(md.digest());
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x));
        return sb.toString();
    }

    private static void deleteAll(File folder) {
        File[] kids = folder.listFiles();
        if (kids == null) return;
        //noinspection ResultOfMethodCallIgnored
        for (File k : kids) k.delete();
    }
}
