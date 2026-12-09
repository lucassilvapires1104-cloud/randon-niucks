package me.randomnicks;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class RandomNicks extends JavaPlugin implements Listener, TabExecutor {

    private final MiniMessage mm = MiniMessage.miniMessage();
    private final Random random = new Random();
    private final Map<UUID, String> nicks = new HashMap<>();
    private final Map<UUID, TextDisplay> tags = new HashMap<>();
    private File dataFile;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "nicks.yml");
        loadData();
        getServer().getPluginManager().registerEvents(this, this);
        var cmd = getCommand("randomnicks");
        if (cmd != null) { cmd.setExecutor(this); cmd.setTabCompleter(this); }
        for (Player p : Bukkit.getOnlinePlayers()) apply(p, false);
        // garante que a tag acima da cabeca continua montada no jogador
        Bukkit.getScheduler().runTaskTimer(this, this::refreshTags, 20L, 20L);
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) cleanup(p);
        saveData();
    }

    // ---------- geracao ----------
    private String generate() {
        List<String> adj = getConfig().getStringList("adjectives");
        List<String> noun = getConfig().getStringList("nouns");
        if (adj.isEmpty()) adj = List.of("Anonimo");
        if (noun.isEmpty()) noun = List.of("Player");
        Set<String> used = new HashSet<>(nicks.values());
        for (int i = 0; i < 200; i++) {
            String n = adj.get(random.nextInt(adj.size())) + noun.get(random.nextInt(noun.size()))
                    + (random.nextInt(90) + 10);
            if (n.length() <= 16 && !used.contains(n)) return n;
        }
        return "Anon" + (random.nextInt(9000) + 1000);
    }

    private void roll(Player p) { nicks.put(p.getUniqueId(), generate()); }

    public String nickOf(Player p) { return nicks.getOrDefault(p.getUniqueId(), p.getName()); }

    // ---------- aplicar ----------
    private void apply(Player p, boolean forceReroll) {
        if (forceReroll || !nicks.containsKey(p.getUniqueId())) roll(p);
        String nick = nickOf(p);
        Component c = Component.text(nick);
        p.displayName(c);
        p.playerListName(c);

        if (getConfig().getBoolean("show-nametag", true)) {
            Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
            String tn = "rn_" + p.getUniqueId().toString().substring(0, 8);
            Team t = sb.getTeam(tn);
            if (t == null) t = sb.registerNewTeam(tn);
            t.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
            if (!t.hasEntry(p.getName())) t.addEntry(p.getName());
            spawnTag(p);
        }
        saveData();
    }

    private void spawnTag(Player p) {
        removeTag(p);
        TextDisplay d = (TextDisplay) p.getWorld().spawnEntity(p.getLocation(), EntityType.TEXT_DISPLAY);
        d.text(Component.text(nickOf(p), NamedTextColor.WHITE));
        d.setBillboard(Display.Billboard.CENTER);
        d.setPersistent(false);
        d.setSeeThrough(false);
        d.setShadowed(true);
        d.setTransformation(new Transformation(new Vector3f(0f, 0.3f, 0f),
                new AxisAngle4f(), new Vector3f(1f, 1f, 1f), new AxisAngle4f()));
        p.addPassenger(d);
        p.hideEntity(this, d); // o proprio jogador nao ve a tag na tela
        tags.put(p.getUniqueId(), d);
    }

    private void removeTag(Player p) {
        TextDisplay d = tags.remove(p.getUniqueId());
        if (d != null && d.isValid()) d.remove();
    }

    private void refreshTags() {
        if (!getConfig().getBoolean("show-nametag", true)) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            TextDisplay d = tags.get(p.getUniqueId());
            if (d == null || !d.isValid() || !p.getPassengers().contains(d)) spawnTag(p);
        }
    }

    private void cleanup(Player p) {
        removeTag(p);
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team t = sb.getTeam("rn_" + p.getUniqueId().toString().substring(0, 8));
        if (t != null) t.unregister();
        p.displayName(null);
        p.playerListName(null);
    }

    // ---------- eventos ----------
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        apply(p, getConfig().getBoolean("reroll-on-join", true));
        e.joinMessage(mm.deserialize(getConfig().getString("join-message", ""),
                Placeholder.unparsed("nick", nickOf(p))));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        e.quitMessage(mm.deserialize(getConfig().getString("quit-message", ""),
                Placeholder.unparsed("nick", nickOf(p))));
        cleanup(p);
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (e.getPlayer().isOnline()) refreshTags();
        }, 2L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Bukkit.getScheduler().runTaskLater(this, this::refreshTags, 2L);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        // a mensagem de morte usa displayName, que ja e o nick aleatorio
        removeTag(e.getEntity());
    }

    @EventHandler
    public void onChat(AsyncChatEvent e) {
        final String real = e.getPlayer().getName();
        final String nick = nickOf(e.getPlayer());
        final boolean admins = getConfig().getBoolean("admins-see-real", true);
        e.renderer((source, name, message, viewer) -> {
            Component line = Component.text("<" + nick + "> ");
            if (admins && viewer instanceof Player v && v.hasPermission("randomnicks.see"))
                line = Component.text("<" + nick + " (" + real + ")> ");
            return line.append(message);
        });
    }

    // ---------- comandos ----------
    @Override
    public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (!s.hasPermission("randomnicks.admin")) { s.sendMessage("§cSem permissao."); return true; }
        if (a.length == 0) { s.sendMessage("§e/rn reroll [jogador|all] | reveal <nick> | who | reload"); return true; }
        switch (a[0].toLowerCase()) {
            case "reroll" -> {
                if (a.length == 1 || a[1].equalsIgnoreCase("all")) {
                    Bukkit.getOnlinePlayers().forEach(p -> apply(p, true));
                    s.sendMessage("§aNicks de todos sorteados de novo.");
                } else {
                    Player p = Bukkit.getPlayerExact(a[1]);
                    if (p == null) { s.sendMessage("§cJogador offline."); return true; }
                    apply(p, true);
                    s.sendMessage("§aNovo nick: " + nickOf(p));
                }
            }
            case "reveal" -> {
                if (a.length < 2) { s.sendMessage("§cUse /rn reveal <nick>"); return true; }
                for (Map.Entry<UUID, String> en : nicks.entrySet()) {
                    if (en.getValue().equalsIgnoreCase(a[1])) {
                        s.sendMessage("§e" + a[1] + " §7= §f" + Bukkit.getOfflinePlayer(en.getKey()).getName());
                        return true;
                    }
                }
                s.sendMessage("§cNick nao encontrado.");
            }
            case "who" -> Bukkit.getOnlinePlayers().forEach(p ->
                    s.sendMessage("§7" + p.getName() + " §f-> §e" + nickOf(p)));
            case "reload" -> { reloadConfig(); s.sendMessage("§aConfig recarregada."); }
            default -> s.sendMessage("§cSubcomando invalido.");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        if (!s.hasPermission("randomnicks.admin")) return List.of();
        if (a.length == 1) return List.of("reroll", "reveal", "who", "reload");
        if (a.length == 2 && a[0].equalsIgnoreCase("reroll")) {
            List<String> r = new ArrayList<>(List.of("all"));
            Bukkit.getOnlinePlayers().forEach(p -> r.add(p.getName()));
            return r;
        }
        return List.of();
    }

    // ---------- dados ----------
    private void loadData() {
        if (!dataFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        for (String k : y.getKeys(false)) {
            try { nicks.put(UUID.fromString(k), y.getString(k)); } catch (IllegalArgumentException ignored) {}
        }
    }

    private void saveData() {
        YamlConfiguration y = new YamlConfiguration();
        nicks.forEach((u, n) -> y.set(u.toString(), n));
        try { getDataFolder().mkdirs(); y.save(dataFile); } catch (IOException ex) { getLogger().warning("Erro ao salvar nicks: " + ex.getMessage()); }
    }
}
