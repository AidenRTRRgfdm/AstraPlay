package dev.astraplay;

import com.google.common.collect.ImmutableMultimap;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.SignatureState;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
            "DrDonutt","Jettism","0823k",
            "Dream","Farex","Pastagamer08",
            "WiZoX","ClownPierce","Technoblade",
            "Sapnap","TommyInnit","Purpled",
            "ParrotX2","MinuteTech","rekrap2",
            "Wemmbu","Boosfer","DaQuavis",
            // DonutSMP Media Players directory, sorted by Java profile name.
            "07cm","2dey","3ls_lincoln",
            "Abuodee1","aeruxf1","AlpayGaming",
            "Blueflamess","BuckIsHere","bumblebeeeb2",
            "cactifyy","Cam_Talks","carrutx",
            "ChaseOnMC","Clixked","ContentDell",
            "cruelix","dagamerlmao","Danny_CPVP",
            "Dathorpe","DriverDave","DrQuack12",
            "durag_frank","eirbee","ekxu",
            "epicgamerOK","ExMoody","fallen_cpvp",
            "Fire_Azure","FISHYNO0B","FliTyk",
            "friend1006","Gaab0","Goolyx",
            "HorusCommand","IceAim","IceFangWulf",
            "Ikeacpvp","ImLucau","its_xrainnx",
            "ItsPano","jamesskippy","jellysissy",
            "jesticc","JeySkill3r","Jst1n_DE",
            "Kauda","Krengia","kyyross",
            "Lehmasten","LethalLukeYT","LikeSinix",
            "Logix_YT","LT5cpvp","Lurpu0",
            "M_Kai_","Miniman2980","MoroShing",
            "MysticCube22","NoLimitDash","pexxxx1",
            "Pluralt","Purxiy","Ratixnal",
            "realkcemc","RichLumin","ruoyupi",
            "Saizen7","ShanksPH","Skibididi",
            "Solo_on_YT","Sw3ys","swilp",
            "Taxman_MC","Thai_mimi","TheKairo_x",
            "TreeGamingYT","TrueZay","TSDrixz",
            "TTV_VscoMC","vCurry","VIDTRICKZ",
            "Whith","xColbolt","XSKXQ",
            "Xzyl","YouKnowLushy","Z1bo",
            "Zazzing","zeewl","zerlvv");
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

    // The file holds public, signed texture references only. It has no images
    // or credentials. Load it lazily on a skin worker when the host opts in.
    private static final class References {
        static final Map<String,Property> all=read();
        private static Map<String,Property> read(){
            var result=new HashMap<String,Property>();
            try(var in=CreatorSkins.class.getResourceAsStream("/dev/astraplay/creator-textures.txt")){
                if(in==null)return Map.of();
                var lines=new BufferedReader(new InputStreamReader(in,StandardCharsets.US_ASCII));
                for(String line;(line=lines.readLine())!=null;){
                    String[] fields=line.split(" ",3);
                    if(fields.length!=3)continue;
                    try {
                        String json=new String(Base64.getDecoder().decode(fields[1]),StandardCharsets.UTF_8);
                        var payload=JsonParser.parseString(json).getAsJsonObject();
                        if(!fields[0].equalsIgnoreCase(payload.get("profileName").getAsString()))continue;
                        result.put(fields[0],new Property("textures",fields[1],fields[2]));
                    } catch(RuntimeException invalid){/* Skip only the malformed row. */}
                }
            } catch(IOException unavailable){return Map.of();}
            return Map.copyOf(result);
        }
    }
    static Property reference(String key){return References.all.get(key);}

    static synchronized void request(MinecraftServer server,int first,int count){
        if(first==OFF || count<=0 || !AstraPlay.local(server) || !server.isRunning() || AstraPlay.needsPermission(server))return;
        if(worker==null)worker=Executors.newFixedThreadPool(3,
                Thread.ofPlatform().daemon().name("AstraPlay-skin-",0).factory());
        var services=server.services();
        for(int i=0;i<Math.min(count,NAMES.size());i++){
            String key=name(first,i);
            if(skins.containsKey(key))continue;
            var slot=new CompletableFuture<Optional<Property>>();
            skins.put(key,slot);
            worker.execute(()->{
                if(skins.get(key)!=slot)return;
                // Small parties can get the latest skin. A full team avoids
                // hundreds of profile requests and uses the release snapshot.
                Optional<Property> result=Optional.empty();
                if(count<=10){
                    try {result=lookup(services,key,slot);}
                    catch(RuntimeException unavailable){/* Try the signed reference below. */}
                }
                if(skins.get(key)!=slot)return;
                if(result.isEmpty())result=verify(services,reference(key));
                slot.complete(result);
            });
        }
    }

    private static Optional<Property> lookup(Services services,String requested,CompletableFuture<Optional<Property>> slot){
        var account=services.profileRepository().findProfileByName(requested).orElse(null);
        if(account==null || !requested.equalsIgnoreCase(account.name()) || skins.get(requested)!=slot)return Optional.empty();
        var auth=services.sessionService();
        var result=auth.fetchProfile(account.id(),true);
        if(result==null || !account.id().equals(result.profile().id()) ||
            !requested.equalsIgnoreCase(result.profile().name()))return Optional.empty();
        return verify(services,auth.getPackedTextures(result.profile()));
    }

    private static Optional<Property> verify(Services services,Property data){
        if(data==null || !data.hasSignature())return Optional.empty();
        try {
            var textures=services.sessionService().unpackTextures(data);
            if(textures.signatureState()==SignatureState.SIGNED && textures.skin()!=null)return Optional.of(data);
        } catch(RuntimeException invalid){/* The normal default skin is safe. */}
        return Optional.empty();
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
