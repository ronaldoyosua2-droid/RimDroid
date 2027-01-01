package com.rimdroid;

import com.rimdroid.mods.ModList;
import com.rimdroid.mods.ModUpdates;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the right names for mod settings files that come from another instance.
 *
 * RimWorld keeps a mod's settings in {@code Config/Mod_<mod folder>_<class>.xml}. The same mod may sit
 * in a differently named folder here: {@link ModImporter} drops characters such as brackets, so
 * "[LFS] UI Rethemed - Work" is installed as "LFS UI Rethemed - Work", and an update stays in the old
 * copy's folder. Under the old name the game never finds the file and the mod starts with its defaults.
 */
final class ModSettingsNames {
    private static final String PREFIX = "Mod_", SUFFIX = ".xml";
    private static final Pattern ID_AT_END = Pattern.compile("(?:^|[_ (-])(\\d{6,})\\)?$");

    private static final class Folder {
        final String name, letters, packageId;
        final long workshopId;
        Folder(File f) {
            name = f.getName();
            letters = letters(name);
            ModList.Mod m = ModList.basics(f);
            packageId = m == null ? "" : m.packageId;
            workshopId = ModUpdates.workshopId(f);
        }
    }

    private final List<Folder> folders = new ArrayList<>();

    ModSettingsNames(File modsDir) {
        File[] all = modsDir.listFiles(File::isDirectory);
        if (all == null) return;
        java.util.Arrays.sort(all);
        for (File f : all) folders.add(new Folder(f));
    }

    static boolean isModSettings(String fileName) {
        return fileName.startsWith(PREFIX) && fileName.endsWith(SUFFIX)
                && fileName.length() > PREFIX.length() + SUFFIX.length();
    }

    /**
     * Where each settings file goes: new name to the incoming file name. A file whose folder exists
     * here keeps its name and is never displaced by a renamed one. Files of mods that are not
     * installed keep their names too and are added to {@code unknown}.
     */
    Map<String, String> place(Collection<String> incoming, List<String> unknown) {
        Map<String, String> out = new LinkedHashMap<>();
        Map<String, Folder> owner = new LinkedHashMap<>();   // by placed name
        List<String> rest = new ArrayList<>();
        for (String file : incoming) {
            Folder f = exact(body(file));
            if (f == null) { rest.add(file); continue; }
            out.put(file, file);
            owner.put(file, f);
        }
        for (String file : rest) {
            String body = body(file);
            Folder f = null;
            String target = null;
            // The folder's own name may hold underscores: the longest one that fits wins.
            for (int i = body.lastIndexOf('_'); i > 0 && f == null; i = body.lastIndexOf('_', i - 1)) {
                f = similar(body.substring(0, i));
                if (f != null) target = PREFIX + f.name + body.substring(i) + SUFFIX;
            }
            if (f == null) unknown.add(file);
            if (f != null && !out.containsKey(target)) {
                out.put(target, file);
                owner.put(target, f);
            }
            // The old name does no harm, and serves again if the mod gets its old folder back.
            if (!out.containsKey(file)) out.put(file, file);
        }
        // Two folders with one mod: the game takes either, so both get the settings.
        for (Map.Entry<String, Folder> e : new ArrayList<>(owner.entrySet())) {
            Folder f = e.getValue();
            if (f.packageId.isEmpty()) continue;
            String tail = e.getKey().substring(PREFIX.length() + f.name.length());
            for (Folder twin : folders) {
                String name = PREFIX + twin.name + tail;
                if (twin != f && twin.packageId.equals(f.packageId) && !out.containsKey(name))
                    out.put(name, out.get(e.getKey()));
            }
        }
        return out;
    }

    private static String body(String file) {
        return file.substring(PREFIX.length(), file.length() - SUFFIX.length());
    }

    private Folder exact(String body) {
        for (Folder f : folders) if (body.startsWith(f.name + "_")) return f;
        return null;
    }

    private Folder similar(String oldFolder) {
        String letters = letters(oldFolder);
        if (!letters.isEmpty()) for (Folder f : folders) if (f.letters.equals(letters)) return f;
        Matcher m = ID_AT_END.matcher(oldFolder);
        if (m.find()) {
            long id = Long.parseLong(m.group(1).length() > 18 ? "0" : m.group(1));
            if (id != 0) for (Folder f : folders) if (f.workshopId == id) return f;
        }
        return null;
    }

    private static String letters(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) if (Character.isLetterOrDigit(s.charAt(i))) sb.append(s.charAt(i));
        return sb.toString().toLowerCase(Locale.ROOT);
    }
}
