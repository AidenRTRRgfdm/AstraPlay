package dev.astraplay;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import com.google.gson.Gson;
import net.fabricmc.loader.api.FabricLoader;

/** One small, local table. No usernames, IDs, server names, chat, or coordinates.
 * Entries are the mean advantage measured over short exchanges, separated by
 * opponent behaviour and the four non-retreat stances. Never trains on monsters. */
final class Lessons {
    enum Pattern { STANDARD, SHIELD, RUSH, STRAFE, RANGE, ESCAPE }
    private static final int WIDTH=4, SIZE=WIDTH*Pattern.values().length;
    private static final double[] advantage=new double[SIZE];
    private static final int[] seen=new int[SIZE];
    private static final Gson JSON=new Gson();
    private record FileData(int version,int[] samples,double[] advantage) {}
    private static boolean loaded,dirty;
    private static volatile int exchanges;
    private static Path path(){
        return FabricLoader.getInstance().getConfigDir().resolve("astraplay").resolve("combat-learning.json");
    }
    private static boolean valid(FileData d) {
        if(d==null || d.version()!=1 || d.samples()==null || d.advantage()==null ||
            d.samples().length!=SIZE || d.advantage().length!=SIZE)return false;
        for(int i=0;i<SIZE;i++) {
            if(d.samples()[i]<0 || d.samples()[i]>1_000_000 || !Double.isFinite(d.advantage()[i]) ||
                    Math.abs(d.advantage()[i])>1.001)return false;
        }
        return true;
    }
    static void load(){
        if(loaded)return;
        loaded=true;
        try{
            var p=path();
            if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS) || Files.size(p)>8192)return;
            var f=JSON.fromJson(Files.readString(p),FileData.class);
            if(!valid(f))return;
            System.arraycopy(f.samples(),0,seen,0,SIZE);System.arraycopy(f.advantage(),0,advantage,0,SIZE);
            exchanges=Arrays.stream(seen).sum();
        }catch(Exception ex) {AstraPlay.LOG.warn("Ignoring invalid local combat data.");}
    }
    static void save(){
        if(!loaded || !dirty)return;
        Path temp=null;
        try{
            Path p=path();Files.createDirectories(p.getParent());
            if(Files.isSymbolicLink(p.getParent()) || Files.isSymbolicLink(p))return;
            temp=Files.createTempFile(p.getParent(),"round-",".tmp");
            Files.writeString(temp,JSON.toJson(new FileData(1,seen,advantage)));
            Files.move(temp,p,StandardCopyOption.REPLACE_EXISTING);
            dirty=false;
        }catch(Exception e){AstraPlay.LOG.warn("Could not save local combat data.");}
        finally{if(temp!=null)try{Files.deleteIfExists(temp);}catch(Exception ignored){}}
    }
    static int exchanges(){return exchanges;}
    static void learn(Pattern pattern,Combat.Stance used,double result){
        if(used==Combat.Stance.RETREAT || !Double.isFinite(result))return;
        load();
        int i=pattern.ordinal()*WIDTH+used.ordinal();
        double weight=1.0/Math.min(15,seen[i]+3);
        advantage[i]+=(Math.clamp(result,-1,1)-advantage[i])*weight;
        if(seen[i]<1_000_000){seen[i]++;exchanges++;}
        dirty=true;
    }
    static Combat.Stance pick(Pattern pattern,Combat.Stance fallback){
        load();
        Combat.Stance choice=fallback;
        double best=-Double.MAX_VALUE;
        for(int i=0;i<WIDTH;i++){
            int n=pattern.ordinal()*WIDTH+i;
            double value=advantage[n]+(fallback.ordinal()==i?.19:0)+.1/Math.sqrt(seen[n]+1);
            if(value>best){best=value;choice=Combat.Stance.values()[i];}
        }
        return choice;
    }
    private Lessons(){}
}
