package dev.terravita;

import java.util.SplittableRandom;

/** One normally distributed size at birth. Beyond 3.5 standard deviations the
 * same draw has a longer upper tail. The finite bound protects the tick budget. */
record TreeSize(int blocks,int wood,int height,int width,int trunkWidth,boolean giant) {
    static final double DEVIATION=.155, OUTLIER=3.5;
    static final int MAX_WIDTH=12;
    // Quantiles of Z | Z >= -2.35 for seven diameters, with weights 2^(-i/2).
    // Using the same Z for the block budget makes a broad crown affordable.
    private static final double[] OAK_EDGES={
            -.446376942047,.132530020950,.558813084324,.932197776670,1.304402361055,1.753192634789
    };

    static int oakWidth(double z) {
        int i=0;
        while (i<OAK_EDGES.length && z>=OAK_EDGES[i]) i++;
        return 6+i;
    }

    static int trunk(Branching form,int width) {
        return form.oak()?(width>=11?3:width>=8 || form==Branching.DARK_OAK?2:1):1;
    }

    static TreeSize draw(Branching form,long genes) {
        var r=new SplittableRandom(genes^0x7adf312b8025b2e9L);
        double z;
        do z=r.nextGaussian(); while (z< -2.35);
        boolean giant=z>=OUTLIER;
        double scale=Math.min(3.2,1+(form.oak()?.26:DEVIATION)*z+1.92*Math.max(0,z-OUTLIER));
        int blocks=(int)Math.round(form.meanBlocks*scale);
        double spread=.64*Math.max(-2.65,Math.min(z,2.65))+.75*r.nextGaussian();
        double center=(form.low+form.high)*.5;
        int height=Math.clamp((int)Math.round(center+spread*(form.high-form.low)*.25),form.low,form.high);
        int width=Math.clamp((int)Math.round(form.width+.45*z+r.nextDouble(-.6,.6)),form.width-1,form.width+1);
        if (form.oak()) width=oakWidth(z);
        if (form==Branching.BIRCH || form==Branching.YELLOW_BIRCH) width=Math.clamp(width,5,6);
        // A single straight leader sits at the centre of the spruce whorls.
        if (form==Branching.SPRUCE) width=width<6 || width==6 && r.nextDouble()<.64?5:7;
        if (giant) {
            height=Math.min(38,(int)Math.round(form.high*(1.22+.37*(scale-1.54))));
            width=form.oak()?MAX_WIDTH:Math.min(MAX_WIDTH,form.width+1+(int)Math.round(scale-1));
        }
        int thickness=trunk(form,width);
        int core=height+OakTrunk.extraLogs(height,thickness);
        double arms=form.oak()?Math.max(4,form.arms+2*(width-8)):form.arms;
        int branches=(int)Math.round(arms*Math.sqrt(scale)*r.nextDouble(.83,1.18)*(giant?1.48:1));
        int wood=Math.max(Math.max(5,core+2),core+branches);
        return new TreeSize(blocks,Math.min(wood,blocks-8),height,width,thickness,giant);
    }

    void apply(TreeState t) {
        t.blockLimit=blocks;
        t.capacity=wood;
        t.height=height;
        t.crownWidth=width;
        t.trunkWidth=trunkWidth;
        t.giant=giant;
    }
}
