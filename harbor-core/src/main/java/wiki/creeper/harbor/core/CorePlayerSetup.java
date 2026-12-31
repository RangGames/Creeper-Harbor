package wiki.creeper.harbor.core;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.nio.file.Path;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.admin.AdminLog;
import wiki.creeper.harbor.core.api.ContentGuides;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.chat.ChatBridge;
import wiki.creeper.harbor.core.chat.ChatHeads;
import wiki.creeper.harbor.core.chat.ChatTagRegistry;
import wiki.creeper.harbor.core.chat.PlaceholderApiHook;
import wiki.creeper.harbor.core.command.HarborCommand;
import wiki.creeper.harbor.core.command.HelpCommand;
import wiki.creeper.harbor.core.currency.GoldCommand;
import wiki.creeper.harbor.core.currency.SeasonBalanceStore;
import wiki.creeper.harbor.core.fleet.Fleet;
import wiki.creeper.harbor.core.fx.FxManager;
import wiki.creeper.harbor.core.fx.FxSettingsCommand;
import wiki.creeper.harbor.core.fx.HarborMinimap;
import wiki.creeper.harbor.core.fx.LobbyAmbience;
import wiki.creeper.harbor.core.group.NetworkRoster;
import wiki.creeper.harbor.core.gui.ChestPanel;
import wiki.creeper.harbor.core.gui.MenuListener;
import wiki.creeper.harbor.core.guide.GuideService;
import wiki.creeper.harbor.core.item.ItemManager;
import wiki.creeper.harbor.core.jump.LobbySuperJump;
import wiki.creeper.harbor.core.pack.LobbyMusic;
import wiki.creeper.harbor.core.pack.PackCommand;
import wiki.creeper.harbor.core.pack.PackManager;
import wiki.creeper.harbor.core.pack.PackRefresh;
import wiki.creeper.harbor.core.pack.ResourcePacks;
import wiki.creeper.harbor.core.pack.SoundCues;
import wiki.creeper.harbor.core.party.PartyCommands;
import wiki.creeper.harbor.core.proxy.AfkWatcher;
import wiki.creeper.harbor.core.proxy.NetworkAnnouncer;
import wiki.creeper.harbor.core.proxy.NetworkEvents;
import wiki.creeper.harbor.core.proxy.NetworkTeleport;
import wiki.creeper.harbor.core.proxy.TransferWindow;
import wiki.creeper.harbor.core.relay.CommandRelay;
import wiki.creeper.harbor.core.task.Tasks;

/** Registers the shared player menus and their supporting network listeners in startup order. */
record CorePlayerSetup(
        HarborCorePlugin plugin,
        CoreApi api,
        Tasks tasks,
        FxManager fxManager,
        AdminLog adminLog,
        Logger log) {

    private record Groups(
            NetworkRoster roster,
            PartyCommands commands,
            Fleet fleets,
            wiki.creeper.harbor.core.chat.ChatModes modes) {}

    PackManager register(
            HarborCommand command,
            MailManager mail,
            CommandRelay commandRelay,
            SeasonBalanceStore balanceStore,
            TransferWindow transferWindow,
            Path harborDir,
            Path contentRoot,
            ItemManager items) {
        var pm = Bukkit.getPluginManager();
        var infra = api.infra();
        var content = api.content();
        var proxy = api.proxy();
        var msg = api.messages();
        var currency = api.currency();
        var flags = api.flags();
        var dialogs = api.dialogs();
        var playerManager = api.players();
        var messageBus = api.bus();
        var database = api.database();
        var r = api.redis();
        HelpCommand help = new HelpCommand(plugin, api.content(), msg, flags);
        pm.registerEvents(help, plugin);
        GoldCommand gold = new GoldCommand(currency, playerManager, msg, adminLog);
        FxSettingsCommand fxSettings =
                new FxSettingsCommand(flags, msg, dialogs, api.content(), fxManager);
        var guides = new GuideService(api, tasks.main(), log);
        Bukkit.getServicesManager()
                .register(
                        ContentGuides.class,
                        guides,
                        plugin,
                        org.bukkit.plugin.ServicePriority.Normal);
        pm.registerEvents(guides, plugin);
        pm.registerEvents(new MenuListener(guides), plugin);
        pm.registerEvents(new ChestPanel(), plugin);
        SoundCues soundCues = new SoundCues(api.content(), flags);
        pm.registerEvents(soundCues, plugin);
        soundCues.subscribe(messageBus, tasks);
        NetworkEvents.subscribe(messageBus, tasks);
        pm.registerEvents(new NetworkAnnouncer(msg), plugin);
        NetworkTeleport teleport =
                new NetworkTeleport(
                        infra.serverId(),
                        playerManager,
                        proxy,
                        r,
                        messageBus,
                        msg,
                        adminLog,
                        tasks,
                        log);
        pm.registerEvents(teleport, plugin);
        teleport.start();
        var parties = installGroups();
        var groupCommands = parties.commands();
        var fleets = parties.fleets();
        var groups = parties.roster();
        pm.registerEvents(plugin, plugin);
        PackManager packManager =
                new PackManager(infra, harborDir, content::snapshot, r, messageBus, tasks, log);
        command.addModuleCommand(new PackCommand(packManager, msg, adminLog).build());
        packManager.onChange(
                pack -> {
                    for (var player : plugin.getServer().getOnlinePlayers()) {
                        if (api.players().frozen(player.getUniqueId())) continue;
                        items.syncModels(player.getInventory());
                        items.syncModels(player.getEnderChest());
                    }
                });
        installWorldSettings(packManager, transferWindow);
        command.addDedicatedCommand(gold.adminCommand());
        command.addDedicatedCommand(mail.postCommand());
        command.addDedicatedCommand(teleport.adminCommand());
        command.addDedicatedCommand(teleport.bringCommand());

        var adminActions =
                new wiki.creeper.harbor.core.admin.AdminActions(api, tasks, log, balanceStore);
        // 6. Commands (fired after all modules are enabled, so module subcommands are included)
        plugin.getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.COMMANDS,
                        event -> {
                            command.register(event.registrar(), adminActions);
                            help.register(event.registrar());
                            guides.register(event.registrar());
                            HarborGuide.register(event.registrar(), plugin, infra.role());
                            gold.register(event.registrar());
                            mail.registerCommands(event.registrar());
                            groupCommands.register(event.registrar(), tasks.main());
                            fleets.register(event.registrar());
                            parties.modes().register(event.registrar());
                            if (infra.role() == ServerRole.LOBBY)
                                new wiki.creeper.harbor.core.relay.LobbyDocks(
                                                commandRelay, database, groups)
                                        .register(event.registrar());
                            if (infra.role() == ServerRole.LOBBY)
                                commandRelay.registerLobby(event.registrar(), contentRoot);
                            fxSettings.register(event.registrar());
                        });

        return packManager;
    }

    private Groups installGroups() {
        var pm = Bukkit.getPluginManager();
        var services = Bukkit.getServicesManager();
        var infra = api.infra();
        var content = api.content();
        var messageBus = api.bus();
        var database = api.database();
        var r = api.redis();
        var ui = api.ui();
        ChatHeads chatHeads = new ChatHeads(content::snapshot, r, tasks, log);
        pm.registerEvents(chatHeads, plugin);
        chatHeads.start();
        org.bukkit.plugin.Plugin papiPlugin = pm.getPlugin("PlaceholderAPI");
        if (papiPlugin != null && papiPlugin.isEnabled()) {
            // Bridge class: only loaded when PlaceholderAPI is there
            wiki.creeper.harbor.core.chat.HeadExpansion.register(chatHeads);
        }
        ChatTagRegistry chatTags = new ChatTagRegistry(log, chatHeads);
        var fleetFlags =
                new wiki.creeper.harbor.core.chat.FleetFlags(database, tasks, messageBus, log);
        pm.registerEvents(fleetFlags, plugin);
        chatTags.register(plugin, "fleet_flag", fleetFlags::flag);
        Bukkit.getServicesManager()
                .register(
                        wiki.creeper.harbor.core.api.ChatTags.class,
                        chatTags,
                        plugin,
                        org.bukkit.plugin.ServicePriority.Normal);
        var groups = new wiki.creeper.harbor.core.group.NetworkRoster(api, tasks);
        pm.registerEvents(groups, plugin);
        pm.registerEvents(new wiki.creeper.harbor.core.group.GroupButtons(api, tasks), plugin);
        var requests = new wiki.creeper.harbor.core.group.GroupQueue(api, tasks, log);
        var networkParties =
                new wiki.creeper.harbor.core.party.NetworkParties(
                        api, tasks, groups, requests, log);
        pm.registerEvents(networkParties, plugin);
        services.register(
                wiki.creeper.harbor.core.api.PartyService.class,
                networkParties,
                plugin,
                org.bukkit.plugin.ServicePriority.Normal);
        services.register(
                wiki.creeper.harbor.core.api.PartyNetwork.class,
                networkParties,
                plugin,
                org.bukkit.plugin.ServicePriority.Normal);
        var chat =
                new ChatBridge(
                        infra,
                        r,
                        messageBus,
                        content::snapshot,
                        ui,
                        new PlaceholderApiHook(log),
                        chatHeads,
                        chatTags,
                        tasks,
                        networkParties);
        pm.registerEvents(chat, plugin);
        var groupCommands = networkParties.commandsWithAudience(chat::party);
        var fleets =
                new wiki.creeper.harbor.core.fleet.Fleet(
                        api, tasks, log, groups, requests, networkParties);
        services.register(
                wiki.creeper.harbor.core.api.FleetService.class,
                fleets,
                plugin,
                org.bukkit.plugin.ServicePriority.Normal);
        pm.registerEvents(fleets, plugin);
        var modes = new wiki.creeper.harbor.core.chat.ChatModes(api, tasks, fleets, chat, groups);
        services.register(
                wiki.creeper.harbor.core.chat.ChatModes.class,
                modes,
                plugin,
                org.bukkit.plugin.ServicePriority.Normal);
        pm.registerEvents(modes, plugin);
        return new Groups(groups, groupCommands, fleets, modes);
    }

    private void installWorldSettings(PackManager packManager, TransferWindow transferWindow) {
        var pm = Bukkit.getPluginManager();
        var infra = api.infra();
        var content = api.content();
        var proxy = api.proxy();
        var msg = api.messages();
        var flags = api.flags();
        var dialogs = api.dialogs();
        var playerManager = api.players();
        var messageBus = api.bus();
        var r = api.redis();
        // Discard only the retired pad list, leaving all other world metadata intact.
        var oldPads = new NamespacedKey(plugin, "jumpzones_v1");
        for (var world : plugin.getServer().getWorlds()) {
            var data = world.getPersistentDataContainer();
            if (data.has(oldPads)) {
                data.remove(oldPads);
                log.info("기존 점프 구역 데이터 정리 완료 · {}", world.getName());
            }
        }
        if (infra.role() == ServerRole.LOBBY) {
            var plaza = plugin.getServer().getWorlds().getFirst();
            pm.registerEvents(
                    new LobbySuperJump(
                            plaza.getUID(),
                            playerManager::frozen,
                            () -> content.snapshot().single(Balance.TYPE)),
                    plugin);
            log.info("로비 슈퍼점프 활성화 · {}", plaza.getName());
            pm.registerEvents(
                    new ResourcePacks(infra, packManager, messageBus, msg, dialogs, r, tasks),
                    plugin);
            LobbyMusic music = new LobbyMusic(content::snapshot);
            pm.registerEvents(music, plugin);
            music.start(tasks);
            // Shader look of the lobby for players with shader effects on (no World there)
            LobbyAmbience ambience = new LobbyAmbience(content::snapshot, tasks, fxManager);
            pm.registerEvents(ambience, plugin);
            ambience.start(tasks);
        }
        pm.registerEvents(new PackRefresh(packManager, msg, tasks, transferWindow, r), plugin);
        if (infra.role() == ServerRole.MAIN) {
            AfkWatcher afk = new AfkWatcher(content::snapshot, proxy, msg, tasks);
            pm.registerEvents(afk, plugin);
            afk.start();
        }

        if (infra.serverId().equals("play")
                && content.snapshot().single(Balance.TYPE).bool("fx_settings.minimap", false)) {
            HarborMinimap.start(plugin, tasks, fxManager, msg, flags);
        }
    }
}
