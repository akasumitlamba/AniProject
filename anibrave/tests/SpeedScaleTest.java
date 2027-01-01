package app.anibrave;
public final class SpeedScaleTest {
    static void near(double a,double b,String why){if(Math.abs(a-b)>1e-9)throw new AssertionError(why+": "+a+" != "+b);}
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args){
        near(SpeedScale.position(.25),0,"start");near(SpeedScale.position(1),.5,"1x is centred");near(SpeedScale.position(4),1,"end");
        for(double stop:SpeedScale.STOPS){near(SpeedScale.at(SpeedScale.position(stop)),stop,"stop reachable");near(SpeedScale.at(SpeedScale.position(stop)+.01),stop,"stop pulls");}
        near(SpeedScale.at(-1),.25,"below range");near(SpeedScale.at(2),4,"above range");
        for(double p=0;p<=1;p+=.001){double r=SpeedScale.at(p);check(PlaybackSettings.valid(r),"valid "+r);near(r*20,Math.round(r*20),"0.05 grid");}
        near(SpeedScale.nudge(1,1),1.05,"plus");near(SpeedScale.nudge(1,-1),.95,"minus");
        near(SpeedScale.nudge(4,1),4,"top holds");near(SpeedScale.nudge(.25,-1),.25,"bottom holds");
        near(SpeedScale.nudge(1.33,1),1.35,"odd value up");near(SpeedScale.nudge(1.33,-1),1.3,"odd value down");
        double r=.25;for(int i=0;i<75;i++)r=SpeedScale.nudge(r,1);near(r,4,"75 steps span the range without drift");
        near(SpeedScale.nudge((float)1.15,1),1.2,"saved float");
        check(SpeedScale.label(1).equals("1×")&&SpeedScale.label(1.25).equals("1.25×")&&SpeedScale.label(1.1).equals("1.1×"),"labels");
        System.out.println("SpeedScale passed");
    }
}
