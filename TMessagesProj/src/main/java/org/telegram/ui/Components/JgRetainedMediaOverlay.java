package org.telegram.ui.Components;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import org.telegram.messenger.JgPerformance;
import android.os.SystemClock;
import android.view.View;
import androidx.core.content.ContextCompat;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.R;

public final class JgRetainedMediaOverlay {
    private static final int COUNT=1600;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip=new Path();
    private final RectF bounds=new RectF();
    private final float[] corners=new float[8];
    private static final float[] x=new float[COUNT],y=new float[COUNT];
    static {
        java.util.Random random=new java.util.Random(6219);
        for(int i=0;i<COUNT;i++){x[i]=random.nextFloat();y[i]=random.nextFloat();}
    }
    private float[] smallPoints, largePoints;
    private static int particleLimit() {
        int quality = JgPerformance.tier();
        return quality == JgPerformance.HIGH ? COUNT : quality == JgPerformance.BALANCED ? 800 : 240;
    }
    private final Rect visibleRect = new Rect();
    private final View ownerView;
    private boolean framePending;
    private final Runnable nextFrame;
    private boolean canAnimate() {
        return JgPerformance.animated() && ownerView.isAttachedToWindow() && ownerView.getWindowVisibility() == View.VISIBLE
                && ownerView.isShown() && ownerView.getLocalVisibleRect(visibleRect)
                && LiteMode.isEnabled(LiteMode.FLAG_CHAT_SPOILER) && !LiteMode.isPowerSaverApplied();
    }
    public void stop() {
        if (framePending) ownerView.removeCallbacks(nextFrame);
        framePending = false;
    }
    private final Drawable flame;
    private int lastTtl=Integer.MIN_VALUE;
    private String badge="";
    public JgRetainedMediaOverlay(View owner) {
        ownerView = owner;
        nextFrame = () -> {
            framePending = false;
            if (canAnimate()) ownerView.invalidate();
        };
        flame=ContextCompat.getDrawable(owner.getContext(),R.drawable.filled_fire).mutate();
        flame.setTint(Color.WHITE);
    }
    public void draw(Canvas canvas,View owner,ImageReceiver image,boolean round,boolean photo,boolean playing,int ttl) {
        if(lastTtl!=ttl){lastTtl=ttl;badge=ttl==Integer.MAX_VALUE?"1":ttl>0?Integer.toString(ttl):"";}
        float width=image.getImageWidth(),height=image.getImageHeight();
        if(width<=0 || height<=0)return;
        boolean animate=!playing && canAnimate();
        float phase=animate?(SystemClock.uptimeMillis()%12000)/12000f:0;
        bounds.set(image.getImageX(),image.getImageY(),image.getImageX()+width,image.getImageY()+height);
        int[] radius=image.getRoundRadius();
        for(int i=0;i<4;i++)corners[2*i]=corners[2*i+1]=round?Math.min(width,height)/2:radius[i];
        clip.rewind();clip.addRoundRect(bounds,corners,Path.Direction.CW);
        int save=canvas.save();canvas.clipPath(clip);
        if(!playing) {
            paint.setColor(Color.WHITE);paint.setAlpha((int)(215*image.getAlpha()));
            int limit = particleLimit();
            if (smallPoints == null || smallPoints.length != limit * 2) {
                smallPoints = new float[limit * 2];
                largePoints = new float[(limit + 4) / 5 * 2];
            }
            int particles = Math.min(limit, Math.max(96, (int)(width * height / (AndroidUtilities.density * AndroidUtilities.density * 60f))));
            int smallCount = 0, largeCount = 0;
            for(int i=0;i<particles;i++) {
                float py=(y[i]+phase*(.3f+(i%5)*.1f))%1;
                float px = bounds.left+x[i]*width, particleY = bounds.top+py*height;
                if (i%5==0) { largePoints[largeCount++]=px; largePoints[largeCount++]=particleY; }
                else { smallPoints[smallCount++]=px; smallPoints[smallCount++]=particleY; }
            }
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(AndroidUtilities.dpf2(.9f));
            canvas.drawPoints(smallPoints, 0, smallCount, paint);
            paint.setStrokeWidth(AndroidUtilities.dpf2(1.6f));
            canvas.drawPoints(largePoints, 0, largeCount, paint);
            if(photo) {
                int half=AndroidUtilities.dp(17),cx=(int)bounds.centerX(),cy=(int)bounds.centerY();
                flame.setBounds(cx-half,cy-half,cx+half,cy+half);flame.setAlpha((int)(230*image.getAlpha()));flame.draw(canvas);
            }
        }
        // In round media keep the badge inside the circular clip; never cover the playback control.
        float bx=round?bounds.centerX()-AndroidUtilities.dp(20):bounds.left+AndroidUtilities.dp(7);
        float by=bounds.top+AndroidUtilities.dp(round?16:7);
        paint.setColor(0x88000000);paint.setAlpha((int)(136*image.getAlpha()));
        canvas.drawRoundRect(bx,by,bx+AndroidUtilities.dp(42),by+AndroidUtilities.dp(21),AndroidUtilities.dp(10),AndroidUtilities.dp(10),paint);
        int icon=AndroidUtilities.dp(13);flame.setBounds((int)bx+AndroidUtilities.dp(4),(int)by+AndroidUtilities.dp(3),(int)bx+AndroidUtilities.dp(4)+icon,(int)by+AndroidUtilities.dp(3)+icon);
        flame.setAlpha((int)(255*image.getAlpha()));flame.draw(canvas);
        paint.setColor(Color.WHITE);paint.setAlpha((int)(255*image.getAlpha()));paint.setTextSize(AndroidUtilities.dp(11));
        canvas.drawText(badge,bx+AndroidUtilities.dp(21),by+AndroidUtilities.dp(14),paint);
        canvas.restoreToCount(save);
        if (animate && !framePending) {
            framePending = ownerView.postDelayed(nextFrame, JgPerformance.tier() == JgPerformance.HIGH ? 50 : 80);
        } else if (!animate) stop();
    }
}
