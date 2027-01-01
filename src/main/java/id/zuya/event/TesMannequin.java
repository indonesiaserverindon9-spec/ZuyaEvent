package id.zuya.event;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

// Tes gerakan mannequin satu per satu: /zevent tes
final class TesMannequin {
    private static final String[] NAMA = {
        "1/8 Jalan", "2/8 Jalan jongkok", "3/8 Ayun tangan", "4/8 Tidur",
        "5/8 Renang", "6/8 Melayang", "7/8 Putar riptide", "8/8 Toleh kepala"
    };
    private static final int LAMA = 60; // 3 detik per gerakan

    static void run(JavaPlugin plugin, Player viewer) {
        Vector front = viewer.getLocation().getDirection().setY(0);
        if (front.lengthSquared() < 0.01) front = new Vector(0, 0, 1);
        front.normalize();
        Vector side = new Vector(-front.getZ(), 0, front.getX());
        Location home = viewer.getLocation().add(front.clone().multiply(4));
        home.setDirection(front.clone().multiply(-1));

        Mannequin model = home.getWorld().spawn(home, Mannequin.class, m -> {
            m.setPersistent(false);
            m.addScoreboardTag("zuyaevent");
            m.setInvulnerable(true);
            m.setGravity(false);
            m.setImmovable(true);
            m.setDescription(null);
            m.setProfile(ResolvableProfile.resolvableProfile(viewer.getPlayerProfile()));
            m.getEquipment().setItemInMainHand(new ItemStack(Material.MACE));
        });

        new BukkitRunnable() {
            int tick;

            @Override
            public void run() {
                int step = tick / LAMA, t = tick % LAMA;
                tick++;
                if (step >= NAMA.length || !model.isValid() || !viewer.isOnline()) {
                    model.remove();
                    cancel();
                    return;
                }
                viewer.sendActionBar(Component.text("Tes " + NAMA[step]));
                if (t == 0) {
                    model.setRiptiding(step == 6);
                    model.setPose(switch (step) {
                        case 1 -> Pose.SNEAKING;
                        case 3 -> Pose.SLEEPING;
                        case 4 -> Pose.SWIMMING;
                        case 5 -> Pose.FALL_FLYING;
                        default -> Pose.STANDING;
                    }, true);
                }
                Location at = home.clone();
                float yaw = home.getYaw(), head = yaw;
                if (step <= 1) { // bolak-balik supaya kaki melangkah
                    boolean go = t < LAMA / 2;
                    at.add(side.clone().multiply(0.1 * (go ? t : LAMA - t)));
                    at.setDirection(side.clone().multiply(go ? 1 : -1));
                    yaw = head = at.getYaw();
                }
                if (step == 2 && t % 10 == 0) model.swingMainHand();
                if (step == 7) head += (float) Math.sin(t * 0.2) * 60;
                model.teleport(at);
                model.setBodyYaw(yaw);
                model.setRotation(head, 0);
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }
}
