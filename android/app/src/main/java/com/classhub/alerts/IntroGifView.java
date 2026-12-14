package com.classhub.alerts;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Movie;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

/**
 * Draws the ClassHub opening animation frame by frame.
 *
 * <p>It decodes the bundled GIF with {@link Movie} instead of using a video
 * player, so the logo reveal works even on phones whose video surface stays
 * black inside the app.</p>
 */
final class IntroGifView extends View {
    interface Listener {
        void onIntroFinished();
    }

    private static final long FRAME_MS = 16L;
    private static final long HOLD_MS = 500L;
    /* Exact background colour of the GIF's border. */
    private static final int BACKGROUND = Color.rgb(0, 1, 8);
    private static final int TRANSPARENT = Color.argb(0, 0, 1, 8);

    private final Movie movie;
    private final long durationMs;
    private final long startedAt;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint featherPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean finished;

    /* Cached geometry so the edge feather does not allocate every frame. */
    private float left;
    private float top;
    private float scale;
    private float feather;
    private Shader fadeTop;
    private Shader fadeBottom;
    private Shader fadeLeft;
    private Shader fadeRight;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (finished) return;
            if (SystemClock.uptimeMillis() - startedAt >= durationMs + HOLD_MS) {
                finish();
                return;
            }
            invalidate();
            handler.postDelayed(this, FRAME_MS);
        }
    };

    /** Plays the animation from the start and reports when it ends. */
    IntroGifView(Context context, int gifRes, Listener listener) {
        this(context, gifRes, listener, false);
    }

    /**
     * Draws the animation frozen on its final frame. The loading screen uses
     * this so the logo keeps the exact same size and position as the intro
     * instead of handing over to a separate image.
     */
    IntroGifView(Context context, int gifRes) {
        this(context, gifRes, null, true);
    }

    private IntroGifView(Context context, int gifRes, Listener listener, boolean holdFinal) {
        super(context);
        this.listener = listener;

        Movie decoded = null;
        try {
            decoded = Movie.decodeStream(context.getResources().openRawResource(gifRes));
        } catch (Exception ignored) {
            // The caller has a fallback timer so the app still opens.
        }
        movie = decoded;
        durationMs = movie != null && movie.duration() > 0 ? movie.duration() : 3000L;
        startedAt = holdFinal
                ? SystemClock.uptimeMillis() - durationMs
                : SystemClock.uptimeMillis();

        setBackgroundColor(BACKGROUND);
        // Movie draws through the software canvas.
        setLayerType(LAYER_TYPE_SOFTWARE, null);

        if (holdFinal) {
            finished = true;
        } else if (movie == null) {
            handler.post(this::finish);
        } else {
            handler.post(tick);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateGeometry();
    }

    /**
     * Matches the old splash image: the GIF is drawn at its native pixel size
     * (no upscaling) and centred on the screen. The outer edge is feathered so
     * the GIF's rectangular boundary blends into the background instead of
     * looking like a small video.
     */
    private void updateGeometry() {
        if (movie == null || getWidth() <= 0 || getHeight() <= 0) return;

        scale = Math.min(1f, Math.min(getWidth() / (float) movie.width(),
                getHeight() / (float) movie.height()));
        left = (getWidth() - movie.width() * scale) / 2f;
        top = (getHeight() - movie.height() * scale) / 2f;

        float right = left + movie.width() * scale;
        float bottom = top + movie.height() * scale;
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
        if (movie == null) return;
        if (fadeTop == null) updateGeometry();

        long elapsed = SystemClock.uptimeMillis() - startedAt;
        movie.setTime((int) Math.min(elapsed, durationMs));

        canvas.save();
        canvas.translate(left, top);
        canvas.scale(scale, scale);
        movie.draw(canvas, 0, 0);
        canvas.restore();

        // Fade the animation's rectangle into the black background.
        float right = left + movie.width() * scale;
        float bottom = top + movie.height() * scale;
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
        handler.removeCallbacksAndMessages(null);
    }

    private void finish() {
        if (finished) return;
        finished = true;
        handler.removeCallbacksAndMessages(null);
        if (listener != null) listener.onIntroFinished();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }
}
