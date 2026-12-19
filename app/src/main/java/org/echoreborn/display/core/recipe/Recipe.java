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
