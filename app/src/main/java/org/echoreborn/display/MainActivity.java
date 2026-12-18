package org.echoreborn.display;
import android.app.*; import android.os.*; import android.graphics.Color; import android.view.*; import android.widget.*; import java.text.SimpleDateFormat; import java.util.*;
public class MainActivity extends Activity {
 Handler handler=new Handler(); LinearLayout root; TextView clock,date; int phase=-1; 
 int[] bg={0xffded6c8,0xff242622,0xff29231e,0xff080808}, fg={0xff48443b,0xffebe5d9,0xffe1c5a2,0xff766451};
 Runnable tick=new Runnable(){public void run(){int h=Calendar.getInstance().get(Calendar.HOUR_OF_DAY);int p=h<6||h>=22?3:h<10?0:h<17?1:2;if(p!=phase){phase=p;root.setBackgroundColor(bg[p]);clock.setTextColor(fg[p]);date.setTextColor(fg[p]);} Date now=new Date();clock.setText(new SimpleDateFormat("HH:mm",Locale.getDefault()).format(now));date.setText(new SimpleDateFormat("EEEE, d MMMM",Locale.getDefault()).format(now));handler.postDelayed(this,1000);}};
 public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);getWindow().getDecorView().setSystemUiVisibility(5894);root=new LinearLayout(this);root.setOrientation(1);root.setGravity(Gravity.CENTER);clock=new TextView(this);clock.setTextSize(84);clock.setGravity(Gravity.CENTER);clock.setTypeface(android.graphics.Typeface.create("sans-serif-light",0));date=new TextView(this);date.setTextSize(18);date.setGravity(Gravity.CENTER);root.addView(clock);root.addView(date);setContentView(root);}
 protected void onResume(){super.onResume();handler.removeCallbacks(tick);handler.post(tick);} protected void onPause(){handler.removeCallbacks(tick);super.onPause();}
}
