package vip.cdms.maimaihelper;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

/**
 * 「跟随系统 / 浅色 / 深色」三段选择器的轨道。
 *
 * <p>2.3.3 起高亮胶囊不再是一个子 View，而是由这里自己在 {@code onDraw} 里画：
 * 位移量以「格」为单位存（{@link #progress}），像素位置每次绘制时按当前宽度现算，
 * 所以横竖屏、分屏、字体缩放之后都不会残留旧尺寸。
 *
 * <p>更关键的是画之前先用 {@code clipPath} 把画布裁到轨道内圆角矩形——
 * 胶囊在结构上就不可能被画到轨道外面，不存在「拖动时超出 UI 边界被父容器裁掉半截」。
 *
 * <p>文字仍然是三个 {@code TextView} 子 View（多语言、字体缩放交给系统），
 * 胶囊在 {@code onDraw} 里先画，子 View 之后覆盖上去，层级正好。
 */
public class SegmentGroup extends FrameLayout {

    /** 档位数：跟随系统 / 浅色 / 深色。 */
    public static final int COUNT = 3;

    private static final long SNAP_MS = 220L;

    private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RectF pillRect = new RectF();
    private final RectF boxRect = new RectF();

    /** 胶囊圆角（18dp）与轨道内圆角同值：静止时裁切框与胶囊严丝合缝，不会削掉一点。 */
    private final float pillRadius;
    /** 拖动时胶囊向内收的距离，做按压反馈，替代原来整条放大会被裁的做法。 */
    private final float liftDistance;

    /** 胶囊位置，单位是「格」：0 = 第一格，{@link #COUNT}-1 = 最后一格。 */
    private float progress;
    /** 0 = 常态，1 = 拖动中。 */
    private float lift;

    private ValueAnimator snapAnim;
    private ValueAnimator liftAnim;

    public SegmentGroup(Context context) {
        this(context, null);
    }

    public SegmentGroup(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SegmentGroup(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float d = getResources().getDisplayMetrics().density;
        pillRadius = 18f * d;
        liftDistance = 1.5f * d;
        pillPaint.setColor(0xFFE8DEF8);
        /*
         * 淡阴影：Miuix 浅色下胶囊是纯白、轨道是 #F2F2F2，仅靠色差边界偏弱；
         * 深色下也能给胶囊一点「浮起」的层次。阴影会被下面的 clipPath 裁在轨道内，
         * 不会溢到轨道外面。软层只为一个几十像素的小 View 开启，代价可以接受。
         */
        pillPaint.setShadowLayer(2.5f * d, 0f, 1f * d, 0x33000000);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        // ViewGroup 默认不调用 onDraw，这里要自己画胶囊
        setWillNotDraw(false);
    }

    /** 胶囊底色由 Activity 按当前风格（MD3 / Miuix、深色 / 浅色）传进来。 */
    public void setPillColor(int color) {
        if (pillPaint.getColor() == color) {
            return;
        }
        pillPaint.setColor(color);
        invalidate();
    }

    /** 直接落到某一档，不做动画（首次绑定、重建视图后同步用）。 */
    public void setProgress(float grids) {
        cancelSnap();
        progress = clampProgress(grids);
        invalidate();
    }

    /** 吸附到某一档；{@code animate} 为 true 时滑过去。 */
    public void snapTo(int index, boolean animate) {
        float target = clampProgress(index);
        if (snapAnim != null) {
            snapAnim.cancel();
        }
        if (!animate || Math.abs(target - progress) < 0.005f) {
            progress = target;
            invalidate();
            return;
        }
        snapAnim = ValueAnimator.ofFloat(progress, target);
        snapAnim.setDuration(SNAP_MS);
        snapAnim.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        snapAnim.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        snapAnim.start();
    }

    /**
     * 拖动：胶囊中心跟着触点走，位置同样夹在轨道内。
     *
     * <p>这里存的是连续的「格」值（0~2），不是像素，所以下一步绘制时一定落在
     * {@code [paddingLeft, width - paddingRight]} 之内。
     */
    public void followTouch(float x) {
        float inner = innerWidth();
        if (inner <= 0f) {
            return;
        }
        float cell = inner / COUNT;
        float left = x - getPaddingLeft() - cell / 2f;
        left = Math.max(0f, Math.min(inner - cell, left));
        cancelSnap();
        progress = left / cell;
        invalidate();
    }

    /** 触点落在第几档（用于拖动中的预览与松手落位）。 */
    public int indexAt(float x) {
        float inner = innerWidth();
        if (inner <= 0f) {
            return 0;
        }
        int i = (int) ((x - getPaddingLeft()) / (inner / COUNT));
        return Math.max(0, Math.min(COUNT - 1, i));
    }

    /** 拖动按下 / 松手时的轻微收起，全部在裁剪框内完成。 */
    public void setLifted(boolean lifted) {
        float target = lifted ? 1f : 0f;
        if (liftAnim != null) {
            liftAnim.cancel();
        }
        if (Math.abs(target - lift) < 0.01f) {
            lift = target;
            invalidate();
            return;
        }
        liftAnim = ValueAnimator.ofFloat(lift, target);
        liftAnim.setDuration(lifted ? 140L : 160L);
        liftAnim.setInterpolator(new DecelerateInterpolator());
        liftAnim.addUpdateListener(a -> {
            lift = (float) a.getAnimatedValue();
            invalidate();
        });
        liftAnim.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float left = getPaddingLeft();
        float top = getPaddingTop();
        float right = w - getPaddingRight();
        float bottom = h - getPaddingBottom();
        float innerW = right - left;
        float innerH = bottom - top;
        if (innerW <= 0f || innerH <= 0f) {
            return;
        }

        float cell = innerW / COUNT;
        float inset = lift * liftDistance;
        float pillLeft = left + progress * cell + inset;
        float pillRight = pillLeft + cell - inset * 2f;
        float pillTop = top + inset;
        float pillBottom = bottom - inset;
        if (pillRight <= pillLeft || pillBottom <= pillTop) {
            return;
        }

        // 裁剪到轨道内框：半径与胶囊一致，静止时不会削边；拖动越界时也只会被关在轨道里
        boxRect.set(left, top, right, bottom);
        clipPath.reset();
        clipPath.addRoundRect(boxRect, pillRadius, pillRadius, Path.Direction.CW);

        canvas.save();
        canvas.clipPath(clipPath);
        pillRect.set(pillLeft, pillTop, pillRight, pillBottom);
        canvas.drawRoundRect(pillRect, pillRadius, pillRadius, pillPaint);
        canvas.restore();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelSnap();
        if (liftAnim != null) {
            liftAnim.cancel();
            liftAnim = null;
        }
        super.onDetachedFromWindow();
    }

    private void cancelSnap() {
        if (snapAnim != null) {
            snapAnim.cancel();
            snapAnim = null;
        }
    }

    private float innerWidth() {
        return getWidth() - getPaddingLeft() - getPaddingRight();
    }

    private static float clampProgress(float grids) {
        return Math.max(0f, Math.min(COUNT - 1f, grids));
    }
}
