import app.motioncues.core.*;
import java.nio.file.*;
import java.util.*;
import static java.lang.Math.*;

// JDK 21 source-file program. Classpath: debug runtime classes.jar + kotlin-stdlib.
// No coordinates, recordings or Android dependencies needed for the synthetic cases.
class MotionAudit {
    final double lead = CueField.LEAD_TAU_S;
    final MotionProcessor p = new MotionProcessor();
    final CueField f = new CueField();
    void step(double dt) {
        double a=p.getDose().adaptationLevel();
        f.step(dt,p.getLon()*p.getHandGate(),p.getLat()*p.getHandGate(),
            60*(1+.25*a),1.2,.35,.35+.15*a,lead);
    }
    void sample(long t, float x, float y, float z, float wx, float wy, float wz) {
        p.onGyro(wx,wy,wz,t);
        p.onAccel(x,y,z,t);
    }
    void brake(int seconds, double force, int hz) {
        double reverse=0,peak=0,atEnd=0,travel=0;
        int onset=-1;
        for(int i=0;i<(seconds+12)*hz;i++) {
            double a=i>=hz && i<(seconds+1)*hz ? -force:0;
            sample(1_000_000_000L+i*1_000_000_000L/hz,0,(float)a,9.81f,0,0,0);
            step(1.0/hz);
            if(a<0 && onset<0 && f.getVelYdp() < -5) onset=(i-hz+1)*1000/hz;
            if(i==(seconds+1)*hz-1) { atEnd=f.getVelYdp(); travel=f.getOffsetYdp(); }
            if(i>=(seconds+1)*hz) {reverse+=max(0,f.getVelYdp())/hz; peak=max(peak,f.getVelYdp());}
        }
        System.out.printf("brake %.1f x %ds %dHz onset=%dms end=%.1f travel=%.1f reverse=%.1fdp peak=%.1f%n",force,seconds,hz,onset,atEnd,travel,reverse,peak);
    }
    record Fix(double t,double v) {}
    void ride(Path dir, boolean full) throws Exception {
        var prefix=dir.resolve(dir.getFileName()).toString();
        var gps=new ArrayList<Fix>();
        var fixes=Files.readAllLines(Path.of(prefix+"-gps.csv"));
        for(String row:fixes.subList(1,fixes.size())) {
            var g=row.split(",",-1);
            if(!g[4].isBlank()) gps.add(new Fix(Double.parseDouble(g[0]),Double.parseDouble(g[4])/3.6));
        }
        var rows=Files.readAllLines(Path.of(prefix+"-sensors-25hz.csv"));
        if(full && !rows.getFirst().contains("own_lon_raw")) return;
        int j=1,n=0,active=0,calm=0,noise=0,turn=0,visible=0;
        double peak=0;
        if(full) {
            var t=p.getTuning();
            p.setTuning(t.copy(t.getLowPassHz(),t.getHighPassHz(),t.getFieldDamping(),t.getDeadZoneMs2(),t.getHandGateRadS(),false,t.getGravityTauS()));
            p.onGravity(0,0,9.81f);
        }
        for(var row:rows.subList(1,rows.size())) {
            var v=row.split(",");
            double time=Double.parseDouble(v[0]);
            long t=1_000_000_000L+round(time*1e9);
            if(full) {
                p.onLinear(Float.parseFloat(v[20]),Float.parseFloat(v[19]),0,t);
                double gate=Double.parseDouble(v[18]),a=p.getDose().adaptationLevel();
                f.step(.04,p.getLon()*gate,p.getLat()*gate,60*(1+.25*a),1.2,.35,.35+.15*a,lead);
            } else {
                p.setRotation(Integer.parseInt(v[13]));
                sample(t,Float.parseFloat(v[10]),Float.parseFloat(v[11]),Float.parseFloat(v[12]),Float.parseFloat(v[7]),Float.parseFloat(v[8]),Float.parseFloat(v[9]));
                step(.04);
            }
            double speed=hypot(f.getVelXdp(),f.getVelYdp());
            if(time<3) continue;
            n++; if(speed>5) active++; peak=max(peak,speed);
            while(j<gps.size() && gps.get(j).t<time) j++;
            if(j>=gps.size()) continue;
            var l=gps.get(j-1); var r=gps.get(j);
            if(time<l.t || r.t-l.t>1.6 || r.t-l.t<.5) continue;
            if(max(l.v,r.v)<.55) {calm++; if(speed>5) noise++;}
            if(abs(r.v-l.v)/(r.t-l.t)>1) {turn++; if(speed>5) visible++;}
        }
        System.out.printf("%s %s active=%.1f%% peak=%.1f lowGPS=%d/%d |dv/dt|>1=%d/%d%n",dir.getFileName(),full?"projected":"raw",100.*active/n,peak,noise,calm,visible,turn);
    }
    void wave(double hz) {
        double sinPart=0,cosPart=0;
        int n=0;
        for(int i=0;i<6500;i++) {
            double angle=2*PI*hz*i/100;
            sample(1_000_000_000L+i*10_000_000L,(float)(-1.5*sin(angle)),0,9.81f,0,0,0);
            step(.01);
            if(i>=1500) {
                sinPart+=f.getVelXdp()*sin(angle);
                cosPart+=f.getVelXdp()*cos(angle);
                n++;
            }
        }
        System.out.printf("wave %.1fHz speed=%.2f dp/s lag=%.0fms%n",hz,
            2*hypot(sinPart,cosPart)/n,1000*atan2(-cosPart,sinPart)/(2*PI*hz));
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ROOT);
        for(int hz:new int[]{60,100,144}) new MotionAudit().brake(4,2,hz);
        new MotionAudit().brake(12,.7,100);
        new MotionAudit().brake(2,4,100);
        for(double hz:new double[]{.1,.2,.5}) new MotionAudit().wave(hz);
        if(args.length>0) try(var dirs=Files.list(Path.of(args[0]))) {
            for(var d:dirs.filter(Files::isDirectory).sorted().toList()) {
                if(!Files.exists(d.resolve(d.getFileName()+"-sensors-25hz.csv"))) continue;
                new MotionAudit().ride(d,false);
                new MotionAudit().ride(d,true);
            }
        }
    }
}
