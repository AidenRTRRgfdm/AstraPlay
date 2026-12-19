package dev.astraplay;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Color a legacy Creative height map without changing any block positions. */
final class CreativePalette {
    private CreativePalette(){}

    // The order here matches the paint IDs in BuildSupply.
    private static final List<String> NAMES=List.of("white","orange","magenta","light blue","yellow",
            "lime","pink","gray","light gray","cyan","purple","blue","brown","green","red","black",
            "stone bricks","oak planks","glass","oak log","spruce planks","bricks","cobblestone","gold","glowstone");
    private static final Pattern NAME=Pattern.compile("\\b(?:"+String.join("|",NAMES)+
            "|wooden|wood|oak|spruce|stone|golden)\\b");
    private static final Pattern SINGLE=Pattern.compile(
            "\\b(?:monochrome|solid|entirely|only|pure|single color|one color|one material|all (?="+NAME+"))\\b");

    private record Scheme(int body,int trim,int base,int accent){}

    private static Scheme scheme(String request){
        String text=request==null?"":request.toLowerCase(Locale.ROOT).replace("grey","gray")
                .replace("colour","color").replaceAll("[ _-]+"," ");
        var named=new ArrayList<Integer>();
        var matches=NAME.matcher(text);
        while(matches.find()){
            int id=switch(matches.group()){
                case "stone"->17;
                case "wooden","wood","oak"->18;
                case "spruce"->21;
                case "golden"->24;
                default->NAMES.indexOf(matches.group())+1;
            };
            if(!named.contains(id))named.add(id);
        }
        if(named.isEmpty()){
            // Oak with a dark spruce border, stone footing and corner lights.
            if(SINGLE.matcher(text).find())return new Scheme(17,17,17,17);
            return new Scheme(18,21,17,25);
        }
        int body=named.getFirst();
        if(named.size()>1){
            int trim=named.get(1);
            return new Scheme(body,trim,named.size()>3?named.get(3):trim,named.size()>2?named.get(2):body);
        }
        if(body>16 || SINGLE.matcher(text).find())return new Scheme(body,body,body,body);
        // Contrast dark concrete with a pale trim and light concrete with spruce.
        int trim=switch(body){case 8,11,12,13,14,16->1;default->21;};
        return new Scheme(body,trim,17,24);
    }

    static Blueprint decorate(Blueprint plain,String request){
        if(plain==null || plain.painted() || plain.material!=Blueprint.Material.ANY ||
                plain.kind!=Blueprint.Kind.CUSTOM && plain.kind!=Blueprint.Kind.PLATFORM &&
                plain.kind!=Blueprint.Kind.WALL)return plain;
        var p=scheme(request);
        int width=plain.width,depth=plain.depth,area=width*depth;
        byte[] heights=plain.columns(),cells=new byte[area*plain.height];
        int first=-1,last=-1;
        boolean body=false,detail=false;
        for(int i=0;i<area;i++){
            int x=i%width,z=i/width,h=heights[i];
            for(int y=0;y<h;y++){
                // Follow the silhouette of each layer, including cutouts and steps.
                boolean side=x==0 || x==width-1 || heights[i-1]<=y || heights[i+1]<=y;
                boolean end=z==0 || z==depth-1 || heights[i-width]<=y || heights[i+width]<=y;
                int id=p.body;
                if(plain.height==1){
                    if(width<=2 && depth<=2)id=(x+z)%2==0?p.body:p.trim;
                    else if(width<=2 || depth<=2){
                        int along=width>=depth?x:z;
                        if(along==0 || along==Math.max(width,depth)-1)id=p.trim;
                        else if(along%5==0)id=p.accent;
                    }else if(side && end)id=p.accent;
                    else if(side || end)id=p.trim;
                    else if(width>=9 && depth>=9 && (x==1 || x==width-2) && (z==1 || z==depth-2))id=p.base;
                }else if(y==0 && h>=3)id=p.base;
                else if(y==h-1 && (side || end))id=side && end?p.accent:p.trim;
                else if(y>1 && side && end)id=p.trim;
                int index=y*area+i;
                cells[index]=(byte)id;
                if(first<0)first=index;
                last=index;
                body|=id==p.body;
                detail|=id!=p.body;
            }
        }
        // Even a one-block design should show its requested color. Thin paths
        // and isolated posts can otherwise consist entirely of corner blocks.
        if(!body)cells[first]=(byte)p.body;
        if(!detail && first!=last)cells[last]=(byte)p.trim;
        return Blueprint.restoreVoxels(plain.kind,plain.material,width,depth,cells);
    }
}
