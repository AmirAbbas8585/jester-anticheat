package ac.jester.anticheat.checks.impl.player;

import ac.grim.grimac.api.config.ConfigManager;
import ac.jester.anticheat.checks.Check;
import ac.jester.anticheat.checks.CheckData;
import ac.jester.anticheat.checks.type.PacketCheck;
import ac.jester.anticheat.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.item.HashedStack;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClickWindow;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.Optional;

@CheckData(name = "ChestStealer", description = "Clicking container slots at superhuman speed")
public final class ChestStealer extends Check implements PacketCheck {
    private int maxCps = 22;
    private int minIntervalMs = 40;
    private int burstThreshold = 8;

    private final ArrayDeque<Long> clickTimes = new ArrayDeque<>();
    private long lastClickTime = 0L;
    private int consecutiveFastClicks = 0;

    public ChestStealer(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onReload(ConfigManager config) {
        maxCps = config.getIntElse("ChestStealer.max-cps", 22);
        minIntervalMs = config.getIntElse("ChestStealer.min-interval-ms", 40);
        burstThreshold = config.getIntElse("ChestStealer.burst-threshold", 8);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.CLICK_WINDOW) return;

        WrapperPlayClientClickWindow click = new WrapperPlayClientClickWindow(event);
        int windowId = player.inventory.getOpenWindowID();
        if (windowId == 0 || click.getWindowId() == 0) {
            resetState();
            return;
        }

        int slot = click.getSlot();
        if (slot == -1 || slot == -999) return;

        WrapperPlayClientClickWindow.WindowClickType clickType = click.getWindowClickType();
        if (clickType == WrapperPlayClientClickWindow.WindowClickType.QUICK_CRAFT
                || clickType == WrapperPlayClientClickWindow.WindowClickType.PICKUP_ALL) {
            return;
        }
        if (clickType == WrapperPlayClientClickWindow.WindowClickType.QUICK_MOVE) {
            ItemStack carried = player.inventory.inventory.getCarried();
            if (carried != null && !carried.isEmpty() && isSameItemQuickMove(click, carried)) {
                return;
            }
        }

        long now = System.currentTimeMillis();

        if (lastClickTime != 0L) {
            long interval = now - lastClickTime;
            if (interval < minIntervalMs) {
                consecutiveFastClicks++;
                if (consecutiveFastClicks >= burstThreshold && player.isTickingReliablyFor(3)) {
                    flagAndAlert(String.format("burst=%d interval=%dms min=%dms",
                            consecutiveFastClicks, interval, minIntervalMs));
                    consecutiveFastClicks = 0;
                }
            } else {
                consecutiveFastClicks = 0;
            }
        }
        lastClickTime = now;

        clickTimes.addLast(now);
        while (!clickTimes.isEmpty() && now - clickTimes.peekFirst() > 1000L) {
            clickTimes.pollFirst();
        }

        int cps = clickTimes.size();
        if (cps > maxCps && player.isTickingReliablyFor(3)) {
            if (flagAndAlert(String.format("cps=%d max=%d window=%d", cps, maxCps, windowId))) {
                clickTimes.clear();
                consecutiveFastClicks = 0;
            }
        }
    }

    private static boolean isSameItemQuickMove(WrapperPlayClientClickWindow click, ItemStack carried) {
        ItemType carriedType = carried.getType();
        Map<Integer, Optional<HashedStack>> hashedSlots = click.getHashedSlots();
        if (hashedSlots != null && !hashedSlots.isEmpty()) {
            boolean sawItem = false;
            for (Optional<HashedStack> opt : hashedSlots.values()) {
                if (opt != null && opt.isPresent()) {
                    if (opt.get().getItem() != carriedType) return false;
                    sawItem = true;
                }
            }
            return sawItem;
        }
        Optional<Map<Integer, ItemStack>> slots = click.getSlots();
        if (slots.isPresent() && !slots.get().isEmpty()) {
            boolean sawItem = false;
            for (ItemStack stack : slots.get().values()) {
                if (stack != null && !stack.isEmpty()) {
                    if (stack.getType() != carriedType) return false;
                    sawItem = true;
                }
            }
            return sawItem;
        }
        ItemStack clickedItem = click.getCarriedItemStack();
        return clickedItem != null && !clickedItem.isEmpty() && clickedItem.getType() == carriedType;
    }

    private void resetState() {
        clickTimes.clear();
        lastClickTime = 0L;
        consecutiveFastClicks = 0;
    }
}
