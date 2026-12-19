package dev.mahit.tv;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** Printer: the IPP request it sends and how it reads a printer's answer (an AirPrint EcoTank's, made up here). */
public class PrinterTest {
    private static void ok(boolean v, String m) { if (!v) throw new AssertionError(m); }

    private static void text(ByteArrayOutputStream b, int tag, String name, String value) {
        byte[] n = name.getBytes(StandardCharsets.UTF_8), v = value.getBytes(StandardCharsets.UTF_8);
        b.write(tag); b.write(n.length >> 8); b.write(n.length); b.write(n, 0, n.length);
        b.write(v.length >> 8); b.write(v.length); b.write(v, 0, v.length);
    }

    private static void number(ByteArrayOutputStream b, int tag, String name, int value) {
        byte[] n = name.getBytes(StandardCharsets.UTF_8);
        b.write(tag); b.write(n.length >> 8); b.write(n.length); b.write(n, 0, n.length);
        b.write(0); b.write(4); b.write(value >> 24); b.write(value >> 16); b.write(value >> 8); b.write(value);
    }

    private static byte[] answer(int status, int black, int state, String reason) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(2); b.write(0); b.write(status >> 8); b.write(status); b.write(0); b.write(0); b.write(0); b.write(1);
        b.write(0x01);
        text(b, 0x47, "attributes-charset", "utf-8");
        b.write(0x04);   // printer attributes
        number(b, 0x23, "printer-state", state);
        text(b, 0x44, "printer-state-reasons", reason);
        text(b, 0x44, "", "media-empty-report");
        text(b, 0x41, "printer-make-and-model", "EPSON ET-2850 Series");
        text(b, 0x45, "printer-uuid", "urn:uuid:cfe92100-0000-0000-0000-000000000000");
        text(b, 0x42, "marker-names", "Black ink");
        text(b, 0x42, "", "Cyan ink");
        number(b, 0x21, "marker-levels", black);
        number(b, 0x21, "", -1);
        number(b, 0x21, "marker-low-levels", 15);
        number(b, 0x21, "", 15);
        b.write(0x03);
        return b.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        byte[] ask = Printer.request("192.168.1.156");
        for (byte x : ask) ok(x >= 0, "every byte of the request is under 0x80, so it travels as text");
        ok(new String(ask, StandardCharsets.US_ASCII).contains("ipp://192.168.1.156:631/ipp/print"), "asks this printer");
        ok(ask[3] == 0x0B && ask[ask.length - 1] == 0x03, "Get-Printer-Attributes, ended");

        Printer.Status s = Printer.parse(answer(0, 72, 3, "none"));
        ok(s.state == 3 && s.model.equals("EPSON ET-2850 Series"), "idle EcoTank: " + s.model);
        ok(s.uuid.equals("cfe92100-0000-0000-0000-000000000000"), "uuid without urn: " + s.uuid);
        ok(s.reasons.isEmpty(), "none and -report reasons are left out: " + s.reasons);
        ok(s.names.size() == 2 && s.names.get(1).equals("Cyan ink"), "both inks: " + s.names);
        ok(s.levels.get(0) == 72 && s.levels.get(1) == -1, "levels, and one it can't tell: " + s.levels);
        ok(s.low().isEmpty() && s.least() == 72, "nothing low; least known 72");

        s = Printer.parse(answer(0, 15, 5, "media-jam-error"));
        ok(s.low().size() == 1 && s.low().get(0) == 0, "15 at a low mark of 15 is low");
        ok(s.has("media-jam") && s.state == 5, "a jam, stopped: " + s.reasons);

        try {
            Printer.parse(answer(0x0400, 72, 3, "none"));
            ok(false, "an IPP error is refused");
        } catch (java.io.IOException expected) { /* client-error-bad-request */ }
        try {
            Printer.parse(java.util.Arrays.copyOf(answer(0, 72, 3, "none"), 40));
            ok(false, "a cut answer is refused");
        } catch (java.io.IOException expected) { /* cut short */ }
        System.out.println("PrinterTest: ok");
    }
}
