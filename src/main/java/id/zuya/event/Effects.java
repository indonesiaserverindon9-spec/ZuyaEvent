package id.zuya.event;

import org.bukkit.*;
import org.bukkit.inventory.ItemStack;
import org.joml.Vector3f;

import java.util.concurrent.ThreadLocalRandom;

// Adegan khas tiap senjata. scene boleh null (panggung penuh), saat itu hanya partikel
final class Effects {
    private static Vector3f v(double x, double y, double z) { return new Vector3f((float) x, (float) y, (float) z); }

    private static void beam(Scene s, Material m, Vector3f a, Vector3f b, float thick, int delay, int duration) {
        if (s != null) s.beam(m, a, b, thick, delay, duration);
    }

    private static void ring(Location c, double radius, Particle particle, int points) {
        for (int i = 0; i < points; i++) {
            double a = i * Math.PI * 2 / points;
            c.getWorld().spawnParticle(particle, c.clone().add(Math.cos(a) * radius, 0, Math.sin(a) * radius), 1, 0, 0, 0, 0);
        }
    }

    private static void line(Location from, Location to, Color color) {
        for (int i = 0; i <= 12; i++) {
            double f = i / 12.0;
            from.getWorld().spawnParticle(Particle.DUST, from.clone().add((to.getX() - from.getX()) * f,
                (to.getY() - from.getY()) * f, (to.getZ() - from.getZ()) * f), 1, new Particle.DustOptions(color, 1.3f));
        }
    }

    // Dipanggil tiap tick selama serangan (t = 0..41)
    static void tick(KillAnim.Style style, Scene s, Location base, int t, ItemStack weapon) {
        World w = base.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location mid = base.clone().add(0, 2.2, 0);
        double a = t * 0.45;
        // pusaran ganda dan debu dari tanah untuk semua gaya
        for (double turn : new double[] {a, a + Math.PI}) {
            w.spawnParticle(Particle.DUST_COLOR_TRANSITION, base.clone().add(Math.cos(turn) * 1.4, t * 0.07, Math.sin(turn) * 1.4), KillAnim.tipis(4), 0.05, 0.05, 0.05, 0, new Particle.DustTransition(Color.fromRGB(170, 0, 0), Color.BLACK, 1.5f));
        }
        w.spawnParticle(Particle.SMOKE, base, KillAnim.tipis(12), 2.5, 0.1, 2.5, 0.02);
        double angle = r.nextDouble(Math.PI * 2), cos = Math.cos(angle), sin = Math.sin(angle);
        switch (style) {
            case SWORD -> {
                w.spawnParticle(Particle.DAMAGE_INDICATOR, mid, KillAnim.tipis(3), 0.3, 0.3, 0.3, 0.1);
                if (t % 3 == 0 && s != null) s.slash(2.2f);
            }
            case AXE -> {
                w.spawnParticle(Particle.LAVA, base, 3, 2, 0, 2, 0);
                if (t % 6 == 0) beam(s, Material.MAGMA_BLOCK, v(cos * 4, 0, sin * 4), v(cos * 1.2, 0.1, sin * 1.2), 0.35f, 0, 4);
            }
            case MACE -> {
                w.spawnParticle(Particle.BLOCK, base, 25, 1.5, 0.1, 1.5, 0, Material.TUFF.createBlockData());
                if (t % 8 == 0) ring(base.clone().add(0, 0.2, 0), 4.0 - t * 0.08, Particle.GUST, 8);
            }
            case FIST -> {
                if (t % 4 == 0) {
                    ring(mid, 0.5 + (t % 12) * 0.12, Particle.CRIT, 20);
                    w.spawnParticle(Particle.EXPLOSION, mid, 1, 0.4, 0.4, 0.4, 0);
                }
            }
            case BOW -> {
                if (t % 2 == 0) beam(s, Material.SPRUCE_PLANKS, v(cos * 3, 8, sin * 3), v(cos * 0.6, r.nextDouble(0.1, 2.5), sin * 0.6), 0.12f, 0, 3);
                w.spawnParticle(Particle.CRIT, mid, 8, 1, 1.5, 1, 0.3);
            }
            case TRIDENT -> {
                w.spawnParticle(Particle.SPLASH, base, 80, 2, 0.5, 2, 0.3);
                w.spawnParticle(Particle.ELECTRIC_SPARK, mid, 10, 0.6, 0.8, 0.6, 0.2);
                if (t % 12 == 0) w.strikeLightningEffect(base.clone().add(cos * 4, 0, sin * 4));
                if (t % 5 == 0) beam(s, Material.PRISMARINE_BRICKS, v(cos * 3.5, 0, sin * 3.5), v(cos * 2.6, 2.6, sin * 2.6), 0.3f, 0, 4);
            }
            case CRYSTAL -> {
                for (int i = 0; i < 4; i++) {
                    double o = i * Math.PI / 2 + t * 0.12;
                    line(base.clone().add(Math.cos(o) * 3, 3.5, Math.sin(o) * 3), mid, Color.fromRGB(190, 40, 255));
                }
                w.spawnParticle(Particle.REVERSE_PORTAL, mid, KillAnim.tipis(20), 0.3, 0.5, 0.3, 0.15);
                if (t % 6 == 0) beam(s, Material.AMETHYST_BLOCK, v(cos * 3, 0, sin * 3), v(cos * 1.5, 2, sin * 1.5), 0.3f, 0, 3);
            }
            case ANCHOR -> {
                w.spawnParticle(Particle.SOUL_FIRE_FLAME, mid, 10, 0.6, 0.8, 0.6, 0.05);
                w.spawnParticle(Particle.PORTAL, mid, KillAnim.tipis(30), 0.5, 0.5, 0.5, 1);
                if (t % 8 == 0) {
                    ring(base.clone().add(0, 0.2, 0), 3, Particle.FLAME, 30);
                    w.playSound(base, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1.5f, 0.7f + t * 0.02f);
                    beam(s, Material.GLOWSTONE, v(cos * 3, 0, sin * 3), v(cos * 3, 1 + t * 0.06, sin * 3), 0.4f, 0, 4);
                }
            }
            case BLOCK -> {
                // block yang dipegang pembunuh berdatangan dan mengurung korban
                if (t % 2 == 0) {
                    double y = t * 0.08;
                    beam(s, weapon.getType(), v(Math.cos(a) * 1.2, y, Math.sin(a) * 1.2), v(Math.cos(a) * 1.2, y + 0.55, Math.sin(a) * 1.2), 0.55f, 0, 4);
                }
                if (weapon.getType().isBlock()) w.spawnParticle(Particle.BLOCK, mid, 20, 0.8, 1, 0.8, 0, weapon.getType().createBlockData());
            }
            case TOOL -> {
                Material ground = base.clone().subtract(0, 0.5, 0).getBlock().getType();
                w.spawnParticle(Particle.BLOCK, mid, 20, 0.4, 0.5, 0.4, 0, (ground.isSolid() ? ground : Material.DEEPSLATE).createBlockData());
                if (t % 5 == 0) beam(s, Material.DEEPSLATE, v(cos * 3, 0, sin * 3), v(cos * 2.4, r.nextDouble(0.5, 1.8), sin * 2.4), 0.6f, 0, 3);
            }
            case ITEM -> w.spawnParticle(Particle.ITEM, mid, 14, 0.3, 0.5, 0.3, 0.2, weapon);
        }
    }

    // Klimaks saat hantaman terakhir
    static void finale(KillAnim.Style style, Scene s, Location base, ItemStack weapon) {
        World w = base.getWorld();
        Location mid = base.clone().add(0, 1.6, 0);
        w.spawnParticle(Particle.EXPLOSION_EMITTER, mid, 2);
        w.spawnParticle(Particle.LAVA, mid, 60, 1.5, 0.5, 1.5, 0);
        w.spawnParticle(Particle.SQUID_INK, mid, KillAnim.tipis(80), 0.4, 0.4, 0.4, 0.35);
        w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, base, 60, 2.5, 0.2, 2.5, 0.02);
        for (int i = 1; i <= 4; i++) ring(base.clone().add(0, 0.3, 0), i * 1.3, Particle.LARGE_SMOKE, i * 3);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (style) {
            case SWORD -> { // silang raksasa
                beam(s, Material.REDSTONE_BLOCK, v(-4, 0, 0), v(4, 6, 0), 0.35f, 0, 2);
                beam(s, Material.RED_CONCRETE, v(4, 0, 0), v(-4, 6, 0), 0.35f, 2, 2);
                w.spawnParticle(Particle.SWEEP_ATTACK, mid, 30, 2, 2, 2, 0);
            }
            case AXE -> { // bumi terbelah
                beam(s, Material.RED_CONCRETE, v(0, 10, 0), v(0, 0, 0), 0.5f, 0, 2);
                for (int side : new int[] {-1, 1}) beam(s, Material.MAGMA_BLOCK, v(0, 0, 0), v(side * 6, 0, 0), 0.8f, 2, 5);
                w.spawnParticle(Particle.FLAME, mid, 150, 3, 0.2, 0.3, 0.08);
            }
            case MACE, TOOL -> { // gelombang pilar
                for (int ringNo = 1; ringNo <= 3; ringNo++) {
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4 + ringNo * 0.4, x = Math.cos(a) * ringNo * 1.5, z = Math.sin(a) * ringNo * 1.5;
                        beam(s, Material.TUFF, v(x, 0, z), v(x * 1.1, 2.4 - ringNo * 0.5, z * 1.1), 0.6f, ringNo * 2, 3);
                    }
                }
                w.spawnParticle(Particle.GUST_EMITTER_LARGE, mid, 2);
            }
            case CRYSTAL, ANCHOR -> { // ledakan bola pecahan
                Material shard = style == KillAnim.Style.CRYSTAL ? Material.AMETHYST_BLOCK : Material.MAGMA_BLOCK;
                for (int i = 0; i < 28; i++) {
                    double a = r.nextDouble(Math.PI * 2), up = r.nextDouble(-0.2, 1);
                    double flat = Math.sqrt(1 - up * up) * 5;
                    beam(s, i % 3 == 0 ? Material.CRYING_OBSIDIAN : shard, v(0, 1.4, 0),
                        v(Math.cos(a) * flat, 1.4 + up * 5, Math.sin(a) * flat), 0.18f, i % 4, 3);
                }
                w.spawnParticle(Particle.EXPLOSION_EMITTER, mid, 5, 2, 1, 2, 0);
                w.spawnParticle(style == KillAnim.Style.CRYSTAL ? Particle.REVERSE_PORTAL : Particle.SOUL_FIRE_FLAME, mid, 250, 0.5, 0.5, 0.5, 0.5);
                w.playSound(base, style == KillAnim.Style.CRYSTAL ? Sound.ENTITY_ENDER_DRAGON_GROWL : Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 1.5f, 0.6f);
            }
            case TRIDENT -> {
                for (int i = 0; i < 5; i++) w.strikeLightningEffect(base.clone().add(r.nextDouble(-3, 3), 0, r.nextDouble(-3, 3)));
                beam(s, Material.SEA_LANTERN, v(0, 12, 0), v(0, 0, 0), 0.6f, 0, 3);
                w.spawnParticle(Particle.SPLASH, mid, 400, 3, 1, 3, 0.5);
            }
            case BLOCK -> {
                for (int i = 0; i < 20; i++) {
                    double x = r.nextDouble(-4, 4), z = r.nextDouble(-4, 4);
                    beam(s, weapon.getType(), v(x, 8, z), v(x, 7.3, z), 0.7f, 0, 1);
                    beam(s, weapon.getType(), v(x, 0.7, z), v(x, 0, z), 0.7f, 3 + i % 5, 6);
                }
            }
            case FIST -> {
                for (int i = 0; i < 16; i++) {
                    double a = i * Math.PI / 8;
                    beam(s, Material.NETHERITE_BLOCK, v(0, 1.4, 0), v(Math.cos(a) * 5, 1.4, Math.sin(a) * 5), 0.15f, 0, 3);
                }
                w.spawnParticle(Particle.GUST_EMITTER_SMALL, mid, 4, 1, 0.5, 1, 0);
            }
            case BOW -> {
                for (int i = 0; i < 24; i++) {
                    double x = r.nextDouble(-3, 3), z = r.nextDouble(-3, 3);
                    beam(s, Material.SPRUCE_PLANKS, v(x, 9, z), v(x * 0.7, 0, z * 0.7), 0.12f, i % 6, 3);
                }
            }
            case ITEM -> w.spawnParticle(Particle.ITEM, mid, 200, 0.4, 0.4, 0.4, 0.45, weapon);
        }
    }
}
