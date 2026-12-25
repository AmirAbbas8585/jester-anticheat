package ac.jester.anticheat.checks.impl.breaking;

import ac.grim.grimac.api.config.ConfigManager;
import ac.jester.anticheat.checks.Check;
import ac.jester.anticheat.checks.CheckData;
import ac.jester.anticheat.checks.type.BlockBreakCheck;
import ac.jester.anticheat.hooks.ExemptionProvider;
import ac.jester.anticheat.player.GrimPlayer;
import com.github.retrooper.packetevents.util.Vector3i;
import ac.jester.anticheat.utils.anticheat.update.BlockBreak;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.player.GameMode;

import java.util.ArrayDeque;

@CheckData(name = "VeinMiner", description = "Breaking many distinct block positions per second")
public final class VeinMiner extends Check implements BlockBreakCheck {
    private int maxBps = 8;
    private int minConsecutive = 2;
    private final ArrayDeque<Long> breakTimestamps = new ArrayDeque<>();
    private Vector3i lastCountedPos = null;
    private int consecutiveBursts = 0;
    private long lastBurstTime = 0L;

    public VeinMiner(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onBlockBreak(BlockBreak blockBreak) {
        if (blockBreak.action != DiggingAction.FINISHED_DIGGING) return;
        if (player.gamemode == GameMode.CREATIVE || player.gamemode == GameMode.SPECTATOR) return;
        if (!player.isTickingReliablyFor(3)) return;
        if (player.getTransactionPing() > 400) return;
        if (ExemptionProvider.safe().hasRecentCustomBlockBreak(player)) return;

        if (blockBreak.position.equals(lastCountedPos)) return;
        lastCountedPos = blockBreak.position;

        long now = System.currentTimeMillis();
        breakTimestamps.addLast(now);

        while (!breakTimestamps.isEmpty() && now - breakTimestamps.peekFirst() > 1000L) {
            breakTimestamps.pollFirst();
        }

        int bps = breakTimestamps.size();
        if (bps > maxBps) {
            if (bps >= maxBps * 2) {
                Vector3i pos = blockBreak.position;
                if (flagAndAlert(String.format("bps=%d max=%d pos=%d,%d,%d",
                        bps, maxBps, pos.getX(), pos.getY(), pos.getZ()))) {
                    breakTimestamps.clear();
                    consecutiveBursts = 0;
                }
                return;
            }

            if (now - lastBurstTime > 3000L) {
                consecutiveBursts = 0;
            }
            lastBurstTime = now;
            consecutiveBursts++;
            breakTimestamps.clear();

            if (consecutiveBursts >= minConsecutive) {
                Vector3i pos = blockBreak.position;
                if (flagAndAlert(String.format("bps=%d max=%d bursts=%d pos=%d,%d,%d",
                        bps, maxBps, consecutiveBursts, pos.getX(), pos.getY(), pos.getZ()))) {
                    consecutiveBursts = 0;
                }
            }
        }
    }

    @Override
    public void onReload(ConfigManager config) {
        maxBps = Math.max(1, config.getIntElse("VeinMiner.max-bps", 8));
        minConsecutive = Math.max(1, config.getIntElse("VeinMiner.min-consecutive", 2));
    }
}
