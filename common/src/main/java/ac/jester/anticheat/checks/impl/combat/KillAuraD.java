package ac.jester.anticheat.checks.impl.combat;

import ac.grim.grimac.api.config.ConfigManager;
import ac.jester.anticheat.checks.Check;
import ac.jester.anticheat.checks.CheckData;
import ac.jester.anticheat.checks.type.PacketCheck;
import ac.jester.anticheat.player.GrimPlayer;
import ac.jester.anticheat.utils.data.packetentity.PacketEntity;
import ac.jester.anticheat.utils.data.packetentity.dragon.PacketEntityEnderDragonPart;
import ac.jester.anticheat.utils.nmsutil.BoundingBoxSize;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.attribute.Attributes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;

@CheckData(name = "KillAura", configName = "KillAuraD",
        description = "Attacking entity while looking significantly away from it (angle check)")
public final class KillAuraD extends Check implements PacketCheck {
    private double maxAngleDeg = 135.0;
    private int maxPingMs = 300;
    private int minConsecutive = 3;

    private int consecutiveBadAngle = 0;

    public KillAuraD(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onReload(ConfigManager config) {
        maxAngleDeg = config.getDoubleElse("KillAuraD.max-angle-deg", 135.0);
        maxPingMs = config.getIntElse("KillAuraD.max-ping", 300);
        minConsecutive = config.getIntElse("KillAuraD.min-consecutive", 3);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        Integer entityId = getAttackedEntityId(event);
        if (entityId == null) return;

        if (!player.isTickingReliablyFor(5)) return;
        if (player.getTransactionPing() > maxPingMs) return;

        PacketEntity entity = player.compensatedEntities.entityMap.get(entityId.intValue());
        if (entity == null) return;
        if (entity instanceof PacketEntityEnderDragonPart || entity.type == EntityTypes.ENDER_DRAGON) return;

        var entityPos = entity.trackedServerPosition.getPos();

        double eyeX = player.x;
        double eyeY = player.y + player.getEyeHeight();
        double eyeZ = player.z;

        double scale = entity.getAttributeValue(Attributes.SCALE);
        double halfW = (BoundingBoxSize.getWidth(player, entity) * scale) / 2.0;
        double closestX = Math.max(entityPos.x - halfW, Math.min(eyeX, entityPos.x + halfW));
        double closestZ = Math.max(entityPos.z - halfW, Math.min(eyeZ, entityPos.z + halfW));

        double dx = closestX - eyeX;
        double dy = entityPos.y + (BoundingBoxSize.getHeight(player, entity) * scale) / 2.0 - eyeY;
        double dz = closestZ - eyeZ;

        double dist3d = Math.sqrt(dx * dx + dy * dy + dz * dz);

        if (dist3d < 3.0 || (dx == 0.0 && dz == 0.0)) {
            consecutiveBadAngle = 0;
            return;
        }

        double expectedYaw = Math.toDegrees(Math.atan2(-dx, dz));

        double yawDiff = player.yaw - expectedYaw;
        yawDiff = ((yawDiff % 360) + 540) % 360 - 180;
        double absYawDiff = Math.abs(yawDiff);

        if (absYawDiff > maxAngleDeg) {
            consecutiveBadAngle++;
            if (consecutiveBadAngle >= minConsecutive) {
                flagAndAlert(String.format("yawDiff=%.1f° max=%.0f° consecutive=%d dist=%.2f ping=%dms",
                        absYawDiff, maxAngleDeg, consecutiveBadAngle, dist3d, player.getTransactionPing()));
                consecutiveBadAngle = 0;
            }
        } else {
            consecutiveBadAngle = 0;
        }
    }
}
