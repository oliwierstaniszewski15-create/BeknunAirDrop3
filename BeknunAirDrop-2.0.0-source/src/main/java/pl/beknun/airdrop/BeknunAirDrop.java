package pl.beknun.airdrop;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.*;

public final class BeknunAirDrop extends JavaPlugin implements Listener {
    private final Set<UUID> guardianIds = new HashSet<>();
    private final Random random = new Random();
    private NamespacedKey guardianKey;
    private NamespacedKey dropKey;
    private Location chestLocation;
    private boolean active;
    private boolean unlocked;
    private int nextWave;
    private BukkitTask monitorTask;
    private BukkitTask fallingTask;
    private long nextAutomaticDropMillis;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        guardianKey = new NamespacedKey(this, "loot_guardian");
        dropKey = new NamespacedKey(this, "airdrop_chest");
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("BeknunAirDrop 2.0.0 enabled.");
        long period = 60L * 20L;
        getServer().getScheduler().runTaskTimer(this, this::automaticCheck, 20L, period);
    }

    @Override
    public void onDisable() {
        if (monitorTask != null) monitorTask.cancel();
        if (fallingTask != null) fallingTask.cancel();
        cleanupGuardians();
    }

    private void automaticCheck() {
        if (active) return;
        if (!getConfig().getBoolean("schedule.enabled", true)) return;
        if (Bukkit.getOnlinePlayers().isEmpty()) return;
        LocalDateTime now = LocalDateTime.now();
        DayOfWeek day = now.getDayOfWeek();
        if (!(day == DayOfWeek.FRIDAY || day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY)) return;
        int hour = now.getHour();
        if (hour < 6 || hour >= 19) return;
        long interval = getConfig().getLong("schedule.interval-minutes", 30) * 60_000L;
        long current = System.currentTimeMillis();
        if (nextAutomaticDropMillis == 0L) nextAutomaticDropMillis = current + interval;
        if (current >= nextAutomaticDropMillis) {
            nextAutomaticDropMillis = current + interval;
            startDrop();
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("beknunairdrop.admin")) {
            sender.sendMessage(ChatColor.RED + "You do not have permission.");
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(ChatColor.YELLOW + "/airdrop start | stop | setspawn | reload");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "start" -> {
                if (active) sender.sendMessage(ChatColor.RED + "An airdrop is already active.");
                else startDrop();
            }
            case "stop" -> {
                if (!active) sender.sendMessage(ChatColor.RED + "There is no active airdrop.");
                else cancelDrop(true);
            }
            case "setspawn" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(ChatColor.RED + "Only a player can use this command.");
                    return true;
                }
                Location l = player.getLocation();
                getConfig().set("spawn.world", l.getWorld().getName());
                getConfig().set("spawn.x", l.getBlockX());
                getConfig().set("spawn.y", l.getBlockY());
                getConfig().set("spawn.z", l.getBlockZ());
                saveConfig();
                sender.sendMessage(ChatColor.GREEN + "Airdrop spawn center saved.");
            }
            case "reload" -> {
                reloadConfig();
                sender.sendMessage(ChatColor.GREEN + "BeknunAirDrop configuration reloaded.");
            }
            default -> sender.sendMessage(ChatColor.YELLOW + "/airdrop start | stop | setspawn | reload");
        }
        return true;
    }

    private void startDrop() {
        if (active) return;
        if (Bukkit.getOnlinePlayers().isEmpty()) {
            getLogger().info("Airdrop skipped: no players online.");
            return;
        }
        Location center = getSpawnCenter();
        if (center == null) {
            Bukkit.broadcastMessage(ChatColor.RED + "AIR DROP ERROR: spawn location is not configured. Use /airdrop setspawn.");
            return;
        }
        active = true;
        unlocked = false;
        nextWave = 0;
        guardianIds.clear();

        int min = Math.max(1, getConfig().getInt("drop.distance-min", 30));
        int max = Math.max(min, getConfig().getInt("drop.distance-max", 70));
        double angle = random.nextDouble() * Math.PI * 2.0;
        double distance = min + random.nextDouble() * (max - min);
        int x = center.getBlockX() + (int) Math.round(Math.cos(angle) * distance);
        int z = center.getBlockZ() + (int) Math.round(Math.sin(angle) * distance);
        World world = center.getWorld();
        int y = world.getHighestBlockYAt(x, z) + 1;
        chestLocation = new Location(world, x, y, z);

        Bukkit.broadcastMessage(ChatColor.GOLD + "AIR DROP HAS SPAWNED!");
        Bukkit.broadcastMessage(ChatColor.YELLOW + "LOCATION: X: " + x + " Y: " + y + " Z: " + z);

        spawnFallingChest();
        monitorTask = Bukkit.getScheduler().runTaskTimer(this, this::monitorGuardians, 20L, 20L);
    }

    private Location getSpawnCenter() {
        String worldName = getConfig().getString("spawn.world", "");
        World world = Bukkit.getWorld(worldName);
        if (world == null || !getConfig().contains("spawn.x")) return null;
        return new Location(world, getConfig().getDouble("spawn.x"),
                getConfig().getDouble("spawn.y"), getConfig().getDouble("spawn.z"));
    }

    private void spawnFallingChest() {
        World world = chestLocation.getWorld();
        int x = chestLocation.getBlockX();
        int z = chestLocation.getBlockZ();
        int groundY = world.getHighestBlockYAt(x, z) + 1;
        Location target = new Location(world, x, groundY, z);
        Location start = target.clone().add(0, Math.max(12, getConfig().getInt("drop.fall-height", 25)), 0);
        FallingBlock falling = world.spawnFallingBlock(start, Material.CHEST.createBlockData());
        falling.setDropItem(false);
        falling.setHurtEntities(false);
        fallingTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (!falling.isValid() || falling.isDead() || falling.getLocation().getY() <= target.getY()) {
                if (falling.isValid()) falling.remove();
                target.getBlock().setType(Material.CHEST, false);
                markChest(target.getBlock());
                chestLocation = target;
                spawnWave();
                if (fallingTask != null) fallingTask.cancel();
            }
        }, 1L, 1L);
    }

    private void markChest(Block block) {
        if (block.getState() instanceof Chest chest) {
            chest.getPersistentDataContainer().set(dropKey, PersistentDataType.BYTE, (byte) 1);
            chest.update();
        }
    }

    private void spawnWave() {
        List<Map<?, ?>> waves = getConfig().getMapList("drop.waves");
        if (nextWave >= waves.size()) {
            unlockChest();
            return;
        }
        int total = waves.size();
        if (nextWave == 0) broadcast("⚠️ LOOTGUARDIANS INCOMING!");
        else broadcast("🔥 WAVE " + (nextWave + 1) + "/" + total + "!");
        Map<?, ?> wave = waves.get(nextWave++);
        int minRadius = Math.max(5, getConfig().getInt("drop.guard-radius-min", 5));
        int maxRadius = Math.max(minRadius, getConfig().getInt("drop.guard-radius-max", 10));
        for (Map.Entry<?, ?> entry : wave.entrySet()) {
            EntityType type;
            try {
                type = EntityType.valueOf(String.valueOf(entry.getKey()).toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                getLogger().warning("Unknown guardian entity type: " + entry.getKey());
                continue;
            }
            if (!type.isAlive() || type == EntityType.CREEPER) continue;
            int amount = entry.getValue() instanceof Number n ? Math.max(0, n.intValue()) : 0;
            for (int i = 0; i < amount; i++) {
                double angle = random.nextDouble() * Math.PI * 2.0;
                double radius = minRadius + random.nextDouble() * (maxRadius - minRadius);
                Location at = chestLocation.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
                at.setY(chestLocation.getWorld().getHighestBlockYAt(at) + 1);
                Entity entity = chestLocation.getWorld().spawnEntity(at, type);
                if (entity instanceof LivingEntity living) {
                    living.setCustomName(ChatColor.RED.toString() + ChatColor.BOLD + "LootGuardians");
                    living.setCustomNameVisible(true);
                    living.getPersistentDataContainer().set(guardianKey, PersistentDataType.BYTE, (byte) 1);
                    guardianIds.add(living.getUniqueId());
                } else entity.remove();
            }
        }
        getLogger().info("Wave " + nextWave + "/" + total + " spawned; tracked guardians: " + guardianIds.size());
        if (guardianIds.isEmpty()) {
            getLogger().warning("No guardians spawned in this wave; advancing safely.");
        }
    }

    private void monitorGuardians() {
        if (!active) return;
        if (getConfig().getBoolean("performance.cancel-if-empty", true) && Bukkit.getOnlinePlayers().isEmpty()) {
            cancelDrop(true);
            return;
        }
        guardianIds.removeIf(id -> {
            Entity entity = Bukkit.getEntity(id);
            return entity == null || !entity.isValid() || entity.isDead();
        });
        if (!guardianIds.isEmpty()) return;
        if (nextWave < getConfig().getMapList("drop.waves").size()) spawnWave();
        else unlockChest();
    }

    @EventHandler
    public void onGuardianDeath(EntityDeathEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(guardianKey, PersistentDataType.BYTE)) {
            guardianIds.remove(event.getEntity().getUniqueId());
        }
    }

    @EventHandler
    public void onChestOpen(InventoryOpenEvent event) {
        if (!(event.getInventory().getHolder() instanceof Chest chest)) return;
        if (!chest.getPersistentDataContainer().has(dropKey, PersistentDataType.BYTE)) return;
        if (!unlocked) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ChatColor.RED + "The airdrop is locked. Defeat all LootGuardians!");
            return;
        }
        if (!chest.getPersistentDataContainer().has(new NamespacedKey(this, "loot_given"), PersistentDataType.BYTE)) {
            fillRewards(event.getInventory());
            chest.getPersistentDataContainer().set(new NamespacedKey(this, "loot_given"), PersistentDataType.BYTE, (byte) 1);
            chest.update();
        }
    }

    @EventHandler
    public void onChestBreak(BlockBreakEvent event) {
        if (event.getBlock().getState() instanceof Chest chest
                && chest.getPersistentDataContainer().has(dropKey, PersistentDataType.BYTE)) {
            if (!unlocked) {
                event.setCancelled(true);
                event.getPlayer().sendMessage(ChatColor.RED + "The airdrop is locked!");
            } else {
                active = false;
                if (monitorTask != null) monitorTask.cancel();
            }
        }
    }

    @EventHandler
    public void onExplosion(EntityExplodeEvent event) {
        if (chestLocation == null || !active) return;
        event.blockList().removeIf(block -> block.getLocation().getBlockX() == chestLocation.getBlockX()
                && block.getLocation().getBlockY() == chestLocation.getBlockY()
                && block.getLocation().getBlockZ() == chestLocation.getBlockZ());
    }

    private void unlockChest() {
        if (!active || unlocked) return;
        unlocked = true;
        broadcast("✅ ALL LOOTGUARDIANS DEFEATED!");
        broadcast("📦 AIRDROP UNLOCKED!");
        if (chestLocation != null) {
            World world = chestLocation.getWorld();
            world.spawnParticle(Particle.TOTEM_OF_UNDYING, chestLocation.clone().add(0.5, 1.0, 0.5),
                    35, 0.5, 0.6, 0.5, 0.08);
            world.playSound(chestLocation, Sound.BLOCK_CHEST_OPEN, 1.0f, 0.8f);
        }
        cleanupGuardians();
        if (monitorTask != null) monitorTask.cancel();
    }

    private void fillRewards(Inventory inventory) {
        inventory.clear();
        for (int i = 0; i < 5; i++) {
            ItemStack reward = rollReward();
            int slot;
            do { slot = random.nextInt(inventory.getSize()); }
            while (inventory.getItem(slot) != null);
            inventory.setItem(slot, reward);
        }
    }

    private ItemStack rollReward() {
        int roll = random.nextInt(100) + 1;
        int cursor = 0;
        for (ConfigurationSection section : rewardSections()) {
            int chance = Math.max(0, section.getInt("chance"));
            cursor += chance;
            if (roll <= cursor) return createReward(section);
        }
        return new ItemStack(Material.GOLDEN_APPLE);
    }

    private List<ConfigurationSection> rewardSections() {
        ConfigurationSection rewards = getConfig().getConfigurationSection("rewards");
        if (rewards == null) return List.of();
        List<ConfigurationSection> list = new ArrayList<>();
        for (String key : rewards.getKeys(false)) {
            ConfigurationSection section = rewards.getConfigurationSection(key);
            if (section != null) list.add(section);
        }
        return list;
    }

    private ItemStack createReward(ConfigurationSection section) {
        String kind = section.getString("kind", "item");
        if (kind.equalsIgnoreCase("armor")) {
            List<String> pieces = section.getStringList("items");
            if (pieces.isEmpty()) return new ItemStack(Material.IRON_CHESTPLATE);
            return new ItemStack(Material.valueOf(pieces.get(random.nextInt(pieces.size())).toUpperCase(Locale.ROOT)));
        }
        if (kind.equalsIgnoreCase("potions")) {
            Material[] potions = {Material.POTION, Material.SPLASH_POTION, Material.LINGERING_POTION};
            ItemStack item = new ItemStack(potions[random.nextInt(potions.length)]);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.setDisplayName(ChatColor.LIGHT_PURPLE + "Random Potion");
                item.setItemMeta(meta);
            }
            return item;
        }
        if (kind.equalsIgnoreCase("boomrod")) {
            ItemStack item = new ItemStack(Material.BLAZE_ROD);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.setDisplayName(ChatColor.GOLD.toString() + ChatColor.BOLD + "BEKNUN BOOMROD");
                meta.setLore(List.of(ChatColor.GRAY + "Special airdrop reward", ChatColor.RED + "Requires BeknunBoomRod integration"));
                item.setItemMeta(meta);
            }
            return item;
        }
        Material material = Material.matchMaterial(section.getString("material", "STONE"));
        ItemStack item = new ItemStack(material == null ? Material.STONE : material);
        int amount = Math.max(1, section.getInt("amount", 1));
        item.setAmount(Math.min(amount, item.getMaxStackSize()));
        if (section.contains("name")) {
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', section.getString("name")));
                item.setItemMeta(meta);
            }
        }
        if (section.contains("enchantments")) {
            ItemMeta meta = item.getItemMeta();
            if (meta instanceof org.bukkit.inventory.meta.EnchantmentStorageMeta stored) {
                for (String ench : section.getStringList("enchantments")) {
                    String[] parts = ench.split(":");
                    if (parts.length == 2) {
                        org.bukkit.enchantments.Enchantment enchantment = org.bukkit.Registry.ENCHANTMENT.get(NamespacedKey.minecraft(parts[0].toLowerCase(Locale.ROOT)));
                        if (enchantment != null) stored.addStoredEnchant(enchantment, Integer.parseInt(parts[1]), true);
                    }
                }
                item.setItemMeta(stored);
            } else if (meta != null) {
                for (String ench : section.getStringList("enchantments")) {
                    String[] parts = ench.split(":");
                    if (parts.length == 2) {
                        org.bukkit.enchantments.Enchantment enchantment = org.bukkit.Registry.ENCHANTMENT.get(NamespacedKey.minecraft(parts[0].toLowerCase(Locale.ROOT)));
                        if (enchantment != null) meta.addEnchant(enchantment, Integer.parseInt(parts[1]), true);
                    }
                }
                item.setItemMeta(meta);
            }
        }
        return item;
    }

    private void broadcast(String message) {
        Bukkit.broadcastMessage(ChatColor.translateAlternateColorCodes('&', message));
    }

    private void cleanupGuardians() {
        for (UUID id : new HashSet<>(guardianIds)) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null && entity.isValid()) entity.remove();
        }
        guardianIds.clear();
    }

    private void cancelDrop(boolean removeChest) {
        cleanupGuardians();
        if (monitorTask != null) monitorTask.cancel();
        if (fallingTask != null) fallingTask.cancel();
        if (removeChest && chestLocation != null && chestLocation.getBlock().getType() == Material.CHEST) {
            chestLocation.getBlock().setType(Material.AIR, false);
        }
        active = false;
        unlocked = false;
        chestLocation = null;
        Bukkit.broadcastMessage(ChatColor.RED + "AIR DROP EVENT CANCELLED.");
    }
}
