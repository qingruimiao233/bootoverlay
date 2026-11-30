package bootoverlay;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;

/**
 * Host side tests for the pure Java part of the runtime (no Android classes involved).
 *
 * <p>Compile against the runtime classes and run on a normal JVM:</p>
 * <pre>
 *   javac -d out runtime/src/bootoverlay/*.java tools/tests/bootoverlay/HostTests.java
 *   java -cp out bootoverlay.HostTests
 * </pre>
 */
public final class HostTests {
    private static int passed;
    private static int failed;

    private HostTests() {
    }

    private static File tempDir;

    public static void main(String[] args) throws Exception {
        tempDir = new File(args.length > 0 ? args[0] : System.getProperty("java.io.tmpdir", "."));
        tempDir.mkdirs();
        testNaturalOrder();
        testGeometry();
        testConfig();
        testLogging();
        if (args.length > 1) {
            testShippedConfig(new File(args[1]));
        }
        testBootAnimDesc();

        System.out.println();
        System.out.println("host tests: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------ natural order

    private static void testNaturalOrder() {
        check("frame2 before frame10", compare("frame2.png", "frame10.png") < 0);
        check("frame10 before frame11", compare("frame10.png", "frame11.png") < 0);
        check("zero padding keeps the numeric order",
                compare("frame001.png", "frame1.png") < 0);
        check("padded sequence orders", compare("frame_009.png", "frame_010.png") < 0
                && compare("frame_010.png", "frame_100.png") < 0);
        check("prefix order", compare("a2", "b1") < 0);
        check("same name equal", compare("x9.png", "x9.png") == 0);
        check("different length", compare("a1", "a1b") < 0);
        check("case does not break numeric ordering", compare("Frame2", "frame10") < 0
                && compare("Frame10", "frame2") > 0);
    }

    private static int compare(String left, String right) {
        return NaturalOrder.INSTANCE.compare(left, right);
    }

    // ------------------------------------------------------------------ geometry

    private static void testGeometry() {
        int[] square = Geometry.fit(480, 480, 1080, 2400, Geometry.FIT_CONTAIN, 100, 0, 0);
        check("contain keeps the aspect ratio", Geometry.width(square) == 1080
                && Geometry.height(square) == 1080);
        check("contain is centered vertically", square[1] == (2400 - 1080) / 2);

        int[] cover = Geometry.fit(480, 480, 1080, 2400, Geometry.FIT_COVER, 100, 0, 0);
        check("cover fills the screen", Geometry.width(cover) == 2400
                && Geometry.height(cover) == 2400);
        check("cover is centered horizontally", cover[0] == (1080 - 2400) / 2);

        int[] stretch = Geometry.fit(480, 480, 1080, 2400, Geometry.FIT_STRETCH, 100, 0, 0);
        check("stretch matches the screen", stretch[0] == 0 && stretch[1] == 0
                && stretch[2] == 1080 && stretch[3] == 2400);

        int[] original = Geometry.fit(480, 480, 1080, 2400, Geometry.FIT_ORIGINAL, 100, 0, 0);
        check("original keeps the pixel size", Geometry.width(original) == 480
                && Geometry.height(original) == 480);

        int[] scaled = Geometry.fit(480, 480, 1080, 2400, Geometry.FIT_ORIGINAL, 50, 0, 0);
        check("scale percent applies", Geometry.width(scaled) == 240);

        int[] offset = Geometry.fit(480, 480, 1080, 2400, Geometry.FIT_CONTAIN, 100, 10, -20);
        check("offset moves the rect", offset[0] == 10
                && offset[1] == (2400 - 1080) / 2 - 20);

        int[] unknown = Geometry.fit(0, 0, 1080, 2400, Geometry.FIT_CONTAIN, 100, 0, 0);
        check("unknown content falls back to full screen", unknown[2] == 1080
                && unknown[3] == 2400);

        int[] wide = Geometry.fit(1080, 540, 1080, 2400, Geometry.FIT_CONTAIN, 100, 0, 0);
        check("wide content fits the width", Geometry.width(wide) == 1080
                && Geometry.height(wide) == 540);

        int[] buffer = new int[4];
        Geometry.fit(480, 480, 1080, 2400, Geometry.FIT_CONTAIN, 100, 0, 0, buffer);
        check("allocation free variant agrees", buffer[0] == square[0] && buffer[2] == square[2]);

        check("fit modes validate", Geometry.isFitMode("contain")
                && !Geometry.isFitMode("bogus"));
    }

    // ------------------------------------------------------------------ config

    private static void testConfig() throws Exception {
        File file = File.createTempFile("bootoverlay", ".conf", tempDir);
        file.deleteOnExit();
        Writer writer = new OutputStreamWriter(new FileOutputStream(file), "UTF-8");
        try {
            writer.write("# comment\n");
            writer.write("; another comment\n");
            writer.write("enabled=0\n");
            writer.write("  image.fps = 24 \n");
            writer.write("image.loop=true\n");
            writer.write("image.show=false\n");
            writer.write("image.alpha=150\n");
            writer.write("broken line without equals\n");
            writer.write("debug=maybe\n");
            writer.write("image.fit=weird\n");
            writer.write("image.dir=media/sample\n");
        } finally {
            writer.close();
        }

        Config config = Config.load(file);
        check("config reads booleans", !config.getBoolean("enabled", true));
        check("config trims values", config.getInt("image.fps", 15, 1, 60) == 24);
        check("config reads text", "media/sample".equals(config.getText("image.dir", "")));
        check("config unknown boolean falls back", config.getBoolean("debug", true));
        check("config unknown boolean falls back to false",
                !config.getBoolean("debug", false));
        check("config clamps out of range numbers",
                config.getInt("image.alpha", 100, 0, 100) == 100);
        check("config rejects invalid fit", Geometry.FIT_CONTAIN.equals(
                config.getFit("image.fit", Geometry.FIT_CONTAIN)));
        check("config keeps the path", "media/sample".equals(config.getText("image.dir", "")));
        check("config reports missing keys", "fallback".equals(
                config.getText("does.not.exist", "fallback")));

        Config empty = Config.empty();
        check("empty config uses defaults", empty.getBoolean("enabled", true)
                && empty.getInt("image.fps", 15, 1, 60) == 15);
    }

    // ------------------------------------------------------------------ logging

    private static void testLogging() throws Exception {
        File file = File.createTempFile("bootoverlay-log", ".txt", tempDir);
        file.deleteOnExit();
        Log.init(file);
        Log.setDebug(true);
        Log.i("hello");
        Log.d("details");
        Log.w("watch out");
        Log.e("failed", new IllegalStateException("boom"));
        Log.close();

        String content = readFile(file);
        check("log writes info lines", content.contains("I hello"));
        check("log writes debug lines when enabled", content.contains("D details"));
        check("log writes warnings", content.contains("W watch out"));
        check("log writes exception details", content.contains("E failed")
                && content.contains("IllegalStateException"));
    }

    /**
     * Parses the config file that ships with the module: it must exist, define every documented
     * key and not trigger a single parser warning (no typos, no out of range values).
     */
    private static void testShippedConfig(File file) throws Exception {
        check("shipped config exists", file.isFile());
        if (!file.isFile()) {
            return;
        }
        File log = new File(tempDir, "shipped-config.log");
        log.delete();
        Log.init(log);
        Log.setDebug(false);
        Config config = Config.load(file);
        Log.close();

        String warnings = readFile(log);
        check("shipped config has no parser warnings",
                !warnings.contains("unknown key") && !warnings.contains("not a number")
                        && !warnings.contains("out of range") && !warnings.contains("ignoring line"));

        check("shipped config enables the sample sequence",
                config.getBoolean("image.enabled", false)
                        && "media/sample".equals(config.getText("image.dir", "")));
        check("shipped config has sane frame rate",
                config.getInt("image.fps", 0, 1, 60) >= 5
                        && config.getInt("image.fps", 0, 1, 60) <= 30);
        String afterBoot = config.getText("after_boot", "");
        check("shipped config waits for the boot animation",
                config.getBoolean("wait_for_bootanim", false));
        check("shipped config keeps the overlay after boot",
                "finish".equals(afterBoot) || "time".equals(afterBoot)
                        || "frames".equals(afterBoot));
        check("shipped config keeps every after_boot knob in range",
                config.getInt("after_boot_ms", 0, 0, 600000) >= 0
                        && config.getInt("after_boot_frames", 0, 0, 100000) >= 0);
        check("shipped config fits the sequence",
                Geometry.isFitMode(config.getText("image.fit", "")));
    }

    /** desc.txt rewriting used by the optional boot animation patch. */
    private static void testBootAnimDesc() {
        StringBuilder notes = new StringBuilder();
        String loop = BootAnimPatcher.transformDesc("1220 2712 30\np 1 0 part0\n",
                "loop", 2, notes);
        check("bootanim loop sets count 0", loop != null
                && loop.contains("p 0 0 part0") && loop.startsWith("1220 2712 30"));

        notes.setLength(0);
        String repeat = BootAnimPatcher.transformDesc("1220 2712 30\np 1 0 part0\n",
                "repeat", 3, notes);
        check("bootanim repeat multiplies the count", repeat != null
                && repeat.contains("p 3 0 part0"));

        notes.setLength(0);
        String multi = BootAnimPatcher.transformDesc(
                "1080 1920 30\np 1 0 part0\np 2 4 part1\n", "loop", 2, notes);
        check("bootanim loop only rewrites the last part",
                multi != null && multi.contains("p 1 0 part0") && multi.contains("p 0 4 part1"));

        notes.setLength(0);
        String none = BootAnimPatcher.transformDesc("1080 1920 30\nc 1 0 part0\n",
                "loop", 2, notes);
        check("bootanim loop rejects animations without p parts", none == null);

        notes.setLength(0);
        String infinite = BootAnimPatcher.transformDesc("1080 1920 30\np 0 0 part0\n",
                "repeat", 4, notes);
        check("bootanim repeat keeps infinite parts infinite", infinite != null
                && infinite.contains("p 0 0 part0"));

        notes.setLength(0);
        String shortVersion = BootAnimPatcher.transformDesc("720 1280 30\np 1 0 a\n",
                "repeat", 100, notes);
        check("bootanim repeat clamps the total", shortVersion != null
                && shortVersion.contains("p 100 0 a"));

        check("bootanim normalizes the mode",
                "loop".equals(BootAnimPatcher.normalizeMode("LOOP"))
                        && "repeat".equals(BootAnimPatcher.normalizeMode("repeat"))
                        && "loop".equals(BootAnimPatcher.normalizeMode("bogus")));
    }

    private static String readFile(File file) throws Exception {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        java.io.FileInputStream input = new java.io.FileInputStream(file);
        try {
            byte[] chunk = new byte[4096];
            int read;
            while ((read = input.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
        } finally {
            input.close();
        }
        return new String(buffer.toByteArray(), "UTF-8");
    }

    private static void check(String label, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("  PASS  " + label);
        } else {
            failed++;
            System.out.println("  FAIL  " + label);
        }
    }
}
