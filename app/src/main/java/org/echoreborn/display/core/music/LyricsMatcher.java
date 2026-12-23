package org.echoreborn.display.core.music;

import org.echoreborn.display.core.util.Json;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.text.Normalizer;

/** Conservative fallback, never substitutes a different song, live version or cover. */
public final class LyricsMatcher {
    private LyricsMatcher(){}
    public static String normalized(String s){
        return s==null?"":Normalizer.normalize(s,Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+"," ").trim();
    }
    public static boolean same(String a,String b){return !normalized(a).isEmpty()&&normalized(a).equals(normalized(b));}
    public static Map<String,Object> choose(TrackState track,List<Object> results){
        if(results==null||!track.canLookupLyrics())return null;
        Map<String,Object> best=null;double bestScore=Double.POSITIVE_INFINITY;
        boolean ambiguous=false;
        for(int i=0;i<Math.min(20,results.size());i++){
            Map<String,Object> item=Json.obj(results.get(i));if(item==null)continue;
            if(!same(track.title,Json.str(item.get("trackName")))||!same(track.artist,Json.str(item.get("artistName"))))continue;
            if(Boolean.TRUE.equals(item.get("instrumental")))continue;
            String synced=Json.str(item.get("syncedLyrics")),plain=Json.str(item.get("plainLyrics"));
            if((synced==null||synced.isEmpty())&&(plain==null||plain.isEmpty()))continue;
            Object value=item.get("duration");double duration=value instanceof Number?((Number)value).doubleValue():0;
            boolean album=same(track.album,Json.str(item.get("albumName")));
            if(track.durationMs>0){
                if(duration<=0||Math.abs(track.durationMs/1000.0-duration)>3.0)continue;
            }else if(!album)continue; // without duration require the same album
            double score=(album?0:10)+(track.durationMs>0?Math.abs(track.durationMs/1000.0-duration):0)+(synced==null||synced.isEmpty()?0.25:0);
            if(score<bestScore-0.0001){best=item;bestScore=score;ambiguous=false;}
            else if(Math.abs(score-bestScore)<0.0001&&best!=null
                    &&(!java.util.Objects.equals(best.get("syncedLyrics"),item.get("syncedLyrics"))||
                       !java.util.Objects.equals(best.get("plainLyrics"),item.get("plainLyrics"))))ambiguous=true;
        }
        return ambiguous?null:best;
    }
    /** Words without timing for the same song and artist when only another edit is listed. */
    public static String wordsOnly(TrackState track,List<Object> results){
        if(results==null||!track.hasTrack())return null;
        for(int i=0;i<Math.min(20,results.size());i++){
            Map<String,Object> item=Json.obj(results.get(i));
            if(item==null||!same(track.title,Json.str(item.get("trackName")))||!same(track.artist,Json.str(item.get("artistName"))))continue;
            String plain=Json.str(item.get("plainLyrics"));
            if(plain!=null&&!plain.trim().isEmpty()&&!Boolean.TRUE.equals(item.get("instrumental")))return plain;
        }
        return null;
    }
}
