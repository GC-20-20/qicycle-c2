package com.example.c2monitor.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.PathInterpolator;

import com.example.c2monitor.R;

import com.example.c2monitor.data.RideRepository;
import com.example.c2monitor.domain.TrackReplay;

import java.util.ArrayList;
import java.util.List;

/** 离线轨迹示意：起终点标注 + 回放；首次显示时沿轨迹展开。 */
public class TrackSketchView extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trail = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint startDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint endDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint faint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<TrackReplay.Frame> frames = new ArrayList<>();
    private List<RideViewData.Point> cachedPts = new ArrayList<>();
    private float[] cachedXs = new float[0], cachedYs = new float[0];
    private int cachedW, cachedH;
    private int replayIndex = -1; // -1 表示不回放，显示完整轨迹
    private final android.graphics.Path faintPath = new android.graphics.Path();
    private final android.graphics.Path trailPath = new android.graphics.Path();
    private float reveal = 1f;
    private ValueAnimator revealAnim;

    public TrackSketchView(Context c) { this(c, null); }
    public TrackSketchView(Context c, AttributeSet a) {
        super(c, a);
        line.setColor(getColor(R.color.chart_speed)); line.setStrokeWidth(dp(4)); line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND); line.setStrokeCap(Paint.Cap.ROUND);
        trail.setColor(getColor(R.color.brand_pressed)); trail.setStrokeWidth(dp(5)); trail.setStyle(Paint.Style.STROKE);
        trail.setStrokeJoin(Paint.Join.ROUND); trail.setStrokeCap(Paint.Cap.ROUND);
        hint.setColor(getColor(R.color.text_secondary)); hint.setTextSize(sp(13));
        startDot.setColor(getColor(R.color.chart_speed)); startDot.setStyle(Paint.Style.FILL);
        endDot.setColor(getColor(R.color.state_danger)); endDot.setStyle(Paint.Style.FILL);
        head.setColor(0xFFFFFFFF); head.setStyle(Paint.Style.FILL);
        // “还没走过的路线”用中性浅灰底图，而不是把主轨迹调淡做成绿色重影。
        faint.setColor(getColor(R.color.chart_grid)); faint.setStrokeWidth(dp(3));
        faint.setStyle(Paint.Style.STROKE);
        faint.setStrokeJoin(Paint.Join.ROUND); faint.setStrokeCap(Paint.Cap.ROUND);
        labelText.setColor(getColor(R.color.text_primary)); labelText.setTextSize(sp(11));
        labelText.setTextAlign(Paint.Align.CENTER);
    }

    private int getColor(int id) { return getContext().getColor(id); }
    private float dp(float value) { return value * getResources().getDisplayMetrics().density; }
    private float sp(float value) { return value * getResources().getDisplayMetrics().scaledDensity; }

    public void setTrack(List<RideRepository.ChartPoint> raw) {
        List<TrackReplay.Sample> samples = new ArrayList<>();
        if (raw != null) for (RideRepository.ChartPoint p : raw)
            samples.add(new TrackReplay.Sample(p.lat, p.lng, p.speedKmh, p.batteryPct));
        frames = TrackReplay.frames(samples);
        cachedPts = new ArrayList<>();
        for (TrackReplay.Frame f : frames) cachedPts.add(new RideViewData.Point(f.lat, f.lng));
        cachedXs = new float[frames.size()];
        cachedYs = new float[frames.size()];
        cachedW = 0; cachedH = 0;
        faintPath.reset();
        trailPath.reset();
        replayIndex = -1;
        playReveal();
    }

    /** 首次显示时轨迹从起点沿线展开，与折线图同一节奏。 */
    private void playReveal() {
        if (revealAnim != null) revealAnim.cancel();
        reveal = 0f;
        revealAnim = ValueAnimator.ofFloat(0f, 1f);
        revealAnim.setDuration(getResources().getInteger(R.integer.motion_reveal_track));
        revealAnim.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        revealAnim.addUpdateListener(a -> { reveal = (float) a.getAnimatedValue(); invalidate(); });
        // 比曲线晚一点开始：先看曲线，再看轨迹，像依次画出来。
        revealAnim.setStartDelay(getResources().getInteger(R.integer.motion_stagger));
        revealAnim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (revealAnim != null) revealAnim.cancel();
        super.onDetachedFromWindow();
    }

    /** 与 ChartView 一致：detach 打断展开后，重新挂载补一次。 */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (reveal < 0.995f) playReveal();
    }

    public int frameCount() { return frames.size(); }
    public TrackReplay.Frame frameAt(int i) {
        return i >= 0 && i < frames.size() ? frames.get(i) : null;
    }

    public void setReplayIndex(int index) {
        int clamped = index < -1 ? -1 : Math.min(index, frames.size() - 1);
        if (clamped != replayIndex) { replayIndex = clamped; invalidate(); }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        // 背景交给布局里的圆角卡片；画布本身不铺色，否则直角会盖住圆角。
        if (frames.size() < 2) {
            String txt = getContext().getString(frames.isEmpty() ? R.string.track_no_gps : R.string.track_not_enough);
            float tw = hint.measureText(txt);
            canvas.drawText(txt, (w - tw) / 2f, h / 2f, hint);
            return;
        }
        float pad = dp(22);
        if (cachedW != w || cachedH != h || cachedXs.length != frames.size()) {
            RideViewData.TrackBox box = RideViewData.trackBox(cachedPts);
            for (int i = 0; i < frames.size(); i++) {
                RideViewData.Point n = RideViewData.normalize(cachedPts.get(i), box);
                cachedXs[i] = pad + (float) n.x * (w - 2 * pad);
                cachedYs[i] = pad + (float) n.y * (h - 2 * pad);
            }
            cachedW = w; cachedH = h;
            faintPath.reset();
        }
        float[] xs = cachedXs, ys = cachedYs;
        int last = frames.size() - 1;

        if (replayIndex < 0) {
            // 沿折线连续推进：整段画完后补一小段到小数位置，笔尖不会一段一段地跳。
            float pos = reveal * last;
            int full = (int) Math.floor(pos);
            float frac = pos - full;
            for (int i = 1; i <= full; i++) canvas.drawLine(xs[i-1], ys[i-1], xs[i], ys[i], line);
            if (full < last && frac > 0f) {
                float tx = xs[full] + (xs[full + 1] - xs[full]) * frac;
                float ty = ys[full] + (ys[full + 1] - ys[full]) * frac;
                canvas.drawLine(xs[full], ys[full], tx, ty, line);
            }
            // 起点在最前 10% 淡入，终点在最后 12% 淡入：两端都随轨迹生长出现，
            // 不会在动画结束的瞬间整块冒出来。
            float startAlpha = Math.max(0f, Math.min(1f, reveal / 0.10f));
            float endAlpha = Math.max(0f, Math.min(1f, (reveal - 0.88f) / 0.12f));
            if (startAlpha > 0f) {
                int saved = startDot.getAlpha();
                startDot.setAlpha((int) (255 * startAlpha));
                canvas.drawCircle(xs[0], ys[0], dp(5) * (0.6f + 0.4f * startAlpha), startDot);
                startDot.setAlpha(saved);
                drawEndpointLabel(canvas, getContext().getString(R.string.track_start_label),
                        xs[0], ys[0], startAlpha);
            }
            if (endAlpha > 0f) {
                int saved = endDot.getAlpha();
                endDot.setAlpha((int) (255 * endAlpha));
                canvas.drawCircle(xs[last], ys[last], dp(5) * (0.6f + 0.4f * endAlpha), endDot);
                endDot.setAlpha(saved);
                drawEndpointLabel(canvas, getContext().getString(R.string.track_end_label),
                        xs[last], ys[last], endAlpha);
            }
            return;
        }

        // 回放：灰色完整轨迹 + 绿色拖尾 + 当前亮点。
        // 整条轨迹与拖尾各用一条 Path 缓存，避免每帧上千次 drawLine（长轨迹约 7,000 次/帧）。
        if (faintPath.isEmpty()) {
            faintPath.moveTo(xs[0], ys[0]);
            for (int i = 1; i <= last; i++) faintPath.lineTo(xs[i], ys[i]);
        }
        trailPath.reset();
        trailPath.moveTo(xs[0], ys[0]);
        for (int i = 1; i <= replayIndex; i++) trailPath.lineTo(xs[i], ys[i]);
        canvas.drawPath(faintPath, faint);
        canvas.drawPath(trailPath, trail);
        canvas.drawCircle(xs[replayIndex], ys[replayIndex], dp(7), head);
        canvas.drawCircle(xs[replayIndex], ys[replayIndex], dp(4.5f), trail);
        canvas.drawCircle(xs[0], ys[0], dp(4), startDot);
        canvas.drawCircle(xs[last], ys[last], dp(4), endDot);
        drawEndpointLabels(canvas, xs, ys);
    }

    /** 起点/终点标注：文字在点下方，并夹在画布内，避免贴边被裁切。 */
    private void drawEndpointLabels(Canvas canvas, float[] xs, float[] ys) {
        drawEndpointLabel(canvas, getContext().getString(R.string.track_start_label), xs[0], ys[0], 1f);
        drawEndpointLabel(canvas, getContext().getString(R.string.track_end_label),
                xs[xs.length - 1], ys[ys.length - 1], 1f);
    }

    /** 单个端点标注，alpha 用于随轨迹生长淡入。 */
    private void drawEndpointLabel(Canvas canvas, String text, float x, float y, float alpha) {
        float w = getWidth(), h = getHeight();
        float ty = Math.min(h - dp(4), y + dp(22));
        int saved = labelText.getAlpha();
        labelText.setAlpha((int) (saved * alpha));
        canvas.drawText(text, Math.max(dp(24), Math.min(w - dp(24), x)), ty, labelText);
        labelText.setAlpha(saved);
    }
}
