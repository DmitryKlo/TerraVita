package dev.terravita;

/** Budget in rations per 2,400 ecological ticks. The experiment uses these exact functions. */
record BeeDiet(int perBee,float nectar,float autumn,float winter,float rainy,float storage,float brood,float maintenance) {
    BeeDiet(int perBee,float nectar,float autumn,float winter,float rainy,float storage,float brood) {
        this(perBee,nectar,autumn,winter,rainy,storage,brood,.56f);
    }
    static final BeeDiet ACTIVE=new BeeDiet(6,.34f,.32f,.06f,.40f,132,34);
    static final float INITIAL=12, BROOD_COST=10;
    static final int CAP=3;

    float credit(float stock,int workers,int blossoms,int rivals,float light,boolean fall,boolean cold,long ticks) {
        float income=workers==0 || cold?0:Math.min(4.8f,nectar*blossoms/Math.max(1,rivals))*light;
        float upkeep=maintenance*Math.max(1,workers);
        // Shorter autumn flights reduce both intake and expenditure.
        float effort=cold?winter:fall?autumn:1;
        return Math.min(storage,stock+(income-upkeep)*effort*Math.clamp(ticks,0,24000)/2400f);
    }

    int supported(int blossoms,int rivals) { return blossoms/(perBee*Math.max(1,rivals)); }

    boolean brood(float stock,int workers,int blossoms,int rivals,float dailyLight,boolean fall) {
        if (workers==0 || workers>=CAP || supported(blossoms,rivals)<=workers || stock<brood) return false;
        // Do not spend the winter reserve or raise brood on a temporary surplus.
        return (!fall || stock>=BROOD_COST+24*10*maintenance*winter*(workers+1)) &&
                Math.min(4.8f,nectar*blossoms/rivals)*dailyLight>=(workers+1)*maintenance;
    }
}
