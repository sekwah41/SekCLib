package com.sekwah.sekclib.capabilitysync.capabilitysync.broadcaster;

import com.sekwah.sekclib.SekCLib;
import com.sekwah.sekclib.capabilitysync.CapabilityEntry;
import com.sekwah.sekclib.capabilitysync.capability.SyncDataCapabilityHandler;
import com.sekwah.sekclib.capabilitysync.capabilitysync.tracker.CapabilityTracker;
import com.sekwah.sekclib.capabilitysync.capabilitysync.tracker.SyncTracker;
import com.sekwah.sekclib.capabilitysync.capabilitysync.tracker.SyncTrackerClone;
import com.sekwah.sekclib.capabilitysync.capabilitysync.tracker.SyncTrackerData;
import com.sekwah.sekclib.network.SekCPacketHandler;
import com.sekwah.sekclib.network.s2c.ClientCapabilitySyncPacket;
import com.sekwah.sekclib.registries.SekCLibRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.capabilities.Capability;

import java.util.ArrayList;
import java.util.List;

/**
 * Handle sending the capabilities to users.
 */
public class CapabilityBroadcaster {

    /**
     * Also tick the sync trackers to make sure the data is up to date and flag what should be sent.
     *
     * @param player
     */
    public static void checkCapData(LivingEntity player) {
        player.getCapability(SyncDataCapabilityHandler.SYNC_DATA).ifPresent(syncData -> {
            List<CapabilityTracker> capTrackers = syncData.getCapabilityTrackers();
            for (CapabilityTracker capTracker : capTrackers) {
                Capability<?> cap = capTracker.getCapability();
                player.getCapability(cap).ifPresent(data -> {
                    for (SyncTracker syncTracker : capTracker.getSyncTrackers()) {
                        try {
                            syncTracker.tick(data);
                        } catch (Throwable e) {
                            SekCLib.LOGGER.error("There was a problem updating a sync tracker", e);
                        }
                    }
                });
            }
        });

        broadcastCapChanges(player, false);
    }

    private static List<CapabilityInfo> collectEntries(LivingEntity entity, boolean returnAll) {
        List<CapabilityInfo> capInfoList = new ArrayList<>();
        entity.getCapability(SyncDataCapabilityHandler.SYNC_DATA).ifPresent(syncData -> {
            List<CapabilityTracker> capTrackers = syncData.getCapabilityTrackers();
            for (CapabilityTracker capTracker : capTrackers) {
                CapabilityEntry capEntry = capTracker.getCapabilityEntry();
                CapabilityInfo capInfo = new CapabilityInfo(SekCLibRegistries.CAPABILITY_REGISTRY.getID(capEntry), capEntry);
                Object data = returnAll ? entity.getCapability(capTracker.getCapability()).resolve().orElse(null) : null;
                if (returnAll && data == null) continue;

                for (SyncTracker syncTracker : capTracker.getSyncTrackers()) {
                    var entry = syncTracker.getSyncEntry();
                    var entries = entry.isSyncGlobally() ? capInfo.changedEntries : capInfo.changedPrivateEntries;
                    if (returnAll) {
                        try {
                            Object value = entry.getGetter().invoke(data);
                            if (entry.getSerializer() instanceof SyncTrackerClone cloner) {
                                value = cloner.clone(value);
                            }
                            entries.add(new SyncTrackerData(entry, value));
                        } catch (Throwable e) {
                            SekCLib.LOGGER.error("There was a problem reading a capability value for a full sync", e);
                        }
                    } else if (syncTracker.isMarkedForSend()) {
                        entries.add(syncTracker);
                    }
                }
                if(!capInfo.changedEntries.isEmpty() || !capInfo.changedPrivateEntries.isEmpty()) {
                    capInfoList.add(capInfo);
                }
            }
        });
        return capInfoList;
    }


    /**
     * Send all the data about this player to another.
     *
     * @param tracked
     * @param reciever
     */
    public static void broadcastCapability(Player tracked, Player reciever) {

    }

    /**
     * Collect player
     *
     * @param entity - what player to get the data off to check the syncing.
     */
    public static void broadcastCapChanges(LivingEntity entity, boolean sendAll) {

        List<CapabilityInfo> dataToSend = collectEntries(entity, sendAll);

        if(dataToSend.isEmpty()) {
            return;
        }

        if(entity instanceof ServerPlayer serverPlayer) { {
            ClientCapabilitySyncPacket selfData = new ClientCapabilitySyncPacket(entity, dataToSend, true);
            if(!selfData.capabilityData.isEmpty()) {
                SekCPacketHandler.sendToPlayer(selfData, serverPlayer);
            }
        }}

        ClientCapabilitySyncPacket forOthers = new ClientCapabilitySyncPacket(entity, dataToSend, false);
        if(!forOthers.capabilityData.isEmpty()) {
            SekCPacketHandler.sendToTracking(forOthers, entity);
        }

    }

    public static void broadcastCapToPlayer(LivingEntity entity, ServerPlayer player) {
        List<CapabilityInfo> dataToSend = collectEntries(entity, true);

        if(dataToSend.isEmpty()) {
            return;
        }
        ClientCapabilitySyncPacket forOthers = new ClientCapabilitySyncPacket(entity, dataToSend, false);
        if(!forOthers.capabilityData.isEmpty()) {
            SekCPacketHandler.sendToPlayer(forOthers, player);
        }
    }
}
