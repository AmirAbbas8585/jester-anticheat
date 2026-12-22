package ac.jester.anticheat.manager;

import ac.jester.anticheat.manager.init.start.StartableInitable;
import ac.jester.anticheat.manager.init.stop.StoppableInitable;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class ServerStall implements StartableInitable, StoppableInitable {
    private static final long BEAT_MILLIS = 50;
    private static final long THRESHOLD = TimeUnit.MILLISECONDS.toNanos(250);

    private ScheduledExecutorService executor;
    private volatile Beat beat = new Beat();

    @Override
    public void start() {
        Beat beat = new Beat();
        this.beat = beat;
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "jester-server-stall");
            t.setDaemon(true);
            return t;
        });
        executor.scheduleWithFixedDelay(beat, 0, BEAT_MILLIS, TimeUnit.MILLISECONDS);
    }

    @Override
    public void stop() {
        if (executor != null) executor.shutdownNow();
    }

    public boolean hasStalledSince(long time) {
        Beat beat = this.beat;
        return System.nanoTime() - beat.last >= THRESHOLD || beat.endedAt - time > 0;
    }

    private static class Beat implements Runnable {
        private volatile long last = System.nanoTime();
        private volatile long endedAt = last - TimeUnit.MINUTES.toNanos(1);

        @Override
        public void run() {
            long now = System.nanoTime();
            if (now - last >= THRESHOLD) endedAt = now;
            last = now;
        }
    }
}
