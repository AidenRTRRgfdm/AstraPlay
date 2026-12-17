package dev.astraplay;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** No login, model inference, skin lookup or player files are required by these checks. */
public final class PlatformCheck {
    private static void check(boolean value,String test){
        if(!value)throw new AssertionError(test);
    }
    private static Path fixture(Path path)throws Exception{
        Files.createDirectories(path.getParent());
        Files.writeString(path,"test");
        path.toFile().setExecutable(true,true);
        return path;
    }
    private static void paths(Path root)throws Exception{
        Path home=root.resolve("Sample User");
        Path virtual=home.resolve("Library/Application Support/ModrinthApp/instance-data/home");
        check(home.equals(CodexInstallation.profile(false,Map.of("HOME",virtual.toString()),virtual.toString(),"Sample User")),"Modrinth home on macOS");
        check(CodexInstallation.macProfile(virtual,"nobody")==null,"wrong home");
        check(home.equals(CodexInstallation.profile(true,Map.of("USERPROFILE",home.toString()),virtual.toString(),"user")),"Windows profile");
        Path cli=fixture(home.resolve("AppData/Local/Programs/OpenAI/Codex/bin/codex.exe"));
        check(cli.equals(CodexInstallation.locate(true,"amd64",Map.of(),home)),"Windows installer");
        check(CodexInstallation.locate(true,"amd64",Map.of("ASTRAPLAY_CODEX","codex.exe"),home)==null,"reject relative paths");
        var script=fixture(root.resolve("codex.cmd"));
        check(CodexInstallation.locate(true,"amd64",Map.of("ASTRAPLAY_CODEX",script.toString()),home)==null,"reject Windows scripts");
        check(CodexInstallation.locate(true,"amd64",Map.of("ASTRAPLAY_CODEX","bad\0value"),home)==null,"invalid override");
        Files.delete(cli);
        Path pkg=home.resolve("AppData/Roaming/npm/node_modules/@openai/codex/node_modules/@openai");
        for(boolean arm:new boolean[]{true,false}){
            String variant=arm?"arm64":"x64",cpu=arm?"aarch64":"x86_64";
            var exe=fixture(pkg.resolve("codex-win32-"+variant+"/vendor/"+cpu+"-pc-windows-msvc/bin/codex.exe"));
            check(exe.equals(CodexInstallation.locate(true,cpu,Map.of(),home)),"Windows npm "+variant);
        }
        Path bin=home.resolve("CLI with spaces/bin");
        Path installed=fixture(bin.resolve("codex.exe"));
        check(installed.equals(CodexInstallation.locate(false,"aarch64",Map.of("ASTRAPLAY_CODEX",installed.toString()),home)),"override with spaces");
        if(!CodexInstallation.windows()){
            var mac=fixture(bin.resolve("codex"));
            check(mac.equals(CodexInstallation.locate(false,"aarch64",Map.of("CODEX_INSTALL_DIR",bin.toString()),home)),"macOS CLI install path");
        }
        var process=new ProcessBuilder("unused");
        var keys=List.of("OPENAI_API_KEY","CODEX_API_KEY","OPENAI_BASE_URL","CODEX_THREAD_ID");
        for(String key:keys)process.environment().put(key,"placeholder");
        process.environment().put("CODEX_HOME",home.toString());
        CodexInstallation.environment(process);
        for(String key:keys)check(!process.environment().containsKey(key),"environment "+key);
        check(home.toString().equals(process.environment().get("CODEX_HOME")),"respect explicit CLI home");
    }
    private static void profiles(){
        check(CreatorSkins.selected==CreatorSkins.OFF,"skins default off");
        check(CreatorSkins.NAMES.getFirst().equals("DrDonutt"),"first creator");
        check(CreatorSkins.NAMES.stream().map(n->n.toLowerCase(java.util.Locale.ROOT)).distinct().count()
                ==CreatorSkins.NAMES.size() && CreatorSkins.NAMES.size()>AstraPlay.BOT_LIMIT,"one creator per bot");
        check(CreatorSkins.NAMES.get(2).equals("0823k"),"third creator");
        for(String name:CreatorSkins.NAMES){
            var ref=CreatorSkins.reference(name);
            check(ref!=null && ref.hasSignature() && ref.name().equals("textures"),"missing skin reference "+name);
            var data=new String(java.util.Base64.getDecoder().decode(ref.value()),StandardCharsets.UTF_8);
            String url=com.google.gson.JsonParser.parseString(data).getAsJsonObject().getAsJsonObject("textures")
                    .getAsJsonObject("SKIN").get("url").getAsString();
            check(url.matches("https?://textures[.]minecraft[.]net/texture/[0-9a-f]+"),"skin host "+name);
        }
        for(int first=0;first<CreatorSkins.NAMES.size();first++){
            var seen=new HashSet<String>();
            var ids=new HashSet<java.util.UUID>();
            for(int group:new int[]{1,2,10,100,101})for(int slot=0;slot<=100;slot++){
                String alias=Session.fullName(group,slot==0?"AstraBot":"Astra_"+slot);
                var a=CreatorSkins.appearance(alias,group,first,slot);
                var p=a.profile();
                check(p.name().matches("[a-zA-Z0-9_]{1,16}") && p.name().contains("_Bot"),"name format");
                check(seen.add(p.name()) && ids.add(p.id()),"duplicate player "+p.name());
                check(p.properties().isEmpty(),"offline skin fallback");
                var regular=CreatorSkins.appearance(alias,group,CreatorSkins.OFF,slot).profile();
                check(p.id().equals(regular.id()) && alias.equals(regular.name()),"stable alias");
            }
        }
    }
    private static void plans(){
        String valid="""
            {"priority":"PROGRESS","stance":"RUSH","low_health":"COUNTER","heading":3,"seconds":24}
            """.trim();
        check(Pilot.Decision.parse(valid).heading()==3,"valid decision");
        for(String bad:List.of("{}",valid.replace(":3,",":8,"),valid.replace(":3,",":-1,"),
                valid.replace(":3,",":0.1,"),valid.replace(":24}",":4}"),valid.replace(":24}",":46}"),
                valid.replace("\"RUSH\"","[\"RUSH\"]"),valid.replace("RUSH","RUN_COMMAND"),
                valid.replace("}",",\"command\":\"hello\"}"),"x".repeat(2000))){
            try{Pilot.Decision.parse(bad);throw new AssertionError("invalid reply accepted");}
            catch(RuntimeException expected){}
        }
    }
    private static void cli(Path root)throws Exception{
        if(!"true".equals(System.getenv("ASTRAPLAY_TEST_CLI")))return;
        Path exe=CodexInstallation.executable();
        check(exe!=null,"native Codex CLI not found");
        var args=new ArrayList<>(Pilot.command(exe,root.resolve("schema.json"),root.resolve("answer.json")));
        check(args.containsAll(List.of("--ephemeral","read-only","--output-schema","--ignore-user-config",Pilot.MODEL)),"planner options");
        args.add(args.indexOf("exec")+1,"--help");
        var pb=new ProcessBuilder(args).directory(root.toFile()).redirectErrorStream(true);
        CodexInstallation.environment(pb);
        pb.environment().put("CODEX_HOME",Files.createDirectories(root.resolve("test-cli")).toString());
        var proc=pb.start();
        proc.getOutputStream().close();
        String help=new String(proc.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
        check(proc.waitFor(30,TimeUnit.SECONDS) && proc.exitValue()==0 && help.contains("--output-schema") &&
              help.contains("--ephemeral"),"CLI exec help");
        System.out.println("Native Codex exec help passed without a model request.");
    }
    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("AstraPlay checks ");
        try{
            paths(temp);
            profiles();
            plans();
            cli(temp);
            System.out.println("Platform checks passed on "+System.getProperty("os.name")+" / "+System.getProperty("os.arch"));
        } finally{
            try(var paths=Files.walk(temp)){
                for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);
            }
        }
    }
}
