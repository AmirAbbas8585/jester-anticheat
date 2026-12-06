package ac.jester.anticheat.checks.impl.combat;

import ac.grim.grimac.api.config.ConfigManager;
import ac.jester.anticheat.checks.Check;
import ac.jester.anticheat.checks.CheckData;
import ac.jester.anticheat.checks.type.PacketCheck;
import ac.jester.anticheat.player.GrimPlayer;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUseItem;

@CheckData(name = "FastBow", description = "Releasing bow before minimum charge time")
public final class FastBow extends Check implements PacketCheck {
    private long bowDrawStartMs = 0L;
    private int minChargeMs = 45;
    private int minConsecutive = 3;
    private int consecutiveFast = 0;

    public FastBow(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onReload(ConfigManager config) {
        minChargeMs = config.getIntElse("FastBow.min-charge-ms", 45);
        minConsecutive = Math.max(1, config.getIntElse("FastBow.min-consecutive", 3));
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!PacketEvents.getAPI().getServerManager().getVersion().isNewerThanOrEquals(ServerVersion.V_1_9)) return;

        if (event.getPacketType() == PacketType.Play.Client.USE_ITEM) {
            if (player.gamemode == GameMode.CREATIVE || player.gamemode == GameMode.SPECTATOR) {
                bowDrawStartMs = 0L;
                return;
            }
            InteractionHand hand = new WrapperPlayClientUseItem(event).getHand();
            ItemStack item = hand == InteractionHand.MAIN_HAND
                    ? player.inventory.getHeldItem()
                    : player.inventory.getOffHand();
            if (item != null && item.is(ItemTypes.BOW)) {
                bowDrawStartMs = System.currentTimeMillis();
            }
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_DIGGING) {
            WrapperPlayClientPlayerDigging dig = new WrapperPlayClientPlayerDigging(event);
            if (dig.getAction() != DiggingAction.RELEASE_USE_ITEM) return;
            if (bowDrawStartMs == 0L) return;

            long chargeTime = System.currentTimeMillis() - bowDrawStartMs;
            bowDrawStartMs = 0L;

            if (player.gamemode == GameMode.CREATIVE || player.gamemode == GameMode.SPECTATOR) return;
            if (!isHoldingBow()) return;
            if (!player.isTickingReliablyFor(3)) return;
            if (player.getTransactionPing() > 500) return;

            if (chargeTime < minChargeMs) {
                consecutiveFast++;
                if (consecutiveFast >= minConsecutive) {
                    flagAndAlert(String.format("charge=%dms min=%dms consecutive=%d ping=%dms",
                            chargeTime, minChargeMs, consecutiveFast, player.getTransactionPing()));
                    consecutiveFast = 0;
                }
            } else {
                consecutiveFast = 0;
            }
        }

        if (event.getPacketType() == PacketType.Play.Client.HELD_ITEM_CHANGE) {
            bowDrawStartMs = 0L;
        }
    }

    private boolean isHoldingBow() {
        var main = player.inventory.getHeldItem();
        var off = player.inventory.getOffHand();
        return (main != null && main.is(ItemTypes.BOW)) || (off != null && off.is(ItemTypes.BOW));
    }
}
