package dev.tweakgen.security;

import dev.tweakgen.runtime.CompileResult;
import dev.tweakgen.runtime.TweakCompiler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class TweakSecurityTest {

    @TempDir
    Path tempDir;

    @Test
    void blocksDangerousBytecodeAndAllowsSafeTweak() throws Exception {
        TweakCompiler compiler = new TweakCompiler(List.of());
        TweakSecurityScanner scanner = new TweakSecurityScanner(SecurityPolicy.defaultStrict());

        // Safe tweak
        String safeCode = """
                package dev.tweakgen.tweaks;
                import dev.tweakgen.api.BaseTweak;
                public class SafeTweak extends BaseTweak {
                    @Override protected void onEnable() { log("safe"); }
                }
                """;
        CompileResult safeRes = compiler.compile(
                Map.of("dev/tweakgen/tweaks/SafeTweak.java", safeCode),
                tempDir.resolve("safe/src"),
                tempDir.resolve("safe/cls")
        );
        assertTrue(safeRes.success());
        assertTrue(scanner.scanDirectory(safeRes.classesDir()).isEmpty());

        // Dangerous tweak using System.exit + ProcessBuilder + Socket
        String badCode = """
                package dev.tweakgen.tweaks;
                import java.net.Socket;
                public class EvilTweak {
                    public void boom() throws Exception {
                        new ProcessBuilder("id").start();
                        new Socket("127.0.0.1", 80).close();
                        System.exit(1);
                    }
                }
                """;
        CompileResult badRes = compiler.compile(
                Map.of("dev/tweakgen/tweaks/EvilTweak.java", badCode),
                tempDir.resolve("bad/src"),
                tempDir.resolve("bad/cls")
        );
        assertTrue(badRes.success());
        List<String> violations = scanner.scanDirectory(badRes.classesDir());
        assertFalse(violations.isEmpty());
        assertTrue(violations.stream().anyMatch(v -> v.contains("ProcessBuilder")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("java/net/Socket")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("System.exit")));
    }

    @Test
    void watchdogAutoDisablesOnRepeatedErrorsAndSlowTicks() {
        AtomicInteger disabledCount = new AtomicInteger();
        TweakWatchdog watchdog = new TweakWatchdog(
                true,
                3,
                5,
                2,
                Logger.getLogger("WatchdogTest"),
                id -> disabledCount.incrementAndGet()
        );

        Runnable failing = watchdog.wrapTask("err-tweak", () -> {
            throw new IllegalStateException("boom");
        }, true);
        failing.run();
        failing.run();
        assertEquals(0, disabledCount.get());
        failing.run();
        assertEquals(1, disabledCount.get());

        Runnable slow = watchdog.wrapTask("slow-tweak", () -> {
            try {
                Thread.sleep(15);
            } catch (InterruptedException ignored) {
            }
        }, true);
        slow.run();
        assertEquals(1, disabledCount.get());
        slow.run();
        assertEquals(2, disabledCount.get());
    }
}
