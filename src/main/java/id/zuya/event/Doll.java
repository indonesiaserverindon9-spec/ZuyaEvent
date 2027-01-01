package id.zuya.event;

import org.bukkit.*;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.util.EulerAngle;

// Boneka pemain yang kepala, badan, tangan dan kakinya bisa digerakkan.
// Pose = derajat {kepala, badan, tangan kanan, tangan kiri, kaki kanan, kaki kiri}, masing-masing x,y,z
final class Doll {
    static final double[] STAND = {0,0,0, 0,0,0, -10,0,10, -10,0,-10, 1,0,1, -1,0,-1};
    static final double[] SCARED = {22,0,0, 6,0,0, -35,0,28, -35,0,-28, 8,0,3, -12,0,-3};
    static final double[] LIFTED = {-30,0,0, -8,0,0, -20,0,128, -20,0,-128, 12,0,12, -6,0,-12};
    static final double[] HIT_A = {34,15,22, 16,22,8, -70,30,95, -40,0,-140, 42,0,10, -24,0,-14};
    static final double[] HIT_B = {30,-15,-22, 16,-22,-8, -40,0,140, -70,-30,-95, -24,0,14, 42,0,-10};
    static final double[] GUARD = {6,0,0, 0,0,0, -55,20,12, -35,-12,-22, -22,0,4, 22,0,-4};
    static final double[] WINDUP = {0,-20,0, -4,35,0, -165,35,25, -75,-25,-15, -30,0,4, 30,0,-4};
    static final double[] STRIKE = {12,18,0, 14,-35,0, -35,-50,5, 25,0,-45, -48,0,4, 28,0,-4};
    static final double[] BACKHAND = {12,-18,0, 10,35,0, -95,60,60, 15,0,-40, 28,0,4, -48,0,-4};
    static final double[] PUNCH_R = {8,10,0, 8,-28,0, -92,-8,0, -45,0,-22, -35,0,4, 25,0,-4};
    static final double[] PUNCH_L = {8,-10,0, 8,28,0, -45,0,22, -92,8,0, 25,0,4, -35,0,-4};
    static final double[] LEAP = {-20,0,0, -12,0,0, -178,0,12, -178,0,-12, -45,0,6, -12,0,-6};
    static final double[] SLAM = {24,0,0, 32,0,0, -38,-10,0, -38,10,0, -72,0,8, 42,0,-8};
    static final double[] COLD = {26,0,0, 7,0,0, -12,0,8, -4,0,-6, 2,0,3, -2,0,-3};
    static final double[] STEP_R = {22,0,0, 8,0,0, -14,0,8, 12,0,-6, -24,0,2, 22,0,-2};
    static final double[] STEP_L = {22,0,0, 8,0,0, -8,0,8, -14,0,-6, 22,0,2, -24,0,-2};

    // Pose pemenang: ketua, pendamping kanan (berlutut), pendamping kiri (senjata di bahu)
    static final double[] RAISE = {-16,0,0, -6,0,0, -168,0,14, -6,0,-26, 0,0,8, 0,0,-8};
    static final double[] KNEEL = {20,0,0, 14,0,0, -55,-12,0, -30,20,0, -88,0,4, 24,0,-4};
    static final double[] SHOULDER = {-8,12,0, -3,0,0, -130,-35,0, -12,0,-12, -6,0,9, 8,0,-9};

    // Pose khusus animasi sword
    static final double[] GROUND = {28,0,0, 34,0,0, -58,0,6, 45,0,-35, -88,0,6, 26,0,-6};
    static final double[] STAB_BACK = {6,0,0, 0,30,0, -55,45,10, -80,-10,0, -28,0,4, 26,0,-4};
    static final double[] STAB = {10,0,0, 16,-20,0, -92,-6,0, 25,0,-40, -45,0,4, 28,0,-4};
    static final double[] CALL = {-24,0,0, -8,0,0, -165,0,35, -165,0,-35, 0,0,9, 0,0,-9};

    // Pose animasi mace
    static final double[] HOLD_UP = {-20,0,0, -6,0,0, -172,0,8, -10,0,-12, -10,0,4, 12,0,-4};
    static final double[] POCKET = {20,-15,0, 8,-15,0, 15,0,18, -20,0,-8, -4,0,3, 4,0,-3};
    static final double[] KICK = {10,0,0, -14,0,0, -30,0,60, -30,0,-60, -85,0,2, 20,0,-4};
    static final double[] LIMP = {30,10,8, -10,0,0, 10,0,55, 10,0,-55, -20,0,8, 10,0,-10};

    final ArmorStand stand;
    private final double[] now = STAND.clone();

    Doll(Location at, Player member, ItemStack weapon, Color cloth) {
        stand = at.getWorld().spawn(at, ArmorStand.class, e -> {
            e.setPersistent(false);
            e.addScoreboardTag("zuyaevent");
            e.setInvulnerable(true);
            e.setGravity(false);
            e.setArms(true);
            e.setBasePlate(false);
            EntityEquipment gear = e.getEquipment();
            gear.setArmorContents(member.getInventory().getArmorContents());
            // Bagian tubuh tanpa armor diberi baju kulit supaya gerakannya terlihat
            if (gear.getChestplate() == null || gear.getChestplate().getType().isAir()) gear.setChestplate(dyed(Material.LEATHER_CHESTPLATE, cloth));
            if (gear.getLeggings() == null || gear.getLeggings().getType().isAir()) gear.setLeggings(dyed(Material.LEATHER_LEGGINGS, cloth));
            if (gear.getBoots() == null || gear.getBoots().getType().isAir()) gear.setBoots(dyed(Material.LEATHER_BOOTS, cloth));
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            head.editMeta(SkullMeta.class, meta -> meta.setOwningPlayer(member));
            gear.setHelmet(head);
            if (weapon != null) gear.setItemInMainHand(weapon);
        });
    }

    // Bergerak mendekati pose tujuan; speed 0..1, makin besar makin cepat
    void pose(double[] target, double speed) {
        for (int i = 0; i < now.length; i++) now[i] += (target[i] - now[i]) * speed;
        stand.setHeadPose(angle(0));
        stand.setBodyPose(angle(3));
        stand.setRightArmPose(angle(6));
        stand.setLeftArmPose(angle(9));
        stand.setRightLegPose(angle(12));
        stand.setLeftLegPose(angle(15));
    }

    private EulerAngle angle(int i) {
        return new EulerAngle(Math.toRadians(now[i]), Math.toRadians(now[i + 1]), Math.toRadians(now[i + 2]));
    }

    private static ItemStack dyed(Material m, Color color) {
        ItemStack item = new ItemStack(m);
        item.editMeta(LeatherArmorMeta.class, meta -> meta.setColor(color));
        return item;
    }
}
