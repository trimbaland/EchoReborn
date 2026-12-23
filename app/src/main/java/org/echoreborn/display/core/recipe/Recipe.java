package org.echoreborn.display.core.recipe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Versioned, human-copyable text format. Never interprets recipe text as commands. */
public final class Recipe {
    public final String title, language, serves, source;
    public final List<String> ingredients, steps;
    private Recipe(String title,String lang,String serves,List<String> ingredients,List<String> steps,String source) {
        this.title=title;this.language=lang;this.serves=serves;this.source=source;
        this.ingredients=Collections.unmodifiableList(ingredients);this.steps=Collections.unmodifiableList(steps);
    }
    private static final int MAX_ITEM=160,MAX_STEP=500;
    /** From parts, such as those the assistant supplies. Long steps are divided; anything beyond the limits is dropped. */
    public static Recipe of(String title,String language,String serves,List<String> ingredients,List<String> steps){
        List<String> items=new ArrayList<>(),parts=new ArrayList<>();
        for(String i:ingredients){String t=tidy(i);if(!t.isEmpty()&&items.size()<60)items.add(cut(t,MAX_ITEM));}
        for(String step:steps)for(String t:split(tidy(step)))if(!t.isEmpty()&&parts.size()<40)parts.add(t);
        String name=cut(tidy(title),100),people=cut(tidy(serves),30),lang="es".equals(language)?"es":"en";
        if(name.isEmpty())name=lang.equals("es")?"Receta":"Recipe";
        if(people.isEmpty())people="—";
        if(items.isEmpty()||parts.isEmpty())throw new IllegalArgumentException("A recipe needs ingredients and steps");
        StringBuilder b=new StringBuilder("ECHO RECIPE 1\nTitle: ").append(name).append("\nLanguage: ").append(lang).append("\nServes: ").append(people).append("\nIngredients:");
        for(String i:items)b.append("\n- ").append(i);
        b.append("\nSteps:");
        for(int i=0;i<parts.size();i++)b.append('\n').append(i+1).append(". ").append(parts.get(i));
        return parse(b.toString());
    }
    private static String tidy(String s){return s==null?"":s.replaceAll("[\\p{Cntrl}\\s\\u00a0]+"," ").trim();}
    private static String cut(String s,int most){return s.length()<=most?s:s.substring(0,most-1).trim()+"…";}
    /** Divides a long step at the ends of its sentences, so each part fits on the screen. */
    private static List<String> split(String step){
        List<String> out=new ArrayList<>();String line="";
        if(step.length()<=MAX_STEP)return Collections.singletonList(step);
        for(String part:step.split("(?<=[.!?;])\\s+")){
            while(part.length()>MAX_STEP){int at=part.lastIndexOf(' ',MAX_STEP);if(at<1)at=MAX_STEP;if(!line.isEmpty()){out.add(line);line="";}out.add(part.substring(0,at).trim());part=part.substring(at).trim();}
            if(!line.isEmpty()&&line.length()+1+part.length()>300){out.add(line);line=part;}else line=line.isEmpty()?part:line+" "+part;
        }
        if(!line.isEmpty())out.add(line);
        return out;
    }
    public static Recipe parse(String raw) {
        if(raw==null||raw.length()>24000) throw new IllegalArgumentException("Recipe is too large");
        String text=raw.trim();
        String[] lines=text.split("\\r\\n|\\r|\\n");
        if(lines.length==0||!lines[0].trim().equals("ECHO RECIPE 1"))
            throw new IllegalArgumentException("Start with ECHO RECIPE 1");
        String title="",lang="",serves="";int section=0;
        List<String> ingredients=new ArrayList<>(),steps=new ArrayList<>();
        for(int n=1;n<lines.length;n++){
            String line=lines[n].trim();if(line.isEmpty())continue;
            if(line.equalsIgnoreCase("Ingredients:")){if(section!=0)throw new IllegalArgumentException("Unexpected Ingredients section");section=1;continue;}
            if(line.equalsIgnoreCase("Steps:")){if(section!=1)throw new IllegalArgumentException("Ingredients must come first");section=2;continue;}
            if(section==0){
                if(line.startsWith("Title:")&&title.isEmpty())title=line.substring(6).trim();
                else if(line.startsWith("Language:")&&lang.isEmpty())lang=line.substring(9).trim().toLowerCase(Locale.ROOT);
                else if(line.startsWith("Serves:")&&serves.isEmpty())serves=line.substring(7).trim();
                else throw new IllegalArgumentException("Unrecognised recipe field");
            }else if(section==1){
                if(!line.startsWith("- "))throw new IllegalArgumentException("Start each ingredient with -");
                String item=line.substring(2).trim();
                if(item.isEmpty()||item.length()>160||ingredients.size()>=60)throw new IllegalArgumentException("Invalid ingredient");
                ingredients.add(item);
            }else{
                String prefix=(steps.size()+1)+". ";
                if(!line.startsWith(prefix))throw new IllegalArgumentException("Number each step in sequence");
                String step=line.substring(prefix.length()).trim();
                if(step.isEmpty()||step.length()>500||steps.size()>=40)throw new IllegalArgumentException("Keep steps short (maximum 500 characters)");
                steps.add(step);
            }
        }
        if(title.isEmpty()||title.length()>100||serves.isEmpty()||serves.length()>30||(!lang.equals("en")&&!lang.equals("es"))||ingredients.isEmpty()||steps.isEmpty())
            throw new IllegalArgumentException("Include Title, Language (en/es), Serves, Ingredients and Steps");
        return new Recipe(title,lang,serves,ingredients,steps,text);
    }
}
