package dev.terravita;

import java.util.*;
import java.io.*;
import java.nio.file.*;

/** Reproducible parameter search. An isolated colony cannot swarm or be recolonised.
 * Simulates the production ration function, not pathfinding, tree loss or bee entities.
 * javac --release 21 -d out src/main/java/dev/terravita/BeeDiet.java verification/bees/DietTrial.java
 * java -cp out dev.terravita.DietTrial path/to/results
 */
public final class DietTrial {
    static final BeeDiet BASE=new BeeDiet(4,.32f,1,.12f,.22f,60,18);
    static final String[] SITES={"bare","two","four","six","eight","twelve","twenty","springSummer","pulse","competition","drought"};
    static final int[] GOAL={0,0,1,1,2,3,3,2,2,1,2};
    static final int[] FOOD={0,2,4,6,8,12,20,12,8,12,12};
    static final int YEARS=4, DAYS=YEARS*96, STEPS=DAYS*10;
    record Weather(boolean fast,boolean[] rain,boolean[] day,int[] drought) {}
    record Score(BeeDiet diet,double loss,int viable,int total,int empty,int above,int crashes,double mean,int annual) {}
    static Weather[] make(int n,int seed) {
        var conditions=new Weather[n];
        var r=new SplittableRandom(seed);
        for (int i=0;i<n;i++) {
            boolean fast=i%3!=0;
            var rain=new boolean[STEPS];
            var day=new boolean[STEPS];
            var drought=new int[YEARS];
            int period=fast?2560:10,phase=fast?r.nextInt(period):0;
            for (int year=0;year<YEARS;year++) {
                int gap=r.nextInt(0,550);
                int length=fast?r.nextInt(120,411):0;
                drought[year]=r.nextInt(5,36);
                for (int t=0;t<960;t++) {
                    int j=year*960+t;
                    if (fast) rain[j]=(t>=gap && t<gap+length);
                    else rain[j]=t%10==0?r.nextInt(100)<12:rain[j-1];
                    day[j]=(j+phase)%period<period*.5;
                }
            }
            conditions[i]=new Weather(fast,rain,day,drought);
        }
        return conditions;
    }

    static Score score(BeeDiet d,boolean base,Weather[] conditions,PrintWriter rows) {
        int viable=0,total=0,bare=0,above=0,crashes=0,annual=0;
        double penalty=0,mean=0;
        for (int k=0;k<conditions.length;k++) for (int i=0;i<SITES.length;i++) {
            var w=conditions[k];
            int n=2,peak=2,losses=0,alive=0,workerTime=0,death=STEPS;
            float food=BeeDiet.INITIAL;
            int rivals=i==9?2:1;
            for (int t=0;t<STEPS;t++) {
                int day=t/10%96, year=t/960;
                boolean cold=day>=72,fall=day>=48 && !cold;
                int f=cold?0:switch(i) {
                    case 7 -> fall?0:12;
                    case 8 -> fall?4:day>=24?16:8;
                    case 10 -> day>=w.drought[year] && day<w.drought[year]+5?1:12;
                    default -> FOOD[i];
                };
                boolean flight=w.day[t] && !w.rain[t] && !cold;
                float light=w.fast?(w.rain[t]?d.rainy():.5f):flight?1:0;
                food=d.credit(food,n,f,rivals,light,fall,cold,2400);
                if (food<=-3) {
                    n--; losses++;
                    if (n==0) { death=t; break; }
                    food=0;
                }
                if (!cold && (base?flight && food>=18 && n<3 && d.supported(f,rivals)>n:
                        (flight || w.fast) && d.brood(food,n,f,rivals,w.fast?light:.5f,fall))) {
                    n++;
                    food-=BeeDiet.BROOD_COST;
                }
                if ((t+1)%960==0) alive++;
                peak=Math.max(peak,n);
                workerTime+=n;
            }
            var avg=workerTime/(double)STEPS;
            boolean target=GOAL[i]>0;
            if (target) {
                total++;
                if (n>0) viable++;
                annual+=alive;
                mean+=avg;
                // Prioritise occupied viable nests and avoid repeated starvation cycles.
                penalty+=(YEARS-alive)*(i==4 || i==5 || i==7 || i==8?6:3)+
                        Math.abs(GOAL[i]-avg)+.3*Math.abs(n-GOAL[i])+.12*losses;
                crashes+=losses;
            } else {
                if (n!=0) bare++;
                penalty+=40*(n>0?1:0)+death/(10.*20);
            }
            if (peak>3) { above++; penalty+=100; }
            if (rows!=null) rows.printf(Locale.ROOT,"%s,%d,%s,%s,%d,%d,%d,%d,%.4f,%d,%.2f%n",
                    base?"control":"selected",k,w.fast?"fast":"normal",SITES[i],n,peak,losses,alive,avg,death,food);
        }
        return new Score(d,penalty/conditions.length,viable,total,bare,above,crashes,mean/total,annual);
    }

    static String row(Score score) {
        var d=score.diet();
        return String.format(Locale.ROOT,"%d,%.2f,%.2f,%.2f,%.2f,%.0f,%.0f,%.5f,%d,%d,%d,%d,%d,%.4f,%d",
                d.perBee(),d.nectar(),d.autumn(),d.winter(),d.rainy(),d.storage(),d.brood(),score.loss,
                score.viable,score.total,score.empty,score.above,score.crashes,score.mean,score.annual);
    }
    public static void main(String[] args) throws IOException {
        var out=Files.createDirectories(Path.of(args[0]));
        var tuning=make(18,875415);
        var holdout=make(96,281973);
        var results=new ArrayList<Score>();
        for (int per:new int[]{4,5,6}) for (float nectar:new float[]{.32f,.34f,.36f})
        for (float fall:new float[]{.13f,.16f,.22f,.32f,1f}) for (float winter:new float[]{.06f,.09f,.12f})
        for (float rain:new float[]{.3f,.36f,.4f}) for (float store:new float[]{60,84,108,132})
        for (float brood:new float[]{18,26,34}) {
            var d=new BeeDiet(per,nectar,fall,winter,rain,store,brood);
            results.add(score(d,false,tuning,null));
        }
        results.sort(Comparator.comparingDouble(Score::loss));
        var header="flowers,nectar,autumn,winter,rain,storage,brood,penalty,survived,viable_trials,barren_survivors,over_cap,starvation_losses,avg_workers,occupied_year_ends";
        try (var writer=new PrintWriter(Files.newBufferedWriter(out.resolve("sweep.csv")))) {
            writer.println(header);
            for (var s:results) writer.println(row(s));
        }
        System.out.println("candidates="+results.size());
        System.out.println(header);
        for (int i=0;i<6;i++) System.out.println(row(results.get(i)));
        var best=results.getFirst().diet();
        try (var writer=new PrintWriter(Files.newBufferedWriter(out.resolve("holdout.csv")))) {
            writer.println("profile,scenario,clock,site,final,peak,losses,occupied_year_ends,mean_workers,last_step,final_food");
            System.out.println("control "+row(score(BASE,true,holdout,writer)));
            System.out.println("selected "+row(score(best,false,holdout,writer)));
            System.out.println("active "+row(score(BeeDiet.ACTIVE,false,holdout,null)));
        }
    }
}
