package io.freemytv;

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
        for (File f : d.listFiles()) f.delete();
        d.delete();
        System.out.println("SceneSpecTest: passed");
    }
}
