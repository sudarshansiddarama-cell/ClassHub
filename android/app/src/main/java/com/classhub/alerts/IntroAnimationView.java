package com.classhub.alerts;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;

/**
 * Draws the ClassHub opening animation from a pre-rendered sprite sheet.
 *
 * <p>The bundled GIF only has nine frames (about 3 fps), so playing it directly
 * looks stuck. Those nine frames are packed into one drawable and cross-faded
 * at the display refresh rate, which makes the reveal smooth without shipping
 * a large high-frame-rate video.</p>
 */
final class IntroAnimationView extends View {
    interface Listener {
        void onIntroFinished();
    }

    private static final int FRAME_COUNT = 9;
    private static final long FRAME_MS = 330L;
    static final long ANIMATION_MS = FRAME_COUNT * FRAME_MS;
    static final long HOLD_MS = 500L;
    static final long TOTAL_MS = ANIMATION_MS + HOLD_MS;

    /* Exact background colour of the GIF's border. */
    private static final int BACKGROUND = Color.rgb(0, 1, 8);
    private static final int TRANSPARENT = Color.argb(0, 0, 1, 8);

    private final Bitmap sprite;
    private final int frameCount;
    private final int frameWidth;
    private final int frameHeight;
    private final boolean holdFinal;
    private final Listener listener;
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint featherPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect source = new Rect();
    private final RectF target = new RectF();
    private boolean finished;
    private boolean frameScheduled;
    private long startedAt = -1L;

    /* Cached geometry so the edge feather does not allocate every frame. */
    private float left;
    private float top;
    private float scale;
    private float feather;
    private Shader fadeTop;
    private Shader fadeBottom;
    private Shader fadeLeft;
    private Shader fadeRight;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            frameScheduled = false;
            if (finished || startedAt < 0) return;
            if (SystemClock.uptimeMillis() - startedAt >= TOTAL_MS) {
                invalidate();
                finish();
                return;
            }
            invalidate();
            scheduleFrame();
        }
    };

    /** Plays the animation and reports when the final frame has been held. */
    IntroAnimationView(Context context, Listener listener) {
        this(context, listener, false);
    }

    /**
     * Draws the animation frozen on its final frame. The loading screen uses
     * this so the logo keeps the exact same size and position as the intro
     * instead of handing over to a separate image.
     */
    IntroAnimationView(Context context) {
        this(context, null, true);
    }

    private IntroAnimationView(Context context, Listener listener, boolean holdFinal) {
        super(context);
        this.listener = listener;
        this.holdFinal = holdFinal;

        Bitmap decoded = null;
        try {
            decoded = BitmapFactory.decodeResource(context.getResources(),
                    holdFinal ? R.drawable.intro_final : R.drawable.intro_sprite);
        } catch (Exception ignored) {
            // The activity's safety timer still opens the app.
        }
        sprite = decoded;
        frameCount = holdFinal ? 1 : FRAME_COUNT;
        frameWidth = decoded == null ? 439 : decoded.getWidth();
        frameHeight = decoded == null ? 390 : decoded.getHeight() / frameCount;

        setBackgroundColor(BACKGROUND);
        if (holdFinal) {
            startedAt = SystemClock.uptimeMillis() - TOTAL_MS;
            finished = true;
        }
    }

    /**
     * Starts the animation at a caller-provided uptime, so the first frame and
     * the sound can be launched from the same timestamp.
     */
    void startAt(long uptimeMillis) {
        if (holdFinal || finished) return;
        startedAt = uptimeMillis;
        if (isAttachedToWindow()) scheduleFrame();
        invalidate();
    }

    private void scheduleFrame() {
        if (finished || frameScheduled) return;
        frameScheduled = true;
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!holdFinal && startedAt < 0) startAt(SystemClock.uptimeMillis());
        if (!finished) scheduleFrame();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateGeometry();
    }

    /**
     * Matches the old splash image: the artwork is drawn at its native pixel
     * size (no upscaling) and centred on the screen. The outer edge is
     * feathered so the rectangle blends into the background instead of looking
     * like a small video.
     */
    private void updateGeometry() {
        if (frameWidth <= 0 || frameHeight <= 0 || getWidth() <= 0 || getHeight() <= 0) return;

        scale = Math.min(1f, Math.min(getWidth() / (float) frameWidth,
                getHeight() / (float) frameHeight));
        left = (getWidth() - frameWidth * scale) / 2f;
        top = (getHeight() - frameHeight * scale) / 2f;

        float right = left + frameWidth * scale;
        float bottom = top + frameHeight * scale;
        float density = getResources().getDisplayMetrics().density;
        float size = Math.round(22 * density);
        feather = Math.min(size, Math.min(right - left, bottom - top) / 5f);

        fadeTop = new LinearGradient(left, top, left, top + feather,
                BACKGROUND, TRANSPARENT, Shader.TileMode.CLAMP);
        fadeBottom = new LinearGradient(left, bottom, left, bottom - feather,
                BACKGROUND, TRANSPARENT, Shader.TileMode.CLAMP);
        fadeLeft = new LinearGradient(left, top, left + feather, top,
                BACKGROUND, TRANSPARENT, Shader.TileMode.CLAMP);
        fadeRight = new LinearGradient(right, top, right - feather, top,
                BACKGROUND, TRANSPARENT, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(BACKGROUND);
        if (sprite == null) return;
        if (fadeTop == null) updateGeometry();

        long elapsed = startedAt < 0 ? 0 : SystemClock.uptimeMillis() - startedAt;
        if (elapsed < 0) elapsed = 0;
        if (elapsed > ANIMATION_MS) elapsed = ANIMATION_MS;

        float position = elapsed / (float) FRAME_MS;
        int frame = (int) position;
        float blend = position - frame;
        if (frame >= frameCount - 1) {
            frame = frameCount - 1;
            blend = 0f;
        }

        float right = left + frameWidth * scale;
        float bottom = top + frameHeight * scale;
        target.set(left, top, right, bottom);

        bitmapPaint.setAlpha(255);
        source.set(0, frame * frameHeight, frameWidth, (frame + 1) * frameHeight);
        canvas.drawBitmap(sprite, source, target, bitmapPaint);

        if (blend > 0f && frame < frameCount - 1) {
            // Smoothstep eases the dissolve in and out so frame changes never
            // look like a hard switch.
            float eased = blend * blend * (3f - 2f * blend);
            bitmapPaint.setAlpha(Math.round(eased * 255f));
            source.set(0, (frame + 1) * frameHeight, frameWidth, (frame + 2) * frameHeight);
            canvas.drawBitmap(sprite, source, target, bitmapPaint);
            bitmapPaint.setAlpha(255);
        }

        // Fade the animation's rectangle into the black background.
        featherPaint.setShader(fadeTop);
        canvas.drawRect(left, top, right, top + feather, featherPaint);
        featherPaint.setShader(fadeBottom);
        canvas.drawRect(left, bottom - feather, right, bottom, featherPaint);
        featherPaint.setShader(fadeLeft);
        canvas.drawRect(left, top, left + feather, bottom, featherPaint);
        featherPaint.setShader(fadeRight);
        canvas.drawRect(right - feather, top, right, bottom, featherPaint);
    }

    void stop() {
        finished = true;
        frameScheduled = false;
        Choreographer.getInstance().removeFrameCallback(frameCallback);
    }

    private void finish() {
        if (finished) return;
        finished = true;
        frameScheduled = false;
        Choreographer.getInstance().removeFrameCallback(frameCallback);
        if (listener != null) listener.onIntroFinished();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }
}
