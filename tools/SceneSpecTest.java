package dev.mahit.tv;

import java.io.File;
import java.io.FileWriter;
import java.nio.file.Files;

/** A scene sent with tools/scene.py counts only once all three files came, with its numbers kept in range. */
public final class SceneSpecTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void write(File f, String text) throws Exception {
        try (FileWriter w = new FileWriter(f)) {
            w.write(text);
        }
    }

    private static String id(int hour, int minute) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(2026, 11, 10, hour, minute, 0);
        return DreamView.Nature.SCENES[DreamView.Nature.forTime(cal.getTimeInMillis())].id;
    }

    public static void main(String[] args) throws Exception {
        File d = Files.createTempDirectory("scene").toFile();
        write(new File(d, "bg.jpg"), "x");
        check(DreamView.Nature.read(d) == null, "no cut-out and no spec yet: not a scene");
        write(new File(d, "fg.webp"), "x");
        check(DreamView.Nature.read(d) == null, "no spec yet (it comes last): not a scene");
        write(new File(d, "spec.txt"), "name=Lake Tahoe\nclockTop=999\nsize=abc\ndarkClock=true\n");
        DreamView.Nature.Spec sp = DreamView.Nature.read(d);
        check(sp != null && "Lake Tahoe".equals(sp.name) && sp.dir.equals(d), "all three: a scene with its name");
        check(sp.clockTop == 220 && sp.clockSize == 212 && sp.darkClock && !sp.darkDate, "numbers clamped or defaulted");
        check(sp.dateTop == 194, "the date 26 above the clock by default");
        // The scene comes from the clock alone: the part of the day's scenes, the next on each quarter hour.
        check(id(2, 0).equals("night") && id(2, 15).equals("mountains") && id(2, 30).equals("night"), "night, by quarter");
        check(id(2, 14).equals(id(2, 0)), "the same scene all through a quarter hour");
        check(id(7, 0).matches("dawn|mist") && id(12, 0).matches("fog|water|glen") && id(18, 0).matches("golden|dusk"),
                "morning, day and evening scenes");
        for (File f : d.listFiles()) f.delete();
        d.delete();
        System.out.println("SceneSpecTest: passed");
    }
}
