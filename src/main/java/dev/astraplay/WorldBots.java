package dev.astraplay;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

/** One snapshot per integrated world and host. All entity access is on the server thread. */
final class WorldBots {
    private final MinecraftServer server;
    private final UUID host;
    private final Path file;
    private boolean ready,closing,failed;

    WorldBots(MinecraftServer server) {
        this.server=server;
        host=server.getSingleplayerProfile().id();
        file=server.getWorldPath(LevelResource.ROOT).resolve("data/astraplay").resolve(host+".dat");
    }

    boolean closing(){return closing;}
    boolean waiting(){return !ready && !closing;}
    ServerPlayer owner(){return server.getPlayerList().getPlayer(host);}
    boolean owns(ServerPlayer player){return host.equals(player.getUUID()) && server.isSingleplayerOwner(player.nameAndId());}

    Session open(ServerPlayer owner,Map<Integer,Session> groups) {
        if(!waiting() || owner!=owner() || !owns(owner))
            throw new IllegalStateException("Unexpected world owner");
        ready=true;
        if(Files.notExists(file))return null;
        var loaded=new LinkedHashMap<Integer,Session>();
        var joined=new ArrayList<Avatar>();
        try {
            var tag=NbtIo.readCompressed(file,NbtAccounter.create(128L*1024*1024));
            if(tag.getIntOr("format",0)!=1 || !host.equals(tag.read("owner",UUIDUtil.CODEC).orElseThrow()))
                throw new IOException("Different save version or owner");
            var list=tag.getList("groups").orElseThrow();
            var ids=new HashSet<UUID>();
            boolean control=false,sharing=false;
            for(int i=0;i<list.size();i++) {
                var group=Session.loadSession(owner,list.getCompound(i).orElseThrow());
                if(loaded.put(group.id,group)!=null || group.inControl() && control ||
                        group.supplies.mode()==SupplyLink.Mode.ALL && sharing)
                    throw new IOException("Conflicting groups");
                control|=group.inControl();
                sharing|=group.supplies.mode()==SupplyLink.Mode.ALL;
                for(var actor:group.actors()) {
                    if(!ids.add(actor.getUUID()) || actor.getUUID().equals(host))
                        throw new IOException("Duplicate actor");
                    for(var world:server.getAllLevels())if(world.getEntity(actor.getUUID())!=null)
                        throw new IOException("Occupied bot ID");
                }
            }
            if(loaded.isEmpty())return null;
            for(var group:loaded.values())for(var actor:group.actors()) {
                var bot=(Avatar)actor;
                joined.add(bot);
                bot.join();
            }
            int active=tag.getIntOr("current",0);
            Session current=loaded.getOrDefault(active,loaded.firstEntry().getValue());
            groups.putAll(loaded);
            current.message("Restored "+loaded.size()+(loaded.size()==1?" group":" groups")+
                    " • "+joined.size()+(joined.size()==1?" bot":" bots")+" • J to manage");
            if(loaded.values().stream().anyMatch(g->g.self || g.pilot!=null))
                current.message("Play as me and Astra groups are paused • J → Resume to enable");
            if(loaded.values().stream().anyMatch(g->g.hunt!=null))
                current.message("Manhunt restored for the host only.");
            return current;
        } catch(IOException | RuntimeException ex) {
            groups.clear();
            for(var bot:joined) {
                bot.keepInventoryOnClose();
                try {bot.retire();}catch(RuntimeException e){ex.addSuppressed(e);}
            }
            AstraPlay.LOG.error("Could not load bot groups from {}",file,ex);
            try {
                Files.move(file,file.resolveSibling(host+".unreadable-"+System.currentTimeMillis()+".dat"));
            } catch(IOException backup) {
                failed=true;
                AstraPlay.LOG.error("Preserving original bot save. Saving disabled for this session.",backup);
            }
            owner.sendSystemMessage(Component.literal("AstraPlay could not restore the bots. Original kept in data/astraplay. See latest.log."));
            return null;
        }
    }

    List<Session> checkpoint(Map<Integer,Session> groups,Session current) {
        // Vanilla saves during startup and again after the player list has been cleared.
        // Neither should replace the last live roster with an empty one.
        if(!ready || closing || failed)return List.of();
        try {
            if(groups.isEmpty() && Files.notExists(file))return List.of();
            var written=new ArrayList<Session>();
            var tag=new CompoundTag();
            tag.putInt("format",1);
            tag.store("owner",UUIDUtil.CODEC,host);
            tag.putInt("current",current==null?0:current.id);
            var list=new ListTag();
            for(var group:groups.values()) {
                var saved=group.saveSession();
                if(saved!=null){list.add(saved);written.add(group);}
            }
            tag.put("groups",list);
            Files.createDirectories(file.getParent());
            Path next=Files.createTempFile(file.getParent(),"bots-",".tmp");
            try {
                NbtIo.writeCompressed(tag,next);
                if(tag.sizeInBytes()>32*1024*1024)
                    NbtIo.readCompressed(next,NbtAccounter.create(128L*1024*1024));
                try {
                    Files.move(next,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                } catch(AtomicMoveNotSupportedException ex) {
                    Files.move(next,file,StandardCopyOption.REPLACE_EXISTING);
                }
            } finally { Files.deleteIfExists(next); }
            return written;
        } catch(IOException | RuntimeException ex) {
            AstraPlay.LOG.error("Bot checkpoint failed for {}",file,ex);
            if(owner()!=null)owner().sendSystemMessage(Component.literal("AstraPlay could not save bots. Check latest.log and disk space."));
            return List.of();
        }
    }

    void leave(Map<Integer,Session> groups,Session current) {
        if(closing)return;
        var p=owner();
        if(p!=null && p.containerMenu instanceof PackWindow)p.closeContainer();
        var written=checkpoint(groups,current);
        closing=true;
        for(var group:written)group.keepOnClose();
    }
}
