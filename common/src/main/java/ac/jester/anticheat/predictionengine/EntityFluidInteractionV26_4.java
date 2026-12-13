package ac.jester.anticheat.predictionengine;

import ac.jester.anticheat.player.GrimPlayer;
import ac.jester.anticheat.utils.enums.FluidTag;
import ac.jester.anticheat.utils.math.Vector3dm;
import ac.jester.anticheat.utils.math.VectorUtils;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;

public class EntityFluidInteractionV26_4 extends EntityFluidInteractionV26_3 {
    public EntityFluidInteractionV26_4(final GrimPlayer player, final FluidTag... fluids) {
        super(player, fluids);
    }

    @Override
    protected Tracker getCurrentTracker(final Tracker tracker) {
        return tracker;
    }

    @Override
    public void applyCurrents(final GrimPlayer entity, final boolean fastFlow) {
        Vector3dm impulse = new Vector3dm();
        boolean hasCurrent = false;
        for (Tracker tracker : this.fluidTrackers.values()) {
            CurrentAccumulator accumulator = tracker.getCurrent();
            FluidProperties properties = FluidProperties.of(tracker.getFluidType());
            if (accumulator == null || properties == null) continue;

            Vector3dm current = accumulator.getImpulse(entity, properties.flowScale(fastFlow));
            if (current != null) {
                impulse = impulse.add(current);
                hasCurrent = true;
            }
        }

        if (!hasCurrent) return;

        entity.baseTickAddWaterPushing(impulse);
        double movedX = entity.clientVelocity.getX() + impulse.getX();
        double movedZ = entity.clientVelocity.getZ() + impulse.getZ();
        double length = impulse.length();
        if (movedX * movedX + movedZ * movedZ < 9.0E-6 && length > 1.0E-5F && length < 0.0045000000000000005) {
            impulse = VectorUtils.normalize(ClientVersion.V_26_1, impulse).multiply(0.0045000000000000005);
        }

        entity.baseTickAddVector(impulse);
    }
}
