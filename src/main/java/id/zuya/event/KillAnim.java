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

    // Mengembalikan tick saat korban harus benar-benar mati
    int play(Player victim, Player killer, Entity direct, boolean anchor) {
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

        String label = "<red><bold>" + style.name() + " <gray>" + killer.getName() + " ☠ " + victim.getName();
        for (Player p : base.getWorld().getNearbyPlayers(base, 24)) {
            p.sendActionBar(MiniMessage.miniMessage().deserialize(label));
        }
        if (style == Style.SWORD) return sword(base, forward, prey, hunter, weapon, victim, killer, mine);
        if (style == Style.MACE) return mace(base, forward, prey, hunter, weapon, victim, killer, mine);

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
        return 102;
    }

    private static final int SWORD_BUILD = 8, SWORD_IMPACT = 166;
    // Tick tiap lompatan ninja, makin lama makin cepat
    private static final int[] DASHES = {16, 22, 28, 33, 38, 42, 46, 50, 53, 56, 59};

    private int sword(Location base, Vector forward, Doll prey, Doll hunter, ItemStack weapon,
                      Player victim, Player killer, List<Entity> mine) {
        Scene scene = scenes.size() < 4 ? new Scene(plugin, base) : null;
        if (scene != null) {
            scenes.add(scene);
            scene.openPath(forward.getX(), forward.getZ());
            scene.build(Scene.Theme.DARAH);
        }
        double front = Math.atan2(forward.getZ(), forward.getX());

        new BukkitRunnable() {
            int tick;
            final List<ItemDisplay> swords = new ArrayList<>();
            final List<Vector> aims = new ArrayList<>();
            ItemDisplay stabber, giant;
            final Debris debris = new Debris(base, mine);
            Location spot = base.clone().add(forward.clone().multiply(2.2));
            double[] swing = Doll.STRIKE;
            int lastHit = -10;

            @Override
            public void run() {
                World w = base.getWorld();
                int t = tick++ - SWORD_BUILD;
                debris.fly(w);
                if (t < SWORD_IMPACT) {
                    victimMoves(w, t);
                    hunterMoves(w, t);
                    blades(w, t);
                }
                if (t >= 0 && t < SWORD_IMPACT) {
                    w.spawnParticle(Particle.CRIMSON_SPORE, base.clone().add(0, 2, 0), 40, 3, 2, 3, 0.01);
                    w.spawnParticle(Particle.LARGE_SMOKE, base, 8, 2, 0.1, 2, 0.01);
                    w.spawnParticle(Particle.DUST, chest(), 12, 0.4, 0.6, 0.4, 0, new Particle.DustOptions(Color.fromRGB(150, 0, 0), 1.6f));
                }
                if (t % 3 == 0) bedrock(w);
                if (t == SWORD_IMPACT) impact(w);
                if (t == SWORD_IMPACT + 16 && scene != null) scene.shatter();
                if (t >= SWORD_IMPACT + 38) {
                    cancel();
                    if (scene != null) {
                        scene.clear();
                        scenes.remove(scene);
                    }
                    mine.forEach(Entity::remove);
                    spawned.removeAll(mine);
                }
            }

            private double lift(int t) { return Lens.ease((t - 66) / 8.0); }

            private Location chest() { return base.clone().add(0, 1.1 + lift(tick - SWORD_BUILD), 0); }

            // Korban terus meronta, mencoba lepas
            private void victimMoves(World w, int t) {
                double[] pose = (t < 66 ? Doll.SCARED : Doll.LIFTED).clone();
                double a = Math.sin(t * 1.1), b = Math.cos(t * 0.8);
                pose[1] += a * 28;
                pose[2] += b * 10;
                pose[4] += b * 16;
                pose[6] += a * 30;
                pose[9] -= b * 30;
                pose[8] += b * 14;
                pose[11] += a * 14;
                pose[12] += a * 36;
                pose[15] -= a * 36;
                boolean struck = t - lastHit < 3;
                prey.pose(struck ? (t % 2 == 0 ? Doll.HIT_A : Doll.HIT_B) : pose, struck ? 0.75 : 0.5);
                Location at = base.clone().add(Math.sin(t * 2.3) * 0.07, lift(t), Math.cos(t * 1.9) * 0.07);
                prey.stand.teleport(at);
            }

            private void hunterMoves(World w, int t) {
                boolean away = false;
                double[] pose = Doll.GUARD;
                double speed = 0.5;
                if (t < 6) {
                    pose = Doll.WINDUP;
                } else if (t < DASHES[0]) {
                    pose = Doll.STRIKE;
                    speed = 0.85;
                    if (t == 6) {
                        spot = place(front, 1.3, 0);
                        cut(w, t, 4);
                    }
                } else if (t < 63) { // ninja: berpindah sambil menebas
                    for (int i = 0; i < DASHES.length; i++) {
                        if (t != DASHES[i]) continue;
                        Location from = spot;
                        spot = place(front + i * 2.4, 1.7, i % 3 == 2 ? 0.9 : 0);
                        swing = i % 2 == 0 ? Doll.STRIKE : Doll.BACKHAND;
                        dash(w, from, spot);
                        cut(w, t, 3);
                    }
                    pose = swing;
                    speed = 1;
                } else if (t < 68) { // angkat tangan
                    if (t == 63) {
                        Location from = spot;
                        spot = place(front, 2.1, 0);
                        dash(w, from, spot);
                    }
                    pose = Doll.WINDUP;
                    speed = 0.6;
                } else if (t < 80) { // pukul tanah satu tangan
                    pose = Doll.GROUND;
                    speed = 0.8;
                    if (t == 68) {
                        spot = place(front, 2.1, -0.35);
                        slamGround(w, spot);
                        if (scene != null) {
                            scene.pillars();
                            scene.chains(2.4f);
                        }
                        w.playSound(base, Sound.BLOCK_CHAIN_PLACE, 2f, 0.5f);
                    }
                } else if (t < 86) {
                    pose = Doll.STAB_BACK;
                    if (t == 80) spot = place(front, 1.4, 0);
                } else if (t < 100) { // tusuk dan tahan
                    pose = Doll.STAB;
                    speed = 0.85;
                    if (t == 86) {
                        spot = place(front, 1.0, 0);
                        stab(w, t);
                    }
                    if (t % 3 == 0) blood(w, 40);
                } else if (t < 108) { // cabut
                    pose = Doll.BACKHAND;
                    if (t == 100) pull(w, t);
                } else if (t < 130) { // berjalan membelakangi korban
                    pose = (t / 5) % 2 == 0 ? Doll.STEP_R : Doll.STEP_L;
                    speed = 0.35;
                    away = true;
                    spot = place(front, 1.4 + (t - 108) * 0.12, 0);
                } else {
                    pose = Doll.CALL;
                    speed = 0.18;
                    away = true;
                    if (t == 130) w.playSound(base, Sound.ENTITY_WARDEN_ROAR, 2f, 0.8f);
                    if (t % 3 == 0) w.spawnParticle(Particle.SOUL_FIRE_FLAME, spot.clone().add(0, 1.2, 0), 14, 0.5, 0.8, 0.5, 0.05);
                }
                hunter.pose(pose, speed);
                Location to = spot.clone();
                Vector look = base.toVector().subtract(to.toVector()).setY(0);
                if (away) look.multiply(-1);
                to.setDirection(look);
                hunter.stand.teleport(to);
            }

            private Location place(double angle, double distance, double height) {
                return base.clone().add(Math.cos(angle) * distance, height, Math.sin(angle) * distance);
            }

            private void dash(World w, Location from, Location to) {
                Vector step = to.toVector().subtract(from.toVector()).multiply(1.0 / 14);
                for (int i = 0; i <= 14; i++) {
                    Location p = from.clone().add(step.clone().multiply(i)).add(0, 1, 0);
                    w.spawnParticle(Particle.DUST, p, 4, 0.1, 0.35, 0.1, 0, new Particle.DustOptions(Color.fromRGB(20, 20, 20), 2f));
                    w.spawnParticle(Particle.SMOKE, p, 3, 0.1, 0.2, 0.1, 0.01);
                }
                for (Location end : new Location[] {from, to}) {
                    w.spawnParticle(Particle.LARGE_SMOKE, end.clone().add(0, 1, 0), 30, 0.3, 0.6, 0.3, 0.05);
                    w.spawnParticle(Particle.PORTAL, end.clone().add(0, 1, 0), 40, 0.3, 0.6, 0.3, 0.6);
                }
                w.playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.7f);
                for (int i = 1; i < 4; i++) {
                    leapTrail(w, from.clone().add(to.toVector().subtract(from.toVector()).multiply(i / 4.0)), tick + i);
                }
                for (Location end : new Location[] {from, to}) {
                    Location floor = end.clone();
                    floor.setY(base.getY());
                    leapBurst(w, floor);
                    leapChunks(debris, w, floor, 1);
                }
            }

            private void cut(World w, int t, int amount) {
                lastHit = t;
                for (int i = 0; i < amount; i++) {
                    if (scene != null) scene.slash((float) (1.1 + lift(t)));
                }
                w.spawnParticle(Particle.SWEEP_ATTACK, chest(), 6, 0.6, 0.6, 0.6, 0);
                w.spawnParticle(Particle.CRIT, chest(), 45, 0.5, 0.6, 0.5, 0.5);
                blood(w, 60);
                w.playSound(base, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.5f, 0.8f);
            }

            private void blood(World w, int amount) {
                w.spawnParticle(Particle.BLOCK, chest(), amount, 0.35, 0.45, 0.35, 0.2, Material.REDSTONE_BLOCK.createBlockData());
                w.spawnParticle(Particle.DAMAGE_INDICATOR, chest(), amount / 10 + 1, 0.4, 0.5, 0.4, 0.3);
            }

            private void slamGround(World w, Location at) {
                Material ground = base.clone().subtract(0, 0.5, 0).getBlock().getType();
                BlockData data = (ground.isSolid() ? ground : Material.STONE).createBlockData();
                w.spawnParticle(Particle.BLOCK, at.clone().add(0, 0.5, 0), 150, 0.8, 0.2, 0.8, 0.3, data);
                w.spawnParticle(Particle.BLOCK, base, 250, 2.5, 0.2, 2.5, 0.3, data);
                w.spawnParticle(Particle.EXPLOSION, base, 8, 1.5, 0.2, 1.5, 0);
                for (int i = 1; i <= 4; i++) ring(w, base, i * 0.9, Color.RED);
                w.playSound(base, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2f, 0.7f);
            }

            // Pedang yang ujungnya mengarah ke korban; aim = arah dari korban ke pedang
            private ItemDisplay spawnSword(Location at, Vector aim, float size) {
                Location start = at.clone();
                start.setYaw(0);
                start.setPitch(0);
                ItemDisplay d = start.getWorld().spawn(start, ItemDisplay.class, s -> {
                    s.setPersistent(false);
                    s.setItemStack(weapon);
                    s.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                    s.setBrightness(new Display.Brightness(15, 15));
                    Vector3f point = new Vector3f((float) -aim.getX(), (float) -aim.getY(), (float) -aim.getZ());
                    Quaternionf turn = new Quaternionf().rotationTo(new Vector3f(-1, 1, 0).normalize(), point);
                    s.setTransformation(new Transformation(new Vector3f(), turn, new Vector3f(size), new Quaternionf()));
                    s.setTeleportDuration(3);
                });
                keep(mine, d);
                return d;
            }

            private void stab(World w, int t) {
                lastHit = t;
                hunter.stand.getEquipment().setItemInMainHand(null);
                stabber = spawnSword(chest().add(forward.clone().multiply(0.35)), forward.clone(), 1.7f);
                w.spawnParticle(Particle.BLOCK, chest().subtract(forward.clone().multiply(0.6)), 120, 0.2, 0.2, 0.2, 0.4,
                    Material.REDSTONE_BLOCK.createBlockData());
                blood(w, 100);
                w.playSound(base, Sound.ITEM_TRIDENT_HIT, 2f, 0.6f);
                w.playSound(base, Sound.ENTITY_PLAYER_HURT, 2f, 0.7f);
            }

            private void pull(World w, int t) {
                lastHit = t;
                if (stabber != null) stabber.remove();
                hunter.stand.getEquipment().setItemInMainHand(weapon);
                blood(w, 160);
                for (int i = 1; i <= 10; i++) {
                    w.spawnParticle(Particle.DUST, chest().add(forward.clone().multiply(i * 0.2)), 8, 0.1, 0.1, 0.1, 0,
                        new Particle.DustOptions(Color.fromRGB(170, 0, 0), 1.8f));
                }
                w.playSound(base, Sound.ITEM_TRIDENT_RETURN, 2f, 0.6f);
            }

            // Pedang dari segala arah, lalu pedang raksasa dari langit
            private void blades(World w, int t) {
                if (t >= 130 && t < 146) {
                    for (int n = 0; n < 2; n++) {
                        int i = swords.size();
                        double angle = i * 2.4, up = 0.1 + (i % 6) * 0.15;
                        Vector aim = new Vector(Math.cos(angle), up, Math.sin(angle)).normalize();
                        // jangan menembus badan pembunuh yang berdiri di depan
                        if (aim.getX() * forward.getX() + aim.getZ() * forward.getZ() > 0.75) aim.setY(1.3).normalize();
                        Location at = chest().add(aim.clone().multiply(4.2));
                        swords.add(spawnSword(at, aim, 1.2f));
                        aims.add(aim);
                        w.spawnParticle(Particle.ENCHANTED_HIT, at, 15, 0.2, 0.2, 0.2, 0.2);
                        w.playSound(at, Sound.ITEM_TRIDENT_RETURN, 0.7f, 1.6f);
                    }
                }
                // ditembakkan bergelombang, tiap tick beberapa pedang
                if (t >= 150 && t < 158) {
                    for (int i = (t - 150) * 4; i < (t - 149) * 4 && i < swords.size(); i++) {
                        move(swords.get(i), chest().add(aims.get(i).clone().multiply(0.5)));
                        lastHit = t;
                        blood(w, 30);
                        w.playSound(base, Sound.ITEM_TRIDENT_HIT, 1f, 0.8f + i % 4 * 0.2f);
                    }
                }
                if (t == 156) {
                    giant = spawnSword(base.clone().add(0, 13, 0), new Vector(0, 1, 0), 6f);
                    w.playSound(base, Sound.ENTITY_WITHER_SHOOT, 2f, 0.5f);
                }
                if (giant != null) w.spawnParticle(Particle.FLAME, giant.getLocation(), 30, 0.4, 1.5, 0.4, 0.05);
                if (t == 162) move(giant, base.clone().add(0, 3.6, 0));
            }

            // Bedrock tidak melihat item display, jadi pedang digambar dengan partikel
            private void bedrock(World w) {
                if (scene != null) scene.pulse();
                List<ItemDisplay> all = new ArrayList<>(swords);
                if (giant != null) all.add(giant);
                if (stabber != null) all.add(stabber);
                for (Player p : w.getNearbyPlayers(base, 32)) {
                    if (p.getUniqueId().getMostSignificantBits() != 0) continue;
                    for (ItemDisplay d : all) {
                        if (d.isValid()) p.spawnParticle(Particle.CRIT, d.getLocation(), d == giant ? 60 : 5, 0.15, d == giant ? 1.8 : 0.15, 0.15, 0);
                    }
                }
            }

            private void impact(World w) {
                Location mid = chest();
                prey.stand.remove();
                swords.forEach(Entity::remove);
                blood(w, 400);
                w.spawnParticle(Particle.EXPLOSION_EMITTER, mid, 4, 1, 0.5, 1, 0);
                w.spawnParticle(Particle.DUST, mid, 250, 1.5, 1.5, 1.5, 0, new Particle.DustOptions(Color.RED, 2f));
                w.spawnParticle(Particle.SOUL, mid, 60, 0.6, 1, 0.6, 0.1);
                w.spawnParticle(Particle.LAVA, base, 80, 2, 0.3, 2, 0);
                w.spawnParticle(Particle.SONIC_BOOM, mid, 3, 0.5, 0.5, 0.5, 0);
                w.strikeLightningEffect(base);
                w.playSound(base, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.6f);
                w.playSound(base, Sound.BLOCK_ANVIL_LAND, 2f, 0.5f);
                w.playSound(base, Sound.ENTITY_PLAYER_DEATH, 2f, 0.7f);
                for (Player p : w.getNearbyPlayers(base, 24)) {
                    p.showTitle(net.kyori.adventure.title.Title.title(net.kyori.adventure.text.Component.empty(),
                        MiniMessage.miniMessage().deserialize("<dark_gray>" + victim.getName() + " <dark_red>dihabisi <dark_gray>" + killer.getName())));
                }
                if (scene != null) scene.shockwave();
                Effects.finale(Style.SWORD, scene, base, weapon);
                for (int i = 1; i <= 4; i++) ring(w, base, i, Color.RED);
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return SWORD_BUILD + SWORD_IMPACT + 1;
    }

    private static final int MACE_BUILD = 8, MACE_IMPACT = 124;

    // Mace: dipukul ke udara, dihantam jatuh, lalu dihancurkan mace raksasa
    private int mace(Location base, Vector forward, Doll prey, Doll hunter, ItemStack weapon,
                     Player victim, Player killer, List<Entity> mine) {
        Scene scene = scenes.size() < 4 ? new Scene(plugin, base) : null;
        if (scene != null) scenes.add(scene);
        Material under = base.clone().subtract(0, 0.5, 0).getBlock().getType();
        BlockData ground = (under.isSolid() ? under : Material.STONE).createBlockData();
        BlockData red = Material.REDSTONE_BLOCK.createBlockData();

        new BukkitRunnable() {
            int tick;
            ItemDisplay giant;
            final Debris debris = new Debris(base, mine);

            @Override
            public void run() {
                World w = base.getWorld();
                int t = tick++ - MACE_BUILD;
                if (t < MACE_IMPACT) {
                    victimMoves(t);
                    hunterMoves(w, t);
                }
                if (t >= 0 && t < MACE_IMPACT) {
                    w.spawnParticle(Particle.LARGE_SMOKE, base, 10, 2, 0.1, 2, 0.02);
                    w.spawnParticle(Particle.FLAME, base, 8, 2.5, 0.1, 2.5, 0.02);
                    w.spawnParticle(Particle.DUST, chest(t), 14, 0.4, 0.5, 0.4, 0, new Particle.DustOptions(Color.fromRGB(150, 0, 0), 2f));
                }
                debris.fly(w);
                // percikan mengelilingi arena dan batu kecil terus pecah
                if (t >= 0 && t < MACE_IMPACT) {
                    for (int i = 0; i < 3; i++) {
                        double a = t * 0.35 + i * Math.PI * 2 / 3;
                        Location at = base.clone().add(Math.cos(a) * 3.5, (t % 30) * 0.1, Math.sin(a) * 3.5);
                        w.spawnParticle(Particle.SOUL_FIRE_FLAME, at, 5, 0.1, 0.1, 0.1, 0.02);
                        w.spawnParticle(Particle.ELECTRIC_SPARK, at, 6, 0.2, 0.2, 0.2, 0.2);
                    }
                    w.spawnParticle(Particle.BLOCK, base, 30, 3, 0.2, 3, 0.2, ground);
                    w.spawnParticle(Particle.ASH, base.clone().add(0, 2, 0), 60, 4, 2, 4, 0);
                    if (t > 46 && t % 6 == 0) debris.burst(w, base, 3, ground, 0.18);
                }
                if (t % 3 == 0) {
                    if (scene != null) scene.pulse();
                    if (giant != null && giant.isValid()) {
                        for (Player p : w.getNearbyPlayers(base, 32)) {
                            if (p.getUniqueId().getMostSignificantBits() != 0) continue;
                            p.spawnParticle(Particle.LARGE_SMOKE, giant.getLocation(), 60, 1, 1.5, 1, 0);
                        }
                    }
                }
                if (t == MACE_IMPACT) impact(w);
                if (t == MACE_IMPACT + 16 && scene != null) scene.shatter();
                if (t >= MACE_IMPACT + 38) {
                    cancel();
                    if (scene != null) {
                        scene.clear();
                        scenes.remove(scene);
                    }
                    mine.forEach(Entity::remove);
                    spawned.removeAll(mine);
                }
            }

            // Tinggi korban: dilempar ke udara, lalu dihantam turun
            private double lift(int t) {
                if (t < 12) return 0;
                if (t < 42) return 3.2 * Lens.ease((t - 12) / 14.0);
                return 3.2 * (1 - Lens.ease((t - 42) / 4.0)) - 0.45 * Lens.ease((t - 44) / 3.0);
            }

            private Location chest(int t) { return base.clone().add(0, 1.1 + lift(t), 0); }

            // Korban terus meronta
            private void victimMoves(int t) {
                double[] pose = (t < 12 ? Doll.SCARED : Doll.LIFTED).clone();
                double a = Math.sin(t * 1.1), b = Math.cos(t * 0.8);
                pose[1] += a * 28;
                pose[4] += b * 16;
                pose[6] += a * 32;
                pose[9] -= b * 32;
                pose[12] += a * 38;
                pose[15] -= a * 38;
                boolean struck = (t >= 12 && t < 17) || (t >= 42 && t < 50);
                prey.pose(struck ? Doll.HIT_A : pose, struck ? 0.8 : 0.5);
                prey.stand.teleport(base.clone().add(Math.sin(t * 2.3) * 0.07, lift(t), Math.cos(t * 1.9) * 0.07));
            }

            private boolean airborne;

            private void hunterMoves(World w, int t) {
                double distance = 2.2, height = 0, speed = 0.5;
                double[] pose = Doll.GUARD;
                if (t < 12) { // ancang-ancang
                    pose = Doll.WINDUP;
                    distance = 2.2 - 1.0 * Lens.ease(t / 12.0);
                } else if (t < 22) { // pukulan ke atas
                    pose = Doll.LEAP;
                    speed = 0.9;
                    distance = 1.2;
                    if (t == 12) launch(w);
                } else if (t < 42) { // melompat di atas korban
                    pose = t < 34 ? Doll.LEAP : Doll.WINDUP;
                    distance = 1.2 - 0.5 * Lens.ease((t - 22) / 14.0);
                    height = 5.5 * Lens.ease((t - 22) / 14.0);
                    w.spawnParticle(Particle.GUST, base.clone().add(0, height, 0), 1, 0.3, 0.3, 0.3, 0);
                } else if (t < 60) { // hantaman pertama
                    pose = Doll.SLAM;
                    speed = 0.9;
                    distance = 0.9;
                    height = 5.5 * (1 - Lens.ease((t - 42) / 4.0));
                    if (t == 46) crater(w);
                } else if (t < 78) { // mundur, korban tertanam
                    pose = Doll.COLD;
                    speed = 0.2;
                    distance = 0.9 + 1.9 * Lens.ease((t - 60) / 14.0);
                    if (t % 4 == 0) w.spawnParticle(Particle.BLOCK, chest(t), 30, 0.3, 0.3, 0.3, 0.1, red);
                } else if (t < 90) { // pukul tanah, rantai mengikat
                    pose = Doll.GROUND;
                    speed = 0.8;
                    distance = 2.6;
                    height = -0.35;
                    if (t == 80) bind(w);
                } else if (t < 116) { // terbang, mace raksasa muncul
                    pose = Doll.CALL;
                    speed = 0.35;
                    double up = Lens.ease((t - 90) / 18.0);
                    distance = 2.6 - 1.2 * up;
                    height = 6 * up;
                    w.spawnParticle(Particle.SOUL_FIRE_FLAME, base.clone().add(forward.clone().multiply(distance)).add(0, height + 1, 0),
                        16, 0.4, 0.6, 0.4, 0.05);
                    if (t == 98) summon(w);
                } else { // menukik bersama mace raksasa
                    pose = Doll.SLAM;
                    speed = 1;
                    distance = 1.4;
                    height = 6 * (1 - Lens.ease((t - 116) / 8.0));
                    if (t == 118 && giant != null) move(giant, base.clone().add(0, 2.2, 0));
                }
                hunter.pose(pose, speed);
                Location to = base.clone().add(forward.clone().multiply(distance)).add(0, height, 0);
                to.setDirection(forward.clone().multiply(-1));
                hunter.stand.teleport(to);
                boolean now = height > 0.4;
                if (now) leapTrail(w, to, t);
                if (now != airborne) {
                    airborne = now;
                    Location floor = to.clone();
                    floor.setY(base.getY());
                    leapBurst(w, floor);
                    leapChunks(debris, w, floor, now ? 3 : 5);
                    w.playSound(floor, now ? Sound.ENTITY_BREEZE_JUMP : Sound.ENTITY_IRON_GOLEM_ATTACK, 2f, 0.6f);
                }
            }

            private void launch(World w) {
                w.spawnParticle(Particle.BLOCK, base, 150, 0.8, 0.2, 0.8, 0.4, ground);
                w.spawnParticle(Particle.GUST_EMITTER_SMALL, base, 3, 0.5, 0.2, 0.5, 0);
                w.spawnParticle(Particle.CRIT, chest(12), 60, 0.4, 0.5, 0.4, 0.6);
                for (int i = 1; i <= 3; i++) ring(w, base, i, Color.ORANGE);
                w.playSound(base, Sound.ITEM_MACE_SMASH_AIR, 2f, 1f);
                debris.burst(w, base, 14, ground, 0.35);
            }

            private void crater(World w) {
                w.spawnParticle(Particle.EXPLOSION_EMITTER, base, 3, 1, 0.2, 1, 0);
                w.spawnParticle(Particle.BLOCK, base, 350, 2.5, 0.3, 2.5, 0.4, ground);
                w.spawnParticle(Particle.BLOCK, chest(46), 160, 0.4, 0.3, 0.4, 0.3, red);
                w.spawnParticle(Particle.LAVA, base, 50, 2, 0.2, 2, 0);
                for (int i = 1; i <= 5; i++) ring(w, base, i * 0.9, Color.RED);
                w.playSound(base, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2f, 0.8f);
                w.playSound(base, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.6f);
                w.playSound(base, Sound.BLOCK_DEEPSLATE_BREAK, 2f, 0.5f);
                w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, base, 50, 2.5, 0.2, 2.5, 0.03);
                debris.burst(w, base, 30, ground, 0.5);
                debris.burst(w, chest(46), 10, red, 0.3);
                if (scene == null) return;
                // retakan dan dua gelombang pilar
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    float x = (float) Math.cos(a), z = (float) Math.sin(a);
                    scene.beam(Material.MAGMA_BLOCK, new Vector3f(0, 0.04f, 0), new Vector3f(x * 4.5f, 0.04f, z * 4.5f), 0.25f, 0, 4);
                    scene.beam(Material.TUFF, new Vector3f(x * 2, 0, z * 2), new Vector3f(x * 2.3f, 1.3f, z * 2.3f), 0.6f, 2, 3);
                    scene.beam(Material.POLISHED_BLACKSTONE, new Vector3f(x * 3.5f, 0, z * 3.5f), new Vector3f(x * 3.9f, 0.8f, z * 3.9f), 0.5f, 6, 3);
                }
            }

            private void bind(World w) {
                if (scene != null) scene.chains(0.8f);
                w.spawnParticle(Particle.BLOCK, base, 120, 1.5, 0.2, 1.5, 0.3, ground);
                w.playSound(base, Sound.BLOCK_CHAIN_PLACE, 2f, 0.5f);
                debris.burst(w, base, 12, ground, 0.35);
                w.playSound(base, Sound.ENTITY_IRON_GOLEM_ATTACK, 2f, 0.6f);
            }

            private void summon(World w) {
                Location sky = base.clone().add(0, 10, 0);
                sky.setYaw(0);
                sky.setPitch(0);
                giant = w.spawn(sky, ItemDisplay.class, d -> {
                    d.setPersistent(false);
                    d.setItemStack(weapon);
                    d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                    d.setBrightness(new Display.Brightness(15, 15));
                    Quaternionf down = new Quaternionf().rotationTo(new Vector3f(-1, 1, 0).normalize(), new Vector3f(0, -1, 0));
                    d.setTransformation(new Transformation(new Vector3f(), down, new Vector3f(6f), new Quaternionf()));
                    d.setTeleportDuration(5);
                });
                keep(mine, giant);
                w.spawnParticle(Particle.ELECTRIC_SPARK, sky, 150, 1.5, 1.5, 1.5, 0.4);
                w.strikeLightningEffect(base.clone().add(4, 0, 0));
                w.strikeLightningEffect(base.clone().add(-4, 0, 0));
                w.playSound(base, Sound.ENTITY_WARDEN_ROAR, 2f, 0.7f);
                debris.burst(w, base, 16, Material.MAGMA_BLOCK.createBlockData(), 0.4);
            }

            private void impact(World w) {
                Location mid = base.clone().add(0, 0.8, 0);
                prey.stand.remove();
                w.spawnParticle(Particle.EXPLOSION_EMITTER, mid, 6, 2, 0.5, 2, 0);
                w.spawnParticle(Particle.BLOCK, mid, 400, 0.6, 0.6, 0.6, 0.6, red);
                w.spawnParticle(Particle.BLOCK, base, 500, 3, 0.4, 3, 0.6, ground);
                w.spawnParticle(Particle.DUST, mid, 250, 2, 1, 2, 0, new Particle.DustOptions(Color.RED, 2f));
                w.spawnParticle(Particle.SOUL, mid, 60, 0.8, 1, 0.8, 0.1);
                w.spawnParticle(Particle.SONIC_BOOM, mid, 4, 1, 0.5, 1, 0);
                w.strikeLightningEffect(base);
                w.playSound(base, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2f, 0.5f);
                w.playSound(base, Sound.BLOCK_ANVIL_LAND, 2f, 0.5f);
                w.playSound(base, Sound.ENTITY_PLAYER_DEATH, 2f, 0.7f);
                w.playSound(base, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 2f, 0.8f);
                w.spawnParticle(Particle.LAVA, base, 100, 3, 0.3, 3, 0);
                w.spawnParticle(Particle.FLAME, mid, 250, 0.5, 0.5, 0.5, 0.4);
                w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, base, 80, 3, 0.3, 3, 0.05);
                debris.burst(w, base, 40, ground, 0.65);
                debris.burst(w, mid, 20, red, 0.5);
                debris.burst(w, base, 10, Material.MAGMA_BLOCK.createBlockData(), 0.55);
                for (Player p : w.getNearbyPlayers(base, 24)) {
                    p.showTitle(net.kyori.adventure.title.Title.title(net.kyori.adventure.text.Component.empty(),
                        MiniMessage.miniMessage().deserialize("<dark_gray>" + victim.getName() + " <dark_red>dihancurkan <dark_gray>" + killer.getName())));
                }
                if (scene != null) scene.shockwave();
                Effects.finale(Style.MACE, scene, base, weapon);
                for (int i = 1; i <= 6; i++) ring(w, base, i, Color.ORANGE);
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return MACE_BUILD + MACE_IMPACT + 1;
    }

    // Block pecah yang terlempar lalu hilang; dibatasi 90 sekaligus agar tidak berat
    private final class Debris {
        private final class Chunk {
            final BlockDisplay d;
            final Vector v;
            int life = 30;
            Chunk(BlockDisplay d, Vector v) { this.d = d; this.v = v; }
        }

        private final List<Chunk> chunks = new ArrayList<>();
        private final Location base;
        private final List<Entity> mine;

        Debris(Location base, List<Entity> mine) {
            this.base = base;
            this.mine = mine;
        }

        void burst(World w, Location from, int amount, BlockData data, double power) {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            for (int i = 0; i < amount && chunks.size() < 90; i++) {
                Location at = from.clone().add(r.nextDouble(-0.8, 0.8), 0.3, r.nextDouble(-0.8, 0.8));
                at.setYaw(0);
                at.setPitch(0);
                float size = (float) r.nextDouble(0.2, 0.55);
                Quaternionf spin = new Quaternionf().rotationXYZ(r.nextFloat() * 6, r.nextFloat() * 6, r.nextFloat() * 6);
                BlockDisplay d = w.spawn(at, BlockDisplay.class, b -> {
                    b.setPersistent(false);
                    b.setBlock(data);
                    b.setTransformation(new Transformation(new Vector3f(-size / 2), spin, new Vector3f(size), new Quaternionf()));
                    b.setTeleportDuration(1);
                });
                keep(mine, d);
                chunks.add(new Chunk(d, new Vector(r.nextDouble(-power, power), r.nextDouble(0.2, 0.25 + power),
                    r.nextDouble(-power, power))));
            }
        }

        void fly(World w) {
            for (Iterator<Chunk> it = chunks.iterator(); it.hasNext(); ) {
                Chunk c = it.next();
                if (--c.life <= 0) {
                    w.spawnParticle(Particle.BLOCK, c.d.getLocation(), 8, 0.1, 0.1, 0.1, 0.1, c.d.getBlock());
                    c.d.remove();
                    it.remove();
                    continue;
                }
                c.v.setY(c.v.getY() - 0.07);
                Location to = c.d.getLocation().add(c.v);
                if (to.getY() < base.getY()) { // berhenti di tanah
                    to.setY(base.getY());
                    c.v.zero();
                }
                c.d.teleport(to);
            }
        }
    }

    private static final Color[] LEAP_COLORS = {Color.fromRGB(15, 5, 20), Color.fromRGB(150, 30, 220), Color.fromRGB(200, 0, 0)};

    // Jejak hitam, ungu dan merah mengelilingi badan pembunuh di udara
    private static void leapTrail(World w, Location at, int t) {
        Location body = at.clone().add(0, 1, 0);
        for (int i = 0; i < LEAP_COLORS.length; i++) {
            double a = t * 0.9 + i * Math.PI * 2 / 3;
            w.spawnParticle(Particle.DUST, body.clone().add(Math.cos(a) * 0.9, Math.sin(t * 0.5) * 0.4, Math.sin(a) * 0.9),
                6, 0.08, 0.15, 0.08, 0, new Particle.DustOptions(LEAP_COLORS[i], 1.8f));
        }
        w.spawnParticle(Particle.REVERSE_PORTAL, body, 18, 0.3, 0.6, 0.3, 0.08);
        w.spawnParticle(Particle.WITCH, body, 5, 0.35, 0.6, 0.35, 0);
        w.spawnParticle(Particle.LARGE_SMOKE, body, 4, 0.2, 0.4, 0.2, 0.01);
    }

    // Ledakan tiga warna saat lepas landas dan mendarat
    private static void leapBurst(World w, Location at) {
        for (int i = 0; i < LEAP_COLORS.length; i++) {
            ring(w, at, 0.8 + i * 0.7, LEAP_COLORS[i]);
            w.spawnParticle(Particle.DUST, at.clone().add(0, 0.5, 0), 40, 0.7, 0.4, 0.7, 0,
                new Particle.DustOptions(LEAP_COLORS[i], 2f));
        }
        w.spawnParticle(Particle.PORTAL, at.clone().add(0, 0.5, 0), 60, 0.4, 0.3, 0.4, 0.9);
        w.spawnParticle(Particle.SQUID_INK, at.clone().add(0, 0.3, 0), 20, 0.3, 0.1, 0.3, 0.15);
    }

    private static void leapChunks(Debris debris, World w, Location at, int amount) {
        for (Material m : new Material[] {Material.OBSIDIAN, Material.CRYING_OBSIDIAN, Material.REDSTONE_BLOCK}) {
            debris.burst(w, at, amount, m.createBlockData(), 0.3);
        }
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
