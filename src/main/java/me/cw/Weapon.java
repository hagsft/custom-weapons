package me.cw;

import org.bukkit.Material;

public enum Weapon {
    EMBER("Emberforged Longsword", Material.DIAMOND_SWORD, 15),
    STORM("Stormcaller Trident", Material.TRIDENT, 30),
    HAMMER("Ironclad Hammer", Material.DIAMOND_AXE, 30),
    CROSSBOW("Arcane Crossbow", Material.CROSSBOW, 30),
    SHIELD("Frostbound Shield", Material.SHIELD, 30),
    DAGGER("Shadow Daggers", Material.IRON_SWORD, 15),
    VOID("Void Mace", Material.MACE, 30),
    GALE("Gale Spear", Material.DIAMOND_SPEAR, 30),
    OBSIDIAN("Obsidian Armor Core", Material.ECHO_SHARD, 120);

    public final String title;
    public final Material material;
    public final int cooldown;

    Weapon(String title, Material material, int cooldown) {
        this.title = title;
        this.material = material;
        this.cooldown = cooldown;
    }
}
