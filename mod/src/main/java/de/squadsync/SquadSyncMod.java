package de.squadsync;

import de.squadsync.bedwars.SquadTracker;
import de.squadsync.command.SquadCommand;
import de.squadsync.config.SquadSyncConfig;
import de.squadsync.hud.HudManager;
import de.squadsync.hud.SquadLocationHud;
import de.squadsync.hypixel.HypixelEventTriggers;
import de.squadsync.hypixel.HypixelModApiBridge;
import de.squadsync.hypixel.PartySyncController;
import de.squadsync.hypixel.PlayerNameResolver;
import de.squadsync.network.SquadManager;
import de.squadsync.updater.AutoUpdater;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.Mod.EventHandler;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;

@Mod(
        modid = SquadSyncConstants.MOD_ID,
        name = SquadSyncConstants.MOD_NAME,
        version = SquadSyncConstants.MOD_VERSION,
        clientSideOnly = true
)
public class SquadSyncMod {

    @EventHandler
    public void init(FMLInitializationEvent event) {
        final SquadManager manager = SquadManager.getInstance();
        final PlayerNameResolver nameResolver = new PlayerNameResolver();
        final PartySyncController partySyncController = new PartySyncController(manager, nameResolver);
        final HypixelModApiBridge modApiBridge = new HypixelModApiBridge(partySyncController);
        final HypixelEventTriggers eventTriggers = new HypixelEventTriggers(modApiBridge);

        final SquadSyncConfig config = new SquadSyncConfig();
        final HudManager hudManager = new HudManager(config);
        final SquadTracker squadTracker = new SquadTracker(manager);
        final SquadLocationHud locationHud = new SquadLocationHud(manager, squadTracker);
        hudManager.register(locationHud);

        final AutoUpdater autoUpdater = new AutoUpdater();

        partySyncController.attachBridge(modApiBridge);
        manager.setPartySyncController(partySyncController);
        modApiBridge.setTitleListener(new HypixelModApiBridge.TitleListener() {
            @Override
            public void onTitleReceived(String rawTitle) {
                squadTracker.getDeathTracker().onTitleReceived(rawTitle);
            }
        });

        MinecraftForge.EVENT_BUS.register(modApiBridge);
        MinecraftForge.EVENT_BUS.register(eventTriggers);
        MinecraftForge.EVENT_BUS.register(hudManager);
        MinecraftForge.EVENT_BUS.register(squadTracker.getMatchDetector());
        MinecraftForge.EVENT_BUS.register(squadTracker.getDeathTracker());
        MinecraftForge.EVENT_BUS.register(squadTracker);
        MinecraftForge.EVENT_BUS.register(autoUpdater);

        ClientCommandHandler.instance.registerCommand(new SquadCommand(manager, partySyncController, hudManager, autoUpdater));

        // Async background update check (never delays Minecraft startup).
        autoUpdater.checkForUpdatesAsync();

        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                hudManager.saveConfig();
                modApiBridge.shutdown();
                nameResolver.shutdown();
                manager.shutdown();
                autoUpdater.onJvmShutdown();
            }
        }, "squadsync-shutdown"));
    }
}
