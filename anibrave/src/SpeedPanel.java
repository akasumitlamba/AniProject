package app.anibrave;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import android.widget.*;

/** Playback speed: a slider with breakpoints, and − / + for exact 0.05 steps. Changes apply as they are made. */
final class SpeedPanel {
    interface Change {void set(double rate);}
    private static final int SURFACE=0xff1d2027,RAISED=0xff2e3139,ACCENT=0xffa8c7fa,ON_ACCENT=0xff062e6f,TEXT=0xffe3e2e9,DIM=0xffa9acb8;
    private static final double[] QUICK={1,1.25,1.5,1.75,2};
    private static final Typeface MEDIUM=Typeface.create("sans-serif-medium",Typeface.NORMAL);

    private final Context context;private final Change change;
    private double rate;private TextView value;private Slider slider;private TextView[] quick;private View less,more;
    private SpeedPanel(Context context,double rate,Change change){this.context=context;this.rate=rate;this.change=change;}

    /** @param problem shown under the title when page controls aren't working, otherwise null */
    static void show(Activity activity,String site,double rate,String problem,Change change){
        SpeedPanel panel=new SpeedPanel(activity,rate,change);
        Dialog dialog=new Dialog(activity,android.R.style.Theme_Material_Dialog);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(panel.build(site,problem));dialog.setCanceledOnTouchOutside(true);
        Window window=dialog.getWindow();
        if(window!=null){
            window.setBackgroundDrawable(new ColorDrawable(0));window.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            WindowManager.LayoutParams p=window.getAttributes();
            // Low and lightly dimmed, so the video stays visible while its speed changes.
            p.width=Math.min(activity.getResources().getDisplayMetrics().widthPixels-panel.dp(24),panel.dp(520));
            p.y=panel.dp(20);p.dimAmount=.25f;window.setAttributes(p);
        }
        dialog.show();
    }
    private int dp(float v){return Math.round(v*context.getResources().getDisplayMetrics().density);}
    private TextView text(String s,float size,int color){TextView t=new TextView(context);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    private Drawable shape(int color,float radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));
        GradientDrawable mask=new GradientDrawable();mask.setColor(-1);mask.setCornerRadius(dp(radius));
        return new RippleDrawable(ColorStateList.valueOf(0x33ffffff),d,mask);
    }

    private View build(String site,String problem){
        LinearLayout root=new LinearLayout(context);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(24),dp(20),dp(24),dp(22));
        GradientDrawable surface=new GradientDrawable();surface.setColor(SURFACE);surface.setCornerRadius(dp(28));root.setBackground(surface);

        LinearLayout header=new LinearLayout(context);header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles=new LinearLayout(context);titles.setOrientation(LinearLayout.VERTICAL);
        TextView title=text("Playback speed",16,TEXT);title.setTypeface(MEDIUM);titles.addView(title);
        TextView host=text(site,13,DIM);host.setSingleLine();host.setEllipsize(android.text.TextUtils.TruncateAt.END);titles.addView(host);
        header.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        value=text("",34,TEXT);value.setTypeface(MEDIUM);value.setFontFeatureSettings("tnum");header.addView(value);
        root.addView(header);
        if(problem!=null){TextView warn=text(problem,12.5f,0xffffb4ab);warn.setPadding(0,dp(6),0,0);root.addView(warn);}

        LinearLayout row=new LinearLayout(context);row.setGravity(Gravity.CENTER_VERTICAL);
        less=stepper("−","Slower by 0.05",-1);more=stepper("+","Faster by 0.05",1);
        slider=new Slider(context);
        row.addView(less,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout.LayoutParams middle=new LinearLayout.LayoutParams(0,dp(68),1);middle.leftMargin=middle.rightMargin=dp(6);
        row.addView(slider,middle);row.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout.LayoutParams rowParams=new LinearLayout.LayoutParams(-1,-2);rowParams.topMargin=dp(14);root.addView(row,rowParams);

        LinearLayout chips=new LinearLayout(context);quick=new TextView[QUICK.length];
        for(int i=0;i<QUICK.length;i++){
            double choice=QUICK[i];TextView chip=text(choice==1?"Normal":SpeedScale.label(choice),14,TEXT);
            chip.setGravity(Gravity.CENTER);chip.setTypeface(MEDIUM);chip.setFocusable(true);
            chip.setContentDescription(choice==1?"Normal speed":SpeedScale.label(choice));
            chip.setOnClickListener(v->{move(choice);change.set(rate);});
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(40),1);if(i>0)p.leftMargin=dp(8);
            chips.addView(chip,p);quick[i]=chip;
        }
        LinearLayout.LayoutParams chipParams=new LinearLayout.LayoutParams(-1,-2);chipParams.topMargin=dp(14);root.addView(chips,chipParams);
        move(rate);return root;
    }

    /** Tap for one step; hold to keep going, saving once on release. */
    private View stepper(String symbol,String label,int direction){
        TextView button=text(symbol,24,TEXT);button.setGravity(Gravity.CENTER);button.setIncludeFontPadding(false);
        button.setBackground(shape(RAISED,24));button.setContentDescription(label);button.setFocusable(true);
        button.setOnClickListener(v->{move(SpeedScale.nudge(rate,direction));change.set(rate);});
        Handler handler=new Handler(Looper.getMainLooper());
        Runnable repeat=new Runnable(){@Override public void run(){
            if(!button.isPressed()||!button.isAttachedToWindow()){change.set(rate);return;}
            move(SpeedScale.nudge(rate,direction));button.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);handler.postDelayed(this,110);
        }};
        button.setOnLongClickListener(v->{handler.post(repeat);return true;});
        return button;
    }
    private void move(double next){
        rate=SpeedScale.clamp(next);String label=SpeedScale.label(rate);value.setText(label);slider.setContentDescription("Playback speed "+label);slider.invalidate();
        less.setAlpha(rate<=SpeedScale.MIN?.4f:1);more.setAlpha(rate>=SpeedScale.MAX?.4f:1);
        for(int i=0;i<quick.length;i++){
            boolean on=Math.abs(QUICK[i]-rate)<.001;quick[i].setBackground(shape(on?ACCENT:RAISED,20));quick[i].setTextColor(on?ON_ACCENT:TEXT);quick[i].setSelected(on);
        }
    }

    private final class Slider extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);private boolean dragging;
        private final double[] marked={.25,.5,1,1.5,2,3,4};
        Slider(Context c){super(c);setFocusable(true);}
        private float inset(){return dp(14);}
        private float x(double r){return inset()+(float)SpeedScale.position(r)*(getWidth()-2*inset());}
        @Override protected void onDraw(Canvas canvas){
            float y=dp(26),end=getWidth()-inset(),thumb=x(rate),half=dp(3);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xff444852);canvas.drawRoundRect(inset()-half,y-half,end+half,y+half,half,half,paint);
            paint.setColor(ACCENT);canvas.drawRoundRect(inset()-half,y-half,thumb,y+half,half,half,paint);
            for(double stop:SpeedScale.STOPS){
                float at=x(stop);if(Math.abs(at-thumb)<dp(12))continue;
                paint.setColor(at<thumb?ON_ACCENT:0xffc4c6d0);canvas.drawCircle(at,y,dp(1.6f),paint);
            }
            paint.setColor(0x33a8c7fa);if(dragging)canvas.drawCircle(thumb,y,dp(20),paint);
            paint.setColor(ACCENT);canvas.drawCircle(thumb,y,dp(dragging?12:10),paint);
            paint.setTextSize(11.5f*getResources().getDisplayMetrics().scaledDensity);paint.setTextAlign(Paint.Align.CENTER);
            for(double mark:marked){
                boolean on=Math.abs(mark-rate)<.001;paint.setColor(on?TEXT:DIM);paint.setTypeface(on?MEDIUM:Typeface.DEFAULT);
                canvas.drawText(SpeedScale.label(mark),x(mark),dp(60),paint);
            }
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:dragging=true;getParent().requestDisallowInterceptTouchEvent(true);drag(e.getX());return true;
                case MotionEvent.ACTION_MOVE:drag(e.getX());return true;
                case MotionEvent.ACTION_UP:drag(e.getX());performClick();
                case MotionEvent.ACTION_CANCEL:dragging=false;invalidate();change.set(rate);return true;
            }
            return super.onTouchEvent(e);
        }
        @Override public boolean performClick(){super.performClick();return true;}
        private void drag(float at){
            double next=SpeedScale.at((at-inset())/(getWidth()-2*inset()));
            if(Math.abs(next-rate)<.0001){invalidate();return;}
            if(SpeedScale.isStop(next))performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            move(next);
        }
        @Override public boolean onKeyDown(int key,KeyEvent e){
            int d=key==KeyEvent.KEYCODE_DPAD_RIGHT?1:key==KeyEvent.KEYCODE_DPAD_LEFT?-1:0;
            if(d==0)return super.onKeyDown(key,e);
            move(SpeedScale.nudge(rate,d));change.set(rate);return true;
        }
        @Override public CharSequence getAccessibilityClassName(){return SeekBar.class.getName();}
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
            super.onInitializeAccessibilityNodeInfo(info);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        }
        @Override public boolean performAccessibilityAction(int action,Bundle args){
            int d=action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD?1:action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD?-1:0;
            if(d==0)return super.performAccessibilityAction(action,args);
            move(SpeedScale.nudge(rate,d));change.set(rate);return true;
        }
    }
}
