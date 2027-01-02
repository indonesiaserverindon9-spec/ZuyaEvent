package id.zuya.event;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntConsumer;

// Animasi kill: hanya visual, tanpa damage dan tanpa mengubah block
final class KillAnim {
    enum Style { SWORD, AXE, MACE, FIST, BOW, ITEM, TRIDENT, CRYSTAL, ANCHOR, BLOCK, TOOL, SPEAR }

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

    // Tinggi korban saat ini, supaya kamera korban bisa mengikutinya
    private final Map<UUID, Double> lifts = new HashMap<>();

    double lift(UUID victim) { return lifts.getOrDefault(victim, 0.0); }

    // Posisi kamera first person korban; null = kamera sinematik biasa
    private final Map<UUID, Location> views = new HashMap<>();

    Location firstPerson(UUID victim) { return views.get(victim); }

    // Kamera Mace lebih dekat daripada jurus lain
    private final Set<UUID> closeUp = new HashSet<>();

    double zoom(UUID victim) { return closeUp.contains(victim) ? 0.68 : 1; }

    void clear() {
        lifts.clear();
        views.clear();
        closeUp.clear();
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
            : type.endsWith("_SPEAR") ? Style.SPEAR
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

        String label = "<red><bold>" + style.name() + " <gray>" + killer.getName() + " ☠ " + victim.getName();
        for (Player p : base.getWorld().getNearbyPlayers(base, 24)) {
            p.sendActionBar(MiniMessage.miniMessage().deserialize(label));
        }
        if (style == Style.AXE) return axe(base, front, weapon, victim, killer, mine);
        if (style == Style.FIST) return fist(base, victim, killer, mine);
        if (style == Style.BOW) return bow(base, front, weapon, victim, killer, mine);
        if (style == Style.TRIDENT) return trident(base, front, victim, killer, mine);
        if (style == Style.CRYSTAL) return crystal(base, front, victim, killer, mine);
        if (style == Style.ANCHOR) return anchor(base, front, victim, killer, mine);
        if (style == Style.TOOL) return tool(base, front, weapon, victim, killer, mine);
        if (style == Style.BLOCK) return block(base, front, weapon, victim, killer, mine);
        if (style == Style.ITEM) return item(base, front, weapon, victim, killer, mine);
        if (style == Style.SPEAR) return spear(base, front, weapon, victim, killer, mine);

        Doll prey = new Doll(base, victim, null, Color.fromRGB(150, 20, 20));
        Location stance = base.clone().add(front.clone().multiply(2.2));
        stance.setDirection(front.clone().multiply(-1));
        Doll hunter = new Doll(stance, killer, weapon.getType().isAir() || style == Style.FIST ? null : weapon,
            Color.fromRGB(25, 25, 25));
        keep(mine, prey.stand);
        keep(mine, hunter.stand);
        Vector forward = front;

        if (style == Style.SWORD) return sword(base, forward, prey, hunter, weapon, victim, killer, mine);
        closeUp.remove(victim.getUniqueId());
        if (style == Style.MACE) closeUp.add(victim.getUniqueId());
        if (style == Style.MACE) return mace(base, forward, prey, hunter, weapon, victim, killer, mine);

        List<ItemDisplay> blades = new ArrayList<>();
        List<Vector> aims = new ArrayList<>();
        int count = switch (style) {
            case SWORD, BOW, BLOCK -> 6;
            case TRIDENT, TOOL -> 5;
            case ITEM, CRYSTAL, ANCHOR -> 4;
            case AXE, MACE, SPEAR -> 1;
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
                w.spawnParticle(ambient, base.clone().add(0, 3, 0), tipis(14), 4, 2, 4, 0.01, null, false);
                w.spawnParticle(Particle.SMOKE, base.clone().add(Math.cos(tick * 0.35) * 1.8, (tick % 40) * 0.08,
                    Math.sin(tick * 0.35) * 1.8), tipis(2), 0.05, 0.05, 0.05, 0, null, false);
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
                            if (giant.isValid()) p.spawnParticle(Particle.LARGE_SMOKE, giant.getLocation(), tipis(25), 0.3, 1.2, 0.3, 0);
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
                    w.spawnParticle(Particle.BLOCK, chest(base).add(0, lift, 0), tipis(30), 0.25, 0.3, 0.25, 0, Material.REDSTONE_BLOCK.createBlockData(), false);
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
                    if (t > 8 && t < 36) w.spawnParticle(Particle.ENCHANTED_HIT, blade.getLocation(), 4, 0.3, 0.3, 0.3, 0, null, false);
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
                w.spawnParticle(Particle.SOUL, mid, 30, 0.4, 0.7, 0.4, 0.05, null, false);
                w.spawnParticle(Particle.DUST, mid, tipis(80), 0.5, 0.8, 0.5, 0, new Particle.DustOptions(Color.RED, 1.5f), false);
                w.playSound(base, Sound.ENTITY_PLAYER_DEATH, 1f, 0.8f);
                w.playSound(base, style == Style.MACE ? Sound.ITEM_MACE_SMASH_GROUND_HEAVY : Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
                w.spawnParticle(Particle.EXPLOSION, mid, 6, 1, 0.5, 1, 0, null, false);
                w.spawnParticle(Particle.LARGE_SMOKE, mid, tipis(80), 0.5, 0.5, 0.5, 0.08, null, false);
                w.spawnParticle(Particle.ASH, mid, tipis(250), 2.5, 1.5, 2.5, 0, null, false);
                w.spawnParticle(ambient, mid, tipis(150), 2, 1.5, 2, 0.08, null, false);
                w.playSound(base, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f, 1.3f);
                w.strikeLightningEffect(base);
                w.spawnParticle(Particle.SONIC_BOOM, mid, 3, 0.5, 0.5, 0.5, 0, null, false);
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
                w.spawnParticle(Particle.BLOCK, base, 120, 1.2, 0.2, 1.2, 0, data, false);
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
                w.spawnParticle(Particle.CRIT, mid, 15, 0.3, 0.4, 0.3, 0.2, null, false);
                w.spawnParticle(Particle.BLOCK, mid, tipis(20), 0.2, 0.3, 0.2, 0, Material.REDSTONE_BLOCK.createBlockData(), false);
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

    // Trident tak terlihat: dipakai supaya tangan mannequin terangkat
    private static ItemStack grip() {
        ItemStack item = new ItemStack(Material.TRIDENT);
        item.editMeta(meta -> meta.setItemModel(NamespacedKey.minecraft("air")));
        return item;
    }

    private Mannequin puppet(Location at, Player member, ItemStack hand, List<Entity> mine) {
        Mannequin model = at.getWorld().spawn(at, Mannequin.class, e -> {
            e.setPersistent(false);
            e.addScoreboardTag("zuyaevent");
            e.setInvulnerable(true);
            e.setGravity(false);
            e.setProfile(ResolvableProfile.resolvableProfile(member.getPlayerProfile()));
            e.setImmovable(true);
            e.setDescription(null);
            e.getEquipment().setArmorContents(member.getInventory().getArmorContents());
            if (hand != null) e.getEquipment().setItemInMainHand(hand);
        });
        keep(mine, model);
        return model;
    }

    private static void place(Mannequin model, Location at, Vector look, Pose pose, float pitch) {
        Location to = at.clone();
        to.setDirection(look.clone().setY(0));
        to.setPitch(pitch);
        model.teleport(to);
        model.setPose(pose, true);
        model.setBodyYaw(to.getYaw());
        model.setRotation(to.getYaw(), pitch);
    }

    private static BlockData floor(Location base) {
        Material m = base.clone().subtract(0, 0.5, 0).getBlock().getType();
        return (m.isSolid() ? m : Material.STONE).createBlockData();
    }

    private void finish(List<Entity> mine, Scene scene, UUID victim) {
        lifts.remove(victim);
        if (scene != null) {
            scene.clear();
            scenes.remove(scene);
        }
        mine.forEach(Entity::remove);
        spawned.removeAll(mine);
    }

    private static final int AXE_BUILD = 8, AXE_END = 116;

    // Axe: tendang, berlutut, petir ke kapak, hantam kepala, tiarap
    private int axe(Location base, Vector front, ItemStack weapon, Player victim, Player killer, List<Entity> mine) {
        Scene scene = scenes.size() < 4 ? new Scene(plugin, base) : null;
        if (scene != null) scenes.add(scene);
        Vector away = front.clone().multiply(-1);
        Mannequin prey = puppet(base, victim, null, mine);
        Mannequin hero = puppet(base.clone().add(front.clone().multiply(2.6)), killer, weapon, mine);
        UUID id = victim.getUniqueId();

        new BukkitRunnable() {
            int tick;
            final Debris debris = new Debris(base, mine);

            @Override
            public void run() {
                World w = base.getWorld();
                int t = tick++ - AXE_BUILD;
                debris.fly(w);
                // korban
                double pushed = 0.7 * Lens.ease((t - 14) / 5.0);
                Location at = base.clone().add(away.clone().multiply(pushed));
                if (t < 14) place(prey, at, front, Pose.STANDING, 0);
                else if (t < 22) {
                    if (t == 14) {
                        prey.playHurtAnimation(0);
                        w.spawnParticle(Particle.EXPLOSION, at.clone().add(0, 0.8, 0), 1);
                        w.playSound(base, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 2f, 0.7f);
                    }
                    place(prey, at.add(0, 0.25 * Math.sin((t - 14) / 8.0 * Math.PI), 0), front, Pose.STANDING, -20);
                } else if (t < 62) place(prey, at.subtract(0, 0.35, 0), front, Pose.SNEAKING, 45); // berlutut
                else place(prey, at, front, Pose.SWIMMING, 20); // tiarap
                // pembunuh
                double distance = t < 14 ? 2.6 - 1.7 * Lens.ease(t / 14.0) : t < 30 ? 0.9 + 0.9 * Lens.ease((t - 14) / 6.0)
                    : 1.8 - 0.6 * Lens.ease((t - 30) / 10.0);
                Location stand = base.clone().add(front.clone().multiply(distance));
                Vector look = away;
                float pitch = t >= 40 && t < 60 ? -35 : t >= 60 && t < 80 ? 45 : 0;
                if (t >= 88) { // berbalik lalu pergi
                    look = front;
                    stand.add(front.clone().multiply((t - 88) * 0.1));
                }
                place(hero, stand, look, t >= 60 && t < 72 ? Pose.SNEAKING : Pose.STANDING, pitch);
                // petir dan api di kapak
                if (t >= 40 && t < 60) {
                    Location blade = stand.clone().add(-away.getZ() * 0.4, 1.7, away.getX() * 0.4);
                    w.spawnParticle(Particle.ELECTRIC_SPARK, blade, 8, 0.15, 0.25, 0.15, 0.05);
                    w.spawnParticle(Particle.FLAME, blade, 2, 0.1, 0.15, 0.1, 0.01);
                    w.spawnParticle(Particle.DUST, blade, 2, 0.15, 0.2, 0.15, 0, new Particle.DustOptions(Color.fromRGB(190, 0, 0), 1.2f));
                    if (t % 7 == 5) w.strikeLightningEffect(stand);
                    if (t % 4 == 0) w.playSound(base, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 0.8f + (t - 40) * 0.04f);
                }
                if (t == 60) { // hantam kepala
                    hero.swingMainHand();
                    prey.playHurtAnimation(0);
                    Location head = at.clone().add(0, 1.4, 0);
                    w.spawnParticle(Particle.BLOCK, head, 45, 0.2, 0.2, 0.2, 0.3, Material.REDSTONE_BLOCK.createBlockData());
                    w.spawnParticle(Particle.SWEEP_ATTACK, head, 3, 0.3, 0.2, 0.3, 0);
                    w.spawnParticle(Particle.FLASH, head, 1, 0, 0, 0, 0, Color.WHITE);
                    debris.burst(w, base, 16, floor(base), 0.3);
                    if (scene != null) scene.cracks();
                    w.playSound(base, Sound.ITEM_MACE_SMASH_GROUND, 2f, 0.7f);
                    w.playSound(base, Sound.ENTITY_PLAYER_HURT, 2f, 0.6f);
                }
                if (t >= 66 && t < 96 && t % 4 == 0) w.spawnParticle(Particle.SOUL, at.clone().add(0, 0.4, 0), 2, 0.3, 0.1, 0.3, 0.02);
                if (t >= AXE_END) {
                    cancel();
                    finish(mine, scene, id);
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return AXE_BUILD + AXE_END + 1;
    }

    private static final int FIST_BUILD = 8, FIST_HIT = 118, FIST_END = 150;

    // Fist: seribu pukulan, menabrak dinding batu, tangan raksasa dari arah pembunuh
    private int fist(Location base, Player victim, Player killer, List<Entity> mine) {
        Scene scene = scenes.size() < 4 ? new Scene(plugin, base) : null;
        if (scene != null) scenes.add(scene);
        // arah dibulatkan 90 derajat supaya sejajar dengan dinding
        double yaw = Math.toRadians(Math.round(base.getYaw() / 90f) * 90f);
        Vector front = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Vector away = front.clone().multiply(-1);
        Vector side = new Vector(-front.getZ(), 0, front.getX());
        Mannequin prey = puppet(base, victim, null, mine);
        Mannequin hero = puppet(base.clone().add(front.clone().multiply(1.3)), killer, null, mine);
        UUID id = victim.getUniqueId();

        new BukkitRunnable() {
            int tick;
            final Debris debris = new Debris(base, mine);
            final List<BlockDisplay> arm = new ArrayList<>();

            @Override
            public void run() {
                World w = base.getWorld();
                ThreadLocalRandom r = ThreadLocalRandom.current();
                int t = tick++ - FIST_BUILD;
                debris.fly(w);
                // korban
                double back = 3.9 * Lens.ease((t - 68) / 10.0);
                Location at = base.clone().add(away.clone().multiply(back));
                if (t < 68) place(prey, at.add(0, 0, 0), front, Pose.STANDING, t % 4 < 2 ? -20 : 15);
                else if (t < 78) place(prey, at.add(0, Math.sin((t - 68) / 10.0 * Math.PI), 0), front, Pose.FALL_FLYING, -30);
                else if (t < FIST_HIT) place(prey, at, front, Pose.STANDING, 30);
                else place(prey, at.add(front.clone().multiply(0.6)), front, Pose.SWIMMING, 20);
                // pembunuh
                Location stand = base.clone().add(front.clone().multiply(1.1));
                Vector look = away;
                Pose pose = Pose.STANDING;
                if (t >= 82 && t < FIST_HIT - 8) pose = Pose.SNEAKING;
                if (t >= FIST_HIT + 8) {
                    look = t < FIST_HIT + 16 ? side : front;
                    if (t >= FIST_HIT + 16) stand.add(front.clone().multiply((t - FIST_HIT - 16) * 0.12));
                }
                place(hero, stand, look, t < 8 ? Pose.SNEAKING : pose, 0);
                // seribu pukulan
                if (t >= 8 && t < 68) {
                    if (t % 4 == 0) hero.swingMainHand();
                    if (t % 4 == 2) hero.swingOffHand();
                    if (t % 5 == 0) prey.playHurtAnimation(0);
                    Location hit = base.clone().add(front.clone().multiply(0.4))
                        .add(side.clone().multiply(r.nextDouble(-0.5, 0.5))).add(0, r.nextDouble(0.5, 1.7), 0);
                    w.spawnParticle(Particle.CRIT, hit, 4, 0.05, 0.05, 0.05, 0.3);
                    w.spawnParticle(Particle.SWEEP_ATTACK, hit, 1);
                    if (t % 2 == 0) w.playSound(base, Sound.ENTITY_PLAYER_ATTACK_STRONG, 1.5f, r.nextFloat(0.8f, 1.6f));
                    int count = Math.min(1000, (t - 7) * 1000 / 60);
                    for (Player p : w.getNearbyPlayers(base, 24)) {
                        p.sendActionBar(MiniMessage.miniMessage().deserialize("<gold><bold>" + count + " PUKULAN"));
                    }
                }
                if (t == 68) {
                    hero.swingMainHand();
                    w.playSound(base, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 2f, 0.6f);
                    if (scene != null) {
                        for (int x = -2; x <= 2; x++) {
                            scene.beam(x % 2 == 0 ? Material.STONE : Material.COBBLESTONE, new Vector3f(x, 0, -4.8f),
                                new Vector3f(x, 3.2f - Math.abs(x) * 0.3f, -4.8f), 1f, 0, 5);
                        }
                    }
                }
                if (scene != null && t >= 70 && t < FIST_HIT && t % 6 == 0) {
                    scene.pulse();
                    wall(w, 12);
                }
                if (t == 78) {
                    prey.playHurtAnimation(0);
                    debris.burst(w, at.clone().add(0, 1, 0), 14, Material.STONE.createBlockData(), 0.35);
                    wall(w, 60);
                    w.playSound(base, Sound.BLOCK_DEEPSLATE_BREAK, 2f, 0.5f);
                }
                // ancang-ancang
                if (t >= 82 && t < FIST_HIT - 8) {
                    Location knuckle = stand.clone().add(away.clone().multiply(0.4)).add(0, 1, 0);
                    w.spawnParticle(Particle.ELECTRIC_SPARK, knuckle, 6, 0.25, 0.25, 0.25, 0.1);
                    w.spawnParticle(Particle.FLAME, knuckle, 2, 0.15, 0.15, 0.15, 0.02);
                    if (t % 5 == 0) {
                        w.playSound(base, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 0.8f + (t - 82) * 0.03f);
                        debris.burst(w, stand, 3, floor(base), 0.15);
                    }
                }
                // tangan raksasa melesat mendatar
                if (t == FIST_HIT - 8) {
                    hero.swingMainHand();
                    Location from = stand.clone().add(0, 1.1, 0);
                    part(w, from, Material.CYAN_TERRACOTTA, 1.0f, 1.0f, 2.4f, -2.2f);
                    part(w, from, Material.TERRACOTTA, 1.5f, 1.5f, 1.3f, 0.2f);
                    part(w, from, Material.BROWN_TERRACOTTA, 1.6f, 0.15f, 0.5f, 1.2f);
                    w.playSound(base, Sound.ENTITY_BREEZE_SHOOT, 2f, 0.5f);
                }
                if (t > FIST_HIT - 8 && t <= FIST_HIT) {
                    double f = (t - (FIST_HIT - 8)) / 8.0;
                    Location now = stand.clone().add(away.clone().multiply(f * 3.9)).add(0, 1.1, 0);
                    now.setYaw(0);
                    now.setPitch(0);
                    arm.forEach(d -> d.teleport(now));
                    w.spawnParticle(Particle.FLAME, now, 14, 0.6, 0.6, 0.6, 0.03);
                    w.spawnParticle(Particle.SMOKE, now, 8, 0.6, 0.6, 0.6, 0.02);
                    w.spawnParticle(Particle.SONIC_BOOM, now, 1);
                }
                if (t == FIST_HIT) {
                    Location mid = at.clone().add(0, 1, 0);
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, mid, 2, 0.5, 0.3, 0.5, 0);
                    debris.burst(w, mid, 40, Material.STONE.createBlockData(), 0.6);
                    w.playSound(base, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2f, 0.6f);
                    w.playSound(base, Sound.ENTITY_PLAYER_HURT, 2f, 0.6f);
                    if (scene != null) scene.shatter();
                }
                if (t == FIST_HIT + 6) {
                    arm.forEach(Entity::remove);
                    arm.clear();
                }
                if (t >= FIST_END) {
                    cancel();
                    finish(mine, scene, id);
                }
            }

            // Garis atas dan isi dinding untuk Bedrock, yang tidak melihat block display
            private void wall(World w, int amount) {
                Location mid = base.clone().add(away.clone().multiply(4.8)).add(0, 1.5, 0);
                for (Player p : w.getNearbyPlayers(base, 32)) {
                    if (p.getUniqueId().getMostSignificantBits() != 0) continue;
                    p.spawnParticle(Particle.BLOCK, mid, amount, Math.abs(side.getX()) * 1.4 + 0.2, 0.9,
                        Math.abs(side.getZ()) * 1.4 + 0.2, 0, Material.STONE.createBlockData());
                }
            }

            private void part(World w, Location from, Material m, float width, float height, float length, float z) {
                Location origin = from.clone();
                origin.setYaw(0);
                origin.setPitch(0);
                Quaternionf turn = new Quaternionf().rotationY((float) Math.atan2(away.getX(), away.getZ()));
                float y = height < 0.5f ? 0.7f : -height / 2;
                Vector3f corner = turn.transform(new Vector3f(-width / 2, y, z - length / 2));
                BlockDisplay d = w.spawn(origin, BlockDisplay.class, b -> {
                    b.setPersistent(false);
                    b.setBlock(m.createBlockData());
                    b.setBrightness(new Display.Brightness(15, 15));
                    b.setTransformation(new Transformation(corner, turn, new Vector3f(width, height, length), new Quaternionf()));
                    b.setTeleportDuration(2);
                });
                keep(mine, d);
                arm.add(d);
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return FIST_BUILD + FIST_END + 1;
    }

    // Totem pecah: arwah berskin korban naik lalu hilang
    void ghost(Player victim) {
        List<Entity> mine = new ArrayList<>();
        Location start = victim.getLocation();
        start.setPitch(0);
        Mannequin soul = puppet(start, victim, null, mine);
        new BukkitRunnable() {
            int t;

            @Override
            public void run() {
                if (!soul.isValid() || t >= 30) {
                    soul.remove();
                    spawned.removeAll(mine);
                    cancel();
                    return;
                }
                Location at = start.clone().add(0, t * 0.12, 0);
                at.setYaw(start.getYaw() + t * 6);
                soul.teleport(at);
                soul.setBodyYaw(at.getYaw());
                at.getWorld().spawnParticle(Particle.SOUL, at, 2, 0.2, 0.2, 0.2, 0.02);
                if (t++ == 0) at.getWorld().playSound(at, Sound.PARTICLE_SOUL_ESCAPE, 2f, 0.8f);
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private static final int ACT_BUILD = 8;

    private Scene stage(Location base) {
        Scene scene = scenes.size() < 4 ? new Scene(plugin, base) : null;
        if (scene != null) scenes.add(scene);
        return scene;
    }

    // Menjalankan satu jurus tick demi tick, lalu membersihkannya
    private int act(UUID victim, List<Entity> mine, Scene scene, Debris debris, World w, int end, IntConsumer step) {
        new BukkitRunnable() {
            int tick;

            @Override
            public void run() {
                int t = tick++ - ACT_BUILD;
                debris.fly(w);
                step.accept(t);
                if (t >= end) {
                    cancel();
                    finish(mine, scene, victim);
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return ACT_BUILD + end + 1;
    }

    // Senjata terbang; dir = arah ujungnya
    private ItemDisplay flying(Location at, ItemStack item, Vector dir, float size, List<Entity> mine) {
        Location start = at.clone();
        start.setYaw(0);
        start.setPitch(0);
        Quaternionf turn = new Quaternionf().rotationTo(new Vector3f(-1, 1, 0).normalize(),
            new Vector3f((float) dir.getX(), (float) dir.getY(), (float) dir.getZ()).normalize());
        ItemDisplay d = start.getWorld().spawn(start, ItemDisplay.class, x -> {
            x.setPersistent(false);
            x.setItemStack(item);
            x.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GUI);
            x.setBrightness(new Display.Brightness(15, 15));
            x.setTransformation(new Transformation(new Vector3f(), turn, new Vector3f(size, size, 0.05f * size), new Quaternionf()));
            x.setTeleportDuration(3);
        });
        keep(mine, d);
        return d;
    }

    private static void dust(World w, Location at, Color color, int amount, double spread) {
        w.spawnParticle(Particle.DUST, at, amount, spread, spread, spread, 0, new Particle.DustOptions(color, 1.3f));
    }

    private static boolean bedrockPlayer(Player p) { return p.getUniqueId().getMostSignificantBits() == 0; }

    // Bow: lompat mundur, tarik busur, hujan panah, panah cahaya raksasa
    private int bow(Location base, Vector front, ItemStack weapon, Player victim, Player killer, List<Entity> mine) {
        World w = base.getWorld();
        Scene scene = stage(base);
        Vector away = front.clone().multiply(-1);
        ItemStack held = weapon.getType() == Material.BOW || weapon.getType() == Material.CROSSBOW
            ? weapon : new ItemStack(Material.BOW);
        Mannequin prey = puppet(base, victim, null, mine);
        Mannequin hero = puppet(base.clone().add(front.clone().multiply(1.5)), killer, held, mine);
        Debris debris = new Debris(base, mine);
        List<ItemDisplay> arrows = new ArrayList<>();
        ItemDisplay[] giant = new ItemDisplay[1];
        ItemStack arrow = new ItemStack(Material.ARROW);
        Color green = Color.fromRGB(80, 230, 90);

        return act(victim.getUniqueId(), mine, scene, debris, w, 132, t -> {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            // korban: terdorong, berlutut, lalu jatuh telentang
            Location at = base.clone().add(away.clone().multiply(0.8 * Lens.ease((t - 44) / 20.0)));
            if (t < 58) place(prey, at, front, Pose.STANDING, 0);
            else if (t < 100) place(prey, at.clone().subtract(0, 0.35, 0), front, Pose.SNEAKING, 40);
            else place(prey, at, front, Pose.SLEEPING, 0);
            // pembunuh
            double back = Lens.ease(t / 14.0);
            Location stand = base.clone().add(front.clone().multiply(1.5 + 3.5 * back))
                .add(0, Math.sin(back * Math.PI) * 1.3, 0);
            if (t >= 118) stand.add(front.clone().multiply((t - 118) * 0.12));
            place(hero, stand, t >= 118 ? front : away, t < 14 ? Pose.FALL_FLYING : Pose.STANDING, 0);
            if (t < 14) w.spawnParticle(Particle.CLOUD, stand, 3, 0.2, 0.2, 0.2, 0.01);
            if (t == 18 || t == 70) {
                hero.startUsingItem(EquipmentSlot.HAND);
                w.playSound(base, Sound.ITEM_CROSSBOW_LOADING_MIDDLE, 2f, 0.8f);
            }
            Location tip = stand.clone().add(away.clone().multiply(0.8)).add(0, 1.4, 0);
            if ((t >= 18 && t < 34) || (t >= 70 && t < 94)) {
                dust(w, tip, green, 3, 0.12);
                w.spawnParticle(Particle.END_ROD, tip, 1, 0.1, 0.1, 0.1, 0.02);
                if (t % 4 == 0) w.playSound(base, Sound.BLOCK_NOTE_BLOCK_CHIME, 2f, 0.6f + (t % 40) * 0.03f);
            }
            if (t == 34 || t == 94) {
                hero.clearActiveItem();
                w.playSound(base, Sound.ENTITY_ARROW_SHOOT, 2f, t == 94 ? 0.5f : 1f);
            }
            // panah pertama lalu hujan panah dari depan
            if (t >= 34 && t < 58 && (t == 34 || (t >= 40 && t % 2 == 0))) {
                boolean hit = arrows.size() % 3 == 0;
                Location to = hit ? at.clone().add(0, r.nextDouble(0.7, 1.4), 0)
                    : at.clone().add(r.nextDouble(-1.6, 1.6), 0.25, r.nextDouble(-1.6, 1.6));
                Location from = to.clone().add(front.clone().multiply(3)).add(0, hit ? 0.3 : 2, 0);
                Vector dir = to.toVector().subtract(from.toVector());
                ItemDisplay d = flying(from, arrow, dir, 0.8f, mine);
                arrows.add(d);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!d.isValid()) return;
                    move(d, to.clone());
                    w.spawnParticle(Particle.CRIT, to, 5, 0.1, 0.1, 0.1, 0.2);
                    w.playSound(to, Sound.ENTITY_ARROW_HIT, 1f, 1.1f);
                    if (hit) {
                        prey.playHurtAnimation(0);
                        prey.setArrowsInBody(prey.getArrowsInBody() + 2);
                    }
                }, 2L);
            }
            // panah cahaya raksasa, mendatar dari busur
            if (t == 94) {
                giant[0] = flying(tip, arrow, away, 3.5f, mine);
                giant[0].setGlowing(true);
            }
            if (giant[0] != null && giant[0].isValid() && t > 94 && t <= 100) {
                Location now = tip.clone().add(away.clone().multiply((t - 94) / 6.0 * 4.5));
                w.spawnParticle(Particle.END_ROD, now, 10, 0.2, 0.2, 0.2, 0.05);
                dust(w, now, green, 8, 0.4);
                move(giant[0], now);
            }
            if (t == 100) {
                Location mid = at.clone().add(0, 1, 0);
                w.spawnParticle(Particle.SONIC_BOOM, mid, 1);
                w.spawnParticle(Particle.FLASH, mid, 1, 0, 0, 0, 0, Color.WHITE);
                w.strikeLightningEffect(base);
                w.playSound(base, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 2f, 1f);
                prey.setArrowsInBody(12);
                if (scene != null) scene.cracks();
            }
            if (t == 104) {
                arrows.forEach(d -> {
                    w.spawnParticle(Particle.END_ROD, d.getLocation(), 3, 0.1, 0.1, 0.1, 0.05);
                    d.remove();
                });
                if (giant[0] != null) giant[0].remove();
            }
            // Bedrock tidak melihat item display
            if (t % 2 == 0) {
                for (Player p : w.getNearbyPlayers(base, 32)) {
                    if (!bedrockPlayer(p)) continue;
                    for (ItemDisplay d : arrows) if (d.isValid()) p.spawnParticle(Particle.CRIT, d.getLocation(), 1, 0, 0, 0, 0);
                }
            }
        });
    }

    // Trident: pusaran air, lempar 3 kali, terjangan riptide
    private int trident(Location base, Vector front, Player victim, Player killer, List<Entity> mine) {
        World w = base.getWorld();
        Scene scene = stage(base);
        Vector away = front.clone().multiply(-1);
        ItemStack spear = new ItemStack(Material.TRIDENT);
        Mannequin prey = puppet(base, victim, null, mine);
        Location home = base.clone().add(front.clone().multiply(4));
        Mannequin hero = puppet(home, killer, spear, mine);
        Debris debris = new Debris(base, mine);
        ItemDisplay[] shot = new ItemDisplay[1];
        List<Player> night = new ArrayList<>();
        Color blue = Color.fromRGB(30, 110, 255), cyan = Color.fromRGB(60, 230, 240);
        int[] throwsAt = {36, 56, 72};

        return act(victim.getUniqueId(), mine, scene, debris, w, 140, t -> {
            double lift = t < 104 ? 1.6 * Lens.ease((t - 18) / 18.0) : 1.6 * (1 - Lens.ease((t - 104) / 6.0));
            Location at = base.clone().add(0, lift, 0);
            place(prey, at, front, t >= 104 ? Pose.SWIMMING : Pose.STANDING, t >= 104 ? 20 : -15);
            // pembunuh: angkat, lempar, lalu melesat berputar
            double dash = Lens.ease((t - 90) / 14.0);
            Location stand = base.clone().add(front.clone().multiply(4 - 5.5 * dash))
                .add(0, Math.sin(dash * Math.PI) * 2.2, 0);
            if (t >= 124) stand.add(away.clone().multiply((t - 124) * 0.12));
            place(hero, stand, t >= 110 && t < 124 ? front : away, t >= 90 && t < 104 ? Pose.FALL_FLYING : Pose.STANDING, 0);
            if (t == 0) {
                for (Player p : w.getNearbyPlayers(base, 24)) {
                    if (p.equals(victim)) continue;
                    p.setPlayerTime(18000, false);
                    night.add(p);
                }
                hero.startUsingItem(EquipmentSlot.HAND);
            }
            if (t == 10) {
                w.strikeLightningEffect(home);
                w.playSound(base, Sound.ITEM_TRIDENT_THUNDER, 2f, 1f);
            }
            if (t >= 16 && t < 104) { // pusaran air
                for (int i = 0; i < 3; i++) {
                    double a = t * 0.45 + i * Math.PI * 2 / 3, h = (t * 0.12 + i * 0.7) % 2.2;
                    Location p = base.clone().add(Math.cos(a) * 1.1, h, Math.sin(a) * 1.1);
                    dust(w, p, i == 0 ? cyan : blue, 2, 0.05);
                    w.spawnParticle(Particle.SPLASH, p, 3, 0.1, 0.1, 0.1, 0);
                }
                if (t % 10 == 0) w.playSound(base, Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_AMBIENT, 2f, 1f);
            }
            for (int start : throwsAt) {
                int k = t - start;
                Location hand = home.clone().add(0, 1.5, 0);
                Location past = at.clone().add(away.clone().multiply(1.6)).add(0, 1, 0);
                if (k == 0) {
                    hero.getEquipment().setItemInMainHand(new ItemStack(Material.AIR));
                    hero.swingMainHand();
                    shot[0] = flying(hand, spear, away, 1.8f, mine);
                    w.playSound(base, Sound.ITEM_TRIDENT_THROW, 2f, 0.8f + start * 0.005f);
                }
                if (shot[0] == null || !shot[0].isValid()) continue;
                if (k == 2) move(shot[0], past.clone());
                if (k == 5) {
                    prey.playHurtAnimation(0);
                    w.strikeLightningEffect(base);
                    w.playSound(base, Sound.ITEM_TRIDENT_HIT, 2f, 0.8f);
                }
                if (k == 8) {
                    move(shot[0], hand.clone());
                    w.playSound(base, Sound.ITEM_TRIDENT_RETURN, 2f, 1f);
                }
                if (k == 12) {
                    shot[0].remove();
                    hero.getEquipment().setItemInMainHand(spear);
                    if (start != 72) hero.startUsingItem(EquipmentSlot.HAND);
                }
            }
            if (t == 90) {
                hero.setRiptiding(true);
                w.playSound(base, Sound.ITEM_TRIDENT_RIPTIDE_3, 2f, 1f);
            }
            if (t >= 90 && t < 104) w.spawnParticle(Particle.SPLASH, stand.clone().add(0, 1, 0), 12, 0.3, 0.3, 0.3, 0);
            if (t == 104) {
                hero.setRiptiding(false);
                hero.swingMainHand();
                hero.getEquipment().setItemInMainHand(new ItemStack(Material.AIR));
                prey.playHurtAnimation(0);
                for (int i = 1; i <= 4; i++) ring(w, base, i, i % 2 == 0 ? cyan : blue);
                w.spawnParticle(Particle.SPLASH, base.clone().add(0, 0.3, 0), 200, 2.2, 0.2, 2.2, 0);
                w.playSound(base, Sound.ENTITY_GENERIC_SPLASH, 2f, 0.6f);
                if (scene != null) scene.cracks();
                Location side = base.clone().add(-front.getZ() * 1.1, 0.7, front.getX() * 1.1);
                flying(side, spear, new Vector(0, -1, 0), 1.8f, mine);
            }
            if (t == 124) {
                night.forEach(Player::resetPlayerTime);
                night.clear();
            }
        });
    }

    // Crystal: end crystal mengorbit, menyambung sinar, meledak berurutan (hanya efek)
    private int crystal(Location base, Vector front, Player victim, Player killer, List<Entity> mine) {
        World w = base.getWorld();
        Scene scene = stage(base);
        Vector away = front.clone().multiply(-1);
        Mannequin prey = puppet(base, victim, null, mine);
        Mannequin hero = puppet(base.clone().add(front.clone().multiply(3.8)), killer, null, mine);
        Debris debris = new Debris(base, mine);
        EnderCrystal[] crystals = new EnderCrystal[8];
        Color pink = Color.fromRGB(255, 120, 220);
        double[] angle = {0};

        return act(victim.getUniqueId(), mine, scene, debris, w, 132, t -> {
            double lift = t < 100 ? 1.5 * Lens.ease((t - 26) / 24.0) : 0;
            Location at = base.clone().add(0, lift, 0);
            place(prey, at, front, t >= 100 ? Pose.SLEEPING : Pose.STANDING, t >= 100 ? 0 : -20);
            Location stand = base.clone().add(front.clone().multiply(3.8));
            if (t >= 112) stand.add(front.clone().multiply((t - 112) * 0.12));
            place(hero, stand, t >= 112 ? front : away, Pose.STANDING, t >= 60 && t < 80 ? -25 : 0);
            angle[0] += t < 30 ? 0.03 : Math.min(0.3, (t - 30) * 0.006);
            for (int i = 0; i < crystals.length; i++) {
                double a = angle[0] + i * Math.PI / 4;
                Location spot = base.clone().add(Math.cos(a) * 3, 0.4 + lift * 0.6, Math.sin(a) * 3);
                if (t == i * 3) {
                    crystals[i] = w.spawn(spot, EnderCrystal.class, c -> {
                        c.setPersistent(false);
                        c.setInvulnerable(true);
                        c.setShowingBottom(false);
                        c.addScoreboardTag("zuyaevent");
                    });
                    keep(mine, crystals[i]);
                    w.playSound(spot, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 2f, 0.7f + i * 0.1f);
                }
                if (crystals[i] == null || !crystals[i].isValid()) continue;
                crystals[i].teleport(spot);
                if (t >= 26) crystals[i].setBeamTarget(at.clone().add(0, -0.5, 0));
                if (t == 80 + i * 2) { // meledak satu per satu
                    w.spawnParticle(Particle.EXPLOSION, spot.clone().add(0, 1, 0), 1);
                    w.playSound(spot, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1.2f + i * 0.05f);
                    crystals[i].remove();
                }
            }
            if (t >= 30 && t < 80 && t % 6 == 0) w.playSound(base, Sound.BLOCK_BEACON_AMBIENT, 2f, 0.5f + (t - 30) * 0.025f);
            if (t == 60) {
                hero.getEquipment().setItemInMainHand(grip());
                hero.startUsingItem(EquipmentSlot.HAND);
            }
            if (t == 78) {
                hero.clearActiveItem();
                hero.getEquipment().setItemInMainHand(new ItemStack(Material.AIR));
                hero.swingMainHand();
            }
            if (t == 100) {
                for (int y = 0; y < 20; y++) w.spawnParticle(Particle.END_ROD, base.clone().add(0, y * 0.6, 0), 3, 0.15, 0.2, 0.15, 0.01);
                w.spawnParticle(Particle.EXPLOSION_EMITTER, base.clone().add(0, 1, 0), 1);
                dust(w, base.clone().add(0, 0.5, 0), pink, 30, 1.5);
                debris.burst(w, base, 24, Material.AMETHYST_BLOCK.createBlockData(), 0.5);
                w.playSound(base, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 2f, 0.5f);
                w.playSound(base, Sound.ENTITY_WARDEN_SONIC_BOOM, 1.5f, 1f);
                prey.playHurtAnimation(0);
            }
        });
    }

    // Anchor: empat respawn anchor terisi lalu meledak bersamaan (hanya efek)
    private int anchor(Location base, Vector front, Player victim, Player killer, List<Entity> mine) {
        World w = base.getWorld();
        Scene scene = stage(base);
        Vector away = front.clone().multiply(-1);
        Vector side = new Vector(-front.getZ(), 0, front.getX());
        Mannequin prey = puppet(base.clone().add(away.clone().multiply(0.9)), victim, null, mine);
        Mannequin hero = puppet(base.clone().add(front.clone().multiply(3.6)), killer, null, mine);
        Debris debris = new Debris(base, mine);
        BlockDisplay[] anchors = new BlockDisplay[4];
        Location[] spots = new Location[4];
        for (int i = 0; i < 4; i++) {
            double a = i * Math.PI / 2 + Math.PI / 4;
            spots[i] = base.clone().add(front.clone().multiply(Math.cos(a) * 2.3)).add(side.clone().multiply(Math.sin(a) * 2.3));
            spots[i].setYaw(0);
            spots[i].setPitch(0);
        }
        Color purple = Color.fromRGB(90, 20, 160), yellow = Color.fromRGB(255, 210, 40), orange = Color.fromRGB(255, 120, 20);

        return act(victim.getUniqueId(), mine, scene, debris, w, 134, t -> {
            Location at = base.clone().add(away.clone().multiply(0.9 * (1 - Lens.ease((t - 16) / 14.0))));
            if (t < 30) place(prey, at, front, Pose.STANDING, 0);
            else if (t < 94) place(prey, at.clone().subtract(0, 0.35, 0), front, Pose.SNEAKING, 35);
            else place(prey, at, front, Pose.SWIMMING, 20);
            // pembunuh: jongkok menekan tanah, berbalik, menoleh, lalu pergi
            Location stand = base.clone().add(front.clone().multiply(3.6));
            if (t >= 108) stand.add(front.clone().multiply((t - 108) * 0.1));
            boolean turned = t >= 78;
            place(hero, stand, turned ? front : away, t >= 60 && t < 72 ? Pose.SNEAKING : Pose.STANDING, t >= 60 && t < 72 ? 45 : 0);
            if (t >= 86 && t < 98) hero.setRotation(hero.getLocation().getYaw() + 70, 0);
            if (t == 64) hero.swingMainHand();
            for (int i = 0; i < 4; i++) {
                if (t == 2 + i * 4) {
                    BlockData data = Material.RESPAWN_ANCHOR.createBlockData();
                    anchors[i] = w.spawn(spots[i], BlockDisplay.class, b -> {
                        b.setPersistent(false);
                        b.setBlock(data);
                        b.setTransformation(new Transformation(new Vector3f(-0.4f, 0, -0.4f), new Quaternionf(),
                            new Vector3f(0.8f), new Quaternionf()));
                    });
                    keep(mine, anchors[i]);
                    w.playSound(spots[i], Sound.BLOCK_STONE_PLACE, 2f, 0.6f);
                }
            }
            for (int level = 1; level <= 4; level++) { // terisi bertahap
                if (t != 20 + level * 9) continue;
                var data = (org.bukkit.block.data.type.RespawnAnchor) Material.RESPAWN_ANCHOR.createBlockData();
                data.setCharges(level);
                for (BlockDisplay d : anchors) if (d != null) d.setBlock(data);
                w.playSound(base, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 2f, 0.7f + level * 0.2f);
            }
            if (t >= 14 && t < 94 && t % 4 == 0) { // lingkaran rune
                for (int i = 0; i < 16; i++) {
                    double a = i * Math.PI / 8 + t * 0.03;
                    dust(w, base.clone().add(Math.cos(a) * 2.3, 0.1, Math.sin(a) * 2.3), i % 2 == 0 ? yellow : orange, 1, 0);
                }
                for (Player p : w.getNearbyPlayers(base, 32)) {
                    if (!bedrockPlayer(p) || t >= 94) continue;
                    for (int i = 0; i < 4; i++) {
                        if (anchors[i] != null) p.spawnParticle(Particle.BLOCK, spots[i].clone().add(0, 0.4, 0), 8,
                            0.2, 0.2, 0.2, 0, Material.CRYING_OBSIDIAN.createBlockData());
                    }
                }
            }
            if (t == 94) {
                for (int i = 0; i < 4; i++) {
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, spots[i], 1);
                    debris.burst(w, spots[i], 8, Material.CRYING_OBSIDIAN.createBlockData(), 0.5);
                    if (anchors[i] != null) anchors[i].remove();
                }
                for (int i = 0; i < 60; i++) { // kubah api
                    double a = i * 2.4, y = i / 60.0, r = 2.6 * Math.sqrt(1 - y * y);
                    Location p = base.clone().add(Math.cos(a) * r, y * 2.6, Math.sin(a) * r);
                    w.spawnParticle(Particle.FLAME, p, 1, 0, 0, 0, 0.02);
                    if (i % 3 == 0) dust(w, p, purple, 1, 0);
                }
                w.playSound(base, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.6f);
                w.playSound(base, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 2f, 0.6f);
                prey.playHurtAnimation(0);
                if (scene != null) scene.cracks();
            }
            if (t >= 96 && t < 122 && t % 4 == 0) w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, base, 3, 1.6, 0.05, 1.6, 0.01);
        });
    }

    // Satu block display berukuran (sx, sy, sz), bagian bawahnya di titik at
    private BlockDisplay cube(Location at, BlockData data, float sx, float sy, float sz, List<Entity> mine) {
        Location start = at.clone();
        start.setYaw(0);
        start.setPitch(0);
        BlockDisplay d = start.getWorld().spawn(start, BlockDisplay.class, b -> {
            b.setPersistent(false);
            b.setBlock(data);
            b.setTransformation(new Transformation(new Vector3f(-sx / 2, 0, -sz / 2), new Quaternionf(),
                new Vector3f(sx, sy, sz), new Quaternionf()));
            b.setTeleportDuration(3);
        });
        keep(mine, d);
        return d;
    }

    // Partikel pengganti block display untuk Bedrock
    private static void showBedrock(World w, Location base, List<? extends Entity> parts, BlockData data) {
        for (Player p : w.getNearbyPlayers(base, 32)) {
            if (!bedrockPlayer(p)) continue;
            for (Entity e : parts) {
                if (e.isValid()) p.spawnParticle(Particle.BLOCK, e.getLocation().add(0, 0.3, 0), 3, 0.2, 0.2, 0.2, 0, data);
            }
        }
    }

    // Tool: menambang tanah, korban amblas, tertimbun bongkahan batu
    private int tool(Location base, Vector front, ItemStack weapon, Player victim, Player killer, List<Entity> mine) {
        World w = base.getWorld();
        Scene scene = stage(base);
        Vector away = front.clone().multiply(-1);
        Mannequin prey = puppet(base, victim, null, mine);
        Mannequin hero = puppet(base.clone().add(front.clone().multiply(1.8)), killer, weapon, mine);
        Debris debris = new Debris(base, mine);
        List<BlockDisplay> rocks = new ArrayList<>();
        BlockData ground = floor(base), stone = Material.COBBLESTONE.createBlockData();
        double start = Math.atan2(front.getZ(), front.getX());

        return act(victim.getUniqueId(), mine, scene, debris, w, 140, t -> {
            double sink = 0.85 * Lens.ease((t - 36) / 12.0);
            if (t < 100) place(prey, base.clone().subtract(0, sink, 0), front, Pose.STANDING, t < 48 ? 30 : -30);
            else place(prey, base, front, Pose.SWIMMING, 20);
            // pembunuh: menambang, mengitari, lalu pergi memanggul alat
            double angle = start + Math.PI * 2 * Lens.ease((t - 48) / 30.0);
            Location stand = base.clone().add(Math.cos(angle) * 1.8, 0, Math.sin(angle) * 1.8);
            Vector look = base.toVector().subtract(stand.toVector());
            if (t >= 116) {
                stand.add(front.clone().multiply((t - 116) * 0.12));
                look = front;
            }
            boolean digging = t >= 6 && t < 36;
            place(hero, stand, look, digging ? Pose.SNEAKING : Pose.STANDING, digging ? 45 : 0);
            if ((digging && t % 6 == 0) || (t >= 48 && t < 78 && t % 10 == 0) || t == 80 || t == 94) hero.swingMainHand();
            if (digging && t % 6 == 2) {
                Location hit = base.clone().add(front.clone().multiply(1.1));
                w.spawnParticle(Particle.BLOCK, hit, 18, 0.25, 0.1, 0.25, 0.1, ground);
                w.spawnParticle(Particle.CRIT, hit.clone().add(0, 0.2, 0), 4, 0.1, 0.1, 0.1, 0.2);
                w.playSound(base, Sound.BLOCK_STONE_HIT, 2f, 0.8f);
            }
            if (t == 36) {
                if (scene != null) scene.cracks();
                debris.burst(w, base, 16, ground, 0.25);
                w.playSound(base, Sound.BLOCK_GRAVEL_BREAK, 2f, 0.5f);
            }
            if (t == 82) {
                for (int i = 0; i < 5; i++) {
                    double a = i * Math.PI * 2 / 5;
                    rocks.add(cube(base.clone().add(Math.cos(a) * 0.9, 0.2, Math.sin(a) * 0.9), stone, 0.7f, 0.6f, 0.7f, mine));
                }
                w.playSound(base, Sound.ENTITY_IRON_GOLEM_ATTACK, 2f, 0.5f);
            }
            if (t == 84) rocks.forEach(d -> move(d, d.getLocation().add(0, 3, 0)));
            if (t == 96) rocks.forEach(d -> {
                Location to = d.getLocation();
                to.setX(base.getX() + (to.getX() - base.getX()) * 0.6);
                to.setY(base.getY());
                to.setZ(base.getZ() + (to.getZ() - base.getZ()) * 0.6);
                move(d, to);
            });
            if (t == 100) {
                prey.playHurtAnimation(0);
                w.spawnParticle(Particle.BLOCK, base.clone().add(0, 0.4, 0), 60, 0.9, 0.3, 0.9, 0.2, stone);
                w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, base, 6, 1, 0.1, 1, 0.01);
                w.spawnParticle(Particle.LAVA, base, 6, 0.6, 0.1, 0.6, 0);
                w.playSound(base, Sound.ITEM_MACE_SMASH_GROUND, 2f, 0.6f);
            }
            if (t % 4 == 0) showBedrock(w, base, rocks, stone);
        });
    }

    // Block: block serupa menghantam, mengurung jadi peti, lalu meledak
    private int block(Location base, Vector front, ItemStack weapon, Player victim, Player killer, List<Entity> mine) {
        World w = base.getWorld();
        Scene scene = stage(base);
        Vector away = front.clone().multiply(-1);
        Material type = weapon.getType().isOccluding() ? weapon.getType() : Material.STONE;
        BlockData data = type.createBlockData();
        Mannequin prey = puppet(base, victim, null, mine);
        Mannequin hero = puppet(base.clone().add(front.clone().multiply(3)), killer, weapon, mine);
        Debris debris = new Debris(base, mine);
        List<BlockDisplay> orbit = new ArrayList<>();
        List<BlockDisplay> box = new ArrayList<>();

        return act(victim.getUniqueId(), mine, scene, debris, w, 142, t -> {
            if (t < 42) place(prey, base, front, Pose.STANDING, 0);
            else if (t < 104) place(prey, base.clone().subtract(0, 0.35, 0), front, Pose.SNEAKING, 35);
            else place(prey, base, front, Pose.SLEEPING, 0);
            // pembunuh: angkat block, menunjuk, mendekat, mengetuk, lalu pergi
            double distance = 3 - 1.8 * Lens.ease((t - 74) / 14.0);
            Location stand = base.clone().add(front.clone().multiply(distance));
            if (t >= 118) stand.add(front.clone().multiply((t - 118) * 0.12));
            place(hero, stand, t >= 118 ? front : away, Pose.STANDING, t < 22 ? -30 : 0);
            if (t == 22 || t == 92) hero.swingMainHand();
            if (t == 4) {
                for (int i = 0; i < 6; i++) orbit.add(cube(base.clone().add(0, 1, 0), data, 0.4f, 0.4f, 0.4f, mine));
                w.playSound(base, Sound.BLOCK_BEACON_ACTIVATE, 1.5f, 1.4f);
            }
            for (int i = 0; i < orbit.size(); i++) {
                BlockDisplay d = orbit.get(i);
                if (!d.isValid()) continue;
                int hit = 24 + i * 3;
                if (t < hit) {
                    double a = t * 0.2 + i * Math.PI / 3;
                    move(d, base.clone().add(Math.cos(a) * 2, 0.8 + (i % 3) * 0.5, Math.sin(a) * 2));
                } else if (t == hit) {
                    move(d, base.clone().add(0, 0.9, 0));
                } else if (t == hit + 3) {
                    prey.playHurtAnimation(0);
                    w.spawnParticle(Particle.BLOCK, d.getLocation(), 20, 0.2, 0.2, 0.2, 0.2, data);
                    w.playSound(base, data.getSoundGroup().getBreakSound(), 2f, 0.8f);
                    d.remove();
                }
            }
            if (t == 46) { // empat dinding setinggi badan
                for (int i = 0; i < 4; i++) {
                    boolean alongX = i < 2;
                    double sign = i % 2 == 0 ? 0.7 : -0.7;
                    Location at = base.clone().add(alongX ? 0 : sign, -1.8, alongX ? sign : 0);
                    box.add(cube(at, data, alongX ? 1.6f : 0.2f, 1.8f, alongX ? 0.2f : 1.6f, mine));
                }
                w.playSound(base, Sound.BLOCK_PISTON_EXTEND, 2f, 0.6f);
            }
            if (t == 48) box.forEach(d -> move(d, d.getLocation().add(0, 1.8, 0)));
            if (t == 58) box.add(cube(base.clone().add(0, 4, 0), data, 1.6f, 0.2f, 1.6f, mine));
            if (t == 60 && box.size() == 5) move(box.get(4), base.clone().add(0, 1.8, 0));
            if (t == 64) w.playSound(base, Sound.BLOCK_ANVIL_LAND, 1.5f, 0.6f);
            if (t >= 66 && t < 90 && t % 3 == 0) w.spawnParticle(Particle.END_ROD, base.clone().add(0, 1, 0), 3, 0.5, 0.6, 0.5, 0.08);
            if (t == 104) {
                box.forEach(Entity::remove);
                w.spawnParticle(Particle.EXPLOSION_EMITTER, base.clone().add(0, 1, 0), 1);
                w.spawnParticle(Particle.BLOCK, base.clone().add(0, 1, 0), 80, 0.8, 0.8, 0.8, 0.5, data);
                debris.burst(w, base, 30, data, 0.55);
                w.playSound(base, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.8f);
                prey.playHurtAnimation(0);
                if (scene != null) scene.cracks();
            }
            if (t == 116) { // block nisan
                hero.swingMainHand();
                hero.getEquipment().setItemInMainHand(new ItemStack(Material.AIR));
                cube(base.clone().add(-front.getZ() * 1.1, 0, front.getX() * 1.1), data, 0.5f, 0.7f, 0.5f, mine);
                w.playSound(base, data.getSoundGroup().getPlaceSound(), 2f, 1f);
            }
            if (t % 4 == 0) {
                showBedrock(w, base, orbit, data);
                showBedrock(w, base, box, data);
            }
        });
    }

    // Item: tornado item, lalu bersatu jadi item raksasa
    private int item(Location base, Vector front, ItemStack weapon, Player victim, Player killer, List<Entity> mine) {
        World w = base.getWorld();
        Scene scene = stage(base);
        Vector away = front.clone().multiply(-1);
        Vector down = new Vector(0, -1, 0);
        Mannequin prey = puppet(base, victim, null, mine);
        Mannequin hero = puppet(base.clone().add(front.clone().multiply(3.5)), killer, weapon, mine);
        Debris debris = new Debris(base, mine);
        List<ItemDisplay> swarm = new ArrayList<>();
        ItemDisplay[] giant = new ItemDisplay[1];
        Color gold = Color.fromRGB(255, 200, 50);

        return act(victim.getUniqueId(), mine, scene, debris, w, 140, t -> {
            double lift = t < 78 ? 0.9 * Lens.ease((t - 18) / 20.0) : 0;
            Location at = base.clone().add(0, lift, 0);
            place(prey, at, front, t >= 98 ? Pose.SWIMMING : Pose.STANDING, t >= 98 ? 20 : -20);
            Location stand = base.clone().add(front.clone().multiply(3.5));
            if (t >= 122) stand.add(front.clone().multiply((t - 122) * 0.12));
            place(hero, stand, t >= 122 ? front : away, Pose.STANDING, t >= 60 && t < 90 ? -30 : t >= 90 && t < 104 ? 35 : 0);
            if (t == 6) {
                hero.swingMainHand();
                hero.getEquipment().setItemInMainHand(new ItemStack(Material.AIR));
                w.playSound(base, Sound.ENTITY_ITEM_PICKUP, 2f, 0.6f);
                for (int i = 0; i < 24; i++) swarm.add(flying(stand.clone().add(0, 2.2, 0), weapon, down, 0.7f, mine));
            }
            if (t >= 8 && t < 56) { // tornado, lalu menghantam bertubi-tubi
                for (int i = 0; i < swarm.size(); i++) {
                    boolean hitting = t >= 40 && t >= 40 + i / 2;
                    double a = t * 0.3 + i * 0.8, r = hitting ? 0.15 : 0.9 + (i % 4) * 0.3;
                    move(swarm.get(i), at.clone().add(Math.cos(a) * r, 0.2 + (i % 8) * 0.28, Math.sin(a) * r));
                }
            }
            if (t == 38) hero.swingMainHand();
            if (t >= 40 && t < 56 && t % 3 == 0) {
                prey.playHurtAnimation(0);
                w.spawnParticle(Particle.CRIT, at.clone().add(0, 1, 0), 10, 0.3, 0.5, 0.3, 0.4);
                w.playSound(base, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.5f, 1.3f);
            }
            if (t == 58) swarm.forEach(d -> move(d, base.clone().add(0, 8, 0)));
            if (t == 66) {
                swarm.forEach(Entity::remove);
                giant[0] = flying(base.clone().add(0, 8, 0), weapon, down, 5f, mine);
                w.spawnParticle(Particle.FLASH, base.clone().add(0, 8, 0), 1, 0, 0, 0, 0, Color.WHITE);
                w.playSound(base, Sound.BLOCK_BELL_RESONATE, 2f, 1f);
            }
            if (t >= 66 && t < 92 && t % 3 == 0) dust(w, base.clone().add(0, 8, 0), gold, 8, 1.4);
            if (t == 92) {
                hero.swingMainHand();
                if (giant[0] != null) move(giant[0], base.clone().add(0, 1.6, 0));
            }
            if (t == 98) {
                w.spawnParticle(Particle.EXPLOSION_EMITTER, base.clone().add(0, 0.8, 0), 1);
                for (int i = 1; i <= 4; i++) ring(w, base, i, i % 2 == 0 ? Color.WHITE : gold);
                dust(w, base.clone().add(0, 0.6, 0), gold, 30, 1.6);
                debris.burst(w, base, 24, floor(base), 0.5);
                w.playSound(base, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2f, 0.8f);
                prey.playHurtAnimation(0);
                if (scene != null) scene.cracks();
            }
            if (t == 108 && giant[0] != null) move(giant[0], stand.clone().add(0, 1, 0));
            if (t == 114) {
                if (giant[0] != null) giant[0].remove();
                hero.getEquipment().setItemInMainHand(weapon);
                w.playSound(base, Sound.ENTITY_ITEM_PICKUP, 2f, 1f);
            }
            if (t % 3 == 0) {
                for (Player p : w.getNearbyPlayers(base, 32)) {
                    if (!bedrockPlayer(p)) continue;
                    for (ItemDisplay d : swarm) if (d.isValid()) p.spawnParticle(Particle.CRIT, d.getLocation(), 1, 0, 0, 0, 0);
                    if (giant[0] != null && giant[0].isValid()) p.spawnParticle(Particle.END_ROD, giant[0].getLocation(), 12, 0.8, 0.8, 0.8, 0);
                }
            }
        });
    }

    // Spear: terjang, seret, angkat, lempar, tancap
    private int spear(Location base, Vector front, ItemStack weapon, Player victim, Player killer, List<Entity> mine) {
        World w = base.getWorld();
        Scene scene = stage(base);
        Vector away = front.clone().multiply(-1);
        Mannequin prey = puppet(base, victim, null, mine);
        Mannequin hero = puppet(base.clone().add(front.clone().multiply(2)), killer, weapon, mine);
        Debris debris = new Debris(base, mine);
        ItemDisplay[] shaft = new ItemDisplay[1];
        Color gold = Color.fromRGB(255, 200, 50);

        return act(victim.getUniqueId(), mine, scene, debris, w, 144, t -> {
            // posisi korban: diseret, diangkat, dilempar, lalu dipaku ke tanah
            double drag = 3 * Lens.ease((t - 40) / 12.0);
            double height = t < 60 ? 1.3 * Lens.ease((t - 54) / 5.0)
                : t < 84 ? 1.3 + 4 * Lens.ease((t - 60) / 14.0)
                : 5.3 * (1 - Lens.ease((t - 84) / 8.0));
            Location at = base.clone().add(away.clone().multiply(drag)).add(0, height, 0);
            lifts.put(victim.getUniqueId(), height); // kamera ikut naik
            place(prey, at, front, t < 60 ? Pose.STANDING : t < 92 ? Pose.FALL_FLYING : Pose.SLEEPING, t < 92 ? -25 : 0);
            // pembunuh
            double distance;
            if (t < 24) distance = 2 + 4 * Lens.ease(t / 20.0);
            else if (t < 40) distance = 6 - 5 * Lens.ease((t - 24) / 16.0);
            else if (t < 52) distance = 1 - drag;
            else distance = -2;
            if (t >= 108) distance = -2 - 0.6 * Lens.ease((t - 108) / 12.0);
            Location stand = base.clone().add(front.clone().multiply(distance));
            if (t >= 128) stand.add(front.clone().multiply((t - 128) * 0.12));
            place(hero, stand, t >= 128 ? front : away, t < 24 ? Pose.SNEAKING : Pose.STANDING, t >= 60 && t < 84 ? -40 : 0);
            if (t == 4) hero.startUsingItem(EquipmentSlot.HAND);
            if (t >= 24 && t < 52) {
                w.spawnParticle(Particle.CLOUD, stand.clone().add(0, 0.3, 0), 3, 0.2, 0.2, 0.2, 0.02);
                w.spawnParticle(Particle.ELECTRIC_SPARK, stand.clone().add(0, 1, 0), 5, 0.25, 0.4, 0.25, 0.1);
            }
            if (t == 24) w.playSound(base, Sound.ENTITY_BREEZE_SHOOT, 2f, 0.7f);
            if (t == 40) {
                prey.playHurtAnimation(0);
                w.spawnParticle(Particle.EXPLOSION, at.clone().add(0, 1, 0), 2, 0.2, 0.2, 0.2, 0);
                w.playSound(base, Sound.ITEM_TRIDENT_HIT, 2f, 0.7f);
            }
            if (t == 54) {
                hero.clearActiveItem();
                hero.getEquipment().setItemInMainHand(grip());
                hero.startUsingItem(EquipmentSlot.HAND);
                shaft[0] = flying(stand.clone().add(0, 1.9, 0), weapon, away.clone().setY(0.7), 2.2f, mine);
            }
            if (t == 60) { // lempar korban ke atas
                hero.clearActiveItem();
                hero.getEquipment().setItemInMainHand(weapon);
                hero.swingMainHand();
                if (shaft[0] != null) shaft[0].remove();
                w.playSound(base, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 2f, 0.6f);
            }
            if (t == 74) { // lempar tombak
                Location hand = stand.clone().add(0, 1.6, 0);
                shaft[0] = flying(hand, weapon, at.toVector().subtract(hand.toVector()), 2.2f, mine);
                hero.getEquipment().setItemInMainHand(new ItemStack(Material.AIR));
                hero.swingMainHand();
                w.playSound(base, Sound.ITEM_TRIDENT_THROW, 2f, 0.9f);
            }
            if (t == 78 && shaft[0] != null) move(shaft[0], at.clone().add(0, 0.6, 0));
            if (t == 82) {
                prey.playHurtAnimation(0);
                if (shaft[0] != null) shaft[0].remove();
                shaft[0] = flying(at.clone().add(0, 0.9, 0), weapon, new Vector(0, -1, 0), 2.2f, mine);
            }
            if (t > 84 && t <= 92 && shaft[0] != null) move(shaft[0], at.clone().add(0, 0.9, 0));
            if (t >= 24 && t < 108 && shaft[0] != null && shaft[0].isValid()) {
                w.spawnParticle(Particle.END_ROD, shaft[0].getLocation(), 1, 0.1, 0.1, 0.1, 0.01);
            }
            if (t == 92) {
                Location pin = base.clone().add(away.clone().multiply(3));
                w.strikeLightningEffect(pin);
                w.spawnParticle(Particle.EXPLOSION_EMITTER, pin.clone().add(0, 0.5, 0), 1);
                dust(w, pin.clone().add(0, 0.5, 0), gold, 25, 1.2);
                debris.burst(w, pin, 24, floor(base), 0.5);
                w.playSound(base, Sound.ITEM_TRIDENT_HIT_GROUND, 2f, 0.5f);
                w.playSound(base, Sound.ITEM_TRIDENT_THUNDER, 2f, 1f);
                if (scene != null) scene.cracks();
            }
            if (t == 122) { // cabut tombak
                if (shaft[0] != null) shaft[0].remove();
                hero.getEquipment().setItemInMainHand(weapon);
                hero.swingMainHand();
                w.playSound(base, Sound.ITEM_TRIDENT_RETURN, 2f, 0.8f);
            }
            // Bedrock tidak melihat item display
            if (t % 3 == 0 && shaft[0] != null && shaft[0].isValid()) {
                for (Player p : w.getNearbyPlayers(base, 32)) {
                    if (bedrockPlayer(p)) p.spawnParticle(Particle.CRIT, shaft[0].getLocation(), 6, 0.1, 0.3, 0.1, 0);
                }
            }
        });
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
            scene.cracks();
            scene.spikes(Scene.Theme.DARAH);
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
            Actor fallen, hero;

            @Override
            public void run() {
                World w = base.getWorld();
                int t = tick++ - SWORD_BUILD;
                if (tick == 1) {
                    fallen = new Actor(prey, victim, mine);
                    hero = new Actor(hunter, killer, mine);
                }
                debris.fly(w);
                if (t < SWORD_IMPACT) {
                    victimMoves(w, t);
                    hunterMoves(w, t);
                    blades(w, t);
                    models(t);
                    storm(w, chest(), t);
                    if (t % 2 == 0) storm(w, spot.clone().add(0, 1, 0), t + 7);
                }
                if (t >= 0 && t < SWORD_IMPACT) {
                    w.spawnParticle(Particle.CRIMSON_SPORE, base.clone().add(0, 2, 0), tipis(40), 3, 2, 3, 0.01, null, false);
                    w.spawnParticle(Particle.LARGE_SMOKE, base, tipis(8), 2, 0.1, 2, 0.01, null, false);
                    w.spawnParticle(Particle.DUST, chest(), tipis(12), 0.4, 0.6, 0.4, 0, new Particle.DustOptions(Color.fromRGB(150, 0, 0), 1.6f), false);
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

            // Model mengikuti armor stand, dengan pose bawaan yang paling mendekati
            private void models(int t) {
                Location victimAt = prey.stand.getLocation();
                float shake = (float) Math.sin(t * 0.9) * 45;
                fallen.sync(victimAt, Pose.STANDING, shake, t < 66 ? 15 : -35);
                if (t % 4 == 0) fallen.swing();
                Location at = hunter.stand.getLocation();
                boolean air = at.getY() - base.getY() > 0.4;
                boolean crouch = t < 6 || (t >= 68 && t < 86);
                hero.sync(at, air ? Pose.FALL_FLYING : crouch ? Pose.SNEAKING : Pose.STANDING, 0,
                    crouch ? 30 : t >= 130 ? -45 : 0);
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
                    if (t % 3 == 0) w.spawnParticle(Particle.SOUL_FIRE_FLAME, spot.clone().add(0, 1.2, 0), 14, 0.5, 0.8, 0.5, 0.05, null, false);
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
                    w.spawnParticle(Particle.DUST, p, tipis(4), 0.1, 0.35, 0.1, 0, new Particle.DustOptions(Color.fromRGB(20, 20, 20), 2f), false);
                    w.spawnParticle(Particle.SMOKE, p, tipis(3), 0.1, 0.2, 0.1, 0.01, null, false);
                }
                for (Location end : new Location[] {from, to}) {
                    w.spawnParticle(Particle.LARGE_SMOKE, end.clone().add(0, 1, 0), tipis(30), 0.3, 0.6, 0.3, 0.05, null, false);
                    w.spawnParticle(Particle.PORTAL, end.clone().add(0, 1, 0), tipis(40), 0.3, 0.6, 0.3, 0.6, null, false);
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
                hero.swing();
                burst(w, chest());
                for (int i = 0; i < amount; i++) {
                    if (scene != null) scene.slash((float) (1.1 + lift(t)));
                }
                w.spawnParticle(Particle.SWEEP_ATTACK, chest(), 6, 0.6, 0.6, 0.6, 0, null, false);
                w.spawnParticle(Particle.CRIT, chest(), 45, 0.5, 0.6, 0.5, 0.5, null, false);
                blood(w, 60);
                w.playSound(base, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.5f, 0.8f);
            }

            private void blood(World w, int amount) {
                w.spawnParticle(Particle.BLOCK, chest(), tipis(amount), 0.35, 0.45, 0.35, 0.2, Material.REDSTONE_BLOCK.createBlockData(), false);
                w.spawnParticle(Particle.DAMAGE_INDICATOR, chest(), tipis(amount / 10 + 1), 0.4, 0.5, 0.4, 0.3, null, false);
            }

            private void slamGround(World w, Location at) {
                Material ground = base.clone().subtract(0, 0.5, 0).getBlock().getType();
                BlockData data = (ground.isSolid() ? ground : Material.STONE).createBlockData();
                w.spawnParticle(Particle.BLOCK, at.clone().add(0, 0.5, 0), 150, 0.8, 0.2, 0.8, 0.3, data, false);
                w.spawnParticle(Particle.BLOCK, base, 250, 2.5, 0.2, 2.5, 0.3, data, false);
                w.spawnParticle(Particle.EXPLOSION, base, 8, 1.5, 0.2, 1.5, 0, null, false);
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
                hero.swing();
                hero.hold(null);
                burst(w, chest());
                stabber = spawnSword(chest().add(forward.clone().multiply(0.35)), forward.clone(), 1.7f);
                w.spawnParticle(Particle.BLOCK, chest().subtract(forward.clone().multiply(0.6)), tipis(120), 0.2, 0.2, 0.2, 0.4, Material.REDSTONE_BLOCK.createBlockData(), false);
                blood(w, 100);
                w.playSound(base, Sound.ITEM_TRIDENT_HIT, 2f, 0.6f);
                w.playSound(base, Sound.ENTITY_PLAYER_HURT, 2f, 0.7f);
            }

            private void pull(World w, int t) {
                lastHit = t;
                if (stabber != null) stabber.remove();
                hero.hold(weapon);
                hero.swing();
                burst(w, chest());
                blood(w, 160);
                for (int i = 1; i <= 10; i++) {
                    w.spawnParticle(Particle.DUST, chest().add(forward.clone().multiply(i * 0.2)), tipis(8), 0.1, 0.1, 0.1, 0, new Particle.DustOptions(Color.fromRGB(170, 0, 0), 1.8f), false);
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
                        w.spawnParticle(Particle.ENCHANTED_HIT, at, 15, 0.2, 0.2, 0.2, 0.2, null, false);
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
                if (giant != null) w.spawnParticle(Particle.FLAME, giant.getLocation(), 30, 0.4, 1.5, 0.4, 0.05, null, false);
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
                fallen.remove();
                burst(w, mid);
                burst(w, base.clone().add(0, 1, 0));
                swords.forEach(Entity::remove);
                blood(w, 400);
                w.spawnParticle(Particle.EXPLOSION_EMITTER, mid, 4, 1, 0.5, 1, 0, null, false);
                w.spawnParticle(Particle.DUST, mid, tipis(250), 1.5, 1.5, 1.5, 0, new Particle.DustOptions(Color.RED, 2f), false);
                w.spawnParticle(Particle.SOUL, mid, 60, 0.6, 1, 0.6, 0.1, null, false);
                w.spawnParticle(Particle.LAVA, base, 80, 2, 0.3, 2, 0, null, false);
                w.spawnParticle(Particle.SONIC_BOOM, mid, 3, 0.5, 0.5, 0.5, 0, null, false);
                w.strikeLightningEffect(base);
                w.playSound(base, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.6f);
                w.playSound(base, Sound.BLOCK_ANVIL_LAND, 2f, 0.5f);
                w.playSound(base, Sound.ENTITY_PLAYER_DEATH, 2f, 0.7f);
                for (Player p : w.getNearbyPlayers(base, 24)) {
                    p.showTitle(net.kyori.adventure.title.Title.title(net.kyori.adventure.text.Component.empty(),
                        MiniMessage.miniMessage().deserialize("<dark_gray>" + victim.getName() + " <dark_red>dihabisi <dark_gray>" + killer.getName())));
                }
                for (int i = 1; i <= 4; i++) ring(w, base, i, Color.RED);
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return SWORD_BUILD + SWORD_IMPACT + 1;
    }

    private static final int MACE_BUILD = 8, MACE_CRASH = 66, MACE_IMPACT = 104, MACE_GONE = 168, MACE_END = 232;

    // Mace: mannequin bergerak mengikuti posisi armor stand tersembunyi
    private int mace(Location base, Vector forward, Doll prey, Doll hunter, ItemStack weapon,
                     Player victim, Player killer, List<Entity> mine) {
        Scene scene = scenes.size() < 4 ? new Scene(plugin, base) : null;
        if (scene != null) scenes.add(scene);
        Material under = base.clone().subtract(0, 0.5, 0).getBlock().getType();
        BlockData ground = (under.isSolid() ? under : Material.STONE).createBlockData();
        BlockData red = Material.REDSTONE_BLOCK.createBlockData();
        BlockData crying = Material.CRYING_OBSIDIAN.createBlockData();
        UUID victimId = victim.getUniqueId();
        hunter.stand.getEquipment().setItemInMainHand(null);

        // Sumbu portal mengikuti arah panggung (kelipatan 90 derajat), di belakang korban
        float yaw = Math.round(base.getYaw() / 90f) * 90f;
        Vector axis = new Vector(-Math.sin(Math.toRadians(yaw)), 0, Math.cos(Math.toRadians(yaw)));
        Vector side = new Vector(axis.getZ(), 0, -axis.getX());
        Location portal = base.clone().subtract(axis.clone().multiply(4)).add(0, 2, 0);
        double front = Math.atan2(forward.getZ(), forward.getX());

        new BukkitRunnable() {
            int tick;
            Actor fallen, hero;
            Location heroAt = base.clone().add(forward.clone().multiply(3.5));
            final Debris debris = new Debris(base, mine);
            final List<BlockDisplay> halo = new ArrayList<>();
            final List<BlockDisplay> sheet = new ArrayList<>();

            // Permukaan portal biru: lembaran kaca tipis disusun melingkar di dalam cincin
            private void fillPortal(World w) {
                BlockData glass = Material.BLUE_STAINED_GLASS.createBlockData();
                for (int i = 0; i < 12; i++) {
                    double y = -1.65 + i * 0.275;
                    float width = (float) (2 * Math.sqrt(Math.max(0, 1.75 * 1.75 - (y + 0.14) * (y + 0.14))));
                    float sx = (float) (Math.abs(side.getX()) * width + Math.abs(axis.getX()) * 0.06);
                    float sz = (float) (Math.abs(side.getZ()) * width + Math.abs(axis.getZ()) * 0.06);
                    Location at = portal.clone().add(0, y, 0);
                    at.setYaw(0);
                    at.setPitch(0);
                    BlockDisplay d = w.spawn(at, BlockDisplay.class, b -> {
                        b.setPersistent(false);
                        b.setBlock(glass);
                        b.setBrightness(new Display.Brightness(15, 15));
                        b.setTransformation(new Transformation(new Vector3f(-sx / 2, 0, -sz / 2), new Quaternionf(),
                            new Vector3f(sx, 0.275f, sz), new Quaternionf()));
                    });
                    keep(mine, d);
                    sheet.add(d);
                }
                w.playSound(base, Sound.BLOCK_PORTAL_TRIGGER, 1f, 1.4f);
            }

            // Efek tambahan, sengaja jauh dari badan
            private void effects(World w, int t) {
                if (t >= 46 && t < MACE_CRASH) { // jejak kejaran pembunuh
                    w.spawnParticle(Particle.CLOUD, heroAt.clone().add(0, -0.3, 0), 2, 0.1, 0.1, 0.1, 0.02);
                    w.spawnParticle(Particle.ELECTRIC_SPARK, heroAt.clone().add(0, 0.2, 0), 4, 0.3, 0.3, 0.3, 0.1);
                }
                if (t == 44) w.strikeLightningEffect(base.clone().add(side.clone().multiply(3)));
                if (t >= MACE_CRASH && t < MACE_CRASH + 10) { // gelombang kejut di tanah
                    double r = 1 + (t - MACE_CRASH) * 0.6;
                    for (int i = 0; i < 20; i++) {
                        double a = i * Math.PI / 10;
                        w.spawnParticle(Particle.END_ROD, base.clone().add(Math.cos(a) * r, 0.15, Math.sin(a) * r), 1, 0, 0, 0, 0);
                    }
                }
                if (t >= MACE_IMPACT + 30 && t < MACE_GONE + 24 && t % 3 == 0) { // percikan di tepi portal
                    double a = t * 0.5;
                    for (int i = 0; i < 2; i++, a += Math.PI) {
                        Location edge = portal.clone().add(side.clone().multiply(Math.cos(a) * 2.2)).add(0, Math.sin(a) * 2.2, 0);
                        w.spawnParticle(Particle.ELECTRIC_SPARK, edge, 6, 0.15, 0.15, 0.15, 0.1);
                        w.spawnParticle(Particle.SOUL_FIRE_FLAME, edge, 2, 0.1, 0.1, 0.1, 0.02);
                    }
                }
                if (t >= MACE_IMPACT + 30 && t < MACE_GONE && t % 20 == 0) w.playSound(base, Sound.BLOCK_PORTAL_AMBIENT, 1f, 1.5f);
            }

            @Override
            public void run() {
                World w = base.getWorld();
                if (tick == 0) {
                    fallen = new Actor(prey, victim, mine);
                    hero = new Actor(hunter, killer, mine);
                }
                int t = tick++ - MACE_BUILD;
                debris.fly(w);
                if (t < MACE_GONE) victimMoves(w, t);
                killerMoves(w, t);
                if (t >= 0 && t < MACE_GONE && t % 2 == 0) aura(w, t);
                firstPerson(t);
                ambience(w, t);
                halo(w, t);
                if (t >= 0 && t < MACE_GONE) {
                    storm(w, base.clone().add(0, 1 + lifts.getOrDefault(victimId, 0.0), 0), t);
                    if (t % 2 == 0) storm(w, heroAt.clone().add(0, 1, 0), t + 7);
                }
                if (t >= MACE_IMPACT + 18 && t < MACE_GONE + 24) swirl(w, t);
                if (t == MACE_IMPACT + 30) fillPortal(w);
                if (t == MACE_GONE + 24) sheet.forEach(Entity::remove);
                effects(w, t);
                if (t == MACE_CRASH) crash(w);
                if (t == MACE_IMPACT) impact(w);
                if (t == MACE_IMPACT + 12) openPortal(w);
                if (t == MACE_GONE) vanish(w);
                if (t == MACE_GONE + 24 && scene != null) scene.shatter();
                if (t >= MACE_END) {
                    cancel();
                    lifts.remove(victimId);
                    if (scene != null) {
                        scene.clear();
                        scenes.remove(scene);
                    }
                    mine.forEach(Entity::remove);
                    spawned.removeAll(mine);
                }
            }

            // Aura tipis hitam, ungu, merah yang mengikuti pembunuh
            private void aura(World w, int t) {
                for (int i = 0; i < LEAP_COLORS.length; i++) {
                    double a = t * 0.35 + i * Math.PI * 2 / 3;
                    w.spawnParticle(Particle.DUST, heroAt.clone().add(Math.cos(a) * 0.8, 0.3 + (t + i * 5) % 16 / 10.0, Math.sin(a) * 0.8),
                        1, 0, 0, 0, 0, new Particle.DustOptions(LEAP_COLORS[i], 1.3f), false);
                }
            }

            // Korban melihat dari matanya sendiri sampai menghantam tanah
            private void firstPerson(int t) {
                Player p = Bukkit.getPlayer(victimId);
                if (p == null) return;
                if (t == MACE_CRASH) {
                    views.remove(victimId);
                    p.showEntity(plugin, fallen.model);
                    p.removePotionEffect(PotionEffectType.BLINDNESS);
                }
                if (t < 24 || t >= MACE_CRASH) return;
                if (t == 24) p.hideEntity(plugin, fallen.model);
                if (t == 58) p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 30, 0, false, false, false));
                Location feet = base.clone().add(0, lifts.getOrDefault(victimId, 0.0), 0);
                if (t < 44) feet.setDirection(heroAt.toVector().subtract(feet.toVector()));
                else {
                    feet.setDirection(forward);
                    feet.setPitch(-70);
                }
                views.put(victimId, feet);
            }

            private Location face(Location at, Vector look) {
                at.setDirection(look.clone().setY(0));
                return at;
            }

            private void victimMoves(World w, int t) {
                Location at = base.clone();
                Pose pose = Pose.STANDING;
                double[] dollPose = Doll.SCARED;
                float look = 0, pitch = 0;
                double lift = 0;
                if (t < 24) { // menoleh panik
                    look = (float) Math.sin(t * 0.55) * 55;
                } else if (t < 44) { // dicengkeram satu tangan, kaki lepas dari tanah
                    lift = 1.2 * Lens.ease((t - 24) / 8.0);
                    pitch = 25;
                    dollPose = Doll.LIFTED;
                } else if (t < 58) { // dilempar ke langit
                    lift = 1.2 + 4.8 * Lens.ease((t - 44) / 12.0);
                    pitch = -35;
                    pose = Pose.FALL_FLYING;
                    dollPose = Doll.LIFTED;
                } else if (t < MACE_CRASH) { // jatuh
                    double fall = (t - 58) / (double) (MACE_CRASH - 58);
                    lift = 6 * (1 - fall * fall);
                    pose = Pose.FALL_FLYING;
                    dollPose = Doll.LIMP;
                } else if (t < MACE_IMPACT + 26) { // terbaring
                    pose = Pose.SLEEPING;
                    dollPose = Doll.LIMP;
                } else { // tersedot ke portal dengan gaya renang
                    double f = Lens.ease((t - MACE_IMPACT - 26) / (double) (MACE_GONE - MACE_IMPACT - 26));
                    at.add(portal.clone().subtract(base).toVector().multiply(f));
                    at.add(0, Math.sin(t * 0.4) * 0.15, 0);
                    pose = Pose.SWIMMING;
                    dollPose = (t / 4) % 2 == 0 ? Doll.STEP_R : Doll.STEP_L;
                    w.spawnParticle(Particle.REVERSE_PORTAL, at.clone().add(0, 0.4, 0), tipis(25), 0.5, 0.3, 0.5, 0.05, null, false);
                    w.spawnParticle(Particle.WITCH, at.clone().add(0, 0.4, 0), tipis(6), 0.4, 0.2, 0.4, 0, null, false);
                }
                at.add(0, lift, 0);
                lifts.put(victimId, at.getY() - base.getY());
                Vector view = t >= MACE_IMPACT + 26 ? axis.clone().multiply(-1) : forward;
                // Bedrock tidak punya pose tidur, jadi armor stand direbahkan rendah
                fallen.move(face(at, view), pose, look, pitch, dollPose);
                if (pose == Pose.SLEEPING) prey.stand.teleport(at.clone().subtract(0, 0.9, 0));
            }

            private void killerMoves(World w, int t) {
                Location at;
                Pose pose = Pose.STANDING;
                double[] dollPose = Doll.GUARD;
                float look = 0, pitch = 0;
                Vector view = null;
                if (t < 12) { // berjalan mendekat
                    at = around(front, 3.5 - 1.5 * Math.max(0, t) / 12.0, 0);
                    dollPose = (t & 4) == 0 ? Doll.STEP_R : Doll.STEP_L;
                } else if (t < 24) { // mendekat sampai jarak cengkeram
                    at = around(front, 2 - 1.05 * Lens.ease((t - 12) / 12.0), 0);
                    dollPose = (t & 4) == 0 ? Doll.STEP_R : Doll.STEP_L;
                } else if (t < 44) { // mengangkat korban dengan satu tangan
                    at = around(front, 0.95, 0);
                    dollPose = Doll.HOLD_UP;
                    pitch = -40;
                    if (t == 24) {
                        hero.hold(grip());
                        hero.model.startUsingItem(EquipmentSlot.HAND);
                    }
                    if (t % 4 == 0) {
                        w.playSound(base, Sound.BLOCK_NOTE_BLOCK_BASS, 2f, 0.5f + (t - 24) * 0.05f);
                        w.playSound(base, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 1f);
                    }
                } else if (t < 58) { // ambil mace, terbang dengan wind charge
                    double f = Lens.ease((t - 46) / 12.0);
                    at = around(front, 2 - 0.9 * f, 7 * f);
                    if (t == 44) {
                        hero.model.clearActiveItem();
                        hero.swing();
                        w.playSound(base, Sound.ENTITY_BREEZE_SHOOT, 2f, 0.6f);
                        hero.hold(weapon);
                        w.playSound(base, Sound.ITEM_ARMOR_EQUIP_NETHERITE, 2f, 1f);
                    }
                    if (t == 46) takeoff(w, at);
                    pose = t < 46 ? Pose.SNEAKING : Pose.FALL_FLYING;
                    dollPose = t < 46 ? Doll.POCKET : Doll.LEAP;
                    pitch = t < 46 ? 30 : -60;
                } else if (t < MACE_CRASH) { // pukul korban di udara
                    at = around(front, 1.1, 7);
                    dollPose = Doll.KICK;
                    pitch = 25;
                    if (t == 58) airHit(w);
                } else if (t < 92) { // melayang mengisi tenaga
                    at = around(front + (t - MACE_CRASH) * 0.06, 1.1 + Math.sin((t - MACE_CRASH) * 0.12), 7.5);
                    dollPose = Doll.CALL;
                    pitch = 60;
                    charge(w, at, t);
                } else if (t < MACE_IMPACT) { // menukik
                    double f = (t - 92) / (double) (MACE_IMPACT - 92);
                    at = around(front, 1.1 - 0.3 * f, 7.5 * (1 - f * f * f));
                    pose = Pose.SWIMMING;
                    dollPose = Doll.SLAM;
                    pitch = 75;
                    if (t == 92) w.playSound(base, Sound.ITEM_MACE_SMASH_AIR, 2f, 0.6f);
                    leapTrail(w, at, t);
                    w.spawnParticle(Particle.FLAME, at, 40, 0.3, 0.8, 0.3, 0.08, null, false);
                } else if (t < MACE_IMPACT + 12) { // berdiri di atas bekas hantaman
                    if (t == MACE_IMPACT) hero.swing();
                    at = around(front, 1.2, 0);
                    pose = Pose.SNEAKING;
                    dollPose = Doll.SLAM;
                    pitch = 35;
                } else if (t < MACE_GONE) { // mundur, melihat korban masuk portal
                    at = around(front, 1.2 + 1.4 * Lens.ease((t - MACE_IMPACT - 12) / 20.0), 0);
                    dollPose = Doll.HOLD_UP;
                    if (t % 12 == 0) hero.swing();
                } else { // menoleh, jongkok, lalu pergi
                    int after = t - MACE_GONE;
                    at = around(front, 2.6, 0);
                    dollPose = Doll.STAND;
                    if (after < 24) {
                        look = (float) Math.sin(after / 24.0 * Math.PI * 2) * 65;
                    } else if (after < 38) {
                        pose = (after / 4) % 2 == 0 ? Pose.SNEAKING : Pose.STANDING;
                        dollPose = Doll.COLD;
                    } else {
                        at.add(forward.clone().multiply((after - 38) * 0.12));
                        pose = after < 52 ? Pose.SNEAKING : Pose.STANDING;
                        dollPose = (after & 4) == 0 ? Doll.STEP_R : Doll.STEP_L;
                        view = forward;
                        if (after % 3 == 0) leapTrail(w, at, t);
                    }
                }
                heroAt = at;
                if (view == null) view = base.toVector().subtract(at.toVector());
                if (view.clone().setY(0).lengthSquared() < 0.01) view = forward.clone().multiply(-1);
                hero.move(face(at, view), pose, look, pitch, dollPose);
            }

            private Location around(double angle, double distance, double height) {
                return base.clone().add(Math.cos(angle) * distance, height, Math.sin(angle) * distance);
            }

            // Efek terus-menerus: pusaran tiga warna, lingkaran di tanah, abu dan api
            private void ambience(World w, int t) {
                if (t < 0 || t >= MACE_GONE + 20) return;
                for (int i = 0; i < LEAP_COLORS.length; i++) {
                    double a = t * 0.25 + i * Math.PI * 2 / 3;
                    for (int k = 0; k < 3; k++) {
                        Location at = around(a + k * 0.18, 3.8, (t * 0.12 + k * 0.2 + i) % 5);
                        w.spawnParticle(Particle.DUST, at, tipis(3), 0.05, 0.05, 0.05, 0, new Particle.DustOptions(LEAP_COLORS[i], 2f), false);
                    }
                    if (t % 4 == i) ring(w, base, 2.2 + i * 1.1, LEAP_COLORS[i]);
                }
                w.spawnParticle(Particle.ASH, base.clone().add(0, 3, 0), tipis(90), 5, 3, 5, 0, null, false);
                w.spawnParticle(Particle.CRIMSON_SPORE, base.clone().add(0, 2, 0), tipis(40), 4, 2, 4, 0.01, null, false);
                w.spawnParticle(Particle.LARGE_SMOKE, base, tipis(14), 3, 0.1, 3, 0.02, null, false);
                w.spawnParticle(Particle.SOUL_FIRE_FLAME, base, 8, 3, 0.1, 3, 0.02, null, false);
                w.spawnParticle(Particle.PORTAL, base.clone().add(0, 1, 0), tipis(30), 3, 1, 3, 0.5, null, false);
                if (scene != null && t % 3 == 0) scene.pulse();
                if (t % 10 == 0) debris.burst(w, around(t * 0.7, 3, 0), 3, ground, 0.15);
            }

            // Cincin block melayang mengikuti korban saat terangkat
            private void halo(World w, int t) {
                if (t == 26) {
                    BlockData[] kinds = {Material.OBSIDIAN.createBlockData(), crying, red};
                    for (int i = 0; i < 15; i++) {
                        BlockData data = kinds[i % 3];
                        Location at = base.clone();
                        at.setYaw(0);
                        at.setPitch(0);
                        BlockDisplay d = w.spawn(at, BlockDisplay.class, b -> {
                            b.setPersistent(false);
                            b.setBlock(data);
                            b.setTransformation(new Transformation(new Vector3f(-0.1f), new Quaternionf(),
                                new Vector3f(0.2f), new Quaternionf()));
                            b.setTeleportDuration(2);
                        });
                        keep(mine, d);
                        halo.add(d);
                    }
                }
                if (t == 58) {
                    halo.forEach(d -> {
                        w.spawnParticle(Particle.BLOCK, d.getLocation(), 20, 0.2, 0.2, 0.2, 0.2, d.getBlock(), false);
                        d.remove();
                    });
                    halo.clear();
                }
                double height = lifts.getOrDefault(victimId, 0.0);
                for (int i = 0; i < halo.size(); i++) {
                    double a = t * 0.18 + i * Math.PI * 2 / halo.size();
                    halo.get(i).teleport(around(a, 2.1, height * (0.5 + (i % 3) * 0.3) + 0.3));
                }
            }

            private void takeoff(World w, Location at) {
                Location floor = at.clone();
                floor.setY(base.getY());
                w.spawnParticle(Particle.GUST_EMITTER_LARGE, floor, 2, 0.3, 0.1, 0.3, 0, null, false);
                w.playSound(floor, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 2f, 0.8f);
                leapBurst(w, floor);
                debris.burst(w, floor, 16, ground, 0.4);
                leapChunks(debris, w, floor, 3);
            }

            private void airHit(World w) {
                Location at = base.clone().add(0, 7, 0);
                hero.swing();
                w.spawnParticle(Particle.EXPLOSION_EMITTER, at, 1, 0, 0, 0, 1, null, false);
                w.spawnParticle(Particle.SWEEP_ATTACK, at, 12, 1, 1, 1, 0, null, false);
                w.spawnParticle(Particle.CRIT, at, 120, 0.6, 0.6, 0.6, 1, null, false);
                w.spawnParticle(Particle.SONIC_BOOM, at, 1, 0, 0, 0, 1, null, false);
                debris.burst(w, at, 20, red, 0.35);
                w.playSound(base, Sound.ENTITY_PLAYER_ATTACK_CRIT, 2f, 0.5f);
                burst(w, at);
                w.playSound(base, Sound.ITEM_MACE_SMASH_GROUND, 2f, 1.2f);
            }

            private void charge(World w, Location at, int t) {
                Location body = at.clone().add(0, 1, 0);
                w.spawnParticle(Particle.ELECTRIC_SPARK, body, 30, 1, 1, 1, 0.3, null, false);
                w.spawnParticle(Particle.REVERSE_PORTAL, body, tipis(30), 0.2, 0.2, 0.2, 0.25, null, false);
                leapTrail(w, at, t);
                if (t % 8 == 0) {
                    double a = t * 0.9;
                    w.strikeLightningEffect(around(a, 5, 0));
                    debris.burst(w, around(a, 4, 0), 6, ground, 0.25);
                    w.playSound(base, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 0.8f + (t - MACE_CRASH) * 0.03f);
                }
            }

            private void crash(World w) {
                w.spawnParticle(Particle.EXPLOSION_EMITTER, base, 2, 1, 0.2, 1, 0, null, false);
                w.spawnParticle(Particle.BLOCK, base, 250, 1.8, 0.2, 1.8, 0.4, ground, false);
                w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, base, 30, 2, 0.2, 2, 0.03, null, false);
                leapBurst(w, base);
                debris.burst(w, base, 40, ground, 0.55);
                leapChunks(debris, w, base, 6);
                w.playSound(base, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.7f);
                w.playSound(base, Sound.BLOCK_DEEPSLATE_BREAK, 2f, 0.5f);
                burst(w, base.clone().add(0, 0.8, 0));
                if (scene == null) return;
                for (int i = 0; i < 10; i++) {
                    double a = i * Math.PI / 5;
                    float x = (float) Math.cos(a), z = (float) Math.sin(a);
                    scene.beam(Material.MAGMA_BLOCK, new Vector3f(x * 0.8f, 0.04f, z * 0.8f), new Vector3f(x * 4.5f, 0.04f, z * 4.5f), 0.12f, 0, 3);
                    scene.beam(under.isSolid() ? under : Material.STONE, new Vector3f(x * 2.4f, -0.2f, z * 2.4f),
                        new Vector3f(x * 3, 0.15f, z * 3), 0.3f, i % 3, 3);
                }
            }

            private void impact(World w) {
                Location mid = base.clone().add(0, 0.6, 0);
                w.spawnParticle(Particle.EXPLOSION_EMITTER, mid, 8, 2.5, 0.5, 2.5, 0, null, false);
                w.spawnParticle(Particle.BLOCK, mid, tipis(400), 0.8, 0.4, 0.8, 0.6, red, false);
                w.spawnParticle(Particle.BLOCK, base, 500, 3, 0.4, 3, 0.6, ground, false);
                w.spawnParticle(Particle.SONIC_BOOM, mid, 4, 1.5, 0.5, 1.5, 0, null, false);
                w.spawnParticle(Particle.SOUL, mid, 80, 1, 1, 1, 0.15, null, false);
                w.spawnParticle(Particle.FLAME, mid, 300, 0.5, 0.3, 0.5, 0.5, null, false);
                for (int i = 0; i < 4; i++) w.strikeLightningEffect(around(i * Math.PI / 2, 2.5, 0));
                w.playSound(base, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2f, 0.5f);
                w.playSound(base, Sound.BLOCK_ANVIL_LAND, 2f, 0.5f);
                w.playSound(base, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 2f, 0.8f);
                w.playSound(base, Sound.ENTITY_PLAYER_HURT, 2f, 0.6f);
                debris.burst(w, base, 60, ground, 0.75);
                debris.burst(w, base, 20, red, 0.6);
                leapBurst(w, base);
                leapChunks(debris, w, base, 8);
                for (int i = 1; i <= 6; i++) ring(w, base, i, LEAP_COLORS[i % 3]);
                burst(w, mid);
                burst(w, base.clone().add(0, 1.5, 0));
            }

            private void openPortal(World w) {
                w.playSound(base, Sound.BLOCK_END_PORTAL_SPAWN, 1.5f, 0.8f);
                if (scene == null) return;
                // cincin portal: dua lapis block di belakang korban
                for (int i = 0; i < 16; i++) {
                    double a = i * Math.PI / 8, b = (i + 1) * Math.PI / 8;
                    for (int layer = 0; layer < 2; layer++) {
                        float r = 1.8f + layer * 0.6f;
                        scene.beam(layer == 0 ? Material.CRYING_OBSIDIAN : Material.OBSIDIAN,
                            new Vector3f((float) Math.cos(a) * r, 2 + (float) Math.sin(a) * r, -4),
                            new Vector3f((float) Math.cos(b) * r, 2 + (float) Math.sin(b) * r, -4), 0.28f - layer * 0.08f, i, 3);
                    }
                }
            }

            // Pusaran di tengah portal
            private void swirl(World w, int t) {
                for (int i = 0; i < 24; i++) {
                    double a = i * 0.55 + t * 0.3, r = 0.08 * i;
                    Location at = portal.clone().add(side.clone().multiply(Math.cos(a) * r)).add(0, Math.sin(a) * r, 0);
                    w.spawnParticle(Particle.DUST, at, tipis(2), 0.03, 0.03, 0.03, 0, new Particle.DustOptions(i % 2 == 0 ? Color.fromRGB(30, 110, 255) : Color.fromRGB(90, 220, 255), 1.4f), false);
                }
            }

            private void vanish(World w) {
                lifts.put(victimId, 0.0);
                fallen.remove();
                w.spawnParticle(Particle.EXPLOSION_EMITTER, portal, 2, 0, 0, 0, 1, null, false);
                w.spawnParticle(Particle.REVERSE_PORTAL, portal, tipis(300), 0.5, 0.5, 0.5, 0.6, null, false);
                w.spawnParticle(Particle.SONIC_BOOM, portal, 2, 0, 0, 0, 1, null, false);
                w.playSound(base, Sound.ENTITY_ENDERMAN_TELEPORT, 2f, 0.5f);
                w.playSound(base, Sound.ENTITY_WARDEN_SONIC_BOOM, 1.5f, 0.8f);
                debris.burst(w, portal, 30, crying, 0.5);
                for (Player p : w.getNearbyPlayers(base, 24)) {
                    p.showTitle(net.kyori.adventure.title.Title.title(net.kyori.adventure.text.Component.empty(),
                        MiniMessage.miniMessage().deserialize("<dark_gray>" + victim.getName() + " <dark_red>dihancurkan <dark_gray>" + killer.getName())));
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return MACE_BUILD + MACE_GONE + 1;
    }

    // Semua pemain (Java dan Bedrock) melihat mannequin; armor stand hanya disembunyikan
    private final class Actor {
        final Doll doll;
        final Mannequin model;

        Actor(Doll doll, Player member, List<Entity> mine) {
            this.doll = doll;
            Location at = doll.stand.getLocation();
            model = at.getWorld().spawn(at, Mannequin.class, e -> {
                e.setPersistent(false);
                e.addScoreboardTag("zuyaevent");
                e.setInvulnerable(true);
                e.setGravity(false);
                e.setProfile(ResolvableProfile.resolvableProfile(member.getPlayerProfile()));
                e.setImmovable(true);
                e.setDescription(null);
                e.getEquipment().setArmorContents(member.getInventory().getArmorContents());
                ItemStack hand = doll.stand.getEquipment().getItemInMainHand();
                if (!hand.getType().isAir()) e.getEquipment().setItemInMainHand(hand);
            });
            keep(mine, model);
            doll.stand.setVisibleByDefault(false);
        }

        // Model mengikuti posisi armor stand; look = tolehan kepala dari arah badan
        void sync(Location at, Pose pose, float look, float pitch) {
            model.teleport(at);
            model.setPose(pose, true);
            model.setBodyYaw(at.getYaw());
            model.setRotation(at.getYaw() + look, pitch);
        }

        void move(Location at, Pose pose, float look, float pitch, double[] dollPose) {
            sync(at, pose, look, pitch);
            doll.pose(dollPose, 0.45);
            doll.stand.teleport(at);
        }

        void hold(ItemStack item) {
            model.getEquipment().setItemInMainHand(item);
            doll.stand.getEquipment().setItemInMainHand(item);
        }

        void swing() { model.swingMainHand(); }

        void remove() {
            model.remove();
            doll.stand.remove();
        }
    }

    // Block pecah yang terlempar lalu hilang; dibatasi 60 sekaligus agar tidak berat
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
            for (int i = 0; i < (amount + 1) / 2 && chunks.size() < 60; i++) {
                Location at = from.clone().add(r.nextDouble(-0.8, 0.8), 0.3, r.nextDouble(-0.8, 0.8));
                at.setYaw(0);
                at.setPitch(0);
                float size = (float) r.nextDouble(0.1, 0.22);
                Quaternionf spin = new Quaternionf().rotationXYZ(r.nextFloat() * 6, r.nextFloat() * 6, r.nextFloat() * 6);
                BlockDisplay d = w.spawn(at, BlockDisplay.class, b -> {
                    b.setPersistent(false);
                    b.setBlock(data);
                    b.setTransformation(new Transformation(new Vector3f(-size / 2), spin, new Vector3f(size), new Quaternionf()));
                    b.setTeleportDuration(1);
                });
                keep(mine, d);
                chunks.add(new Chunk(d, new Vector(r.nextDouble(-power, power), r.nextDouble(0.1, 0.15 + power * 0.4),
                    r.nextDouble(-power, power))));
            }
        }

        void fly(World w) {
            for (Iterator<Chunk> it = chunks.iterator(); it.hasNext(); ) {
                Chunk c = it.next();
                if (--c.life <= 0) {
                    w.spawnParticle(Particle.BLOCK, c.d.getLocation(), 8, 0.1, 0.1, 0.1, 0.1, c.d.getBlock(), false);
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

    // Partikel hitam, ungu, merah dibuat tipis supaya player tidak tertutup
    static int tipis(int amount) { return Math.max(1, amount / 10); }

    // Partikel tebal yang menyelimuti badan
    private static void storm(World w, Location at, int t) {
        w.spawnParticle(Particle.CRIT, at, 3, 0.7, 0.8, 0.7, 0.4, null, false);
        w.spawnParticle(Particle.ENCHANTED_HIT, at, 3, 0.7, 0.8, 0.7, 0.4, null, false);
    }

    // Ledakan partikel besar untuk setiap hantaman
    private static void burst(World w, Location at) {
        for (Color color : LEAP_COLORS) {
            w.spawnParticle(Particle.DUST, at, tipis(120), 1.2, 1.2, 1.2, 0, new Particle.DustOptions(color, 2.5f), false);
        }
        w.spawnParticle(Particle.EXPLOSION, at, 5, 0.8, 0.8, 0.8, 0, null, false);
        w.spawnParticle(Particle.LARGE_SMOKE, at, tipis(50), 0.4, 0.4, 0.4, 0.15, null, false);
        w.spawnParticle(Particle.CRIT, at, 100, 0.4, 0.4, 0.4, 1, null, false);
        w.spawnParticle(Particle.SOUL_FIRE_FLAME, at, 50, 0.2, 0.2, 0.2, 0.25, null, false);
        w.spawnParticle(Particle.END_ROD, at, 40, 0.2, 0.2, 0.2, 0.25, null, false);
        w.spawnParticle(Particle.SWEEP_ATTACK, at, 10, 1, 1, 1, 0, null, false);
    }

    // Jejak hitam, ungu dan merah mengelilingi badan pembunuh di udara
    private static void leapTrail(World w, Location at, int t) {
        Location body = at.clone().add(0, 1, 0);
        for (int i = 0; i < LEAP_COLORS.length; i++) {
            double a = t * 0.9 + i * Math.PI * 2 / 3;
            w.spawnParticle(Particle.DUST, body.clone().add(Math.cos(a) * 0.9, Math.sin(t * 0.5) * 0.4, Math.sin(a) * 0.9), tipis(6), 0.08, 0.15, 0.08, 0, new Particle.DustOptions(LEAP_COLORS[i], 1.8f), false);
        }
        w.spawnParticle(Particle.REVERSE_PORTAL, body, tipis(18), 0.3, 0.6, 0.3, 0.08, null, false);
        w.spawnParticle(Particle.WITCH, body, tipis(5), 0.35, 0.6, 0.35, 0, null, false);
        w.spawnParticle(Particle.LARGE_SMOKE, body, tipis(4), 0.2, 0.4, 0.2, 0.01, null, false);
    }

    // Ledakan tiga warna saat lepas landas dan mendarat
    private static void leapBurst(World w, Location at) {
        for (int i = 0; i < LEAP_COLORS.length; i++) {
            ring(w, at, 0.8 + i * 0.7, LEAP_COLORS[i]);
            w.spawnParticle(Particle.DUST, at.clone().add(0, 0.5, 0), tipis(40), 0.7, 0.4, 0.7, 0, new Particle.DustOptions(LEAP_COLORS[i], 2f), false);
        }
        w.spawnParticle(Particle.PORTAL, at.clone().add(0, 0.5, 0), tipis(60), 0.4, 0.3, 0.4, 0.9, null, false);
        w.spawnParticle(Particle.SQUID_INK, at.clone().add(0, 0.3, 0), tipis(20), 0.3, 0.1, 0.3, 0.15, null, false);
    }

    private static void leapChunks(Debris debris, World w, Location at, int amount) {
        for (Material m : new Material[] {Material.OBSIDIAN, Material.CRYING_OBSIDIAN, Material.REDSTONE_BLOCK}) {
            debris.burst(w, at, Math.max(1, amount / 3), m.createBlockData(), 0.3);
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
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            w.spawnParticle(Particle.DUST, center.clone().add(Math.cos(a) * radius, 0.15, Math.sin(a) * radius), 1, 0, 0, 0, 1, new Particle.DustOptions(color, 1.2f), false);
        }
    }
}
