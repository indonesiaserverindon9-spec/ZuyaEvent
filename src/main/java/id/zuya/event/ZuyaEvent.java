package id.zuya.event;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.*;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class ZuyaEvent extends JavaPlugin implements Listener {
    private final Set<UUID> joined = new HashSet<>();
    private final Set<UUID> alive = new HashSet<>();
    private boolean running;
    private int elapsed;
    private World world;
    private Location oldCenter;
    private double oldSize;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    @Override
    public void onDisable() {
        stop();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (sender instanceof Player p) menu(p);
        return true;
    }

    private void menu(Player p) {
        show(p, DialogBase.builder(mm("<gradient:#00e5ff:#b388ff><bold>ZUYA EVENT")).build(),
            DialogType.multiAction(List.of(
                button(running ? "<red>■ Stop Speed UHC" : "<green>▶ Mulai Speed UHC", (v, a) -> {
                    if (running) stop(); else start(p);
                }),
                button("<yellow>⚙ Pengaturan UHC", (v, a) -> settings(p)),
                button("<dark_red>☠ The Purge (segera)", (v, a) -> p.sendMessage(mm("<gray>The Purge belum dibuat.")))
            )).columns(1).exitAction(ActionButton.builder(mm("Tutup")).build()).build());
    }

    private void settings(Player p) {
        String[][] fields = {
            {"uhc-title", "Judul scoreboard"}, {"pvp-minutes", "PvP on (menit)"},
            {"apple-chance", "Peluang apel (0-100)"}, {"tool-enchant", "Enchant tools (nama:level)"},
            {"sword-enchant", "Enchant sword (nama:level)"}, {"radius", "Radius arena"}};
        List<DialogInput> inputs = new ArrayList<>();
        for (String[] f : fields) {
            inputs.add(DialogInput.text(f[0].replace('-', '_'), mm(f[1]))
                .initial(getConfig().getString(f[0], "")).maxLength(100).build());
        }
        show(p, DialogBase.builder(mm("<yellow><bold>Pengaturan Speed UHC")).inputs(inputs).build(),
            DialogType.confirmation(
                button("<green>Simpan", (v, a) -> {
                    for (String[] f : fields) {
                        String value = v.getText(f[0].replace('-', '_'));
                        if (value != null) getConfig().set(f[0], value.trim());
                    }
                    saveConfig();
                    menu(p);
                }),
                button("<gray>Batal", (v, a) -> menu(p))));
    }

    private void start(Player admin) {
        if (running) return;
        running = true;
        elapsed = 0;
        world = admin.getWorld();
        WorldBorder border = world.getWorldBorder();
        oldCenter = border.getCenter();
        oldSize = border.getSize();
        Location center = admin.getLocation();
        int radius = (int) Math.max(50, number("radius", 500));
        border.setCenter(center);
        border.setSize(radius * 2.0);

        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getGameMode() == GameMode.SPECTATOR) continue;
            joined.add(p.getUniqueId());
            alive.add(p.getUniqueId());
            p.setGameMode(GameMode.SURVIVAL);
            p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
            p.setFoodLevel(20);
            int x = center.getBlockX() + r.nextInt(-radius + 10, radius - 10);
            int z = center.getBlockZ() + r.nextInt(-radius + 10, radius - 10);
            p.teleportAsync(new Location(world, x + 0.5, world.getHighestBlockYAt(x, z) + 1, z + 0.5));
        }
        Bukkit.broadcast(mm("<gold><bold>Speed UHC dimulai! <gray>Cari resource dulu."));
    }

    private void stop() {
        if (!running) return;
        running = false;
        world.getWorldBorder().setCenter(oldCenter);
        world.getWorldBorder().setSize(oldSize);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            if (joined.contains(p.getUniqueId())) p.setGameMode(GameMode.SURVIVAL);
        }
        joined.clear();
        alive.clear();
    }

    private void tick() {
        if (!running) return;
        elapsed++;
        long left = pvpSeconds() - elapsed;
        if (left == 0) Bukkit.broadcast(mm("<red><bold>PVP ON!"));
        String pvp = left > 0 ? "<yellow>PvP: <white>" + time(left) : "<red><bold>PvP ON";

        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj = board.registerNewObjective("uhc", Criteria.DUMMY,
            mm(getConfig().getString("uhc-title", "SPEED UHC")));
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        obj.numberFormat(NumberFormat.blank());
        line(obj, "a", 3, "<gray>Waktu: <white>" + time(elapsed));
        line(obj, "b", 2, pvp);
        line(obj, "c", 1, "<green>Hidup: <white>" + alive.size());
        for (Player p : Bukkit.getOnlinePlayers()) p.setScoreboard(board);
    }

    private void line(Objective obj, String id, int order, String text) {
        Score score = obj.getScore(id);
        score.setScore(order);
        score.customName(mm(text));
    }

    private void eliminate(Player p) {
        if (!alive.remove(p.getUniqueId()) || joined.size() < 2 || alive.size() > 1) return;
        String winner = alive.isEmpty() ? "-" : Bukkit.getOfflinePlayer(alive.iterator().next()).getName();
        Bukkit.broadcast(mm("<gold><bold>Pemenang Speed UHC: <white>" + winner));
        getServer().getScheduler().runTaskLater(this, this::stop, 100L);
    }

    private boolean inEvent(Player p) {
        return running && alive.contains(p.getUniqueId());
    }

    @EventHandler
    public void onDamage(EntityDamageByEntityEvent e) {
        if (running && elapsed < pvpSeconds() && e.getEntity() instanceof Player victim
                && e.getDamageSource().getCausingEntity() instanceof Player attacker
                && !attacker.equals(victim)) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onRegen(EntityRegainHealthEvent e) {
        if (e.getEntity() instanceof Player p && inEvent(p)
                && e.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent e) {
        if (!inEvent(e.getPlayer())) return;
        for (Item item : e.getItems()) {
            ItemStack s = item.getItemStack();
            Material result = switch (s.getType()) {
                case RAW_IRON, IRON_ORE, DEEPSLATE_IRON_ORE -> Material.IRON_INGOT;
                case RAW_GOLD, GOLD_ORE, DEEPSLATE_GOLD_ORE -> Material.GOLD_INGOT;
                case RAW_COPPER, COPPER_ORE, DEEPSLATE_COPPER_ORE -> Material.COPPER_INGOT;
                case ANCIENT_DEBRIS -> Material.NETHERITE_SCRAP;
                default -> null;
            };
            if (result != null) item.setItemStack(new ItemStack(result, s.getAmount()));
        }
        if (Tag.LEAVES.isTagged(e.getBlockState().getType())) {
            e.getItems().removeIf(i -> i.getItemStack().getType() == Material.APPLE);
            rollApple(e.getBlock().getLocation());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent e) {
        if (!running || !e.getBlock().getWorld().equals(world)) return;
        e.setCancelled(true);
        Location l = e.getBlock().getLocation();
        Collection<ItemStack> drops = e.getBlock().getDrops();
        e.getBlock().setType(Material.AIR);
        for (ItemStack s : drops) {
            if (s.getType() != Material.APPLE) world.dropItemNaturally(l, s);
        }
        rollApple(l);
    }

    private void rollApple(Location l) {
        if (ThreadLocalRandom.current().nextDouble(100) < number("apple-chance", 8)) {
            l.getWorld().dropItemNaturally(l, new ItemStack(Material.APPLE));
        }
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        ItemStack result = e.getInventory().getResult();
        if (result == null || !(e.getView().getPlayer() instanceof Player p) || !inEvent(p)) return;
        String type = result.getType().name();
        String key;
        if (type.endsWith("_SWORD")) key = "sword-enchant";
        else if (type.matches(".*_(PICKAXE|AXE|SHOVEL|HOE)")) key = "tool-enchant";
        else return;

        String[] parts = getConfig().getString(key, "").toLowerCase(Locale.ROOT).split(":");
        NamespacedKey id = NamespacedKey.fromString(parts[0]);
        if (parts[0].isBlank() || id == null) return;
        Enchantment ench = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(id);
        if (ench == null || !ench.canEnchantItem(result)) return;
        int level = parts.length > 1 && parts[1].matches("\\d{1,2}") ? Integer.parseInt(parts[1]) : 1;
        ItemStack copy = result.clone();
        copy.addUnsafeEnchantment(ench, Math.max(1, level));
        e.getInventory().setResult(copy);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        if (running) eliminate(e.getEntity());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (running) eliminate(e.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (running && joined.contains(p.getUniqueId()) && !alive.contains(p.getUniqueId())) {
            p.setGameMode(GameMode.SPECTATOR);
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (running && joined.contains(p.getUniqueId())) {
            getServer().getScheduler().runTask(this, () -> p.setGameMode(GameMode.SPECTATOR));
        }
    }

    @EventHandler
    public void onCommandUse(PlayerCommandPreprocessEvent e) {
        String cmd = e.getMessage().split(" ")[0].toLowerCase(Locale.ROOT);
        if (inEvent(e.getPlayer()) && cmd.matches("/(zuyahomes:)?(home|homes|zhome|sethome|back)")) {
            e.setCancelled(true);
            e.getPlayer().sendMessage(mm("<red>Tidak bisa dipakai saat event."));
        }
    }

    private long pvpSeconds() {
        return (long) (number("pvp-minutes", 10) * 60);
    }

    private double number(String path, double fallback) {
        try { return Double.parseDouble(getConfig().getString(path, "")); }
        catch (NumberFormatException ex) { return fallback; }
    }

    private static String time(long s) {
        return String.format("%02d:%02d", s / 60, s % 60);
    }

    private static Component mm(String s) { return MiniMessage.miniMessage().deserialize(s); }

    private static ActionButton button(String label, DialogActionCallback cb) {
        ClickCallback.Options opts = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build();
        return ActionButton.builder(mm(label)).width(200).action(DialogAction.customClick(cb, opts)).build();
    }

    private static void show(Player p, DialogBase base, DialogType type) {
        p.showDialog(Dialog.create(f -> f.empty().base(base).type(type)));
    }
}
