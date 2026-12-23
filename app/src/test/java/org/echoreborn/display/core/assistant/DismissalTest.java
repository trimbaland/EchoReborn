package org.echoreborn.display.core.assistant;

import org.junit.Test;
import static org.junit.Assert.*;

public class DismissalTest {
    @Test public void ordinaryGoodbyesInBothLanguages(){
        for(String s:new String[]{"Thanks","Thank you","Thanks!","Gracias","Vale, gracias","Ok thanks","That's all","That's it","Nothing","Never mind",
                "Go away","Goodbye","Bye","Bye bye","Adiós","Ya está","Nada","Nada, gracias","Déjalo","Cállate","Ok thanks Pepe","Vale gracias Pepe",
                "Great, thank you Pepe","Thanks Peppa","Thanks Pepé","Thanks Peppy","Gracias Pepa","No, that's all, thanks","Eso es todo, gracias",
                "Perfecto, muchas gracias","No thanks","No, gracias","Stop listening","Olvídalo, Pepe","Cheers"})
            assertTrue(s,Dismissal.matches(s,false,false));
    }
    @Test public void neverSwallowsARequest(){
        for(boolean later:new boolean[]{false,true})for(String s:new String[]{"Stop the music","Stop music","Para la música","Cancel the timer","Cancela el temporizador","Pepe",
                "Hey Pepe","Thanks Pepe, can you play Toxic","Thanks, and set a timer","Para mañana qué tiempo hace","Goodbye Yellow Brick Road",
                "Play Gracias a la vida","Nothing Compares 2 U","Close the blinds","Add nothing to the list","What does gracias mean","Say goodbye in French",""})
            assertFalse(s,Dismissal.matches(s,later,false));
    }
    @Test public void stopAndOkOnlyCloseOnceAnswered(){
        for(String s:new String[]{"Stop","Cancel","Para","Basta","Ok","Vale","Great","No","Perfecto"}){
            assertFalse(s,Dismissal.matches(s,false,false));
            assertTrue(s,Dismissal.matches(s,true,false));
        }
    }
    @Test public void yesToAQuestionIsAnAnswer(){
        for(String s:new String[]{"Ok","Vale","Yes please","Great","Vale, gracias","Bueno, vale"})assertFalse(s,Dismissal.matches(s,true,true));
        for(String s:new String[]{"No","No thanks","No, gracias","Nada","Nothing, thanks","Bye"})assertTrue(s,Dismissal.matches(s,true,true));
    }
}
