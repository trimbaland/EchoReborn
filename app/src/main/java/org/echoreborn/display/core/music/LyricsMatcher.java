package org.echoreborn.display.core.music;

import org.echoreborn.display.core.util.Json;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
    /** The same song, whatever each side says about guests, remasters or "Official Video". */
    static boolean sameTitle(String a,String b){return same(a,b)||same(YouTube.plainTitle(a),YouTube.plainTitle(b));}
    /** "Beatles" and "The Beatles", or one of several credited artists. */
    static boolean sameArtist(String a,String b){
        if(same(a,b))return true;
        String x=bare(a),y=bare(b);if(x.isEmpty()||y.isEmpty())return false;
        return x.equals(y)||credited(a).contains(y)||credited(b).contains(x);
    }
    private static String bare(String s){return normalized(s).replaceFirst("^the (?=.)","");}
    private static Set<String> credited(String s){
        Set<String> out=new HashSet<>();
        if(s!=null)for(String one:s.split("(?i)\\s*[,&/;+]\\s*|\\s+(?:x|y|and|feat\\.?|ft\\.?|featuring|with|con)\\s+"))out.add(bare(one));
        out.remove("");return out;
    }
    /** The first name credited, for a wider search when all of them together find nothing. */
    public static String firstArtist(String s){
        String[] all=s.split("(?i)\\s*[,&/;+]\\s*|\\s+(?:x|feat\\.?|ft\\.?|featuring)\\s+");
        return all.length==0||all[0].trim().isEmpty()?s:all[0].trim();
    }
    private static boolean song(TrackState track,Map<String,Object> item){
        return item!=null&&sameTitle(track.title,Json.str(item.get("trackName")))&&sameArtist(track.artist,Json.str(item.get("artistName")))
                &&!Boolean.TRUE.equals(item.get("instrumental"));
    }
    /** Several people send in the same words with small differences; those are not a doubt about which song it is. */
    private static boolean alike(Map<String,Object> a,Map<String,Object> b){
        Set<String> x=vocabulary(a),y=vocabulary(b),both=new HashSet<>(x);both.retainAll(y);
        int all=x.size()+y.size()-both.size();
        return all>0&&both.size()>=0.6*all;
    }
    private static Set<String> vocabulary(Map<String,Object> item){
        String s=Json.str(item.get("plainLyrics"));
        if(s==null||s.isEmpty()){s=Json.str(item.get("syncedLyrics"));s=s==null?"":s.replaceAll("\\[[^\\]]*\\]"," ");}
        Set<String> w=new HashSet<>(Arrays.asList(normalized(s).split(" ")));w.remove("");return w;
    }
    /** An entry of the same length as what is playing, so its times can be used as they are. */
    public static Map<String,Object> choose(TrackState track,List<Object> results){
        if(results==null||!track.canLookupLyrics())return null;
        Map<String,Object> best=null;double bestScore=Double.POSITIVE_INFINITY;
        boolean ambiguous=false;
        for(int i=0;i<Math.min(20,results.size());i++){
            Map<String,Object> item=Json.obj(results.get(i));if(!song(track,item))continue;
            String synced=Json.str(item.get("syncedLyrics")),plain=Json.str(item.get("plainLyrics"));
            if((synced==null||synced.isEmpty())&&(plain==null||plain.isEmpty()))continue;
            Object value=item.get("duration");double duration=value instanceof Number?((Number)value).doubleValue():0;
            boolean album=same(track.album,Json.str(item.get("albumName")));
            if(track.durationMs>0){
                if(duration<=0||Math.abs(track.durationMs/1000.0-duration)>3.0)continue;
            }else if(!album)continue; // without duration require the same album
            double score=(album?0:10)+(track.durationMs>0?Math.abs(track.durationMs/1000.0-duration):0)+(synced==null||synced.isEmpty()?20:0);
            if(score<bestScore-0.0001){best=item;bestScore=score;ambiguous=false;}
            else if(Math.abs(score-bestScore)<0.0001&&best!=null
                    &&(!java.util.Objects.equals(best.get("syncedLyrics"),item.get("syncedLyrics"))||
                       !java.util.Objects.equals(best.get("plainLyrics"),item.get("plainLyrics")))
                    &&!alike(best,item))ambiguous=true;
        }
        return ambiguous?null:best;
    }
    /**
     * Timed words from another edit of the same song, the nearest in length. A video with
     * an intro sings them at the same pace but starts elsewhere, so their times mean
     * nothing until someone has said which line is being sung.
     */
    public static Map<String,Object> otherEdit(TrackState track,List<Object> results){
        if(results==null||!track.hasTrack())return null;
        Map<String,Object> best=null;double nearest=Double.POSITIVE_INFINITY;
        for(int i=0;i<Math.min(20,results.size());i++){
            Map<String,Object> item=Json.obj(results.get(i));
            if(!song(track,item)||Lrc.parse(Json.str(item.get("syncedLyrics"))).lines.isEmpty())continue;
            Object value=item.get("duration");
            double gap=value instanceof Number?Math.abs(track.durationMs/1000.0-((Number)value).doubleValue()):1e6;
            if(gap<nearest){best=item;nearest=gap;}
        }
        return best;
    }
    /** Words without timing for the same song and artist when only another edit is listed. */
    public static String wordsOnly(TrackState track,List<Object> results){
        if(results==null||!track.hasTrack())return null;
        for(int i=0;i<Math.min(20,results.size());i++){
            Map<String,Object> item=Json.obj(results.get(i));
            if(!song(track,item))continue;
            String plain=Json.str(item.get("plainLyrics"));
            if(plain!=null&&!plain.trim().isEmpty())return plain;
        }
        return null;
    }
}
