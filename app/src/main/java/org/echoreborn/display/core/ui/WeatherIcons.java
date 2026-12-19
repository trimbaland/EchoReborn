package org.echoreborn.display.core.ui;

/** Original, low-cost line glyphs for Open-Meteo/WMO condition codes. */
final class WeatherIcons {
    private WeatherIcons(){}
    static void draw(Painter p,Integer code,boolean night,float cx,float cy,float size,int ink,int sun){
        float s=size/48f,sw=Math.max(1.7f,2.2f*s);
        if(code==null){p.line(cx-6*s,cy,cx+6*s,cy,sw,ink);return;}
        int c=code;
        if(c==0){clear(p,night,cx,cy,s,sw,sun);return;}
        if(c==1||c==2){
            clear(p,night,cx-8*s,cy-7*s,s*.69f,sw,sun);
            cloud(p,cx+4*s,cy+5*s,s*.77f,sw,ink);return;
        }
        if(c==45||c==48){for(int i=-1;i<=1;i++)p.line(cx-16*s,cy+i*9*s,cx+16*s,cy+i*9*s,sw,ink);return;}
        cloud(p,cx,cy-(c==3?0:6*s),s,sw,ink);
        if(c>=71&&c<=77||c==85||c==86){
            for(int i=-1;i<=1;i++)p.circle(cx+i*12*s,cy+16*s,2.1f*s,0,ink);
        }else if(c>=95&&c<=99){
            p.poly(new float[]{cx+1*s,cy+4*s,cx-5*s,cy+15*s,cx+3*s,cy+15*s,cx-1*s,cy+24*s},false,sw,sun);
        }else if(c!=3)for(int i=-1;i<=1;i++)p.line(cx+i*10*s,cy+10*s,cx+(i*10-3)*s,cy+18*s,sw,ink);
    }
    private static void clear(Painter p,boolean night,float cx,float cy,float s,float sw,int ink){
        if(night){p.arc(cx,cy,13*s,35,275,sw,ink);p.arc(cx+6*s,cy-5*s,11*s,100,141,sw,ink);return;}
        p.circle(cx,cy,9*s,sw,ink);
        for(int i=0;i<8;i++){double a=i*Math.PI/4;p.line(cx+(float)Math.cos(a)*14*s,cy+(float)Math.sin(a)*14*s,
                cx+(float)Math.cos(a)*20*s,cy+(float)Math.sin(a)*20*s,sw,ink);}
    }
    private static void cloud(Painter p,float cx,float cy,float s,float sw,int ink){
        p.arc(cx-11*s,cy+2*s,8*s,95,190,sw,ink);
        p.arc(cx-2*s,cy-5*s,11*s,182,156,sw,ink);
        p.arc(cx+11*s,cy+3*s,8*s,245,205,sw,ink);
        p.line(cx-12*s,cy+10*s,cx+12*s,cy+10*s,sw,ink);
    }
}
