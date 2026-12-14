package dev.mahit.tv;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Moving the TV to Welly (WellyMove): what moves, what never does, and a zip that can't write outside the data folder. */
public final class WellyMoveTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static void write(File data, String name, String body) throws IOException {
        File f = new File(data, name);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), body.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File data, String name) throws IOException {
        return new String(Files.readAllBytes(new File(data, name).toPath()), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws IOException {
        File old = Files.createTempDirectory("freemytv").toFile(), welly = Files.createTempDirectory("welly").toFile();
        write(old, "shared_prefs/settings.xml", "<map>\n    <string name=\"tmdbKey\">secret123</string>\n"
                + "    <string name=\"dock\">io.freemytv.settings,com.netflix.ninja</string>\n"
                + "    <string name=\"watchmodeKey\">\nsecret456\n</string>\n</map>\n");
        write(old, "shared_prefs/profile_guest.xml", "<map />");
        write(old, "shared_prefs/trakt.xml", "<map><string name=\"token\">t</string></map>");
        write(old, "files/welly/memory.txt", "likes tea");
        write(old, "files/photos/a/b.jpg", "jpeg");
        write(old, "files/secrets/immich_api_key", "key");
        write(old, "files/claude/token", "tok");
        write(old, "files/home-state.json", "{}");
        write(old, "files/tv-name.txt", "Living Room");

        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        int packed = WellyMove.pack(old, zip);
        check(packed == 5, "settings, a profile, Welly's memory, a photo and the TV's name: " + packed);
        check(!new String(zip.toByteArray(), StandardCharsets.ISO_8859_1).contains("secret"), "no key in the zip");

        int unpacked = WellyMove.unpack(new ByteArrayInputStream(zip.toByteArray()), welly);
        check(unpacked == 5, "all of it unpacked: " + unpacked);
        String settings = read(welly, "shared_prefs/settings.xml");
        check(!settings.contains("tmdbKey") && !settings.contains("watchmodeKey"), "the keys stay behind");
        check(settings.contains("dev.mahit.tv.settings,com.netflix.ninja"), "the old ID becomes Welly's: " + settings);
        check(read(welly, "files/photos/a/b.jpg").equals("jpeg"), "a photo in a folder");
        check(read(welly, "files/tv-name.txt").equals("Living Room"), "the TV's name");
        for (String never : new String[] {"shared_prefs/trakt.xml", "files/secrets/immich_api_key", "files/claude/token", "files/home-state.json"}) {
            check(!new File(welly, never).exists(), never + " never moves");
        }

        // A zip made by hand: nothing outside MOVES, no "..", no hidden file, and the keys dropped again.
        ByteArrayOutputStream bad = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bad)) {
            for (String name : new String[] {"../evil.txt", "files/photos/../../evil.txt", "/files/tv-name.txt",
                    "files/secrets/immich_api_key", "files/photos/.hidden", "files/photos/x.part", "shared_prefs/settings.xml"}) {
                z.putNextEntry(new ZipEntry(name));
                z.write(name.equals("shared_prefs/settings.xml")
                        ? "<map><string name=\"tmdbKey\">k</string></map>".getBytes(StandardCharsets.UTF_8) : new byte[] {1});
                z.closeEntry();
            }
        }
        File fresh = Files.createTempDirectory("welly2").toFile();
        check(WellyMove.unpack(new ByteArrayInputStream(bad.toByteArray()), fresh) == 1, "only settings.xml is allowed");
        check(!read(fresh, "shared_prefs/settings.xml").contains("tmdbKey"), "keys dropped on the way in too");
        check(!new File(fresh.getParentFile(), "evil.txt").exists(), "nothing written outside the data folder");
        check(!new File(fresh, "files/secrets/immich_api_key").exists(), "no key from a zip");

        check(WellyMove.allowed("shared_prefs/profile_kids.xml") && !WellyMove.allowed("shared_prefs/profile_x/y.xml")
                && !WellyMove.allowed("shared_prefs/profile_kids.bak"), "profile_ is files in that folder, .xml only");
        System.out.println("WellyMoveTest: " + checks + " checks passed");
    }
}
