package id.zuya.event;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.*;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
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
    private enum Style { SWORD, AXE, MACE, FIST, BOW, ITEM }

    private final JavaPlugin plugin;
    private final Set<Entity> spawned = new HashSet<>();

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
        spawned.forEach(Entity::remove);
        spawned.clear();
    }

    // Panggil saat PlayerDeathEvent, selagi inventory masih lengkap
    void play(Player victim, Player killer, boolean melee) {
        ItemStack weapon = killer.getInventory().getItemInMainHand().clone();
        String type = weapon.getType().name();
        Style style = isFist(weapon) && melee ? Style.FIST
            : type.equals("BOW") || type.equals("CROSSBOW") || (!melee && !type.equals("TRIDENT")) ? Style.BOW
            : weapon.getType().isAir() ? Style.FIST
            : type.endsWith("_SWORD") ? Style.SWORD
            : type.endsWith("_AXE") ? Style.AXE
            : type.equals("MACE") ? Style.MACE : Style.ITEM;
        ItemStack model = style == Style.BOW ? new ItemStack(Material.ARROW) : weapon;

        Location base = victim.getLocation();
        base.setPitch(0);
        List<Entity> mine = new ArrayList<>();
        Vector front = base.getDirection().setY(0);
        if (front.lengthSquared() < 0.01) front = new Vector(0, 0, 1);
        front.normalize();

        List<Entity> body = figures(base, victim, mine);
        List<Entity> attacker = List.of();
        if (style == Style.FIST) {
            Location at = base.clone().add(front.clone().multiply(1.3));
            at.setDirection(front.clone().multiply(-1));
            attacker = figures(at, killer, mine);
        }
        Vector forward = front;
        List<Entity> fists = attacker;

        List<ItemDisplay> blades = new ArrayList<>();
        List<Vector> aims = new ArrayList<>();
        int count = switch (style) { case SWORD, BOW -> 6; case ITEM -> 4; case AXE, MACE -> 1; case FIST -> 0; };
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

        new BukkitRunnable() {
            int tick;
            int nextPunch = 8;
            final List<BlockDisplay> debris = new ArrayList<>();
            final List<Vector> speed = new ArrayList<>();

            @Override
            public void run() {
                World w = base.getWorld();
                int t = tick++;
                if (t < 45 && t % 3 == 0) ring(w, base, 1.2, Color.RED);
                // Sword: tusukan satu per satu
                if (style == Style.SWORD || style == Style.BOW || style == Style.ITEM) {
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
                // Fist: tinju makin cepat
                if (style == Style.FIST && t == nextPunch && t < 40) {
                    nextPunch += Math.max(2, 8 - t / 6);
                    for (Entity e : fists) if (e instanceof LivingEntity living) living.swingMainHand();
                    Vector push = forward.clone().multiply(t % 2 == 0 ? -0.2 : -0.1);
                    for (Entity e : body) e.teleport(base.clone().add(push));
                    hit(w, Sound.ENTITY_PLAYER_ATTACK_STRONG);
                }
                if (t == 42) finish(w);
                for (int i = 0; i < debris.size(); i++) {
                    Vector v = speed.get(i).setY(speed.get(i).getY() - 0.07);
                    BlockDisplay d = debris.get(i);
                    d.teleport(d.getLocation().add(v));
                }
                if (t >= 58) remove();
            }

            private void finish(World w) {
                Location mid = chest(base);
                w.spawnParticle(Particle.SOUL, mid, 30, 0.4, 0.7, 0.4, 0.05);
                w.spawnParticle(Particle.DUST, mid, 80, 0.5, 0.8, 0.5, 0, new Particle.DustOptions(Color.RED, 1.5f));
                w.playSound(base, Sound.ENTITY_PLAYER_DEATH, 1f, 0.8f);
                w.playSound(base, style == Style.MACE ? Sound.ITEM_MACE_SMASH_GROUND_HEAVY : Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
                w.spawnParticle(Particle.EXPLOSION, mid, 2);
                body.forEach(Entity::remove);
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

    // Java melihat mannequin, Bedrock (Floodgate) melihat armor stand
    private List<Entity> figures(Location at, Player member, List<Entity> mine) {
        List<Entity> result = new ArrayList<>();
        for (boolean bedrock : new boolean[] {false, true}) {
            Class<? extends LivingEntity> type = bedrock ? ArmorStand.class : Mannequin.class;
            Entity figure = at.getWorld().spawn(at, type, e -> {
                e.setVisibleByDefault(false);
                e.setPersistent(false);
                e.setInvulnerable(true);
                e.setGravity(false);
                e.setCollidable(false);
                if (e instanceof Mannequin m) {
                    m.setProfile(ResolvableProfile.resolvableProfile(member.getPlayerProfile()));
                    m.setImmovable(true);
                    m.setDescription(null);
                }
                EntityEquipment gear = e.getEquipment();
                gear.setArmorContents(member.getInventory().getArmorContents());
                if (e instanceof ArmorStand stand) {
                    stand.setArms(true);
                    stand.setBasePlate(false);
                    ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                    head.editMeta(SkullMeta.class, meta -> meta.setOwningPlayer(member));
                    gear.setHelmet(head);
                }
            });
            for (Player viewer : at.getWorld().getPlayers()) {
                if ((viewer.getUniqueId().getMostSignificantBits() == 0) == bedrock) viewer.showEntity(plugin, figure);
            }
            keep(mine, figure);
            result.add(figure);
        }
        return result;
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
