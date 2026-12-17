package dev.astraplay;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Discover the host's installed CLI without scanning the disk, using a shell,
 * running an installer, or looking for commands inside the Minecraft instance. */
final class CodexInstallation {
    private CodexInstallation() {}

    static boolean windows() {
        return System.getProperty("os.name","").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    static Path absolute(String raw) {
        if(raw==null || raw.isBlank())return null;
        try {
            var path=Path.of(raw);
            return path.isAbsolute()?path.normalize():null;
        } catch(InvalidPathException e){return null;}
    }

    private static Path child(Path root,String relative) {
        return root==null?null:root.resolve(relative);
    }

    private static boolean runnable(Path path,boolean windows) {
        if(path==null || !path.isAbsolute() || path.getFileName()==null)return false;
        // Windows uses the native CLI directly. Never run .cmd or .ps1 scripts.
        if(windows && !path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe"))return false;
        return Files.isRegularFile(path) && Files.isExecutable(path);
    }

    static Path locate(boolean windows,String arch,Map<String,String> env,Path home) {
        String explicit=env.get("ASTRAPLAY_CODEX");
        if(explicit!=null && !explicit.isBlank()){
            Path file=absolute(explicit);
            return runnable(file,windows)?file:null;
        }
        String program=windows?"codex.exe":"codex";
        var options=new LinkedHashSet<Path>();
        options.add(child(absolute(env.get("CODEX_INSTALL_DIR")),program));
        if(windows) {
            Path local=absolute(env.get("LOCALAPPDATA"));
            Path roaming=absolute(env.get("APPDATA"));
            if(local==null)local=child(home,"AppData/Local");
            if(roaming==null)roaming=child(home,"AppData/Roaming");
            options.add(child(local,"Programs/OpenAI/Codex/bin/codex.exe"));
            options.add(child(home,".local/bin/codex.exe"));
            Path codexHome=absolute(env.get("CODEX_HOME"));
            if(codexHome==null)codexHome=child(home,".codex");
            options.add(child(codexHome,"packages/standalone/current/bin/codex.exe"));
            options.add(child(codexHome,"packages/standalone/current/codex.exe"));
            addNpm(options,absolute(env.get("NPM_CONFIG_PREFIX")),arch);
            addNpm(options,child(roaming,"npm"),arch);
            addNpm(options,child(absolute(env.get("ProgramFiles")),"nodejs"),arch);
        } else {
            options.add(Path.of("/Applications/ChatGPT.app/Contents/Resources/codex-cli/bin/codex"));
            options.add(Path.of("/Applications/Codex.app/Contents/Resources/codex"));
            options.add(child(home,"Applications/ChatGPT.app/Contents/Resources/codex-cli/bin/codex"));
            options.add(child(home,"Applications/Codex.app/Contents/Resources/codex"));
            options.add(child(home,".local/bin/codex"));
            options.add(child(absolute(env.get("NPM_CONFIG_PREFIX")),"bin/codex"));
            options.add(Path.of("/opt/homebrew/bin/codex"));
            options.add(Path.of("/usr/local/bin/codex"));
            options.add(Path.of("/usr/bin/codex"));
        }
        for(Path p:options)if(runnable(p,windows))return p;
        return null;
    }

    private static void addNpm(Set<Path> options,Path prefix,String arch) {
        if(prefix==null)return;
        boolean arm=arch.equalsIgnoreCase("aarch64") || arch.equalsIgnoreCase("arm64");
        String triple=(arm?"aarch64":"x86_64")+"-pc-windows-msvc";
        String platform="@openai/codex-win32-"+(arm?"arm64":"x64");
        Path modules=prefix.resolve("node_modules"),root=modules.resolve("@openai/codex");
        for(Path pkg:new Path[]{root.resolve("node_modules").resolve(platform),modules.resolve(platform),root}){
            Path vendor=pkg.resolve("vendor").resolve(triple);
            options.add(vendor.resolve("bin/codex.exe"));
            options.add(vendor.resolve("codex/codex.exe"));
        }
    }

    static Path macProfile(Path home,String username) {
        if(home==null || !home.isAbsolute())return null;
        Path suffix=Path.of("Library","Application Support","ModrinthApp","instance-data","home");
        if(!home.normalize().endsWith(suffix))return null;
        Path user=home.normalize();
        for(int i=0;i<suffix.getNameCount();i++)user=user.getParent();
        return user!=null && user.getFileName()!=null && user.getFileName().toString().equals(username)?user:null;
    }

    static Path profile(boolean windows,Map<String,String> env,String property,String username) {
        Path javaHome=absolute(property);
        if(windows){
            Path profile=absolute(env.get("USERPROFILE"));
            return profile!=null?profile:javaHome;
        }
        Path shellHome=absolute(env.get("HOME"));
        Path real=macProfile(javaHome,username);
        if(real==null)real=macProfile(shellHome,username);
        return real!=null?real:javaHome!=null?javaHome:shellHome;
    }

    static Path hostHome(){
        return profile(windows(),System.getenv(),System.getProperty("user.home",""),System.getProperty("user.name",""));
    }

    static Path executable() {
        return locate(windows(),System.getProperty("os.arch",""),System.getenv(),hostHome());
    }

    static void environment(ProcessBuilder command) {
        var env=command.environment();
        for(String key:new String[]{"OPENAI_API_KEY","CODEX_API_KEY","OPENAI_BASE_URL",
                "CODEX_THREAD_ID","CODEX_INTERNAL_ORIGINATOR_OVERRIDE","OPENAI_ORG_ID","OPENAI_PROJECT_ID"})
            env.remove(key);
        if(!env.getOrDefault("CODEX_HOME","").isBlank())return;
        Path home=hostHome();
        if(home!=null && Files.isDirectory(home.resolve(".codex")))
            env.put("CODEX_HOME",home.resolve(".codex").toString());
    }
}
