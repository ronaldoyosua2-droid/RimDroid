package com.rimdroid;

import static org.junit.Assert.*;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Mod settings follow their mods to renamed folders, and nothing broken replaces a good file. */
public class GameDataTransferTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private File mods, user;

    @Before public void setUp() {
        mods = new File(tmp.getRoot(), "game/Mods");
        user = new File(tmp.getRoot(), "game/user");
        assertTrue(mods.mkdirs() && user.mkdirs());
    }

    private static String about(String id) { return "<ModMetaData><packageId>" + id + "</packageId></ModMetaData>"; }

    private void write(File f, String text) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private String read(String rel) throws IOException {
        return new String(Files.readAllBytes(new File(user, rel).toPath()), StandardCharsets.UTF_8);
    }

    private File zip(String... entries) throws IOException {
        File f = tmp.newFile();
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            for (int i = 0; i < entries.length; i += 2) {
                z.putNextEntry(new ZipEntry(entries[i]));
                z.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return f;
    }

    private GameDataTransfer.Result settings(File zip) {
        GameDataTransfer.Result r = GameDataTransfer.importZip(zip, user, mods, GameDataTransfer.CONFIG);
        assertFalse(new File(user, ".rimdroid_import").exists());
        return r;
    }

    /** The whole way: the mods go through the real mod importer, the settings through the real export. */
    @Test public void bracketedModsKeepTheirSettings() throws IOException {
        String[] names = { "Core", "Work", "Bills and Storage", "Plants (ALPHA)" };
        File theirs = new File(tmp.getRoot(), "original");
        String[] modZip = new String[names.length * 2];
        for (int i = 0; i < names.length; i++) {
            String folder = "[LFS] UI Rethemed - " + names[i];
            modZip[2 * i] = folder + "/About/About.xml";
            modZip[2 * i + 1] = about("lfs." + i);
            write(new File(theirs, "Config/Mod_" + folder + "_RethemedMod.xml"), "mine " + i);
        }
        write(new File(theirs, "Config/ModsConfig.xml"), "order");
        assertTrue(ModImporter.importZip(zip(modZip), mods, "x").ok());
        assertTrue(new File(mods, "LFS UI Rethemed - Work").isDirectory());
        write(new File(user, "Config/Mod_LFS UI Rethemed - Work_RethemedMod.xml"), "defaults");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(GameDataTransfer.export(theirs, out, GameDataTransfer.CONFIG).ok());
        File z = tmp.newFile();
        Files.write(z.toPath(), out.toByteArray());
        GameDataTransfer.Result r = settings(z);

        assertTrue(r.error, r.ok());
        for (int i = 0; i < names.length; i++)
            assertEquals("mine " + i, read("Config/Mod_LFS UI Rethemed - " + names[i] + "_RethemedMod.xml"));
        assertEquals("order", read("Config/ModsConfig.xml"));
        assertEquals(4, r.modSettings);
        assertEquals(4, r.modSettingsRenamed);
        assertTrue(r.modSettingsUnknown.isEmpty());
    }

    @Test public void unchangedFoldersAndUnknownModsKeepTheirNames() throws IOException {
        write(new File(mods, "Pick_Up/About/About.xml"), about("a"));
        write(new File(mods, "Hands_2475965842/About/About.xml"), about("b"));
        GameDataTransfer.Result r = settings(zip("Config/Mod_Pick_Up_Settings.xml", "1",
                "Config/Mod_2475965842_HandsMod.xml", "2", "Config/Mod_Gone_X.xml", "3",
                "Config/Mod_[Pick]_Up_Settings.xml", "stale", "Config/Sub/Mod_Gone_Y.xml", "4"));
        assertTrue(r.ok());
        assertEquals("1", read("Config/Mod_Pick_Up_Settings.xml"));
        assertEquals("2", read("Config/Mod_Hands_2475965842_HandsMod.xml"));
        assertEquals("3", read("Config/Mod_Gone_X.xml"));
        assertEquals("4", read("Config/Sub/Mod_Gone_Y.xml"));
        assertEquals(Arrays.asList("Mod_Gone_X.xml"), r.modSettingsUnknown);
    }

    @Test public void bothCopiesOfAModGetTheSettings() throws IOException {
        write(new File(mods, "LFS Plants/About/About.xml"), about("lfs.plants"));
        write(new File(mods, "LFS Plants (ALPHA)/About/About.xml"), about("LFS.Plants"));
        assertTrue(settings(zip("Config/Mod_[LFS] Plants_P.xml", "mine")).ok());
        assertEquals("mine", read("Config/Mod_LFS Plants_P.xml"));
        assertEquals("mine", read("Config/Mod_LFS Plants (ALPHA)_P.xml"));
    }

    @Test public void cutOffFilesDoNotReplaceGoodOnes() throws IOException {
        write(new File(user, "Saves/A.rws"), "good");
        String whole = "<?xml version=\"1.0\"?><savegame><game/></savegame>\n";
        GameDataTransfer.Result r = GameDataTransfer.importZip(zip("Saves/A.rws", "<?xml version=\"1.0\"?><savegame><ga",
                "Saves/B.rws", whole), user, mods, GameDataTransfer.SAVES);
        assertTrue(r.ok());
        assertEquals(Arrays.asList("A.rws"), r.broken);
        assertEquals("good", read("Saves/A.rws"));
        assertEquals(whole, read("Saves/B.rws"));

        File z = zip("Saves/A.rws", whole);
        byte[] all = Files.readAllBytes(z.toPath());
        Files.write(z.toPath(), Arrays.copyOf(all, all.length - 30));
        r = GameDataTransfer.importZip(z, user, mods, GameDataTransfer.SAVES);
        assertFalse(r.ok());
        assertEquals("good", read("Saves/A.rws"));
        assertArrayEquals(new String[] { "A.rws", "B.rws" }, sorted(new File(user, "Saves").list()));
    }

    private static String[] sorted(String[] a) { Arrays.sort(a); return a; }
}
