package id.zuya.event;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// Animasi kill: hanya visual, tanpa damage dan tanpa mengubah block
final class KillAnim {
    enum Style { SWORD, AXE, MACE, FIST, BOW, ITEM, TRIDENT, CRYSTAL, ANCHOR, BLOCK, TOOL }

    private final JavaPlugin plugin;
    private final Set<Entity> spawned = new HashSet<>();
    private final Set<Scene> scenes = new HashSet<>();

    KillAnim(JavaPlugin plugin) { this.plugin = plugin; }

    ItemStack fistItem() {
        ItemStack item = new ItemStack(Material.RABBIT_FOOT);
        item.editMeta(meta -> {
            meta.displayName(MiniMessage.miniMessage().deserialize("<!italic><gold><bold>Fist"));
            meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "fist"),
                org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    boolean isFist(ItemStack item) {
        return item.hasItemMeta()
            && item.getItemMeta().getPersistentDataContainer().has(new NamespacedKey(plugin, "fist"));
    }

    void clear() {
        scenes.forEach(Scene::clear);
        scenes.clear();
        spawned.forEach(Entity::remove);
        spawned.clear();
    }

    // Panggil saat PlayerDeathEvent, selagi inventory masih lengkap
    void play(Player victim, Player killer, Entity direct, boolean anchor) {
        boolean melee = direct == killer;
        ItemStack weapon = killer.getInventory().getItemInMainHand().clone();
        String type = weapon.getType().name();
        Style style = anchor ? Style.ANCHOR
            : direct instanceof EnderCrystal ? Style.CRYSTAL
            : direct instanceof Trident || type.equals("TRIDENT") ? Style.TRIDENT
            : isFist(weapon) && melee ? Style.FIST
            : type.equals("BOW") || type.equals("CROSSBOW") || !melee ? Style.BOW
            : weapon.getType().isAir() ? Style.FIST
            : type.endsWith("_SWORD") ? Style.SWORD
            : type.endsWith("_AXE") ? Style.AXE
            : type.equals("MACE") ? Style.MACE
            : type.endsWith("_PICKAXE") || type.endsWith("_SHOVEL") || type.endsWith("_HOE") ? Style.TOOL
            : weapon.getType().isBlock() ? Style.BLOCK : Style.ITEM;
        ItemStack model = switch (style) {
            case BOW -> new ItemStack(Material.ARROW);
            case TRIDENT -> new ItemStack(Material.TRIDENT);
            case CRYSTAL -> new ItemStack(Material.END_CRYSTAL);
            case ANCHOR -> new ItemStack(Material.RESPAWN_ANCHOR);
            default -> weapon;
        };

        Location base = victim.getLocation();
        base.setPitch(0);
        List<Entity> mine = new ArrayList<>();
        Vector front = base.getDirection().setY(0);
        if (front.lengthSquared() < 0.01) front = new Vector(0, 0, 1);
        front.normalize();

        Doll prey = new Doll(base, victim, null, Color.fromRGB(150, 20, 20));
        Location stance = base.clone().add(front.clone().multiply(2.2));
        stance.setDirection(front.clone().multiply(-1));
        Doll hunter = new Doll(stance, killer, weapon.getType().isAir() || style == Style.FIST ? null : weapon,
            Color.fromRGB(25, 25, 25));
        keep(mine, prey.stand);
        keep(mine, hunter.stand);
        Vector forward = front;

        List<ItemDisplay> blades = new ArrayList<>();
        List<Vector> aims = new ArrayList<>();
        int count = switch (style) {
            case SWORD, BOW, BLOCK -> 6;
            case TRIDENT, TOOL -> 5;
            case ITEM, CRYSTAL, ANCHOR -> 4;
            case AXE, MACE -> 1;
            case FIST -> 0;
        };
        for (int i = 0; i < count; i++) {
            // aim = arah dari korban ke posisi awal senjata
            double angle = i * Math.PI * 2 / Math.max(1, count);
            Vector aim = count == 1 ? new Vector(forward.getX() * 0.4, 1, forward.getZ() * 0.4)
                : new Vector(Math.cos(angle), i % 2 == 0 ? 0.3 : 0.8, Math.sin(angle));
            aim.normalize();
            float size = count == 1 ? 2.2f : 1.0f;
            Location start = chest(base).add(aim.clone().multiply(2.8));
            start.setYaw(0);
            start.setPitch(0);
            ItemDisplay blade = start.getWorld().spawn(start, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setItemStack(model);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                Vector3f point = new Vector3f((float) -aim.getX(), (float) -aim.getY(), (float) -aim.getZ());
                // ujung sprite senjata menghadap (-1, 1, 0) pada item display
                Quaternionf turn = new Quaternionf().rotationTo(new Vector3f(-1, 1, 0).normalize(), point);
                d.setTransformation(new Transformation(new Vector3f(), turn, new Vector3f(size), new Quaternionf()));
                d.setTeleportDuration(3);
            });
            blades.add(blade);
            aims.add(aim);
            keep(mine, blade);
        }

        String label = "<red><bold>" + style.name() + " <gray>" + killer.getName() + " ☠ " + victim.getName();
        for (Player p : base.getWorld().getNearbyPlayers(base, 24)) {
            p.sendActionBar(MiniMessage.miniMessage().deserialize(label));
        }

        // Maksimal 4 panggung sekaligus agar server dan klien tidak berat
        Scene scene = scenes.size() < 4 ? new Scene(plugin, base) : null;
        Scene.Theme theme = switch (style) {
            case SWORD, FIST -> Scene.Theme.DARAH;
            case AXE, ANCHOR, TOOL -> Scene.Theme.NERAKA;
            default -> Scene.Theme.PETIR;
        };
        Particle ambient = theme == Scene.Theme.DARAH ? Particle.CRIMSON_SPORE
            : theme == Scene.Theme.NERAKA ? Particle.FLAME : Particle.ELECTRIC_SPARK;
        if (scene != null) {
            scenes.add(scene);
            scene.build(theme);
        }

        new BukkitRunnable() {
            int tick;
            final List<BlockDisplay> debris = new ArrayList<>();
            final List<ItemDisplay> giants = new ArrayList<>();
            final List<Vector> speed = new ArrayList<>();

            @Override
            public void run() {
                World w = base.getWorld();
                int t = tick++ - 24; // 24 tick pertama: panggung terbentuk
                w.spawnParticle(ambient, base.clone().add(0, 3, 0), 14, 4, 2, 4, 0.01);
                w.spawnParticle(Particle.SMOKE, base.clone().add(Math.cos(tick * 0.35) * 1.8, (tick % 40) * 0.08,
                    Math.sin(tick * 0.35) * 1.8), 2, 0.05, 0.05, 0.05, 0);
                if (t == -20 && scene != null) w.playSound(base, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 1f);
                if (t == -8 && scene != null) w.playSound(base, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 1.3f);
                // tampilan pengganti untuk Bedrock: struktur, senjata dan senjata raksasa
                if (tick % 4 == 0) {
                    if (scene != null) scene.pulse();
                    for (Player p : w.getNearbyPlayers(base, 32)) {
                        if (p.getUniqueId().getMostSignificantBits() != 0) continue;
                        for (ItemDisplay blade : blades) {
                            if (blade.isValid()) p.spawnParticle(Particle.CRIT, blade.getLocation(), 6, 0.15, 0.15, 0.15, 0);
                        }
                        for (ItemDisplay giant : giants) {
                            if (giant.isValid()) p.spawnParticle(Particle.LARGE_SMOKE, giant.getLocation(), 25, 0.3, 1.2, 0.3, 0);
                        }
                    }
                }
                if (t < 0) {
                    prey.pose(Doll.SCARED, 0.2);
                    hunter.pose(Doll.GUARD, 0.15);
                    return;
                }
                animate(t);
                // korban terangkat oleh rantai
                float lift = Math.min(1.3f, t * 0.09f);
                if (t == 0 && scene != null) scene.chains(2.4f);
                if (t < 42) prey.stand.teleport(base.clone().add(0, lift + Math.sin(t * 0.5) * 0.05, 0));
                if (t < 42) Effects.tick(style, scene, base, t, weapon);
                // tebasan makin cepat
                if (scene != null && t >= 6 && t < 40 && t % (t < 24 ? 4 : 2) == 0) {
                    scene.slash(1.1f + lift);
                    w.spawnParticle(Particle.BLOCK, chest(base).add(0, lift, 0), 30, 0.25, 0.3, 0.25, 0,
                        Material.REDSTONE_BLOCK.createBlockData());
                }
                // senjata raksasa jatuh dari langit
                if (t == 30) {
                    Location sky = base.clone().add(0, 11, 0);
                    sky.setYaw(0);
                    ItemDisplay giant = w.spawn(sky, ItemDisplay.class, d -> {
                        d.setPersistent(false);
                        d.setItemStack(style == Style.FIST ? new ItemStack(Material.NETHERITE_BLOCK) : model);
                        d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                        d.setBrightness(new Display.Brightness(15, 15));
                        Quaternionf down = new Quaternionf().rotationTo(new Vector3f(-1, 1, 0).normalize(), new Vector3f(0, -1, 0));
                        d.setTransformation(new Transformation(new Vector3f(), down, new Vector3f(style == Style.FIST ? 2.2f : 5.5f), new Quaternionf()));
                        d.setTeleportDuration(4);
                    });
                    keep(mine, giant);
                    giants.add(giant);
                    w.playSound(base, Sound.ENTITY_WITHER_SHOOT, 2f, 0.5f);
                }
                if (t == 38) giants.forEach(g -> move(g, base.clone().add(0, 1.8, 0)));
                if (t < 45 && t % 3 == 0) ring(w, base, 1.2, Color.RED);
                // Sword: tusukan satu per satu
                if (style != Style.AXE && style != Style.MACE && style != Style.FIST) {
                    for (int i = 0; i < blades.size(); i++) {
                        if (t != 10 + i * 5) continue;
                        move(blades.get(i), chest(base).add(aims.get(i).clone().multiply(0.45)));
                        hit(w, Sound.ENTITY_PLAYER_ATTACK_CRIT);
                    }
                }
                // Axe dan Mace: angkat tinggi, lalu jatuhkan
                if (style == Style.AXE || style == Style.MACE) {
                    ItemDisplay blade = blades.get(0);
                    if (t == 8) move(blade, chest(base).add(aims.get(0).clone().multiply(4)));
                    if (t > 8 && t < 36) w.spawnParticle(Particle.ENCHANTED_HIT, blade.getLocation(), 4, 0.3, 0.3, 0.3, 0);
                    if (t == 36) move(blade, chest(base).add(aims.get(0).clone().multiply(0.6)));
                }
                if (t == 42) finish(w);
                for (int i = 0; i < debris.size(); i++) {
                    Vector v = speed.get(i).setY(speed.get(i).getY() - 0.07);
                    BlockDisplay d = debris.get(i);
                    d.teleport(d.getLocation().add(v));
                }
                if (t == 56 && scene != null) scene.shatter();
                if (t >= 76) remove();
            }

            int lastHit = -10;
            int hits;

            // Gerakan tubuh korban dan pembunuh
            private void animate(int t) {
                if (t >= 6 && t < 32 && t % (t < 22 ? 5 : 3) == 0) {
                    lastHit = t;
                    hits++;
                    if (style == Style.FIST) base.getWorld().playSound(base, Sound.ENTITY_PLAYER_ATTACK_STRONG, 1f, 1f);
                }
                boolean struck = t - lastHit < 2;
                boolean odd = hits % 2 == 1;
                if (t < 42) {
                    double[] struggle = Doll.LIFTED.clone();
                    double kick = Math.sin(t * 0.7) * 28;
                    struggle[12] += kick;
                    struggle[15] -= kick;
                    struggle[8] += Math.sin(t * 0.9) * 10;
                    struggle[11] += Math.sin(t * 0.9) * 10;
                    prey.pose(struck ? (odd ? Doll.HIT_A : Doll.HIT_B) : struggle, struck ? 0.75 : 0.3);
                }
                double near = 2.2, high = 0;
                if (t < 32) {
                    double[] target = struck ? (style == Style.FIST ? (odd ? Doll.PUNCH_R : Doll.PUNCH_L)
                        : (odd ? Doll.STRIKE : Doll.BACKHAND)) : Doll.WINDUP;
                    hunter.pose(target, struck ? 0.8 : 0.4);
                    near = struck ? 1.3 : 1.8;
                } else if (t < 40) { // melompat
                    hunter.pose(Doll.LEAP, 0.5);
                    near = 1.6;
                    high = Math.sin((t - 32) / 8.0 * Math.PI / 2) * 1.8;
                } else if (t < 52) { // menghantam
                    hunter.pose(Doll.SLAM, 0.7);
                    near = 1.2;
                    high = t < 42 ? 0.6 : -0.3;
                } else if (t < 60) { // diam menatap korban
                    hunter.pose(Doll.COLD, 0.15);
                    near = 1.2;
                } else { // berbalik dan berjalan pergi tanpa selebrasi
                    hunter.pose((t / 8) % 2 == 0 ? Doll.STEP_R : Doll.STEP_L, 0.25);
                    near = 1.2 + (t - 60) * 0.11;
                }
                Location to = base.clone().add(forward.clone().multiply(near)).add(0, high, 0);
                to.setDirection(t < 60 ? forward.clone().multiply(-1) : forward.clone());
                hunter.stand.teleport(to);
            }

            private void finish(World w) {
                Location mid = chest(base);
                w.spawnParticle(Particle.SOUL, mid, 30, 0.4, 0.7, 0.4, 0.05);
                w.spawnParticle(Particle.DUST, mid, 80, 0.5, 0.8, 0.5, 0, new Particle.DustOptions(Color.RED, 1.5f));
                w.playSound(base, Sound.ENTITY_PLAYER_DEATH, 1f, 0.8f);
                w.playSound(base, style == Style.MACE ? Sound.ITEM_MACE_SMASH_GROUND_HEAVY : Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
                w.spawnParticle(Particle.EXPLOSION, mid, 6, 1, 0.5, 1, 0);
                w.spawnParticle(Particle.LARGE_SMOKE, mid, 80, 0.5, 0.5, 0.5, 0.08);
                w.spawnParticle(Particle.ASH, mid, 250, 2.5, 1.5, 2.5, 0);
                w.spawnParticle(ambient, mid, 150, 2, 1.5, 2, 0.08);
                w.playSound(base, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f, 1.3f);
                w.strikeLightningEffect(base);
                w.spawnParticle(Particle.SONIC_BOOM, mid, 3, 0.5, 0.5, 0.5, 0);
                w.playSound(base, Sound.ENTITY_WARDEN_SONIC_BOOM, 1.5f, 0.8f);
                w.playSound(base, Sound.BLOCK_ANVIL_LAND, 1.5f, 0.5f);
                for (Player p : w.getNearbyPlayers(base, 24)) {
                    p.showTitle(net.kyori.adventure.title.Title.title(net.kyori.adventure.text.Component.empty(),
                        MiniMessage.miniMessage().deserialize("<dark_gray>" + victim.getName() + " <dark_red>dihabisi <dark_gray>" + killer.getName())));
                }
                if (scene != null) scene.shockwave();
                Effects.finale(style, scene, base, weapon);
                prey.stand.remove();
                ring(w, base, style == Style.MACE ? 3.5 : 2.2, Color.ORANGE);
                Material ground = base.clone().subtract(0, 0.5, 0).getBlock().getType();
                BlockData data = (ground.isSolid() ? ground : Material.STONE).createBlockData();
                w.spawnParticle(Particle.BLOCK, base, 120, 1.2, 0.2, 1.2, 0, data);
                ThreadLocalRandom r = ThreadLocalRandom.current();
                int amount = style == Style.MACE ? 18 : 9;
                for (int i = 0; i < amount; i++) {
                    BlockData piece = i % 3 == 0 ? Material.REDSTONE_BLOCK.createBlockData() : data;
                    Location at = base.clone().add(0, 0.3, 0);
                    at.setYaw(0);
                    BlockDisplay d = w.spawn(at, BlockDisplay.class, b -> {
                        b.setPersistent(false);
                        b.setBlock(piece);
                        b.setTransformation(new Transformation(new Vector3f(-0.15f), new Quaternionf(),
                            new Vector3f(0.3f), new Quaternionf()));
                        b.setTeleportDuration(1);
                    });
                    debris.add(d);
                    speed.add(new Vector(r.nextDouble(-0.25, 0.25), r.nextDouble(0.25, 0.6), r.nextDouble(-0.25, 0.25)));
                    keep(mine, d);
                }
            }

            private void hit(World w, Sound sound) {
                Location mid = chest(base);
                w.spawnParticle(Particle.CRIT, mid, 15, 0.3, 0.4, 0.3, 0.2);
                w.spawnParticle(Particle.BLOCK, mid, 20, 0.2, 0.3, 0.2, 0, Material.REDSTONE_BLOCK.createBlockData());
                w.playSound(base, sound, 1f, 1f);
            }

            private void remove() {
                cancel();
                if (scene != null) {
                    scene.clear();
                    scenes.remove(scene);
                }
                mine.forEach(Entity::remove);
                spawned.removeAll(mine);
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    // Posisi teleport spectator yang melihat focus, dimajukan kalau terhalang block
    static Location camera(Location focus, double angle, double distance, double height) {
        Vector offset = new Vector(Math.cos(angle) * distance, height, Math.sin(angle) * distance);
        double length = offset.length();
        Vector direction = offset.clone().normalize();
        var hit = focus.getWorld().rayTraceBlocks(focus, direction, length, FluidCollisionMode.NEVER, true);
        if (hit != null) length = Math.max(0.5, hit.getHitPosition().distance(focus.toVector()) - 0.3);
        Location eye = focus.clone().add(direction.clone().multiply(length));
        eye.setDirection(direction.multiply(-1));
        return eye.subtract(0, 1.62, 0);
    }

    private void keep(List<Entity> mine, Entity e) {
        mine.add(e);
        spawned.add(e);
    }

    private static Location chest(Location base) { return base.clone().add(0, 1.1, 0); }

    private static void move(Entity e, Location to) {
        to.setYaw(0);
        to.setPitch(0);
        e.teleport(to);
    }

    private static void ring(World w, Location center, double radius, Color color) {
        for (int i = 0; i < 24; i++) {
            double a = i * Math.PI / 12;
            w.spawnParticle(Particle.DUST, center.clone().add(Math.cos(a) * radius, 0.15, Math.sin(a) * radius),
                1, new Particle.DustOptions(color, 1.2f));
        }
    }
}
