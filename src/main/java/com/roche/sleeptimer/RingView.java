package com.roche.sleeptimer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Pixel-timer ring: a faint track with an accent arc for the share of time left. */
public class RingView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float fraction = 1f;
    private ValueAnimator sweep;

    public RingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        TypedArray colors = context.obtainStyledAttributes(
                new int[]{android.R.attr.colorAccent, android.R.attr.textColorPrimary});
        arc.setColor(colors.getColor(0, 0xFF8AB4F8));
        track.setColor(colors.getColor(1, 0xFFFFFFFF) & 0x00FFFFFF | 0x1F000000);
        colors.recycle();
        for (Paint paint : new Paint[]{track, arc}) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(10 * getResources().getDisplayMetrics().density);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // the countdown text says it all
    }

    /** Jumps to the share of time left, or sweeps there (a timer starting or restarting). */
    void setFraction(float value, boolean animate) {
        if (animate) {
            if (sweep != null) sweep.cancel();
            sweep = ValueAnimator.ofFloat(fraction, value).setDuration(700);
            sweep.setInterpolator(new DecelerateInterpolator(2f));
            sweep.addUpdateListener(a -> {
                fraction = (float) a.getAnimatedValue();
                invalidate();
            });
            sweep.start();
        } else if (sweep == null || !sweep.isRunning()) { // mid-sweep the next tick catches up
            fraction = value;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float inset = arc.getStrokeWidth() / 2;
        box.set(inset, inset, getWidth() - inset, getHeight() - inset);
        canvas.drawOval(box, track);
        canvas.drawArc(box, -90, 360 * fraction, false, arc);
    }
}
