package com.rimdroid;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Only a whole, untouched APK ever gets to the installer. */
public class AppUpdateTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private final byte[] apk = new byte[3_000_000];
    private final AtomicInteger requests = new AtomicInteger();
    private ServerSocket server;
    private String url, sha;
    private File out;

    @Before public void setUp() throws Exception {
        new Random(1).nextBytes(apk);
        StringBuilder sb = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(apk)) sb.append(String.format("%02x", b));
        sha = sb.toString();
        server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        new Thread(this::serve).start();
        url = "http://127.0.0.1:" + server.getLocalPort() + "/";
        out = new File(tmp.getRoot(), "app_update/new.apk");
    }

    @After public void stop() throws IOException { server.close(); }

    private void serve() {
        while (!server.isClosed()) {
            try (Socket c = server.accept()) {
                BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream()));
                String first = in.readLine(), line = first;
                while (line != null && !line.isEmpty()) line = in.readLine();
                boolean whole = first.contains("/a.apk"), cut = first.contains("/short.apk");
                if (whole) requests.incrementAndGet();
                OutputStream o = c.getOutputStream();
                o.write(("HTTP/1.1 " + (whole || cut ? "200 OK" : "404 Not Found") + "\r\nConnection: close\r\n\r\n").getBytes());
                if (whole || cut) o.write(apk, 0, whole ? apk.length : 1000);
            } catch (IOException ignored) { }   // the client hung up, or the test is over
        }
    }

    private void get(String name, String hash, AtomicBoolean cancel) throws Exception {
        AppUpdate.download(url + name, out, apk.length, hash, cancel, (d, t) -> assertTrue(d <= t));
    }

    private void refused(String name, String hash, boolean cancel) throws Exception {
        try { get(name, hash, new AtomicBoolean(cancel)); fail(); } catch (IOException expected) { }
        String[] left = out.getParentFile().list();
        assertTrue(left == null || left.length == 0);
    }

    @Test public void aWholeFileArrivesAndIsNotFetchedTwice() throws Exception {
        get("a.apk", sha, new AtomicBoolean());
        assertArrayEquals(apk, Files.readAllBytes(out.toPath()));
        get("a.apk", sha, new AtomicBoolean());
        assertEquals(1, requests.get());
    }

    @Test public void cutOffDamagedMissingAndCancelledLeaveNothing() throws Exception {
        refused("short.apk", sha, false);
        refused("a.apk", sha.replace(sha.charAt(0), sha.charAt(0) == 'a' ? 'b' : 'a'), false);
        refused("none.apk", sha, false);
        refused("a.apk", sha, true);
    }

    @Test public void readsTheUpdateFile() throws Exception {
        String json = "{\"versionCode\":59,\"versionName\":\"1.0.0-test7\",\"apk\":\"%s\",\"size\":5,\"sha256\":\"" + sha + "\",\"notes\":\"n\"}";
        AppUpdate.Info i = new AppUpdate.Info(String.format(json, "RimDroid-Clone-1.0.0-test7.apk"));
        assertEquals(59, i.versionCode);
        assertEquals("n", i.notesIn);
        for (String bad : new String[] { String.format(json, "../x.apk"), String.format(json, "http://x/y.apk"), "{}", "<html>" })
            try { new AppUpdate.Info(bad); fail(bad); } catch (IOException expected) { }
    }
}
