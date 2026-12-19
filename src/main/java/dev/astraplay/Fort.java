package dev.astraplay;

import java.util.ArrayList;
import java.util.List;
import static dev.astraplay.Blueprint.Kind;
import static dev.astraplay.Blueprint.Material;

/** Creative castles and watchtowers. The gate faces north (low Z). */
final class Fort {
    private static final int AIR=0,WHITE=1,GRAY=8,SILVER=9,CYAN=10,BLUE=12,RED=15,BLACK=16,
            STONE=17,OAK=18,GLASS=19,LOG=20,SPRUCE=21,BRICK=22,COBBLE=23,GOLD=24,LIGHT=25;
    private final List<int[]> boxes=new ArrayList<>();
    private final int n,last,mid,other,trim,roof,stripe,base;
    private final boolean timber;

    static Blueprint design(Blueprint original){return design(original,false);}
    static Blueprint design(Blueprint original,boolean defaultSize){
        if(original.painted() || original.kind!=Kind.CASTLE && original.kind!=Kind.TOWER)return original;
        boolean castle=original.kind==Kind.CASTLE;
        var fort=new Fort(defaultSize?(castle?17:9):original.width,original.material==Material.WOOD);
        if(castle)fort.castle();
        else fort.turret(0,0,fort.n,Math.min(15,6+fort.n/2),true);
        return Blueprint.painted(original.kind,original.material,fort.boxes);
    }

    private Fort(int size,boolean wood){
        n=size;last=n-1;mid=last/2;other=n/2;
        timber=wood;
        trim=wood?LOG:GRAY;
        roof=wood?RED:BLUE;
        stripe=wood?BRICK:CYAN;
        base=wood?SPRUCE:COBBLE;
    }

    private void put(int x,int y,int z,int paint){
        boxes.add(new int[]{x,y,z,x,y,z,paint});
    }
    private void box(int x,int y,int z,int x1,int y1,int z1,int paint){
        boxes.add(new int[]{x,y,z,x1,y1,z1,paint});
    }
    private int stone(int x,int y,int z){
        int fleck=Math.floorMod(x*23+y*17+z*31+x*z,19);
        if(timber)return fleck<3?SPRUCE:OAK;
        return fleck==0?SILVER:fleck<4?COBBLE:STONE;
    }

    private void castle(){
        int diameter=n<9?1:n<15?3:n<23?5:n<31?7:n<43?9:11;
        int inset=diameter/3,wall=3+diameter/3;
        int low=diameter,high=last-diameter;
        // Paved cross and a compass rose in the open courtyard.
        for(int x=0;x<n;x++)for(int z=0;z<n;z++){
            int a=Math.min(Math.abs(x-mid),Math.abs(x-other));
            int b=Math.min(Math.abs(z-mid),Math.abs(z-other));
            if(a<=1 || b<=1)put(x,0,z,a*b==0?OAK:base);
            if(n>=11 && a+b<=Math.min(4,mid-inset-1))
                put(x,0,z,a+b==0?GOLD:a*b==0?(a+b==1?WHITE:stripe):a+b==2?roof:STONE);
        }
        for(int i=low;i<=high;i++){
            int distance=Math.min(i-low,high-i);
            boolean post=distance%5==0;
            for(int side=0;side<4;side++){
                boolean alongX=side<2;
                int edge=side%2==0?inset:last-inset;
                int x=alongX?i:edge,z=alongX?edge:i;
                put(x,0,z,base);
                for(int y=1;y<=wall;y++){
                    int paint=post?trim:stone(x,y,z);
                    if(y==2 && (distance%5==2 || diameter==1 && i==mid))paint=GLASS;
                    if(y==wall)paint=SPRUCE;
                    put(x,y,z,paint);
                }
                // A timber walk behind a crenellated stone parapet.
                if(inset>0){
                    int inner=side%2==0?edge+1:edge-1;
                    put(alongX?i:inner,wall,alongX?inner:i,OAK);
                    if(post){
                        int out=side%2==0?edge-1:edge+1;
                        int px=alongX?i:out,pz=alongX?out:i;
                        box(px,0,pz,px,wall-2,pz,base);
                        put(px,wall-1,pz,LIGHT);
                    }
                }
                put(x,wall+1,z,stone(x,wall,z));
                if(distance%2==0)put(x,wall+2,z,post?base:stone(x,wall+2,z));
            }
        }
        for(int x:new int[]{0,n-diameter})for(int z:new int[]{0,n-diameter}){
            int height=wall+3+(z>0?2:0);
            if(diameter==1){
                box(x,0,z,x,height-1,z,base);
                put(x,height,z,roof);
                put(x,height+1,z,GOLD);
            }else turret(x,z,diameter,height,false);
        }
        gate(inset,wall,high-low+1);
        if(n>=15)hall(diameter,wall);
    }

    private void gate(int inset,int wall,int span){
        int lo=mid-(span>=5?1:0),hi=last-lo;
        int top=wall+1;
        // Recessed entry, raised portcullis, lit jambs and a gold keystone.
        for(int x:new int[]{lo-1,hi+1}){
            box(x,0,0,x,top+1,0,LOG);
            put(x,0,0,base);put(x,top-2,0,LIGHT);put(x,top+2,0,trim);
        }
        box(lo,1,0,hi,top-1,inset+1,AIR);
        box(lo,top,0,hi,top,0,SPRUCE);
        box(lo,top+1,0,hi,top+1,0,roof);
        box(mid,top+1,0,other,top+1,0,GOLD);
        for(int x=lo;x<=hi;x++)if(Math.min(x-lo,hi-x)%2==0)
            put(x,top-1,inset,BLACK);
    }

    // A raised great hall against the back wall, leaving the central route clear.
    private void hall(int diameter,int wall){
        int half=Math.min(7,mid-diameter);
        int lo=mid-half,hi=other+half,front=other+2,back=last-diameter/3;
        int eaves=wall+3;
        box(lo+1,0,front,hi-1,0,back-1,OAK);
        for(int x=lo+1;x<hi;x++){
            int rise=Math.min(x-lo,hi-x);
            int top=eaves+rise;
            for(int z:new int[]{front,back}){
                box(x,1,z,x,top-1,z,rise==1?LOG:WHITE);
                if(rise>1)box(x,wall+1,z,x,eaves-1,z,GLASS);
                put(x,wall,z,SPRUCE);
            }
            if(rise==1)for(int z=front+1;z<back;z++){
                box(x,1,z,x,eaves,z,z%3==0?LOG:stone(x,1,z));
                if(z%3!=0)box(x,2,z,x,3,z,GLASS);
            }
        }
        box(mid,1,front,other,3,front,AIR);
        box(mid,4,front,other,4,front,LIGHT);
        for(int x=lo;x<=hi;x++){
            int top=eaves+Math.min(x-lo,hi-x);
            box(x,top,front-1,x,top+1,back+1,roof);
            put(x,top+1,front-1,stripe);
        }
        box(mid,eaves+half+1,front-1,other,eaves+half+1,back+1,trim);
        put(mid,eaves+half+2,front-1,GOLD);
    }

    // Octagonal plan with an inset shaft, arrow slits, flared corbels and a
    // steep ribbed cap. Distances to the outer faces also work at even widths.
    private void turret(int ox,int oz,int width,int cornice,boolean single){
        int edge=width-1,r=edge/2,cut=width/4,inset=width>=5?1:0;
        int height=Math.min(11,2+2*r);
        for(int i=0;i<width;i++)for(int j=0;j<width;j++){
            int x=ox+i,z=oz+j;
            int a=Math.min(i,edge-i),b=Math.min(j,edge-j);
            if(a+b<cut)continue;
            int ring=Math.min(Math.min(a,b),a+b-cut);
            boolean rib=a+b==cut || a==b;
            boolean slit=Math.max(a,b)==r || width>=13 && Math.max(a,b)%4==0;
            put(x,0,z,ring>inset?OAK:base);
            if(ring==inset){
                for(int y=1;y<cornice;y++){
                    int color=stone(x,y,z);
                    if(y==1 || y==cornice-1)color=base;
                    else if(rib)color=LOG;
                    else if(y%4==0)color=trim;
                    else if(slit)color=y%4==1?LIGHT:GLASS;
                    put(x,y,z,color);
                }
            }else if(ring<inset){
                if(rib || slit)put(x,1,z,base);
                if(!slit)put(x,cornice-1,z,trim);
            }
            put(x,cornice,z,ring==0?trim:OAK);
            int low=cornice+1+ring*height/(r+1);
            int high=cornice+1+(ring+1)*height/(r+1);
            box(x,low,z,x,high,z,rib || ring==2 && r>3?stripe:roof);
        }
        int cx=ox+r,cz=oz+r,peak=cornice+height+1;
        if(single){
            box(cx,1,oz,ox+edge-r,3,oz+inset+1,AIR);
            for(int x:new int[]{cx-1,ox+edge-r+1}){
                box(x,1,oz,x,3,oz,LOG);put(x,3,oz,LIGHT);
            }
            box(cx-1,4,oz,ox+edge-r+1,4,oz,SPRUCE);
        }else if(width>=5){
            int inner=oz==0?oz+edge-inset:oz;
            box(cx,1,inner,cx,3,inner+inset,AIR);
        }
        // The gold banner curls inward at the right hand plot boundary.
        int dir=cx+2<n?1:-1;
        box(cx,peak,cz,cx,peak+3,cz,LOG);
        put(cx,peak+4,cz,GOLD);
        put(cx+dir,peak+3,cz,GOLD);put(cx+dir,peak+2,cz,GOLD);
        put(cx+2*dir,peak+2,cz,GOLD);
    }
}
