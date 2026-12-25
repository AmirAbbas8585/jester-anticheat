package ac.jester.anticheat.checks.impl.combat;

import ac.grim.grimac.api.config.ConfigManager;
import ac.jester.anticheat.checks.Check;
import ac.jester.anticheat.checks.CheckData;
import ac.jester.anticheat.checks.type.PacketCheck;
import ac.jester.anticheat.player.GrimPlayer;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemConsumable;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUseItem;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityStatus;

@CheckData(name = "FastUse", description = "Using consumable items faster than vanilla minimum timing")
public final class FastUse extends Check implements PacketCheck {
    private static final int STATUS_FINISHED_USING_ITEM = 9;

    private volatile long useStartMs = 0L;
    private volatile int expectedUseMs = 1600;
    private volatile boolean trackingUse = false;
    private int minUseMs = 1350;
    private int minConsecutive = 2;
    private int consecutiveFast = 0;

    public FastUse(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onReload(ConfigManager config) {
        minUseMs = config.getIntElse("FastUse.min-use-ms", 1350);
        minConsecutive = Math.max(1, config.getIntElse("FastUse.min-consecutive", 2));
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!PacketEvents.getAPI().getServerManager().getVersion().isNewerThanOrEquals(ServerVersion.V_1_9)) return;

        if (event.getPacketType() == PacketType.Play.Client.USE_ITEM) {
            if (player.gamemode == GameMode.CREATIVE || player.gamemode == GameMode.SPECTATOR) {
                trackingUse = false;
                return;
            }
            InteractionHand hand = new WrapperPlayClientUseItem(event).getHand();
            ItemStack item = hand == InteractionHand.MAIN_HAND
                    ? player.inventory.getHeldItem()
                    : player.inventory.getOffHand();
            if (isConsumable(item)) {
                trackingUse = true;
                useStartMs = System.currentTimeMillis();
                expectedUseMs = resolveExpectedDurationMs(item);
            } else {
                trackingUse = false;
            }
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.HELD_ITEM_CHANGE) {
            trackingUse = false;
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_DIGGING) {
            WrapperPlayClientPlayerDigging dig = new WrapperPlayClientPlayerDigging(event);
            if (dig.getAction() == DiggingAction.RELEASE_USE_ITEM
                    || dig.getAction() == DiggingAction.CANCEL_USE_ITEM) {
                trackingUse = false;
            }
        }
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.getPacketType() == PacketType.Play.Server.RESPAWN
                || event.getPacketType() == PacketType.Play.Server.JOIN_GAME) {
            trackingUse = false;
            return;
        }
        if (event.getPacketType() != PacketType.Play.Server.ENTITY_STATUS) return;
        if (!trackingUse) return;

        WrapperPlayServerEntityStatus status = new WrapperPlayServerEntityStatus(event);
        if (status.getEntityId() != player.entityID || status.getStatus() != STATUS_FINISHED_USING_ITEM) return;

        trackingUse = false;
        long elapsed = System.currentTimeMillis() - useStartMs;

        if (player.gamemode == GameMode.CREATIVE || player.gamemode == GameMode.SPECTATOR) return;
        if (!player.isTickingReliablyFor(3)) return;
        if (player.getTransactionPing() > 500) return;

        int requiredMs = Math.min(minUseMs, (int) (expectedUseMs * 0.75));
        if (requiredMs <= 200) return;

        if (elapsed < requiredMs) {
            consecutiveFast++;
            if (consecutiveFast >= minConsecutive) {
                flagAndAlert(String.format("elapsed=%dms min=%dms consecutive=%d ping=%dms",
                        elapsed, requiredMs, consecutiveFast, player.getTransactionPing()));
                consecutiveFast = 0;
            }
        } else {
            consecutiveFast = 0;
        }
    }

    private static boolean isConsumable(ItemStack item) {
        if (item == null || item.isEmpty()) return false;
        if (item.getComponentOr(ComponentTypes.CONSUMABLE, null) != null) return true;
        if (item.getComponentOr(ComponentTypes.FOOD, null) != null) return true;
        var type = item.getType();
        return type == ItemTypes.POTION
                || type == ItemTypes.MILK_BUCKET
                || type == ItemTypes.HONEY_BOTTLE
                || type == ItemTypes.OMINOUS_BOTTLE
                || type.hasAttribute(ItemTypes.ItemAttribute.EDIBLE);
    }

    private static int resolveExpectedDurationMs(ItemStack item) {
        ItemConsumable consumable = item.getComponentOr(ComponentTypes.CONSUMABLE, null);
        if (consumable != null) {
            return Math.max(0, (int) (consumable.getConsumeSeconds() * 1000f));
        }
        var type = item.getType();
        if (type == ItemTypes.DRIED_KELP) return 800;
        if (type == ItemTypes.HONEY_BOTTLE) return 2000;
        return 1600;
    }
}
