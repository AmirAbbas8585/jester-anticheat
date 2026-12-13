package ac.jester.anticheat.platform.bukkit.gui;

import ac.jester.anticheat.GrimAPI;
import ac.jester.anticheat.database.DatabaseManager;
import ac.jester.anticheat.platform.api.player.PlatformPlayer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ViolationLogGui implements Listener {
    private static final int PAGE_SIZE = 45;
    private static final String ACCENT = "§x§d§4§a§3§7§3";
    private static final String SKY    = "§x§9§e§c§5§f§e";
    private static final String CORAL  = "§x§e§0§7§a§7§a";
    private static final String TEXT   = "§x§e§5§e§7§e§b";
    private static final String MUTED  = "§x§9§c§a§3§a§f";
    private static final String SLATE  = "§x§5§a§6§2§7§0";
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private static final class LogHolder implements InventoryHolder {
        final String target;
        final int page;
        Inventory inventory;

        LogHolder(String target, int page) {
            this.target = target;
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(UUID viewerUuid, String targetName, int page) {
        if (!DatabaseManager.isEnabled()) {
            Player viewer = Bukkit.getPlayer(viewerUuid);
            if (viewer != null) viewer.sendMessage("§cDatabase is disabled — no logs available.");
            return;
        }

        DatabaseManager.fetchViolations(targetName, PAGE_SIZE + 1, page * PAGE_SIZE).thenAccept(entries -> {
            PlatformPlayer platformViewer = GrimAPI.INSTANCE.getPlatformPlayerFactory().getFromUUID(viewerUuid);
            if (platformViewer == null) return;
            GrimAPI.INSTANCE.getScheduler().getEntityScheduler().execute(
                    platformViewer, GrimAPI.INSTANCE.getGrimPlugin(), () -> {
                        Player viewer = Bukkit.getPlayer(viewerUuid);
                        if (viewer == null) return;

                        boolean hasNext = entries.size() > PAGE_SIZE;
                        List<DatabaseManager.ViolationEntry> pageEntries =
                                hasNext ? entries.subList(0, PAGE_SIZE) : entries;

                        LogHolder holder = new LogHolder(targetName, page);
                        Inventory inv = Bukkit.createInventory(holder, 54,
                                ACCENT + "ᴊᴇꜱᴛᴇʀ " + SLATE + "» " + TEXT + "Logs: " + SKY + targetName + SLATE + " (page " + (page + 1) + ")");
                        holder.inventory = inv;

                        int slot = 0;
                        for (DatabaseManager.ViolationEntry entry : pageEntries) {
                            inv.setItem(slot++, buildEntryItem(entry));
                        }

                        if (pageEntries.isEmpty()) {
                            inv.setItem(22, named(Material.BARRIER, CORAL + "No logged violations",
                                    List.of(MUTED + "Nothing recorded for " + SKY + targetName)));
                        }

                        if (page > 0) {
                            inv.setItem(45, named(Material.ARROW, ACCENT + "Previous page", List.of()));
                        }
                        if (hasNext) {
                            inv.setItem(53, named(Material.ARROW, ACCENT + "Next page", List.of()));
                        }

                        viewer.openInventory(inv);
                    }, null, 0);
        });
    }

    private static ItemStack buildEntryItem(DatabaseManager.ViolationEntry entry) {
        List<String> lore = new ArrayList<>();
        lore.add(MUTED + "Violations: " + ACCENT + "x" + (int) entry.vl);
        lore.add(MUTED + "Ping: " + TEXT + entry.ping + "ms  " + MUTED + "TPS: " + TEXT + String.format("%.1f", entry.tps));
        lore.add(MUTED + "Time: " + TEXT + DATE.format(Instant.ofEpochMilli(entry.flaggedAt)));
        if (entry.verbose != null && !entry.verbose.isEmpty()) {
            lore.add("");
            String verbose = entry.verbose;
            for (int i = 0; i < verbose.length() && i < 120; i += 40) {
                lore.add(SLATE + verbose.substring(i, Math.min(verbose.length(), i + 40)));
            }
        }
        return named(Material.PAPER, CORAL + entry.checkName, lore);
    }

    private static ItemStack named(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (!lore.isEmpty()) meta.setLore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof LogHolder holder)) return;
        event.setCancelled(true);

        if (event.getClickedInventory() != event.getInventory()) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() != Material.ARROW) return;

        int slot = event.getSlot();
        if (slot == 45 && holder.page > 0) {
            open(event.getWhoClicked().getUniqueId(), holder.target, holder.page - 1);
        } else if (slot == 53) {
            open(event.getWhoClicked().getUniqueId(), holder.target, holder.page + 1);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof LogHolder) {
            event.setCancelled(true);
        }
    }
}
