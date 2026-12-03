package com.example.c2monitor.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import com.example.c2monitor.R;

/**
 * 首页连接状态动画：中心的自行车图标 + 外圈波纹。
 * 粗状态完全由动画表达，不再依赖文字：
 * - SCANNING：两道波纹向外扩散（找车）
 * - CONNECTING：波纹扩散加快、图标呼吸加快（连接中）
 * - CONNECTED：波纹向内收束一次后静止、图标常亮（已连上）
 * - IDLE：静止（无骑行数据且未在连接）
 */
public class ScanIndicatorView extends View {
    public enum Phase { IDLE, SCANNING, CONNECTING, CONNECTED }

    private static final float PERIOD_MS = 2400f;   // SCANNING 一圈波纹周期
    private static final float CONNECT_PERIOD_MS = 1200f; // CONNECTING 加速
    private static final float RING_OFFSET = 0.5f;  // 第二道波纹的相位差

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Drawable bicycle;
    private ValueAnimator anim;
    private ValueAnimator collapseAnim;
    private float progress;      // 0..1 循环相位
    private float iconPulse;     // 图标呼吸 0..1
    private Phase phase = Phase.IDLE;
    private boolean collapsing;  // 连上时的收束
    private float collapse;      // 1 → 0
    private int brandColor, ringColor;

    public ScanIndicatorView(Context c) { this(c, null); }
    public ScanIndicatorView(Context c, AttributeSet a) {
        super(c, a);
        brandColor = c.getColor(R.color.brand_primary);
        ringColor = c.getColor(R.color.brand_primary);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(dp(1.5f));
        iconPaint.setStyle(Paint.Style.FILL);
        iconPaint.setColor(brandColor);
        bicycle = c.getDrawable(R.drawable.ic_bicycle);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    /** 由界面按服务状态映射后调用；同一状态重复调用不重启动画。 */
    public void setPhase(Phase next) {
        if (phase == next) {
            if (isRunning() && anim == null && isShown()) startAnim();
            return;
        }
        Phase prev = phase;
        phase = next;
        if (isRunning()) {
            collapsing = false;
            collapse = 0f;
            startAnim();
        } else {
            stopAnim();
            // 从活动态切到 CONNECTED：收束一次作为“找到车”的反馈。
            if (isRunningPhase(prev)) startCollapse();
        }
        invalidate();
    }

    /** 兼容旧调用：仅用于门禁与渐进迁移，实际状态由 setPhase 驱动。 */
    public void setScanning(boolean scanning) {
        setPhase(scanning ? Phase.SCANNING : Phase.IDLE);
    }

    private boolean isRunning() { return phase == Phase.SCANNING || phase == Phase.CONNECTING; }
    private boolean isRunningPhase(Phase p) { return p == Phase.SCANNING || p == Phase.CONNECTING; }

    private void startAnim() {
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration((long) (phase == Phase.CONNECTING ? CONNECT_PERIOD_MS : PERIOD_MS));
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            iconPulse = (float) (0.5 + 0.5 * Math.sin(progress * Math.PI * 2));
            invalidate();
        });
        anim.start();
    }

    private void startCollapse() {
        if (collapseAnim != null) collapseAnim.cancel();
        collapseAnim = ValueAnimator.ofFloat(1f, 0f);
        collapseAnim.setDuration(420);
        collapseAnim.addUpdateListener(a -> { collapse = (float) a.getAnimatedValue(); invalidate(); });
        collapseAnim.start();
    }

    private void stopAnim() {
        if (anim != null) { anim.cancel(); anim = null; }
        progress = 0f;
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnim();
        if (collapseAnim != null) { collapseAnim.cancel(); collapseAnim = null; }
        super.onDetachedFromWindow();
    }

    /** 切 Tab 回来时视图重新挂载，若仍为活动态则恢复动画。 */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (isRunning() && anim == null) startAnim();
    }

    /** 页面不可见（切 Tab、按 Home）时停掉无限动画，回来再恢复。 */
    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isRunning() && anim == null && isShown()) startAnim();
        else if (visibility != VISIBLE) stopAnim();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && isRunning() && anim == null && isShown()) startAnim();
        else if (visibility != VISIBLE) stopAnim();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float maxR = Math.min(cx, cy) - dp(2);

        if (isRunning()) drawRings(canvas, cx, cy, maxR, 1f);
        else if (collapse > 0f) drawRings(canvas, cx, cy, maxR, collapse);

        // 活动态图标呼吸；CONNECTING 呼吸更快；收束时轻微放大再回到原尺寸。
        float speed = phase == Phase.CONNECTING ? 2f : 1f;
        float pulse = (float) (0.5 + 0.5 * Math.sin(progress * Math.PI * 2 * speed));
        float scale = 1f + 0.03f * pulse;
        if (!isRunning() && collapse > 0f) scale = 1f + 0.06f * (1f - collapse);
        int size = (int) (Math.min(getWidth(), getHeight()) * 0.42f * scale);
        int left = (int) (cx - size / 2f), top = (int) (cy - size / 2f);
        bicycle.setBounds(left, top, left + size, top + size);
        bicycle.setAlpha((int) (255 * (0.75f + 0.25f * (isRunning() ? pulse : 1f))));
        bicycle.draw(canvas);
    }

    /** 两道错相位的波纹：越靠外越淡，扩到边缘时消失。 */
    private void drawRings(Canvas canvas, float cx, float cy, float maxR, float strength) {
        for (int i = 0; i < 2; i++) {
            float p = (progress + i * RING_OFFSET) % 1f;
            // 收束：collapse 1→0 时半径由外向内收缩，两道波纹保留相位差。
            if (!isRunning()) p = Math.max(0f, Math.min(1f, collapse - i * RING_OFFSET));
            float r = Math.min(getWidth(), getHeight()) * 0.24f + (maxR - Math.min(getWidth(), getHeight()) * 0.24f) * p;
            int alpha = (int) (90 * (1f - p) * strength);
            if (alpha <= 0) continue;
            ring.setColor(ringColor);
            ring.setAlpha(alpha);
            canvas.drawCircle(cx, cy, r, ring);
        }
    }
}
