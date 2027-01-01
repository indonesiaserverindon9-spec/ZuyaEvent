package id.zuya.event;

import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// Struktur dari Block Display: tumbuh dari tanah lalu pecah. Block dunia tidak diubah.
final class Scene {
    enum Theme {
        DARAH(Material.BLACKSTONE, Material.REDSTONE_BLOCK, Material.NETHER_WART_BLOCK),
        NERAKA(Material.POLISHED_BLACKSTONE, Material.MAGMA_BLOCK, Material.SHROOMLIGHT),
        PETIR(Material.OBSIDIAN, Material.CRYING_OBSIDIAN, Material.AMETHYST_BLOCK);

        final Material rock, glow, core;

        Theme(Material rock, Material glow, Material core) {
            this.rock = rock;
            this.glow = glow;
            this.core = core;
        }
    }

    private final JavaPlugin plugin;
    private final Location origin;
    private final Quaternionf facing;
    private final Map<BlockDisplay, Transformation> parts = new LinkedHashMap<>();
    private final List<Display> extras = new ArrayList<>();
    // Garis retakan, duri dan rantai untuk digambar ulang sebagai partikel di Bedrock
    private final List<Vector3f[]> lines = new ArrayList<>();

    // Arah jalan keluar pembunuh, dibiarkan kosong dari duri dan pilar
    private Vector3f gap;

    void openPath(double x, double z) {
        gap = new Vector3f((float) x, 0, (float) z).normalize();
    }

    private boolean inPath(float x, float z) {
        return gap != null && facing.transform(new Vector3f(x, 0, z)).normalize().dot(gap) > 0.93f;
    }

    // +z lokal = arah hadap korban, struktur utama ada di belakangnya (-z)
    Scene(JavaPlugin plugin, Location base) {
        this.plugin = plugin;
        this.origin = base.clone();
        float yaw = Math.round(base.getYaw() / 90f) * 90f;
        origin.setYaw(0);
        origin.setPitch(0);
        facing = new Quaternionf().rotationY((float) Math.toRadians(-yaw));
    }

    private void block(Material m, float x, float y, float z, float sx, float sy, float sz, int delay) {
        Vector3f at = facing.transform(new Vector3f(x, y, z));
        Vector3f corner = at.sub(facing.transform(new Vector3f(sx / 2, 0, sz / 2)));
        Transformation done = new Transformation(corner, new Quaternionf(facing), new Vector3f(sx, sy, sz), new Quaternionf());
        BlockDisplay d = origin.getWorld().spawn(origin, BlockDisplay.class, b -> {
            b.setPersistent(false);
            b.setBlock(m.createBlockData());
            b.setTransformation(new Transformation(new Vector3f(corner.x, -1.5f, corner.z),
                new Quaternionf(facing), new Vector3f(0), new Quaternionf()));
        });
        parts.put(d, done);
        later(() -> animate(d, done, 10), 2 + delay);
    }

    // Balok miring dari titik a ke titik b (koordinat lokal): retakan, rantai, tebasan
    BlockDisplay beam(Material m, Vector3f a, Vector3f b, float thick, int delay, int duration) {
        if (!m.isBlock()) m = Material.STONE;
        Material type = m;
        Vector3f from = facing.transform(new Vector3f(a));
        Vector3f direction = facing.transform(new Vector3f(b)).sub(from);
        float length = direction.length();
        Quaternionf turn = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), direction.normalize());
        Vector3f corner = from.sub(turn.transform(new Vector3f(thick / 2, 0, thick / 2)));
        Transformation done = new Transformation(corner, turn, new Vector3f(thick, length, thick), new Quaternionf());
        BlockDisplay d = origin.getWorld().spawn(origin, BlockDisplay.class, x -> {
            x.setPersistent(false);
            x.setBlock(type.createBlockData());
            x.setBrightness(new Display.Brightness(15, 15));
            x.setTransformation(new Transformation(corner, turn, new Vector3f(thick, 0, thick), new Quaternionf()));
        });
        parts.put(d, done);
        if (thick >= 0.15f) lines.add(new Vector3f[] {facing.transform(new Vector3f(a)), facing.transform(new Vector3f(b))});
        later(() -> animate(d, done, duration), 2 + delay);
        return d;
    }

    // Hanya retakan rata di tanah, tanpa duri tinggi
    void cracks() {
        for (int i = 0; i < 9; i++) {
            double a = i * Math.PI * 2 / 9;
            beam(Material.REDSTONE_BLOCK, new Vector3f(0, 0.04f, 0),
                new Vector3f((float) Math.cos(a) * 4.5f, 0.04f, (float) Math.sin(a) * 4.5f), 0.15f, i, 5);
        }
        origin.getWorld().playSound(origin, Sound.ENTITY_WARDEN_EMERGE, 1.2f, 1.4f);
    }

    void build(Theme theme) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        // Retakan bercahaya menjalar dari tengah
        for (int i = 0; i < 9; i++) {
            double a = i * Math.PI * 2 / 9;
            Vector3f point = new Vector3f(0, 0.04f, 0);
            for (int step = 1; step <= 3; step++) {
                double bend = a + r.nextDouble(-0.3, 0.3);
                Vector3f next = new Vector3f((float) Math.cos(bend) * step * 1.6f, 0.04f, (float) Math.sin(bend) * step * 1.6f);
                beam(theme.glow, point, next, 0.3f - step * 0.06f, step * 4, 4);
                point = next;
            }
        }
        spikes(theme);
        origin.getWorld().playSound(origin, Sound.ENTITY_WARDEN_EMERGE, 1.2f, 1.4f);
        origin.getWorld().playSound(origin, Sound.BLOCK_DEEPSLATE_BREAK, 2f, 0.5f);
    }

    // Duri raksasa menyembul dan condong ke korban, jalan keluar pembunuh tetap kosong
    void spikes(Theme theme) {
        for (int i = 0; i < 9; i++) {
            double a = i * Math.PI * 2 / 9 + 0.35;
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            if (inPath(cos, sin)) continue;
            float height = 2.8f + (i % 3) * 0.9f;
            Vector3f foot = new Vector3f(cos * 4.3f, 0, sin * 4.3f);
            Vector3f tip = new Vector3f(cos * 2.9f, height, sin * 2.9f);
            Vector3f mid = new Vector3f(foot).lerp(tip, 0.55f);
            beam(theme.rock, foot, mid, 0.8f, 4 + i, 5);
            beam(theme.rock, mid, new Vector3f(foot).lerp(tip, 0.82f), 0.5f, 8 + i, 4);
            beam(theme.core, new Vector3f(foot).lerp(tip, 0.82f), tip, 0.22f, 11 + i, 3);
        }
    }

    // Rantai dari duri mengikat korban di udara
    void chains(float height) {
        Material chain = Objects.requireNonNullElse(Material.matchMaterial("iron_chain"), Material.IRON_BARS);
        for (int i = 0; i < 4; i++) {
            double a = i * Math.PI / 2 + Math.PI / 4;
            float cx = (float) Math.cos(a) * 3.4f, cz = (float) Math.sin(a) * 3.4f;
            // rantai di jalur keluar dipasang tinggi supaya pembunuh lewat di bawahnya
            beam(chain, new Vector3f(cx, i % 2 == 0 || inPath(cx, cz) ? 3.2f : 0.2f, cz),
                new Vector3f(0, height, 0), 0.25f, i * 2, 5);
        }
        origin.getWorld().playSound(origin, Sound.ITEM_TRIDENT_HIT_GROUND, 2f, 0.5f);
    }

    // Pemain Bedrock tidak melihat Block Display, jadi strukturnya digambar dengan partikel
    void pulse() {
        for (Player p : origin.getWorld().getNearbyPlayers(origin, 32)) {
            if (p.getUniqueId().getMostSignificantBits() != 0) continue;
            for (Vector3f[] line : lines) {
                for (int i = 0; i <= 1; i++) {
                    Vector3f at = new Vector3f(line[0]).lerp(line[1], i);
                    p.spawnParticle(Particle.DUST, origin.clone().add(at.x, at.y, at.z), 1,
                        new Particle.DustOptions(Color.fromRGB(120, 0, 10), 0.8f));
                }
            }
        }
    }

    // Satu tebasan acak menembus dada korban
    void slash(float height) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double a = r.nextDouble(Math.PI * 2);
        Vector3f reach = new Vector3f((float) Math.cos(a) * 2.6f, r.nextFloat(-1.6f, 1.6f), (float) Math.sin(a) * 2.6f);
        Vector3f center = new Vector3f(0, height, 0);
        Vector3f from = new Vector3f(center).sub(reach), to = new Vector3f(center).add(reach);
        BlockDisplay white = beam(Material.BLACK_CONCRETE, from, to, 0.1f, 0, 2);
        BlockDisplay red = beam(Material.RED_CONCRETE, new Vector3f(from).add(0, -0.12f, 0), new Vector3f(to).add(0, -0.12f, 0), 0.06f, 1, 2);
        later(() -> {
            white.remove();
            red.remove();
            parts.remove(white);
            parts.remove(red);
        }, 8);
        World w = origin.getWorld();
        for (int i = 0; i <= 8; i++) {
            Vector3f p = facing.transform(new Vector3f(from).lerp(to, i / 8f));
            w.spawnParticle(i % 4 == 0 ? Particle.SWEEP_ATTACK : Particle.CRIT, origin.clone().add(p.x, p.y, p.z), 1, 0, 0, 0, 0);
        }
        w.playSound(origin, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.5f, r.nextFloat(0.6f, 1.2f));
        w.playSound(origin, Sound.ITEM_TRIDENT_RETURN, 1f, 1.8f);
    }

    // Cahaya vertikal dan gelombang block dari tengah
    void shockwave() {
        block(Material.RED_STAINED_GLASS, 0, 0, 0, 0.5f, 14, 0.5f, 0);
        for (int r = 1; r <= 4; r++) {
            for (int i = 0; i < r * 7; i++) {
                double a = i * Math.PI * 2 / (r * 7);
                block(i % 3 == 0 ? Material.REDSTONE_BLOCK : Material.OBSIDIAN,
                    (float) Math.cos(a) * r, 0, (float) Math.sin(a) * r, 0.45f, 0.5f + 0.15f * r, 0.45f, r * 2);
            }
        }
    }

    // Pilar batu besar naik mengelilingi korban
    void pillars() {
        for (int i = 0; i < 10; i++) {
            double a = i * Math.PI / 5;
            float x = (float) Math.cos(a) * 3.4f, z = (float) Math.sin(a) * 3.4f;
            if (inPath(x, z)) continue;
            float height = 2.6f + (i % 3) * 0.5f;
            block(Material.POLISHED_BLACKSTONE, x, 0, z, 0.8f, height * 0.6f, 0.8f, i % 3);
            block(Material.BLACKSTONE, x, height * 0.6f, z, 0.6f, height * 0.4f, 0.6f, 3 + i % 3);
            block(Material.REDSTONE_BLOCK, x, height, z, 0.35f, 0.35f, 0.35f, 6 + i % 3);
            lines.add(new Vector3f[] {facing.transform(new Vector3f(x, 0, z)), facing.transform(new Vector3f(x, height, z))});
        }
        origin.getWorld().playSound(origin, Sound.BLOCK_DEEPSLATE_BREAK, 2f, 0.5f);
        origin.getWorld().playSound(origin, Sound.ENTITY_IRON_GOLEM_ATTACK, 2f, 0.6f);
    }

    // Semua block terlempar lalu hilang
    void shatter() {
        lines.clear();
        extras.forEach(Display::remove);
        if (!plugin.isEnabled()) {
            clear();
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        parts.forEach((d, t) -> {
            Vector3f to = new Vector3f(t.getTranslation()).mul(1.8f).add(r.nextFloat() - 0.5f, 1 + r.nextFloat() * 3, r.nextFloat() - 0.5f);
            animate(d, new Transformation(to, new Quaternionf().rotationXYZ(r.nextFloat() * 6, r.nextFloat() * 6, 0),
                new Vector3f(0), new Quaternionf()), 18);
        });
        later(this::clear, 20);
    }

    void clear() {
        parts.keySet().forEach(BlockDisplay::remove);
        extras.forEach(Display::remove);
        parts.clear();
        extras.clear();
    }

    private static void animate(BlockDisplay d, Transformation to, int duration) {
        if (!d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(duration);
        d.setTransformation(to);
    }

    private void later(Runnable task, long ticks) {
        Bukkit.getScheduler().runTaskLater(plugin, task, ticks);
    }
}
