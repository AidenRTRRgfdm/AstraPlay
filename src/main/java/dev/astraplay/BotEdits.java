package dev.astraplay;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** Permissions are checked by the vanilla command nodes. Only actual members of
 * the selected group are eligible, never the host, guests or unrelated entities. */
final class BotEdits {
    record Effect(String name,String id,Holder<MobEffect> type) {}
    record Stat(String name,String id,Holder<Attribute> attr,double base,double step,double min,double max){}
    static final Stat[] STATS={
        new Stat("Move speed","movement_speed",Attributes.MOVEMENT_SPEED,0.1,0.025,0,1),
        new Stat("Size","scale",Attributes.SCALE,1,0.25,0.25,5),
        new Stat("Max health","max_health",Attributes.MAX_HEALTH,20,5,1,200),
        new Stat("Armor","armor",Attributes.ARMOR,0,2,0,30),
        new Stat("Damage","attack_damage",Attributes.ATTACK_DAMAGE,1,1,0,50),
        new Stat("Attack speed","attack_speed",Attributes.ATTACK_SPEED,4,1,0,40),
        new Stat("Jump","jump_strength",Attributes.JUMP_STRENGTH,0.42,0.1,0,2),
        new Stat("Mining speed","block_break_speed",Attributes.BLOCK_BREAK_SPEED,1,0.5,0.5,16),
        new Stat("Step height","step_height",Attributes.STEP_HEIGHT,0.6,0.2,0.2,3)
    };
    static final Effect[] EFFECTS={
        new Effect("Speed","speed",MobEffects.SPEED),new Effect("Haste","haste",MobEffects.HASTE),new Effect("Strength","strength",MobEffects.STRENGTH),
        new Effect("Regeneration","regeneration",MobEffects.REGENERATION),new Effect("Resistance","resistance",MobEffects.RESISTANCE),new Effect("Jump boost","jump_boost",MobEffects.JUMP_BOOST),
        new Effect("Fire resist","fire_resistance",MobEffects.FIRE_RESISTANCE),new Effect("Water breath","water_breathing",MobEffects.WATER_BREATHING),new Effect("Slow falling","slow_falling",MobEffects.SLOW_FALLING),
        new Effect("Absorption","absorption",MobEffects.ABSORPTION),new Effect("Night vision","night_vision",MobEffects.NIGHT_VISION),new Effect("Glow","glowing",MobEffects.GLOWING)};
    static boolean allowed(CommandSourceStack src,String kind) {
        if(src.getServer()==null)return false;
        var node=src.getServer().getCommands().getDispatcher().getRoot().getChild(kind);
        return node!=null && node.canUse(src);
    }
    static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        var all=Commands.literal("all").requires(AstraPlay::host);
        var effects=Commands.literal("effect");
        effects.then(Commands.literal("clear").executes(c->apply(c,"effect","Clear effects",p->p.removeAllEffects())));
        for(var e:EFFECTS)effects.then(Commands.literal(e.id())
            .then(Commands.argument("seconds",IntegerArgumentType.integer(0,1800))
                .then(Commands.argument("level",IntegerArgumentType.integer(1,10)).executes(c->{
                    int duration=IntegerArgumentType.getInteger(c,"seconds"),level=IntegerArgumentType.getInteger(c,"level");
                    return apply(c,"effect",e.name()+" "+level,p->p.addEffect(new MobEffectInstance(e.type(),duration==0?-1:duration*20,level-1)));
                }))));
        var attrs=Commands.literal("attribute");
        for(var stat:STATS)attrs.then(Commands.literal(stat.id())
            .then(Commands.literal("reset").executes(c->apply(c,"attribute","Reset "+stat.name(),
                p->p.getAttributes().resetBaseValue(stat.attr()))))
            .then(Commands.argument("value",DoubleArgumentType.doubleArg(stat.min(),stat.max())).executes(c->{
                double v=DoubleArgumentType.getDouble(c,"value");
                if(!Double.isFinite(v))return 0;
                return apply(c,"attribute",stat.name()+" "+v,p->{var a=p.getAttribute(stat.attr());if(a!=null)a.setBaseValue(v);});
            })));
        root.then(all.then(effects).then(attrs));
    }
    private static int apply(CommandContext<CommandSourceStack> c,String command,String label,Consumer<ServerPlayer> action) {
        if(!AstraPlay.fromHost(c) || !allowed(c.getSource(),command))return 0;
        return AstraPlay.control(c.getSource(),s->{
            int n=0;
            for(var actor:s.actors())if(actor instanceof Avatar && actor.isAlive()){action.accept(actor);n++;}
            s.message(label+" • "+n+" bots in this group");
        });
    }
    private BotEdits(){}
}
