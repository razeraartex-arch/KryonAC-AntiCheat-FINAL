package com.kryonac.kryonAC.prediction.velocity;

import com.kryonac.kryonAC.prediction.MovementInput;
import com.kryonac.kryonAC.prediction.PacketInputState;
import com.kryonac.kryonAC.prediction.PredictionResult;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Replays a recorded movement trace (CSV exported from kryonac_movement_trace) through the engine.
 * Run with -Dtrace.csv=<file> and -Dtrace.player=<name>; skipped when no file is given.
 */
class TraceReplayTest {

    @Test
    void replayTrace() throws Exception {
        String file = System.getProperty("trace.csv");
        if (file == null) return;
        String player = System.getProperty("trace.player");
        double threshold = Double.parseDouble(System.getProperty("trace.threshold", "0.03"));
        boolean verbose = Boolean.getBoolean("trace.verbose");
        List<String> lines = Files.readAllLines(Path.of(file));

        VelocityPredictionEngine engine = new VelocityPredictionEngine();
        VelocityState state = new VelocityState();
        double[] prev = null;
        int ticks = 0, over = 0;
        double worst = 0;
        for (String line : lines) {
            String[] p = line.split(",");
            if (player != null && !p[0].equals(player)) continue;
            long ts = Long.parseLong(p[1]);
            double x = Double.parseDouble(p[2]), y = Double.parseDouble(p[3]), z = Double.parseDouble(p[4]);
            boolean g = p[5].equals("1");
            boolean w = p[6].equals("1"), a = p[7].equals("1"), s = p[8].equals("1"), d = p[9].equals("1");
            boolean jump = p[10].equals("1"), sneak = p[11].equals("1"), sprint = p[12].equals("1");
            double friction = Double.parseDouble(p[13]);
            boolean keys = w || a || s || d;
            if (prev == null || Math.abs(x - prev[0]) > 3 || Math.abs(z - prev[2]) > 3 || Math.abs(y - prev[1]) > 6) {
                state.reset(x, y, z, g);
                prev = new double[]{x, y, z};
                continue;
            }
            double dx = x - prev[0], dy = y - prev[1], dz = z - prev[2];
            if (Math.abs(dx) < 1.0E-9 && Math.abs(dy) < 1.0E-9 && Math.abs(dz) < 1.0E-9) continue; // the service skips no-move packets
            PacketInputState pkt = new PacketInputState(true, g, w, s, a, d, jump, sneak, sprint, 0f, keys ? 1.0 : 0.0);
            MovementInput in = new MovementInput(g, sprint, sneak, false, false, false, false, false,
                    0, 0, 0, false, false, false, 1.0, 1.0, 0.0, pkt, friction, 0.1);
            PredictionResult r = engine.validate(state, in, dx, dy, dz);
            engine.advance(state, in, x, y, z, dx, dy, dz);
            ticks++;
            if (r.horizontalOffset() > threshold || r.verticalOffset() > 0.0) {
                over++;
                worst = Math.max(worst, Math.max(r.horizontalOffset(), r.verticalOffset()));
                if (verbose) {
                    System.out.printf("TRACE %d off=%.3f offV=%.3f dy=%+.3f g=%s jump=%s | %s%n", ts % 100000, r.horizontalOffset(), r.verticalOffset(), dy, g, jump, r.detail());
                }
            }
            prev = new double[]{x, y, z};
        }
        System.out.printf("REPLAY player=%s ticks=%d over(%.3f)=%d worst=%.3f%n", player, ticks, threshold, over, worst);
    }
}
