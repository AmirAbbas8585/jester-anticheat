package ac.jester.anticheat.platform.bukkit.listeners;

import ac.jester.anticheat.GrimAPI;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class FreezeListener implements Listener {
    private record FreezeAnchor(long token, Location location) {}

    private final Map<UUID, FreezeAnchor> frozenLocations = new ConcurrentHashMap<>();

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        long token = GrimAPI.INSTANCE.getFreezeManager().getFreezeToken(uuid);
        if (token == 0L) {
            frozenLocations.remove(uuid);
            return;
        }

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;

        if (from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ()) {
            return;
        }

        FreezeAnchor anchor = frozenLocations.compute(uuid, (k, existing) -> {
            if (existing == null || existing.token() != token
                    || !Objects.equals(existing.location().getWorld(), to.getWorld())) {
                return new FreezeAnchor(token, from.clone());
            }
            return existing;
        });

        Location target = anchor.location().clone();
        target.setYaw(to.getYaw());
        target.setPitch(to.getPitch());
        event.setTo(target);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        if (!GrimAPI.INSTANCE.getFreezeManager().isFrozen(uuid)) return;

        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        if (cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                || cause == PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT
                || cause == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL
                || cause == PlayerTeleportEvent.TeleportCause.END_PORTAL) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        frozenLocations.remove(uuid);
        GrimAPI.INSTANCE.getFreezeManager().unfreeze(uuid);
    }
}
