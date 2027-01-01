package app.anibrave;

/** Maths of the speed slider: even spacing per doubling (1× in the middle), 0.05 steps, snapping breakpoints. */
final class SpeedScale {
    static final double MIN=.25, MAX=4, STEP=.05;
    static final double[] STOPS={.25,.5,.75,1,1.25,1.5,1.75,2,2.5,3,4};
    /** How close to a breakpoint, as a share of the track, a drag is pulled onto it. */
    private static final double PULL=.012;

    static double clamp(double rate){return Math.max(MIN,Math.min(MAX,rate));}
    static double round(double rate){return Math.round(clamp(rate)*100)/100d;}
    static double position(double rate){return Math.log(clamp(rate)/MIN)/Math.log(MAX/MIN);}
    static double at(double position){
        double p=Math.max(0,Math.min(1,position));
        for(double stop:STOPS)if(Math.abs(position(stop)-p)<=PULL)return stop;
        return round(Math.round(MIN*Math.pow(MAX/MIN,p)/STEP)*STEP);
    }
    /** One 0.05 step; a value between steps (set by a website) first moves onto the next one. */
    static double nudge(double rate,int direction){
        double steps=rate/STEP;
        double next=direction>0?Math.floor(steps+1e-6)+1:Math.ceil(steps-1e-6)-1;
        return round(next*STEP);
    }
    static boolean isStop(double rate){for(double stop:STOPS)if(Math.abs(stop-rate)<.001)return true;return false;}
    static String label(double rate){
        return String.format(java.util.Locale.ROOT,"%.2f",rate).replaceAll("0+$","").replaceAll("\\.$","")+"×";
    }
    private SpeedScale(){}
}
