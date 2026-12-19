package org.echoreborn.display.core.recipe;

/** State is kept separate from the recipe and never advances without an explicit action. */
public final class CookSession {
    private Recipe recipe;
    private int index;
    public Recipe recipe(){return recipe;}
    public int index(){return index;}
    public void load(Recipe value,int step) {recipe=value;index=value==null?0:Math.max(0,Math.min(step,value.steps.size()-1));}
    public boolean next(){if(recipe==null||index+1>=recipe.steps.size())return false;index++;return true;}
    public boolean previous(){if(recipe==null||index==0)return false;index--;return true;}
    public void restart(){index=0;}
    public String current(){return recipe==null?"":recipe.steps.get(index);}
}
