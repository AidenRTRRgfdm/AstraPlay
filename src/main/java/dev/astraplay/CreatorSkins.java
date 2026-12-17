package dev.astraplay;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.SignatureState;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.Services;

/** Optional public Minecraft profile cosmetics. Only the signed texture property
 * travels to the simulated player. The account's UUID is never used as a bot ID. */
final class CreatorSkins {
    static final List<String> NAMES=List.of(
            "DrDonut","Jettism","0328k",
            "Dream","Farex","Pastagamer08",
            "WiZoX","ClownPierce","Technoblade",
            "Sapnap","TommyInnit","Purpled",
            "ParrotX2","MinuteTech","rekrap2",
            "Wemmbu","Boosfer","DaQuavis");
    static final int OFF=-1;
    static volatile int selected=OFF;
    private static final ConcurrentHashMap<String,CompletableFuture<Optional<Property>>> skins=new ConcurrentHashMap<>();
    private static ExecutorService worker;
    private CreatorSkins(){}

    static synchronized void clear(){
        selected=OFF;
        if(worker!=null)worker.shutdownNow();
        worker=null;
        skins.clear();
    }

    static String name(int first,int slot){
        return NAMES.get((first+slot)%NAMES.size());
    }

    // This path only schedules the names requested by the host. Neither the game
    // thread nor the screen ever blocks on a profile service or an Internet timeout.
    static synchronized void request(MinecraftServer server,int first,int count){
        if(first==OFF || count<=0 || !AstraPlay.local(server) || AstraPlay.needsPermission(server))return;
        if(worker==null)worker=Executors.newFixedThreadPool(3,
                Thread.ofPlatform().daemon().name("AstraPlay-skin-",0).factory());
        var services=server.services();
        for(int i=0;i<Math.min(count,NAMES.size());i++){
            String key=name(first,i);
            skins.computeIfAbsent(key,k->CompletableFuture.supplyAsync(()->lookup(services,k),worker)
                    .exceptionally(ex->Optional.empty()));
        }
    }

    private static Optional<Property> lookup(Services services,String requested){
        var account=services.profileRepository().findProfileByName(requested).orElse(null);
        if(account==null || !requested.equalsIgnoreCase(account.name()))return Optional.empty();
        var auth=services.sessionService();
        var result=auth.fetchProfile(account.id(),true);
        if(result==null || !account.id().equals(result.profile().id()) ||
            !requested.equalsIgnoreCase(result.profile().name()))return Optional.empty();
        var data=auth.getPackedTextures(result.profile());
        if(data==null || !data.hasSignature())return Optional.empty();
        var textures=auth.unpackTextures(data);
        return textures.signatureState()==SignatureState.SIGNED && textures.skin()!=null
                ?Optional.of(data):Optional.empty();
    }

    static int finished(int first,int count){
        int done=0;
        for(int i=0;i<Math.min(count,NAMES.size());i++){
            var entry=skins.get(name(first,i));
            if(entry!=null && entry.isDone())done++;
        }
        return done;
    }
    static void retryUnavailable(){
        skins.entrySet().removeIf(e->e.getValue().isDone() && e.getValue().getNow(Optional.empty()).isEmpty());
    }
    static Property texture(String name){
        var future=skins.get(name);
        return future==null?null:future.getNow(Optional.empty()).orElse(null);
    }

    record Appearance(String alias,GameProfile profile,String creator) {}

    static Appearance appearance(String alias,int group,int first,int slot){
        var id=UUID.nameUUIDFromBytes(("astraplay.local.v1/"+alias).getBytes(StandardCharsets.UTF_8));
        if(first==OFF)return new Appearance(alias,new GameProfile(id,alias),"");
        String handle=name(first,slot);
        // Groups and repeats must stay distinct within vanilla's 16-character limit.
        String prefix=group==1?"":"G"+group+"_";
        int cycle=slot/NAMES.size()+1;
        String suffix=cycle==1?"_Bot":"_Bot"+cycle;
        String label=prefix+handle.substring(0,Math.min(handle.length(),16-prefix.length()-suffix.length()))+suffix;
        Property property=texture(handle);
        GameProfile profile=property==null?new GameProfile(id,label):
                new GameProfile(id,label,new PropertyMap(ImmutableMultimap.of("textures",property)));
        return new Appearance(alias,profile,handle);
    }
}
