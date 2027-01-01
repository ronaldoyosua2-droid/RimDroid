package com.rimdroid;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Backup / restore of a RimWorld instance's user data — game saves ({@code Saves/}) and
 * settings ({@code Config/}: Prefs.xml, ModsConfig.xml, KeyPrefs.xml, mod settings).
 * Both live under the instance's persistentDataPath
 * ({@code <instance>/unity3d/Ludeon Studios/RimWorld by Ludeon Studios/}).
 *
 * Export zips the requested folders; import extracts them back (restricted to the allowed
 * top-level folders, zip-slip guarded). Mirrors the mod importer's zip handling. Saves and
 * settings are SEPARABLE — callers pass {@link #SAVES} and/or {@link #CONFIG} to back up or
 * restore just one (e.g. cross-device save transfer must NOT carry the device-specific
 * {@code Config/Prefs.xml}).
 */
public final class GameDataTransfer {

    /** Top-level user-data folders. Kept separate so saves and settings can be moved independently. */
    public static final String SAVES  = "Saves";   // game saves
    public static final String CONFIG = "Config";  // settings: Prefs.xml, ModsConfig.xml, KeyPrefs.xml, mod settings
    private static final String[] ALL_PARTS = { SAVES, CONFIG };

    public static final class Result {
        public final List<String> items = new ArrayList<>(); // which parts were handled
        public String error;
        public long bytes;
        /** Files left out because they end too early; the ones already here stay. */
        public final List<String> broken = new ArrayList<>();
        /** Mod settings files: all, those renamed to the mod's folder here, those of mods not installed. */
        public int modSettings, modSettingsRenamed;
        public final List<String> modSettingsUnknown = new ArrayList<>();
        public boolean ok() { return error == null && !items.isEmpty(); }
    }

    private GameDataTransfer() {}

    /** Zip the requested top-level folders of {@code userDir} into {@code rawOut}.
     *  @param parts which folders to include ({@link #SAVES} / {@link #CONFIG}); empty = both. */
    public static Result export(File userDir, OutputStream rawOut, String... parts) {
        String[] use = (parts == null || parts.length == 0) ? ALL_PARTS : parts;
        Result r = new Result();
        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(rawOut))) {
            byte[] buf = new byte[1 << 16];
            for (String part : use) {
                File dir = new File(userDir, part);
                if (!dir.isDirectory()) continue;
                zipDir(dir, part, zos, buf, r);
                r.items.add(part);
            }
            if (r.items.isEmpty()) r.error = "Nothing to export (no " + String.join("/", use) + " yet).";
        } catch (IOException e) {
            r.error = msg(e);
        }
        return r;
    }

    private static void zipDir(File dir, String prefix, ZipOutputStream zos, byte[] buf, Result r)
            throws IOException {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        if (kids.length == 0) {                       // preserve empty dirs
            zos.putNextEntry(new ZipEntry(prefix + "/"));
            zos.closeEntry();
            return;
        }
        for (File f : kids) {
            String name = prefix + "/" + f.getName();
            if (f.isDirectory()) {
                zipDir(f, name, zos, buf, r);
            } else {
                zos.putNextEntry(new ZipEntry(name));
                try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
                    int n;
                    while ((n = in.read(buf)) != -1) { zos.write(buf, 0, n); r.bytes += n; }
                }
                zos.closeEntry();
            }
        }
    }

    /** Restore a backup zip into {@code userDir}. Everything is unpacked and checked aside first, so a
     *  cut-off zip or an app closed halfway cannot leave half a save in a good one's place.
     *  @param modsDir the instance's Mods folder: mod settings are renamed to fit its folders
     *  @param allowedParts which top-level folders to extract ({@link #SAVES} / {@link #CONFIG});
     *                      empty = both. Entries outside these folders are ignored. */
    public static Result importZip(File zipFile, File userDir, File modsDir, String... allowedParts) {
        Set<String> allow = new LinkedHashSet<>(java.util.Arrays.asList(
                (allowedParts == null || allowedParts.length == 0) ? ALL_PARTS : allowedParts));
        Result r = new Result();
        if (!userDir.exists() && !userDir.mkdirs()) { r.error = "Cannot create user data dir"; return r; }
        File fresh = new File(userDir, ".rimdroid_import");
        deleteRecursive(fresh);

        Set<String> parts = new LinkedHashSet<>();
        List<String> files = new ArrayList<>();
        // ZipFile needs the list at the zip's end, so a zip that was cut off does not open at all.
        try (ZipFile zip = openZip(zipFile)) {
            final String destCanon = fresh.getCanonicalPath();
            byte[] buf = new byte[1 << 16];
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String name = e.getName().replace('\\', '/');
                String top = name.contains("/") ? name.substring(0, name.indexOf('/')) : name;
                if (!allow.contains(top)) continue;   // ignore anything outside the allowed parts

                File out = new File(fresh, name);
                if (!out.getCanonicalPath().startsWith(destCanon + File.separator)) continue; // zip-slip guard
                parts.add(top);
                if (e.isDirectory()) {
                    out.mkdirs();
                    new File(userDir, name).mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                CRC32 crc = new CRC32();
                long size = 0;
                try (InputStream in = zip.getInputStream(e);
                     OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                    int n;
                    // Until -1: a read may return 0 before the end (see ModImporter.copy).
                    while ((n = in.read(buf)) != -1) { os.write(buf, 0, n); crc.update(buf, 0, n); size += n; }
                }
                if ((e.getSize() >= 0 && size != e.getSize()) || (e.getCrc() >= 0 && crc.getValue() != e.getCrc()))
                    throw new IOException(name + " is damaged in this zip");
                if (cutOff(out)) { r.broken.add(out.getName()); continue; }
                files.add(name);
                r.bytes += size;
            }
            if (parts.isEmpty()) { r.error = "No Saves/Config found in this zip."; return r; }

            for (java.util.Map.Entry<String, String> f : targets(files, modsDir, r).entrySet())
                put(new File(fresh, f.getValue()), new File(userDir, f.getKey()));
            r.items.addAll(parts);
        } catch (IOException ex) {
            r.error = msg(ex);
        } finally {
            deleteRecursive(fresh);
        }
        return r;
    }

    private static ZipFile openZip(File f) throws IOException {
        try { return new ZipFile(f); }
        catch (ZipException e) { throw new IOException("the zip is incomplete or damaged, export it again"); }
    }

    /** Where each unpacked file goes: destination to source, both relative. */
    private static java.util.Map<String, String> targets(List<String> files, File modsDir, Result r) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        List<String> settings = new ArrayList<>();
        String config = CONFIG + "/";
        for (String name : files) {
            String file = name.startsWith(config) ? name.substring(config.length()) : "";
            if (modsDir != null && file.indexOf('/') < 0 && ModSettingsNames.isModSettings(file)) settings.add(file);
            else out.put(name, name);
        }
        if (settings.isEmpty()) return out;
        java.util.Map<String, String> placed = new ModSettingsNames(modsDir).place(settings, r.modSettingsUnknown);
        Set<String> renamed = new LinkedHashSet<>();
        for (java.util.Map.Entry<String, String> e : placed.entrySet()) {
            out.put(config + e.getKey(), config + e.getValue());
            if (!e.getKey().equals(e.getValue())) renamed.add(e.getValue());
        }
        r.modSettings = settings.size();
        r.modSettingsRenamed = renamed.size();
        return out;
    }

    /** Written beside the old file and moved over it in one step. */
    private static void put(File from, File to) throws IOException {
        File parent = to.getParentFile();
        if (parent != null) parent.mkdirs();
        File part = new File(parent, to.getName() + ".rimdroid_new");
        try {
            java.nio.file.Files.copy(from.toPath(), part.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            java.nio.file.Files.move(part.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
        }
    }

    /** A save written as plain XML that stops before its closing tag: the game cannot load it. */
    static boolean cutOff(File f) throws IOException {
        if (!f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".rws")) return false;
        if (f.length() == 0) return true;
        try (java.io.RandomAccessFile in = new java.io.RandomAccessFile(f, "r")) {
            byte[] head = new byte[(int) Math.min(256, in.length())];
            in.readFully(head);
            if (!text(head).contains("<?xml") && !text(head).contains("<savegame")) return false;  // compressed: cannot tell
            byte[] tail = new byte[(int) Math.min(256, in.length())];
            in.seek(in.length() - tail.length);
            in.readFully(tail);
            return !text(tail).contains("</savegame>");
        }
    }

    private static String text(byte[] b) { return new String(b, java.nio.charset.StandardCharsets.ISO_8859_1); }

    private static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static String msg(Exception e) { return e.getMessage() != null ? e.getMessage() : "I/O error"; }
}
