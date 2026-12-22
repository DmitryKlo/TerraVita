package dev.terravita;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;

/** Check the birth distribution separately from the physical growth tests.
 * Return three real outliers at different points of the tail for the block tests. */
final class SizeCheck {
    private static final long START=0x28eb390726a41c59L;

    static long[] births() throws IOException {
        var rare=new long[3];
        try (var out=new PrintWriter(Files.newBufferedWriter(Path.of("births.csv")))) {
            out.println("species,n,mean,sd,min,max,within_1sd,within_2sd,giants,d6,d7,d8,d9,d10,d11,d12");
            for (var form:Branching.values()) {
                int n=form==Branching.OAK?1_000_000:100_000;
                long sum=0,squares=0;
                int min=Integer.MAX_VALUE,max=0,giants=0,one=0,two=0;
                int[] widths=new int[7];
                var r=new SplittableRandom(START);
                for (int i=0;i<n;i++) {
                    long seed=r.nextLong();
                    var size=TreeSize.draw(form,seed);
                    int b=size.blocks(),w=size.width();
                    if (size.wood()+8>b || size.wood()<size.height()+OakTrunk.extraLogs(size.height(),size.trunkWidth()) ||
                            b>Math.round(3.2*form.meanBlocks) || w>12 || w<3)
                        throw new IllegalStateException("limits "+form+" "+seed+" "+size);
                    double scale=b/(double)form.meanBlocks;
                    double z=Math.abs(scale-1)/(form.oak()?.26:.155);
                    if (z<=1) one++;
                    if (z<=2) two++;
                    if (size.giant()) {
                        giants++;
                        if (form==Branching.OAK) {
                            int band=scale<2.2?0:scale<2.9?1:2;
                            if (rare[band]==0) rare[band]=seed;
                        }
                    }
                    if (form.oak()) {
                        widths[w-6]++;
                        int trunk=w>=11?3:w>=8 || form==Branching.DARK_OAK?2:1;
                        if (size.trunkWidth()!=trunk || size.giant() && w!=12)
                            throw new IllegalStateException("oak base "+size);
                    }
                    sum+=b;
                    squares+=(long)b*b;
                    min=Math.min(min,b);
                    max=Math.max(max,b);
                }
                double mean=sum/(double)n,sd=Math.sqrt(squares/(double)n-mean*mean);
                if (Math.abs(mean/form.meanBlocks-1)>.02 || Math.abs(one/(double)n-.69)>.04 ||
                        Math.abs(two/(double)n-.964)>.02 || giants<.0001*n || giants>.0004*n)
                    throw new IllegalStateException("unexpected distribution "+form);
                if (form.oak()) {
                    double total=0;
                    for (int j=0;j<7;j++) total+=Math.pow(2,-.5*j);
                    for (int j=0;j<7;j++) {
                        double p=Math.pow(2,-.5*j)/total;
                        if (Math.abs(widths[j]-n*p)>5*Math.sqrt(n*p*(1-p)))
                            throw new IllegalStateException("oak frequency "+form+" "+(j+6));
                    }
                }
                out.printf(Locale.ROOT,"%s,%d,%.4f,%.4f,%d,%d,%d,%d,%d",
                        form.name().toLowerCase(Locale.ROOT),n,mean,sd,min,max,one,two,giants);
                for (int width:widths) out.print(","+width);
                out.println();
            }
            if (out.checkError()) throw new IOException("births.csv");
        }
        for (long seed:rare) if (seed==0) throw new IllegalStateException("missing rare sample");
        return rare;
    }
}
