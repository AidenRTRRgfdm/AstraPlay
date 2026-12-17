package dev.astraplay;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import static dev.astraplay.Combat.Stance;
import static dev.astraplay.Lessons.Pattern;

/** Combat defaults use aggregate spacing, health and timing statistics.
 * Each bot adjusts to the observed opponent during a fight.
 * No usernames, match records or other client files are needed. */
final class Reads {
    static final double ENGAGE=3.523, ATTACK=.907, CRIT_CHARGE=.92, CRIT_RANGE=2.60,
            CRIT_CHANCE=.25, CRIT_WINDOW=.699, SPACING=3.119, RETREAT_UNTIL=3.187,
            SIDE_SWITCH=.14, HEAL_AT=10.709, FAST_HEAL=9.047, EAT_ANYWAY=5.198,
            BOW_MIN=11.595, FINISH=6.919, SPEED=.77463, LATERAL=.07213, LOW_PEARL=27d/157;
    static final int RESET_TICKS=4, RETOTEM_TICKS=10;
    private int targetId=-1,lastTick=-100,windowStart,observeAt;
    private double shield,closing,lateral,withdraw,previousRange;
    private float health,theirHealth;
    private int hitsAt,attemptsAt;
    private boolean tracking;
    private String lastRead="";
    private int logAfter;
    Vec3 velocity=Vec3.ZERO;
    Stance selected=Stance.BALANCED;
    Pattern pattern=Pattern.STANDARD;
    boolean eating,usingBow,smash;
    int observations;
    String style="Sword";

    void update(ServerPlayer bot,LivingEntity foe,double range,Combat c) {
        int t=bot.tickCount;
        boolean fresh=foe.getId()!=targetId || t-lastTick>12;
        if(fresh) {
            targetId=foe.getId();previousRange=range;tracking=false;
            velocity=Vec3.ZERO;shield=0;closing=0;lateral=LATERAL;withdraw=LOW_PEARL*.1;
            observeAt=t;observations=0;lastRead="";
        }
        lastTick=t;
        Vec3 v=foe.getKnownMovement();
        if(v.lengthSqr()>1.0 || !Double.isFinite(v.lengthSqr()))v=Vec3.ZERO;
        velocity=velocity.scale(.62).add(v.scale(.38));
        Vec3 dir=foe.position().subtract(bot.position()).multiply(1,0,1).normalize();
        double across=dir.x*v.z-dir.z*v.x;
        lateral=.85*lateral+.15*Math.abs(across);
        closing=.82*closing+.18*Math.clamp(previousRange-range,-.5,.5);
        previousRange=range;
        shield=.9*shield+(foe.isBlocking()?.1:0);
        withdraw=.91*withdraw+(dir.dot(v)>.09?.09:0);
        eating=foe.isUsingItem() && Bag.edible(foe.getUseItem());
        usingBow=foe.isUsingItem() && (foe.getUseItem().is(Items.BOW) || foe.getUseItem().is(Items.CROSSBOW));
        smash=foe.getMainHandItem().is(Items.MACE) && foe.getY()>bot.getY()+1.25 && !foe.onGround();
        if(!(foe instanceof Player)) {selected=c.stance;pattern=Pattern.STANDARD;return;}
        observations++;
        if(t<observeAt && !eating && !smash)return;
        observeAt=t+6;
        if(tracking && t-windowStart>=32) {
            float gain=theirHealth-foe.getHealth()+bot.getHealth()-health;
            if(c.swings>attemptsAt || gain!=0) {
                double outcome=gain/7.0+(c.hits-hitsAt)*.1-(c.swings-attemptsAt-c.hits+hitsAt)*.08;
                Lessons.learn(pattern,selected,outcome);
            }
            tracking=false;
        }
        if(tracking && !smash && !eating && c.stance==Stance.BALANCED && !usingBow &&
                !(foe.isBlocking() && pattern!=Pattern.SHIELD) && !(withdraw>.43 && pattern!=Pattern.ESCAPE))return;
        Pattern read=usingBow?Pattern.RANGE:smash?Pattern.RUSH:foe.isBlocking() || shield>.31?Pattern.SHIELD:
                eating || withdraw>.43?Pattern.ESCAPE:Math.abs(lateral)>LATERAL*1.60?Pattern.STRAFE:
                closing>.15 || foe.swinging && range<3.3?Pattern.RUSH:Pattern.STANDARD;
        Stance base=switch(read) {
            case SHIELD -> Stance.FLANK;
            case RUSH, STRAFE -> Stance.COUNTER;
            case RANGE, ESCAPE -> Stance.RUSH;
            default -> Stance.BALANCED;
        };
        if(!tracking || read!=pattern || c.stance!=Stance.BALANCED && c.stance!=selected){
            pattern=read;
            selected=c.stance==Stance.BALANCED?Lessons.pick(pattern,base):c.stance;
            if(smash && c.stance==Stance.BALANCED)selected=Stance.FLANK;
            tracking=true;windowStart=t;health=bot.getHealth();theirHealth=foe.getHealth();
            hitsAt=c.hits;attemptsAt=c.swings;
        }
        style=smash || bot.getMainHandItem().is(Items.MACE)?"Mace":usingBow || eating?"UHC":
            foe.getMainHandItem().is(Items.END_CRYSTAL) || foe.getOffhandItem().is(Items.TOTEM_OF_UNDYING)?"Crystal":
            read==Pattern.SHIELD || bot.getOffhandItem().is(Items.SHIELD)?"SMP":"Sword";
        String label=style+" • "+switch(pattern) {
            case SHIELD -> "Shield";case RUSH -> "Pressure";case STRAFE -> "Strafe";
            case RANGE -> "Ranged";case ESCAPE -> "Retreat";case STANDARD -> "Open";
        }+" → "+selected.name().toLowerCase(java.util.Locale.ROOT);
        if(t>=logAfter && !label.equals(lastRead) && (!(bot instanceof Avatar a) || !a.helper && !a.appearance.alias().endsWith("RivalBot"))){
            lastRead=label;logAfter=t+50;AstraPlay.note(label);
        }
    }
    boolean favorsAxe(){return shield>.45;}
    boolean punish(){return eating || withdraw>.58;}
    boolean weave(){return lateral>.12;}
    Vec3 predict(LivingEntity foe,double ticks){
        return foe.position().add(velocity.scale(Math.clamp(ticks*SPEED,0,8)));
    }
}
