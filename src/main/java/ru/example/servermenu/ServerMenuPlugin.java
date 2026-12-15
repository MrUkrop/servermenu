package ru.example.servermenu;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ServerMenuPlugin extends JavaPlugin implements Listener, TabExecutor {

    private final Map<UUID, Map<String, Long>> cooldowns = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadCooldowns();
        Bukkit.getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("menu")).setExecutor(this);
        Objects.requireNonNull(getCommand("menureload")).setExecutor(this);
        getLogger().info("ServerMenu включён.");
    }

    @Override
    public void onDisable() {
        saveCooldowns();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("menureload")) {
            reloadConfig();
            sender.sendMessage(color("&aКонфиг перезагружен."));
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Только для игроков.");
            return true;
        }
        openMain(p);
        return true;
    }

    private void openMain(Player p) {
        openSimple(p, "main");
    }

    private void openPrivileges(Player p) {
        openSimple(p, "privileges");
    }

    private void openKits(Player p) {
        String title = color(getConfig().getString("kits.title", "&8Киты"));
        int rows = Math.max(1, Math.min(6, getConfig().getInt("kits.rows", 3)));
        Inventory inv = Bukkit.createInventory(null, rows * 9, title);

        ConfigurationSection sec = getConfig().getConfigurationSection("kits.items");
        if (sec == null) {
            p.openInventory(inv);
            return;
        }

        long now = System.currentTimeMillis();

        for (String key : sec.getKeys(false)) {
            ConfigurationSection it = sec.getConfigurationSection(key);
            if (it == null) continue;

            int slot = it.getInt("slot");
            Material mat = Material.matchMaterial(it.getString("material", "STONE"));
            if (mat == null) mat = Material.STONE;

            String perm = it.getString("permission", "");
            boolean hasPerm = perm.isEmpty() || p.hasPermission(perm);

            long expire = getCooldown(p, key);
            boolean onCooldown = expire > now;

            ItemStack stack;
            String name = color(it.getString("name", "&f"));
            List<String> lore = new ArrayList<>();
            for (String l : it.getStringList("lore")) lore.add(color(l));

            if (!hasPerm) {
                stack = new ItemStack(Material.GRAY_DYE);
                name = name + color(" &c(нет доступа)");
            } else if (onCooldown) {
                stack = new ItemStack(Material.GRAY_DYE);
                long left = (expire - now) / 1000L;
                lore.add(color("&cНа кулдауне: &e" + formatTime(left)));
            } else {
                stack = new ItemStack(mat);
            }

            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                meta.setDisplayName(name);
                meta.setLore(lore);
                stack.setItemMeta(meta);
            }

            if (slot >= 0 && slot < rows * 9) inv.setItem(slot, stack);
        }

        p.openInventory(inv);
    }

    private void openExchange(Player p) {
        String title = color(getConfig().getString("exchange.title", "&8Обменник ресурсов"));
        int rows = Math.max(1, Math.min(6, getConfig().getInt("exchange.rows", 3)));
        Inventory inv = Bukkit.createInventory(null, rows * 9, title);

        int inputSlot = getConfig().getInt("exchange.input-slot", 10);
        int infoSlot = getConfig().getInt("exchange.info-slot", 13);
        int confirmSlot = getConfig().getInt("exchange.confirm-slot", 16);

        inv.setItem(inputSlot, makeItem(Material.HOPPER, color("&eПоложите предмет сюда"),
                List.of(color("&7Плагин рассчитает цену автоматически"))));

        List<String> infoLore = new ArrayList<>();
        ConfigurationSection rates = getConfig().getConfigurationSection("exchange.rates");
        if (rates != null) {
            String cur = getConfig().getString("exchange.currency-name", "монет");
            for (String key : rates.getKeys(false)) {
                infoLore.add(color("&7" + prettyMat(key) + ": &a" + rates.getInt(key) + " " + cur));
            }
        }
        inv.setItem(infoSlot, makeItem(Material.PAPER, color("&bКурс обмена"), infoLore));

        inv.setItem(confirmSlot, makeItem(Material.EMERALD_BLOCK, color("&aОбменять"),
                List.of(color("&7Нажмите, чтобы обменять предметы из слота выше"))));

        p.openInventory(inv);
    }

    private void openSimple(Player p, String path) {
        String title = color(getConfig().getString(path + ".title", "&8Меню"));
        int rows = Math.max(1, Math.min(6, getConfig().getInt(path + ".rows", 3)));
        Inventory inv = Bukkit.createInventory(null, rows * 9, title);

        ConfigurationSection sec = getConfig().getConfigurationSection(path + ".items");
        if (sec == null) {
            p.openInventory(inv);
            return;
        }

        for (String key : sec.getKeys(false)) {
            ConfigurationSection it = sec.getConfigurationSection(key);
            if (it == null) continue;

            int slot = it.getInt("slot");
            Material mat = Material.matchMaterial(it.getString("material", "STONE"));
            if (mat == null) mat = Material.STONE;

            List<String> lore = new ArrayList<>();
            for (String l : it.getStringList("lore")) lore.add(color(l));

            ItemStack stack = makeItem(mat, color(it.getString("name", "&f")), lore);
            if (slot >= 0 && slot < rows * 9) inv.setItem(slot, stack);
        }

        p.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        String title = e.getView().getTitle();

        String mainTitle = color(getConfig().getString("main.title", "&8Меню сервера"));
        String privTitle = color(getConfig().getString("privileges.title", "&8Привилегии"));
        String kitsTitle = color(getConfig().getString("kits.title", "&8Киты"));
        String exchTitle = color(getConfig().getString("exchange.title", "&8Обменник ресурсов"));

        if (title.equals(mainTitle)) {
            e.setCancelled(true);
            handleMainClick(p, e.getRawSlot());
        } else if (title.equals(privTitle)) {
            e.setCancelled(true);
            handlePrivilegesClick(p, e.getRawSlot());
        } else if (title.equals(kitsTitle)) {
            e.setCancelled(true);
            handleKitsClick(p, e.getRawSlot());
        } else if (title.equals(exchTitle)) {
            handleExchangeClick(p, e);
        }
    }

    private void handleMainClick(Player p, int slot) {
        ConfigurationSection sec = getConfig().getConfigurationSection("main.items");
        if (sec == null) return;

        for (String key : sec.getKeys(false)) {
            ConfigurationSection it = sec.getConfigurationSection(key);
            if (it == null) continue;
            if (it.getInt("slot") != slot) continue;

            if (it.contains("open")) {
                String target = it.getString("open", "");
                p.closeInventory();
                switch (target) {
                    case "privileges" -> openPrivileges(p);
                    case "kits" -> openKits(p);
                    case "exchange" -> openExchange(p);
                }
            } else if ("CLOSE".equalsIgnoreCase(it.getString("action", ""))) {
                p.closeInventory();
            }
            return;
        }
    }

    private void handlePrivilegesClick(Player p, int slot) {
        ConfigurationSection sec = getConfig().getConfigurationSection("privileges.items");
        if (sec == null) return;

        for (String key : sec.getKeys(false)) {
            ConfigurationSection it = sec.getConfigurationSection(key);
            if (it == null) continue;
            if (it.getInt("slot") != slot) continue;

            String cmd = it.getString("command", "");
            if (!cmd.isEmpty()) {
                p.closeInventory();
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("%player%", p.getName()));
                p.sendMessage(color("&aПривилегия выдана."));
            }
            return;
        }
    }

    private void handleKitsClick(Player p, int slot) {
        ConfigurationSection sec = getConfig().getConfigurationSection("kits.items");
        if (sec == null) return;

        for (String key : sec.getKeys(false)) {
            ConfigurationSection it = sec.getConfigurationSection(key);
            if (it == null) continue;
            if (it.getInt("slot") != slot) continue;

            String perm = it.getString("permission", "");
            if (perm != null && !perm.isEmpty() && !p.hasPermission(perm)) {
                p.sendMessage(color("&cУ вас нет доступа к этому киту."));
                return;
            }

            long now = System.currentTimeMillis();
            long expire = getCooldown(p, key);
            if (expire > now) {
                long left = (expire - now) / 1000L;
                p.sendMessage(color("&cКит на кулдауне. Осталось: &e" + formatTime(left)));
                return;
            }

            long cdMs = getConfig().getLong("kits.cooldown-seconds", 86400) * 1000L;
            setCooldown(p, key, now + cdMs);

            for (String cmd : it.getStringList("commands")) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("%player%", p.getName()));
            }
            p.sendMessage(color("&aКит выдан. Кулдаун: 1 день."));
            p.closeInventory();
            return;
        }
    }

    private void handleExchangeClick(Player p, InventoryClickEvent e) {
        int inputSlot = getConfig().getInt("exchange.input-slot", 10);
        int confirmSlot = getConfig().getInt("exchange.confirm-slot", 16);
        int raw = e.getRawSlot();

        if (raw == inputSlot) {
            return;
        }

        e.setCancelled(true);

        if (raw == confirmSlot) {
            Inventory inv = e.getInventory();
            ItemStack input = inv.getItem(inputSlot);
            if (input == null || input.getType().isAir() || input.getAmount() == 0) {
                p.sendMessage(color("&cПоложите предмет в слот обмена."));
                return;
            }

            Material mat = input.getType();
            ConfigurationSection rates = getConfig().getConfigurationSection("exchange.rates");
            if (rates == null || !rates.contains(mat.name())) {
                p.sendMessage(color("&cЭтот предмет нельзя обменять."));
                return;
            }

            int rate = rates.getInt(mat.name());
            int amount = input.getAmount();
            long total = (long) rate * amount;

            inv.setItem(inputSlot, null);

            String cmd = getConfig().getString("exchange.reward-command", "eco give %player% %amount%");
            cmd = cmd.replace("%player%", p.getName()).replace("%amount%", String.valueOf(total));
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);

            p.sendMessage(color("&aОбменено " + amount + " x " + prettyMat(mat.name()) + " на " + total + " " + getConfig().getString("exchange.currency-name", "монет") + "."));
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        String title = e.getView().getTitle();
        String exchTitle = color(getConfig().getString("exchange.title", "&8Обменник ресурсов"));
        if (!title.equals(exchTitle)) return;

        int inputSlot = getConfig().getInt("exchange.input-slot", 10);
        ItemStack input = e.getInventory().getItem(inputSlot);
        if (input != null && !input.getType().isAir() && input.getAmount() > 0) {
            p.getInventory().addItem(input);
        }
    }

    private long getCooldown(Player p, String kit) {
        Map<String, Long> m = cooldowns.get(p.getUniqueId());
        return m == null ? 0 : m.getOrDefault(kit, 0L);
    }

    private void setCooldown(Player p, String kit, long expireAt) {
        cooldowns.computeIfAbsent(p.getUniqueId(), k -> new ConcurrentHashMap<>()).put(kit, expireAt);
    }

    private void loadCooldowns() {
        cooldowns.clear();
        var section = getConfig().getConfigurationSection("data.cooldowns");
        if (section == null) return;
        for (String uuidStr : section.getKeys(false)) {
            UUID uuid = UUID.fromString(uuidStr);
            ConfigurationSection kitsSec = section.getConfigurationSection(uuidStr);
            if (kitsSec == null) continue;
            Map<String, Long> m = new ConcurrentHashMap<>();
            for (String kit : kitsSec.getKeys(false)) {
                m.put(kit, kitsSec.getLong(kit));
            }
            cooldowns.put(uuid, m);
        }
    }

    private void saveCooldowns() {
        getConfig().set("data.cooldowns", null);
        for (Map.Entry<UUID, Map<String, Long>> ue : cooldowns.entrySet()) {
            for (Map.Entry<String, Long> ke : ue.getValue().entrySet()) {
                if (ke.getValue() > System.currentTimeMillis()) {
                    getConfig().set("data.cooldowns." + ue.getKey() + "." + ke.getKey(), ke.getValue());
                }
            }
        }
        saveConfig();
    }

    private ItemStack makeItem(Material mat, String name, List<String> lore) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(lore);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private String color(String s) {
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    private String prettyMat(String name) {
        String[] parts = name.toLowerCase().split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1)).append(" ");
        }
        return sb.toString().trim();
    }

    private String formatTime(long seconds) {
        long d = seconds / 86400;
        long h = (seconds % 86400) / 3600;
        long m = (seconds % 3600) / 60;
        long s = seconds % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append("д ");
        if (h > 0) sb.append(h).append("ч ");
        if (m > 0) sb.append(m).append("м ");
        if (s > 0 && d == 0) sb.append(s).append("с");
        return sb.toString().trim();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }
}
