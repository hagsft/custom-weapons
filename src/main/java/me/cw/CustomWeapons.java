package me.cw;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class CustomWeapons extends JavaPlugin implements Listener {
    private NamespacedKey idKey, strKey, copyKey, boltKey, hasteKey;
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Integer> stacks = new HashMap<>();
    private final Map<UUID, Long> lastHit = new HashMap<>();
    private final Map<UUID, Integer> overload = new HashMap<>();
    private final Map<UUID, Integer> charge = new HashMap<>();
    private final Set<UUID> shadowCrit = new HashSet<>();
    private final Set<UUID> noFall = new HashSet<>();
    private final Set<Block> iceBlocks = new HashSet<>();
    private boolean internal; // true while the plugin itself is dealing damage

    @Override
    public void onEnable() {
        idKey = new NamespacedKey(this, "weapon");
        strKey = new NamespacedKey(this, "strength");
        copyKey = new NamespacedKey(this, "armor_copy");
        boltKey = new NamespacedKey(this, "bolt_damage");
        hasteKey = new NamespacedKey(this, "ember_haste");
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::enforce, 10L, 10L);
    }

    @Override
    public void onDisable() {
        iceBlocks.forEach(b -> b.setType(Material.AIR));
        for (Player p : getServer().getOnlinePlayers()) {
            removeCopies(p);
            removeHaste(p);
        }
    }

    // ---------- items ----------

    private Weapon type(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String id = item.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
        return id == null ? null : Weapon.valueOf(id);
    }

    private int strength(ItemStack item) {
        if (type(item) == null) return 0;
        return item.getItemMeta().getPersistentDataContainer().getOrDefault(strKey, PersistentDataType.INTEGER, 0);
    }

    private void setStrength(ItemStack item, int value) {
        Weapon w = type(item);
        if (w == null) return;
        int s = Math.max(0, Math.min(5, value));
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(strKey, PersistentDataType.INTEGER, s);
        meta.displayName(Component.text(w.title, NamedTextColor.GOLD));
        meta.lore(List.of(
                Component.text("Strength " + s + "/5", NamedTextColor.RED),
                Component.text("Sneak + swap hands to activate", NamedTextColor.GRAY)));
        item.setItemMeta(meta);
    }

    private ItemStack create(Weapon w, int s) {
        ItemStack item = new ItemStack(w.material);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, w.name());
        meta.setUnbreakable(true);
        item.setItemMeta(meta);
        setStrength(item, s);
        return item;
    }

    private int weaponSlot(Player p) {
        ItemStack[] all = p.getInventory().getContents();
        for (int i = 0; i < all.length; i++) if (type(all[i]) != null) return i;
        return -1;
    }

    /** Removes every weapon the player carries (inventory and cursor). */
    private void removeWeapons(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] all = inv.getContents();
        for (int i = 0; i < all.length; i++) if (type(all[i]) != null) inv.setItem(i, null);
        if (type(p.getItemOnCursor()) != null) p.setItemOnCursor(null);
        removeCopies(p);
    }

    private void give(Player p, Weapon w, int s) {
        int old = weaponSlot(p);
        removeWeapons(p);
        ItemStack item = create(w, s);
        if (old >= 0) p.getInventory().setItem(old, item);
        else p.getInventory().addItem(item).values()
                .forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
    }

    // ---------- commands ----------

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (cmd.getName().equalsIgnoreCase("cwgive")) {
            try {
                Weapon w = Weapon.valueOf(args[0].toUpperCase(Locale.ROOT));
                give(p, w, args.length > 1 ? Integer.parseInt(args[1]) : 0);
            } catch (RuntimeException e) {
                p.sendMessage("Use /cwgive <" + Arrays.toString(Weapon.values()) + "> [0-5]");
            }
            return true;
        }
        PlayerInventory inv = p.getInventory();
        if (!inv.containsAtLeast(new ItemStack(Material.WITHER_SKELETON_SKULL), 1)
                || !inv.containsAtLeast(new ItemStack(Material.DIAMOND_BLOCK), 8)) {
            p.sendMessage("Reroll costs 1 Wither Skeleton Skull + 8 Diamond Blocks.");
            return true;
        }
        inv.removeItem(new ItemStack(Material.WITHER_SKELETON_SKULL, 1), new ItemStack(Material.DIAMOND_BLOCK, 8));
        int slot = weaponSlot(p);
        Weapon current = slot < 0 ? null : type(inv.getItem(slot));
        List<Weapon> pool = new ArrayList<>(List.of(Weapon.values()));
        pool.remove(current);
        Weapon w = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        give(p, w, 0);
        p.sendMessage("You rolled: " + w.title);
        return true;
    }

    // ---------- kills and deaths ----------

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        e.getDrops().removeIf(this::isCopy);
        removeCopies(victim);

        Player killer = victim.getKiller();
        if (killer != null && !killer.equals(victim)) {
            int slot = weaponSlot(killer);
            if (slot >= 0) {
                ItemStack item = killer.getInventory().getItem(slot);
                if (strength(item) >= 5) {
                    killer.getWorld().dropItemNaturally(killer.getLocation(), item.clone())
                            .addScoreboardTag("cw_nopick_" + killer.getUniqueId()); // or they'd grab it straight back
                    killer.getInventory().setItem(slot, null);
                    removeCopies(killer);
                } else {
                    setStrength(item, strength(item) + 1);
                    killer.getInventory().setItem(slot, item);
                }
            }
        }

        List<ItemStack> kept = new ArrayList<>();
        for (ItemStack item : e.getDrops()) if (type(item) != null) kept.add(item);
        e.getDrops().removeAll(kept);
        e.getItemsToKeep().addAll(kept);
        // with keepInventory on, drops are empty, so update the inventory too
        int slot = weaponSlot(victim);
        if (slot >= 0) {
            ItemStack item = victim.getInventory().getItem(slot);
            int lowered = strength(item) - 1;
            setStrength(item, lowered);
            kept.forEach(k -> setStrength(k, lowered));
        } else {
            kept.forEach(k -> setStrength(k, strength(k) - 1));
        }
    }

    // ---------- one weapon rule, armor copies ----------

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (type(e.getItem().getItemStack()) == null) return;
        if (!(e.getEntity() instanceof Player p) || weaponSlot(p) >= 0
                || e.getItem().getScoreboardTags().contains("cw_nopick_" + p.getUniqueId())) e.setCancelled(true);
    }

    private void enforce() {
        for (Player p : getServer().getOnlinePlayers()) {
            if (p.isDead()) continue;
            PlayerInventory inv = p.getInventory();
            boolean found = false;
            boolean core = false;
            ItemStack[] all = inv.getContents();
            for (int i = 0; i < all.length; i++) {
                Weapon w = type(all[i]);
                if (w != null) {
                    if (found) {
                        p.getWorld().dropItem(p.getLocation(), all[i]);
                        inv.setItem(i, null);
                    } else {
                        found = true;
                        core = w == Weapon.OBSIDIAN;
                    }
                }
                // slots 36-39 are armor
                if (isCopy(all[i]) && (i < 36 || i > 39)) removeCopies(p);
            }
            if (!core && type(p.getItemOnCursor()) != Weapon.OBSIDIAN) removeCopies(p);
        }
    }

    private boolean isCopy(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(copyKey, PersistentDataType.BYTE);
    }

    private void removeCopies(Player p) {
        ItemStack[] all = p.getInventory().getContents();
        for (int i = 0; i < all.length; i++) if (isCopy(all[i])) p.getInventory().setItem(i, null);
        if (isCopy(p.getItemOnCursor())) p.setItemOnCursor(null);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p && isCopy(e.getCurrentItem())) {
            e.setCancelled(true);
            getServer().getScheduler().runTask(this, () -> removeCopies(p));
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isCopy(e.getItemDrop().getItemStack())) e.getItemDrop().remove();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        removeCopies(e.getPlayer());
        removeHaste(e.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        removeCopies(e.getPlayer());
        removeHaste(e.getPlayer());
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (iceBlocks.contains(e.getBlock())) e.setCancelled(true);
    }

    // ---------- helpers ----------

    private boolean roll(double chance) {
        return ThreadLocalRandom.current().nextDouble() < chance;
    }

    private void later(long ticks, Runnable task) {
        getServer().getScheduler().runTaskLater(this, task, ticks);
    }

    private void hurt(LivingEntity target, double amount, Player source) {
        internal = true;
        try {
            target.damage(amount, source);
        } finally {
            internal = false;
        }
    }

    private List<LivingEntity> near(Location at, double radius, Entity... exclude) {
        List<Entity> skip = List.of(exclude);
        List<LivingEntity> out = new ArrayList<>();
        for (Entity en : at.getWorld().getNearbyEntities(at, radius, radius, radius)) {
            if (en instanceof LivingEntity le && !(en instanceof ArmorStand) && !skip.contains(en)) out.add(le);
        }
        return out;
    }

    private void effect(LivingEntity t, PotionEffectType type, int ticks, int amplifier) {
        t.addPotionEffect(new PotionEffect(type, ticks, amplifier));
    }

    private void stun(LivingEntity t, int ticks) {
        effect(t, PotionEffectType.SLOWNESS, ticks, 6);
        effect(t, PotionEffectType.WEAKNESS, ticks, 4);
    }

    private void removeHaste(Player p) {
        AttributeInstance speed = p.getAttribute(Attribute.ATTACK_SPEED);
        if (speed != null) speed.removeModifier(hasteKey);
    }

    // ---------- passives ----------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (internal || !(e.getEntity() instanceof LivingEntity victim)) return;

        if (e.getDamager() instanceof AbstractArrow arrow) {
            Double multiplier = arrow.getPersistentDataContainer().get(boltKey, PersistentDataType.DOUBLE);
            if (multiplier != null) {
                e.setDamage(e.getDamage() * multiplier);
                if (arrow.getScoreboardTags().contains("cw_overload")) {
                    PotionEffectType[] minor = {PotionEffectType.SLOWNESS, PotionEffectType.WEAKNESS,
                            PotionEffectType.POISON, PotionEffectType.GLOWING};
                    effect(victim, minor[ThreadLocalRandom.current().nextInt(minor.length)], 60, 0);
                }
            }
        }
        if (e.getDamager() instanceof Trident trident && trident.getShooter() instanceof Player p
                && type(trident.getItemStack()) == Weapon.STORM) {
            chain(p, victim, strength(trident.getItemStack()));
        }

        // Frostbound Shield reflect and Obsidian charge (victim side)
        if (victim instanceof Player defender) {
            int slot = weaponSlot(defender);
            if (slot >= 0) {
                ItemStack held = defender.getInventory().getItem(slot);
                Weapon w = type(held);
                if (w == Weapon.OBSIDIAN) {
                    charge.merge(defender.getUniqueId(), 1, Integer::sum);
                }
                boolean wielding = type(defender.getInventory().getItemInMainHand()) == Weapon.SHIELD
                        || type(defender.getInventory().getItemInOffHand()) == Weapon.SHIELD;
                if (wielding && e.getDamager() instanceof LivingEntity attacker) {
                    hurt(attacker, e.getDamage() * (0.15 + 0.02 * strength(held)), defender);
                }
            }
        }

        if (!(e.getDamager() instanceof Player p) || e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        ItemStack item = p.getInventory().getItemInMainHand();
        Weapon w = type(item);
        if (w == null) return;
        int s = strength(item);
        UUID id = p.getUniqueId();

        switch (w) {
            case EMBER -> {
                long now = System.currentTimeMillis();
                int n = now - lastHit.getOrDefault(id, 0L) > 3000 ? 0 : stacks.getOrDefault(id, 0);
                e.setDamage(e.getDamage() * (1 + 0.15 * n));
                stacks.put(id, Math.min(Math.max(1, s), n + 1));
                lastHit.put(id, now);
                victim.setFireTicks(20 + 12 * s);
            }
            case STORM -> chain(p, victim, s);
            case HAMMER -> {
                if (roll(0.10 + 0.03 * s)) stun(victim, 40);
            }
            case DAGGER -> {
                if (shadowCrit.remove(id)) {
                    e.setDamage(e.getDamage() * 1.5);
                    victim.getWorld().spawnParticle(Particle.CRIT, victim.getLocation().add(0, 1, 0), 30);
                }
                if (roll(0.10 + 0.04 * s)) {
                    double extra = e.getDamage() * 0.5;
                    later(1, () -> {
                        if (victim.isDead()) return;
                        victim.setNoDamageTicks(0);
                        internal = true;
                        try {
                            // magic damage goes through shields
                            victim.damage(extra, DamageSource.builder(DamageType.MAGIC)
                                    .withCausingEntity(p).withDirectEntity(p).build());
                        } finally {
                            internal = false;
                        }
                    });
                }
            }
            case VOID -> {
                AttributeInstance armor = victim.getAttribute(Attribute.ARMOR);
                if (armor != null) {
                    double reduction = Math.min(20, armor.getValue()) * 0.04;
                    double ignore = 0.25 + 0.05 * s;
                    // approximate: give back the share of damage that armor would have removed
                    e.setDamage(e.getDamage() * (1 - reduction * (1 - ignore)) / (1 - reduction));
                }
            }
            case GALE -> {
                p.setVelocity(p.getLocation().getDirection().multiply(0.8).setY(0.25));
                victim.setVelocity(p.getLocation().getDirection().multiply(0.3 + 0.1 * s).setY(0.3));
            }
            default -> { }
        }
    }

    private void chain(Player p, LivingEntity from, int s) {
        int left = 1 + s / 2;
        for (LivingEntity t : near(from.getLocation(), 5, p, from)) {
            if (left-- <= 0) break;
            t.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, t.getLocation().add(0, 1, 0), 25);
            hurt(t, 2, p);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p) || !(e.getProjectile() instanceof AbstractArrow arrow)) return;
        if (type(e.getBow()) != Weapon.CROSSBOW) return;
        int s = strength(e.getBow());
        double multiplier = 1 + 0.05 * s;
        int bolts = overload.getOrDefault(p.getUniqueId(), 0);
        if (bolts > 0) {
            overload.put(p.getUniqueId(), bolts - 1);
            multiplier *= 1.5;
            arrow.addScoreboardTag("cw_overload");
        }
        arrow.getPersistentDataContainer().set(boltKey, PersistentDataType.DOUBLE, multiplier);
        if (roll(0.20)) {
            Vector base = arrow.getVelocity();
            for (int i = 1; i <= 1 + s / 3; i++) {
                for (int side : new int[]{-1, 1}) {
                    Arrow extra = p.launchProjectile(Arrow.class, base.clone().rotateAroundY(side * i * Math.toRadians(8)));
                    extra.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
                    extra.getPersistentDataContainer().set(boltKey, PersistentDataType.DOUBLE, 1 + 0.05 * s);
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && noFall.remove(e.getEntity().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    // ---------- ultimates ----------

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        if (!p.isSneaking()) return;
        ItemStack item = p.getInventory().getItemInMainHand();
        if (type(item) == null) item = p.getInventory().getItemInOffHand();
        Weapon w = type(item);
        if (w == null) return;
        e.setCancelled(true);

        String key = p.getUniqueId() + ":" + w;
        long now = System.currentTimeMillis();
        long ready = cooldowns.getOrDefault(key, 0L);
        if (now < ready) {
            p.sendActionBar(Component.text("Cooldown: " + ((ready - now) / 1000 + 1) + "s", NamedTextColor.RED));
            return;
        }
        if (ultimate(p, w, strength(item))) {
            cooldowns.put(key, now + w.cooldown * 1000L);
            p.sendActionBar(Component.text(w.title + " activated!", NamedTextColor.GREEN));
        }
    }

    /** Returns false if the ability could not be used (no cooldown is applied). */
    private boolean ultimate(Player p, Weapon w, int s) {
        Location at = p.getLocation();
        World world = p.getWorld();
        Vector look = at.getDirection();
        UUID id = p.getUniqueId();

        switch (w) {
            case EMBER -> {
                world.spawnParticle(Particle.FLAME, at, 200, 3, 0.5, 3, 0.05);
                for (LivingEntity t : near(at, 4 + s * 0.4, p)) {
                    hurt(t, 4 + s, p);
                    t.setFireTicks(60 + 20 * s);
                }
                AttributeInstance speed = p.getAttribute(Attribute.ATTACK_SPEED);
                if (speed != null) {
                    removeHaste(p);
                    speed.addTransientModifier(new AttributeModifier(hasteKey, 1.0,
                            AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.ANY));
                    later(200, () -> removeHaste(p));
                }
            }
            case STORM -> {
                p.setVelocity(new Vector(0, 1.2, 0));
                noFall.add(id);
                later(12, () -> p.setVelocity(new Vector(0, -1.8, 0)));
                later(24, () -> {
                    if (!p.isOnline() || p.isDead()) return;
                    List<LivingEntity> targets = near(p.getLocation(), 7, p);
                    for (int i = 0; i < 3; i++) {
                        if (targets.isEmpty()) break;
                        LivingEntity t = targets.get(i % targets.size());
                        t.getWorld().strikeLightningEffect(t.getLocation());
                        t.setNoDamageTicks(0);
                        hurt(t, 3 + s * 0.5, p);
                        stun(t, 30 + 4 * s);
                    }
                });
            }
            case HAMMER -> {
                world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.6f);
                for (LivingEntity t : near(at, 6, p)) {
                    Vector to = t.getLocation().toVector().subtract(at.toVector());
                    if (to.lengthSquared() == 0 || look.angle(to) > Math.toRadians(45)) continue;
                    hurt(t, 4, p);
                    t.setVelocity(to.normalize().multiply(1.2).setY(0.5));
                    effect(t, PotionEffectType.SLOWNESS, 60, 1 + s / 2);
                }
            }
            case CROSSBOW -> overload.put(id, 5);
            case SHIELD -> iceWall(p, s);
            case DAGGER -> {
                if (!(p.getTargetEntity(12) instanceof LivingEntity t)) {
                    p.sendActionBar(Component.text("No target in range", NamedTextColor.RED));
                    return false;
                }
                Location behind = t.getLocation()
                        .subtract(t.getLocation().getDirection().setY(0).normalize().multiply(1.2));
                if (!behind.getBlock().isPassable() || !behind.clone().add(0, 1, 0).getBlock().isPassable()) {
                    behind = t.getLocation();
                }
                p.teleport(behind);
                shadowCrit.add(id);
            }
            case VOID -> {
                world.spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
                world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
                for (LivingEntity t : near(at, 5, p)) {
                    AttributeInstance max = t.getAttribute(Attribute.MAX_HEALTH);
                    double health = max == null ? 20 : max.getValue();
                    hurt(t, Math.min(20, health * (0.15 + 0.03 * s)), p);
                    effect(t, PotionEffectType.SLOWNESS, 60, 1);
                }
            }
            case GALE -> {
                p.setVelocity(look.clone().multiply(2.0).setY(Math.max(0.3, look.getY())));
                p.setFallDistance(0);
                noFall.add(id);
                Set<UUID> hit = new HashSet<>();
                for (int i = 1; i <= 12; i++) {
                    later(i, () -> {
                        if (!p.isOnline() || p.isDead()) return;
                        for (LivingEntity t : near(p.getLocation(), 2, p)) {
                            if (!hit.add(t.getUniqueId())) continue;
                            hurt(t, 5 + s, p);
                            t.setVelocity(look.clone().multiply(0.6 + 0.2 * s).setY(0.4));
                        }
                    });
                }
            }
            case OBSIDIAN -> {
                return netherite(p, s);
            }
        }
        return true;
    }

    private void iceWall(Player p, int s) {
        Vector forward = p.getLocation().getDirection().setY(0);
        if (forward.lengthSquared() < 0.01) forward = new Vector(1, 0, 0);
        forward.normalize();
        Vector side = new Vector(-forward.getZ(), 0, forward.getX());
        Location center = p.getLocation().add(forward.clone().multiply(3));
        List<Block> wall = new ArrayList<>();
        for (int x = -2; x <= 2; x++) {
            for (int y = 0; y < 3; y++) {
                Block b = center.clone().add(side.clone().multiply(x)).add(0, y, 0).getBlock();
                if (b.getType().isAir()) {
                    b.setType(Material.PACKED_ICE);
                    wall.add(b);
                    iceBlocks.add(b);
                }
            }
        }
        for (int t = 10; t <= 120; t += 10) {
            later(t, () -> {
                Set<LivingEntity> touching = new HashSet<>();
                wall.forEach(b -> touching.addAll(near(b.getLocation().add(0.5, 0.5, 0.5), 1.0, p)));
                touching.forEach(v -> hurt(v, 1 + s * 0.5, p));
            });
        }
        later(121, () -> wall.forEach(b -> {
            if (iceBlocks.remove(b)) b.setType(Material.AIR);
        }));
    }

    private boolean netherite(Player p, int s) {
        PlayerInventory inv = p.getInventory();
        for (ItemStack piece : inv.getArmorContents()) {
            if (piece != null && !piece.getType().isAir()) {
                p.sendActionBar(Component.text("Take off your armor first", NamedTextColor.RED));
                return false;
            }
        }
        // more Strength means fewer hits needed: 20 at Strength 0, 10 at Strength 5
        int needed = 20 - 2 * s;
        int have = charge.getOrDefault(p.getUniqueId(), 0);
        if (have < needed) {
            p.sendActionBar(Component.text("Charge " + have + "/" + needed + " (take hits)", NamedTextColor.RED));
            return false;
        }
        charge.put(p.getUniqueId(), 0);
        inv.setHelmet(copy(Material.NETHERITE_HELMET));
        inv.setChestplate(copy(Material.NETHERITE_CHESTPLATE));
        inv.setLeggings(copy(Material.NETHERITE_LEGGINGS));
        inv.setBoots(copy(Material.NETHERITE_BOOTS));
        effect(p, PotionEffectType.ABSORPTION, 600, Math.min(3, s * 3 / 5));
        return true;
    }

    private ItemStack copy(Material material) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(copyKey, PersistentDataType.BYTE, (byte) 1);
        meta.setUnbreakable(true);
        item.setItemMeta(meta);
        return item;
    }
}
