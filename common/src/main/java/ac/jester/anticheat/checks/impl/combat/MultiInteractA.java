package ac.jester.anticheat.checks.impl.combat;

import ac.jester.anticheat.checks.Check;
import ac.jester.anticheat.checks.CheckData;
import ac.jester.anticheat.checks.type.PostPredictionCheck;
import ac.jester.anticheat.player.GrimPlayer;
import ac.jester.anticheat.utils.anticheat.update.PredictionComplete;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientAttack;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientSpectateEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;

@CheckData(name = "MultiInteractA", description = "Interacted with multiple entities in the same tick", experimental = true)
public class MultiInteractA extends Check implements PostPredictionCheck {
    private final ArrayList<String> flags = new ArrayList<>();
    private int lastEntity;
    private boolean lastSneaking;
    private boolean hasInteracted = false;
    private boolean hasInteractedWithSneak = false;
    private int consecutiveBadTicks = 0;
    private static final int MIN_CONSECUTIVE = 2;

    public MultiInteractA(final GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity packet = new WrapperPlayClientInteractEntity(event);
            onInteract(event, packet.getEntityId(), packet.isSneaking().orElse(null));
        }

        if (event.getPacketType() == PacketType.Play.Client.ATTACK) {
            WrapperPlayClientAttack packet = new WrapperPlayClientAttack(event);
            onInteract(event, packet.getEntityId(), null);
        }

        if (event.getPacketType() == PacketType.Play.Client.SPECTATE_ENTITY) {
            WrapperPlayClientSpectateEntity packet = new WrapperPlayClientSpectateEntity(event);
            if (!packet.hasEntityId()) return;
            onInteract(event, packet.getEntityId(), null);
        }

        if (!player.cameraEntity.isSelf() || isTickPacket(event.getPacketType())) {
            hasInteracted = false;
            hasInteractedWithSneak = false;
        }
    }

    private void onInteract(PacketReceiveEvent event, int entity, @Nullable Boolean sneaking) {
        boolean isSneaking = hasInteractedWithSneak && sneaking != null ? sneaking : lastSneaking;

        if (hasInteracted && (entity != lastEntity || isSneaking != lastSneaking)) {
            String verbose = "lastEntity=" + lastEntity + ", entity=" + entity
                    + ", lastSneaking=" + lastSneaking + ", sneaking=" + isSneaking
                    + ", consecutive=" + (consecutiveBadTicks + 1);
            if (!player.canSkipTicks()) {
                consecutiveBadTicks++;
                if (consecutiveBadTicks >= MIN_CONSECUTIVE) {
                    if (flagAndAlert(verbose) && shouldModifyPackets()) {
                        event.setCancelled(true);
                        player.onPacketCancel();
                    }
                    consecutiveBadTicks = 0;
                }
            } else {
                flags.add(verbose);
            }
        } else if (hasInteracted) {
            consecutiveBadTicks = 0;
        }

        lastEntity = entity;
        if (sneaking != null) {
            lastSneaking = sneaking;
            hasInteractedWithSneak = true;
        }
        hasInteracted = true;
    }

    @Override
    public void onPredictionComplete(PredictionComplete predictionComplete) {
        if (!player.canSkipTicks()) return;

        if (player.isTickingReliablyFor(3)) {
            for (String verbose : flags) {
                flagAndAlert(verbose);
            }
        }

        flags.clear();
    }
}
