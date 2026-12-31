package id.zuya.event;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// Kamera halus: pemain Java menonton lewat display yang bergerak, Bedrock diteleport biasa
final class Lens {
    private final Map<UUID, ItemDisplay> rigs = new HashMap<>();

    // feet = posisi teleport spectator (lihat KillAnim.camera)
    void look(Player p, Location feet) {
        if (p.getUniqueId().getMostSignificantBits() == 0) {
            p.teleport(feet);
            return;
        }
        Location eye = feet.clone().add(0, 1.62, 0);
        ItemDisplay rig = rigs.get(p.getUniqueId());
        if (rig == null || !rig.isValid() || !rig.getWorld().equals(eye.getWorld())) {
            if (rig != null) rig.remove();
            p.teleport(feet);
            rigs.put(p.getUniqueId(), eye.getWorld().spawn(eye, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setTeleportDuration(3);
            }));
        } else {
            rig.teleport(eye);
            if (!rig.equals(p.getSpectatorTarget())) p.setSpectatorTarget(rig);
        }
    }

    void release(UUID id, Player p) {
        ItemDisplay rig = rigs.remove(id);
        if (rig == null) return;
        if (p != null && p.getGameMode() == GameMode.SPECTATOR) p.setSpectatorTarget(null);
        rig.remove();
    }

    static double ease(double x) {
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x);
    }
}
